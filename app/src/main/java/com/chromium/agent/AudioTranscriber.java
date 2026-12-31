package com.chromium.agent;
import android.content.Context;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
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
/** Android system on-device recognizer for imported audio. No bundled Whisper model or cloud API. */
        public final class AudioTranscriber {
    private AudioTranscriber() {
    }
    public static String transcribe(Context context, java.io.File file) throws Exception {
        if (Build.VERSION.SDK_INT < 33)
                throw new Exception(("Audio-file transcription needs Android 13+ audio-source supp"
                + "ort. Use microphone dictation on older Android versions."));
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                throw new Exception("This device does not provide an on-device speech recognizer.");
        final CountDownLatch started = new CountDownLatch(1), finished = new CountDownLatch(1);
        final AtomicReference<SpeechRecognizer> recognizerRef = new AtomicReference<>();
        final AtomicReference<String> result = new AtomicReference<>("");
        final AtomicReference<Exception> failure = new AtomicReference<>();
        final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        final ParcelFileDescriptor readEnd = pipe[0], writeEnd = pipe[1];
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            try {
                SpeechRecognizer recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(
                        context.getApplicationContext());
                recognizerRef.set(recognizer);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(android.os.Bundle p) {
                    }
                    @Override public void onBeginningOfSpeech() {
                    }
                    @Override public void onRmsChanged(float v) {
                    }
                    @Override public void onBufferReceived(byte[] b) {
                    }
                    @Override public void onEndOfSpeech() {
                    }
                    @Override public void onError(int error) {
                        failure.set(new Exception("Android speech recognizer returned error " +
                                error + "; it may not support injected audio."));
                        finished.countDown();
                    }
                    @Override public void onResults(android.os.Bundle b) {
                        java.util.ArrayList<String> values = b.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION);
                        if (values != null && !values.isEmpty()) result.set(values.get(0));
                        finished.countDown();
                    }
                    @Override public void onPartialResults(android.os.Bundle b) {
                    }
                    @Override public void onEvent(int type, android.os.Bundle p) {
                    }
                });
                Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                        android.media.AudioFormat.ENCODING_PCM_16BIT);
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000);
                intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                        RecognizerIntent.EXTRA_AUDIO_SOURCE);
                recognizer.startListening(intent);
            }  catch (Exception e) {
                failure.set(e);
                finished.countDown();
            }
            finally {
                started.countDown();
            }
        });
        try {
            if (!started.await(10, TimeUnit.SECONDS)) throw new Exception(
                    "Android speech recognizer did not start.");
            if (failure.get() == null) {
                Thread feeder = new Thread(() -> {
                    try {
                        decodeToPipe(file, writeEnd);
                    }
                    catch (Exception e) {
                        failure.compareAndSet(null, e);
                        try {
                            writeEnd.close();
                        }  catch (Exception ignored) {
                        }
                    }
                }, "Chromium-Audio-Decode");
                feeder.start();
                if (!finished.await(15, TimeUnit.MINUTES)) {
                    main.post(() -> {
                        SpeechRecognizer sr = recognizerRef.get();
                        if (sr != null) sr.cancel();
                    });
                    throw new Exception("Audio transcription timed out after fifteen minutes.");
                }
                feeder.join(10000);
            }
            if (failure.get() != null) throw failure.get();
            String text = result.get();
            return text == null || text.trim().isEmpty()
                    ? ("No speech was recognized. This Android recognizer may not su" +
                    "pport audio-file input.")
                    : text.trim();
        }  finally {
            try {
                readEnd.close();
            }  catch (Exception ignored) {
            }
            try {
                writeEnd.close();
            }  catch (Exception ignored) {
            }
            main.post(() -> {
                SpeechRecognizer sr = recognizerRef.get();
                if (sr != null) sr.destroy();
            });
        }
    }
    private static void decodeToPipe(java.io.File file, ParcelFileDescriptor output) throws
            Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
            extractor.setDataSource(file.getAbsolutePath());
            int track = -1;
            MediaFormat input = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    input = f;
                    break;
                }
            }
            if (track < 0 || input == null) throw new Exception("No supported audio track found.");
            extractor.selectTrack(track);
            decoder = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME));
            decoder.configure(input, null, null, 0);
            decoder.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false, outputDone = false;
            int sampleRate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int pcmEncoding = input.containsKey(MediaFormat.KEY_PCM_ENCODING) ? input.getInteger(
                    MediaFormat.KEY_PCM_ENCODING):android.media.AudioFormat.ENCODING_PCM_16BIT;
            long framesSeen = 0, outputSamples = 0;
            double nextOutputFrame = 0.0;
            while (!outputDone) {
                if (!inputDone) {
                    int in = decoder.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        ByteBuffer buffer = decoder.getInputBuffer(in);
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(in, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        }
                        else {
                            decoder.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = decoder.dequeueOutputBuffer(info, 10000);
                if (out >= 0) {
                    ByteBuffer pcm = decoder.getOutputBuffer(out);
                    if (pcm != null && info.size > 0) {
                        pcm.position(info.offset);
                        pcm.limit(info.offset + info.size);
                        pcm.order(ByteOrder.LITTLE_ENDIAN);
                        int bytesPerSample = pcmEncoding ==
                                android.media.AudioFormat.ENCODING_PCM_FLOAT ? 4:pcmEncoding ==
                                android.media.AudioFormat.ENCODING_PCM_8BIT ? 1:2;
                        int frameBytes = Math.max(bytesPerSample, channels * bytesPerSample), frames
                                = info.size / frameBytes;
                        ByteBuffer converted = ByteBuffer.allocate(32768).order(
                                ByteOrder.LITTLE_ENDIAN);
                        for (int i = 0; i < frames; i++) {
                            int sum = 0;
                            for (int ch = 0; ch < channels; ch++) {
                                if (pcmEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) {
                                    float value = Math.max(-1f, Math.min(1f, pcm.getFloat()));
                                    sum += (int)(value*32767f);
                                }
                                else if (pcmEncoding == android.media.AudioFormat.ENCODING_PCM_8BIT) {
                                    sum = sum+(((pcm.get()&0xff)-128)<<8);
                                }
                                else sum += pcm.getShort();
                            }
                            short mono = (short)(sum / Math.max(1, channels));
                            while (nextOutputFrame <= framesSeen) {
                                if (converted.remaining() < 2) {
                                    stream.write(converted.array(), 0, converted.position());
                                    converted.clear();
                                }
                                converted.putShort(mono);
                                outputSamples++;
                                nextOutputFrame += sampleRate / 16000.0;
                            }
                            framesSeen++;
                            if (framesSeen > sampleRate * 3600L) throw new Exception(
                                    "Audio exceeds the one-hour transcription limit.");
                        }
                        if (converted.position() > 0) stream.write(converted.array(), 0,
                                converted.position());
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(out, false);
                }  else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat fmt = decoder.getOutputFormat();
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(
                            MediaFormat.KEY_SAMPLE_RATE);
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(
                            MediaFormat.KEY_CHANNEL_COUNT);
                    if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = fmt.getInteger(
                            MediaFormat.KEY_PCM_ENCODING);
                }
            }
            stream.flush();
            if (outputSamples == 0) throw new Exception("Audio decoder produced no audio samples.");
        }  finally {
            if (decoder != null) {
                try {
                    decoder.stop();
                }  catch (Exception ignored) {
                }
                decoder.release();
            }
            extractor.release();
        }
    }
}
