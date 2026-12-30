package com.aegis.chat;

import android.content.Context;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Transcribes imported audio with Android's on-device speech recognizer.
 * Android 13+ audio-source injection is required; no Whisper model or cloud API is bundled.
 */
public final class AudioTranscriber {
  private AudioTranscriber() {}

  public static String transcribe(Context context, java.io.File file) throws Exception {
    if (Build.VERSION.SDK_INT < 33)
      throw new Exception("Audio-file transcription requires Android 13+ system speech audio-source support. Live microphone dictation remains available on older versions.");
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
      throw new Exception("This device does not expose an on-device speech recognition service.");
    final SpeechRecognizer recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
    final CountDownLatch finished = new CountDownLatch(1);
    final AtomicReference<String> result = new AtomicReference<>("");
    final AtomicReference<Exception> failure = new AtomicReference<>();
    final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
    final ParcelFileDescriptor readEnd = pipe[0];
    final ParcelFileDescriptor writeEnd = pipe[1];
    RecognitionListener listener = new RecognitionListener() {
      @Override public void onReadyForSpeech(android.os.Bundle p) {}
      @Override public void onBeginningOfSpeech() {}
      @Override public void onRmsChanged(float v) {}
      @Override public void onBufferReceived(byte[] b) {}
      @Override public void onEndOfSpeech() {}
      @Override public void onError(int error) { failure.set(new Exception("Android speech recognition failed (code " + error + "). The installed recognizer may not support audio-file input.")); finished.countDown(); }
      @Override public void onResults(android.os.Bundle b) {
        java.util.ArrayList<String> values = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (values != null && !values.isEmpty()) result.set(values.get(0));
        finished.countDown();
      }
      @Override public void onPartialResults(android.os.Bundle b) {}
      @Override public void onEvent(int type, android.os.Bundle p) {}
    };
    recognizer.setRecognitionListener(listener);
    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000);
    intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE);
    try {
      recognizer.startListening(intent);
      Thread feeder = new Thread(() -> {
        try { decodeToPipe(file, writeEnd); }
        catch (Exception e) { failure.compareAndSet(null, e); try { writeEnd.close(); } catch (Exception ignored) {} }
      }, "Chromium-Audio-Decode");
      feeder.start();
      if (!finished.await(4, TimeUnit.MINUTES)) {
        recognizer.cancel();
        throw new Exception("Audio transcription timed out after four minutes.");
      }
      feeder.join(10000);
      if (failure.get() != null) throw failure.get();
      String text = result.get();
      if (text == null || text.trim().isEmpty()) return "No speech was recognized. The system recognizer may not support injected audio on this device.";
      return text.trim();
    } finally {
      try { readEnd.close(); } catch (Exception ignored) {}
      try { writeEnd.close(); } catch (Exception ignored) {}
      recognizer.destroy();
    }
  }

  private static void decodeToPipe(java.io.File file, ParcelFileDescriptor output) throws Exception {
    MediaExtractor extractor = new MediaExtractor();
    MediaCodec decoder = null;
    try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
      extractor.setDataSource(file.getAbsolutePath());
      int track = -1;
      MediaFormat input = null;
      for (int i = 0; i < extractor.getTrackCount(); i++) {
        MediaFormat f = extractor.getTrackFormat(i);
        String mime = f.getString(MediaFormat.KEY_MIME);
        if (mime != null && mime.startsWith("audio/")) { track = i; input = f; break; }
      }
      if (track < 0 || input == null) throw new Exception("No supported audio track found.");
      extractor.selectTrack(track);
      String mime = input.getString(MediaFormat.KEY_MIME);
      decoder = MediaCodec.createDecoderByType(mime);
      decoder.configure(input, null, null, 0);
      decoder.start();
      MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
      boolean inputDone = false, outputDone = false;
      int sampleRate = input.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? input.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 16000;
      int channels = input.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? input.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
      long framesSeen = 0, outputSamples = 0, accumulator = 0;
      long maxFrames = sampleRate * 60L * 60L;
      while (!outputDone) {
        if (!inputDone) {
          int in = decoder.dequeueInputBuffer(10000);
          if (in >= 0) {
            ByteBuffer buffer = decoder.getInputBuffer(in);
            int size = extractor.readSampleData(buffer, 0);
            if (size < 0) { decoder.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true; }
            else { decoder.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0); extractor.advance(); }
          }
        }
        int out = decoder.dequeueOutputBuffer(info, 10000);
        if (out >= 0) {
          ByteBuffer pcm = decoder.getOutputBuffer(out);
          if (pcm != null && info.size > 0) {
            pcm.position(info.offset); pcm.limit(info.offset + info.size); pcm.order(ByteOrder.LITTLE_ENDIAN);
            int frameBytes = Math.max(2, channels * 2);
            int frames = info.size / frameBytes;
            ByteBuffer converted = ByteBuffer.allocate(Math.min(frames, 16384) * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < frames; i++) {
              int sum = 0;
              for (int ch = 0; ch < channels; ch++) sum += pcm.getShort();
              short mono = (short)(sum / Math.max(1, channels));
              accumulator += 16000;
              if (accumulator >= sampleRate) {
                accumulator -= sampleRate;
                if (converted.remaining() < 2) { stream.write(converted.array(), 0, converted.position()); converted.clear(); }
                converted.putShort(mono); outputSamples++;
              }
              framesSeen++;
              if (framesSeen > maxFrames) throw new Exception("Audio exceeds the one-hour transcription limit.");
            }
            if (converted.position() > 0) stream.write(converted.array(), 0, converted.position());
          }
          outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
          decoder.releaseOutputBuffer(out, false);
        } else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          MediaFormat fmt = decoder.getOutputFormat();
          if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
          if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        }
      }
      stream.flush();
      if (outputSamples == 0) throw new Exception("Audio decoder produced no speech samples.");
    } finally {
      if (decoder != null) { try { decoder.stop(); } catch (Exception ignored) {} decoder.release(); }
      extractor.release();
    }
  }
}
