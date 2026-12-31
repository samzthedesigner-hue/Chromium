package com.chromium.agent;
import android.content.Context;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
/** Bundled offline American male voice using sherpa-onnx and its local lexicon. */
        public final class OfflineVoice {
    private static final String ASSET_DIR = "tts/joe_male";
    private final Context context;
    private OfflineTts engine;
    private File voiceDirectory;
    private volatile boolean cancelled;
    public OfflineVoice(Context context) {
        this.context = context.getApplicationContext();
    }
    private synchronized void ensureReady()throws Exception {
        if (engine != null)return;
        voiceDirectory = new File(context.getFilesDir(), "chromium-voice/joe_male");
        String version = readAsset(ASSET_DIR+"/VOICE_VERSION.txt").trim();
        File marker = new File(voiceDirectory, "VOICE_VERSION.txt");
        String installed = marker.isFile() ? readFile(marker).trim():"";
        File model = new File(voiceDirectory, "model.onnx");
        File tokens = new File(voiceDirectory, "tokens.txt");
        File lexicon = new File(voiceDirectory, "lexicon-en-us.txt");
        boolean complete = model.length() >= 1024*1024 && tokens.length()>0 && lexicon.length()>0;
        if (!version.equals(installed) || !complete) {
            deleteTree(voiceDirectory);
            if (!voiceDirectory.mkdirs() && !voiceDirectory.isDirectory())throw new Exception(
                    "Could not prepare offline voice storage.");
            copyAssets(ASSET_DIR, voiceDirectory);
            try(FileOutputStream markerOut = new FileOutputStream(marker)) {
                markerOut.write(version.getBytes("UTF-8"));
            }
        }
        if (model.length()<1024*1024 || tokens.length() == 0 || lexicon.length() == 0)
                throw new Exception("Bundled offline voice assets are incomplete.");
        OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
        vits.setModel(model.getAbsolutePath());
        vits.setTokens(tokens.getAbsolutePath());
        vits.setLexicon(lexicon.getAbsolutePath());
        OfflineTtsModelConfig modelConfig = new OfflineTtsModelConfig();
        modelConfig.setVits(vits);
        modelConfig.setProvider("cpu");
        modelConfig.setNumThreads(2);
        OfflineTtsConfig config = new OfflineTtsConfig();
        config.setModel(modelConfig);
        config.setMaxNumSentences(1);
        config.setSilenceScale(0.2f);
        engine = new OfflineTts(null, config);
    }
    public synchronized File synthesize(String text)throws Exception {
        if (text == null || text.trim().isEmpty())throw new Exception("There is no text to speak.");
        if (text.length()>100000)throw new Exception(
                "Speech text exceeds the 100,000-character limit.");
        cancelled = false;
        ensureReady();
        File output = File.createTempFile("chromium-speech-", ".wav", context.getCacheDir());
        int sampleRate = 0;
        long dataBytes = 0;
        try(RandomAccessFile wav = new RandomAccessFile(output, "rw")) {
            wav.write(new byte[44]);
            GenerationConfig generation = new GenerationConfig();
            generation.setSid(0);
            generation.setSpeed(1.0f);
            generation.setSilenceScale(0.2f);
            for (String chunk:split(text, 5000)) {
                String[] sentences = chunk.split("(?<=[.!?])\\s+");
                for (String raw:sentences) {
                    if (cancelled)throw new Exception("Speech generation stopped.");
                    String sentence = raw.trim();
                    if (sentence.isEmpty())continue;
                    GeneratedAudio audio = engine.generateWithConfigAndCallback(sentence, generation,
                            samples -> cancelled ? 0:1);
                    if (audio == null || audio.getSamples() == null)continue;
                    if (sampleRate == 0)sampleRate = audio.getSampleRate();
                    if (sampleRate != audio.getSampleRate())throw new Exception(
                            "Offline voice returned inconsistent sample rates.");
                    float[] samples = audio.getSamples();
                    if (dataBytes+(long)samples.length*2>1500000000L)throw new Exception(
                            "Generated speech exceeds the safe WAV size limit.");
                    ByteBuffer buffer = ByteBuffer.allocate(samples.length*2).order(
                            ByteOrder.LITTLE_ENDIAN);
                    for (float sample:samples) {
                        float clamped = Math.max(-1f, Math.min(1f, sample));
                        buffer.putShort((short)(clamped*32767f));
                    }
                    wav.write(buffer.array());
                    dataBytes += (long)samples.length*2;
                }
            }
            if (cancelled)throw new Exception("Speech generation stopped.");
            if (sampleRate <= 0 || dataBytes == 0)throw new Exception(
                    "Offline voice generated no audio.");
            wav.seek(0);
            wav.write(wavHeader(sampleRate, dataBytes));
        } catch (Exception e) {
            output.delete();
            throw e;
        }
        return output;
    }
    private String[] split(String text, int max) {
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        String remaining = text.trim();
        while (remaining.length()>max) {
            int cut = remaining.lastIndexOf(' ', max);
            if (cut<max/2)cut = max;
            result.add(remaining.substring(0, cut));
            remaining = remaining.substring(cut).trim();
        }
        if (!remaining.isEmpty())result.add(remaining);
        return result.toArray(new String[0]);
    }
    private void copyAssets(String assetPath, File destination)throws Exception {
        if (assetPath.endsWith("/VOICE_VERSION.txt"))return;
        String[] children = context.getAssets().list(assetPath);
        if (children != null && children.length>0) {
            if (!destination.exists() && !destination.mkdirs())throw new Exception(
                    "Could not create offline voice directory.");
            for (String child:children)copyAssets(assetPath+"/"+child, new File(destination, child));
            return;
        }
        try(InputStream input = context.getAssets().open(assetPath); FileOutputStream output = new
                FileOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) != -1)output.write(buffer, 0, n);
        }
    }
    private String readAsset(String path)throws Exception {
        try(InputStream input = context.getAssets().open(path); java.io.ByteArrayOutputStream output
                = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int n;
            while ((n = input.read(buffer)) != -1)output.write(buffer, 0, n);
            return output.toString("UTF-8");
        }
    }
    private String readFile(File file)throws Exception {
        try(InputStream input = new java.io.FileInputStream(file); java.io.ByteArrayOutputStream
                output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[256];
            int n;
            while ((n = input.read(buffer)) != -1)output.write(buffer, 0, n);
            return output.toString("UTF-8");
        }
    }
    private void deleteTree(File file) {
        if (file == null || !file.exists())return;
        File[] children = file.listFiles();
        if (children != null)for (File child:children)deleteTree(child);
        file.delete();
    }
    private byte[] wavHeader(int rate, long data) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] {
            'R', 'I', 'F', 'F'
        }).putInt((int)(36+data)).put(new byte[] {
            'W', 'A', 'V', 'E', 'f', 'm', 't', ' '
        });
        b.putInt(16).putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((
                short)2).putShort((short)16);
        b.put(new byte[] {
            'd', 'a', 't', 'a'
        }).putInt((int)data);
        return b.array();
    }
    public void cancel() {
        cancelled = true;
    }
    public synchronized void release() {
        cancelled = true;
        if (engine != null) {
            engine.release();
            engine = null;
        }
    }
}
