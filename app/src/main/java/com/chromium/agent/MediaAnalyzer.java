package com.chromium.agent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.*;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import java.io.File;
/** Local image/video analysis and Android-native audio transcription. */
        public final class MediaAnalyzer {
    private MediaAnalyzer() {
    }
    public static String analyze(Context c, File f) throws Exception {
        Store store = new Store(c);
        File cached = store.safe(store.indexes, f.getName()+".analysis.txt");
        if (cached.exists())return Store.read(cached);
        String result = analyzeUncached(c, f);
        Store.write(cached, result, false);
        return result;
    }
    private static String analyzeUncached(Context c, File f) throws Exception {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".pdf")) return OcrProcessor.extract(c, f);
        if (isAudio(n)) return "Audio transcription (Android on-device):\n"+
                AudioTranscriber.transcribe(c, f);
        if (isVideo(n)) return video(c, f);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
        BitmapFactory.Options o = new BitmapFactory.Options();
        int sample = 1;
        while (Math.max(bounds.outWidth/sample, bounds.outHeight/sample)>1600)sample *= 2;
        o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (b == null) throw new Exception("Unsupported media file");
        try {
            return "Image labels: "+labels(b)+"\nVisible text: "+OcrProcessor.extract(c, f);
        }
        finally {
            b.recycle();
        }
    }
    private static boolean isAudio(String n) {
        return n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac") || n.endsWith(".wav")
                ||
                n.endsWith(".ogg") || n.endsWith(".oga") || n.endsWith(".opus") || n.endsWith(
                ".flac") || n.endsWith(".3gp") || n.endsWith(".amr") || n.endsWith(".aiff") ||
                n.endsWith(".aif") || n.endsWith(".caf") || n.endsWith(".m4b");
    }
    private static boolean isVideo(String n) {
        return n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") || n.endsWith(".webm")
                || n.endsWith(".3gp") || n.endsWith(".3gpp") || n.endsWith(".m4v") || n.endsWith(
                ".avi");
    }
    private static String labels(Bitmap b)throws Exception {
        Bitmap input = b;
        boolean scaled = false;
        if (Math.max(b.getWidth(), b.getHeight())>1600) {
            float ratio = 1600f/Math.max(b.getWidth(), b.getHeight());
            input = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth()*ratio)),
                    Math.max(1, Math.round(b.getHeight()*ratio)), true);
            scaled = input != b;
        }
        ImageLabeler l = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS);
        try {
            java.util.List<ImageLabel> a = Tasks.await(l.process(InputImage.fromBitmap(input, 0)));
            StringBuilder s = new StringBuilder();
            for (ImageLabel x:a) {
                if (s.length()>0)s.append(", ");
                s.append(x.getText()).append(" (").append(Math.round(x.getConfidence()*100)).append(
                        "%)");
            }
            return s.length() == 0 ? "No confident labels":s.toString();
        }  finally {
            l.close();
            if (scaled)input.recycle();
        }
    }
    private static String video(Context c, File f)throws Exception {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        StringBuilder out = new StringBuilder();
        try {
            r.setDataSource(f.getAbsolutePath());
            String duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long ms = 0;
            try {
                ms = Long.parseLong(duration);
            } catch (Exception ignored) {
            }
            out.append("Video duration: ").append(ms/1000).append(
                    " seconds. Selected visual frames:\n");
            for (int i = 0; i<3; i++) {
                long at = ms == 0 ? i*1000000L:Math.min(Math.max(0, ms*1000L-1), ms*1000L*i/3);
                Bitmap b = r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (b == null)continue;
                try {
                    out.append("Frame ").append(i+1).append(": ").append(labels(b)).append("\n");
                }
                finally {
                    b.recycle();
                }
            }
        }  finally {
            r.release();
        }
        try {
            out.append("\nAudio transcript (Android on-device):\n").append(
                    AudioTranscriber.transcribe(c, f));
        }  catch (Exception e) {
            out.append("\nAudio transcription unavailable: ").append(e.getMessage());
        }
        return out.toString();
    }
}
