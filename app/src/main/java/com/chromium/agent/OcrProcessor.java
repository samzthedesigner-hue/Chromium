package com.chromium.agent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.*;
/** On-device OCR. ML Kit's Play-services model is downloaded on demand; no model is bundled in the APK. */
        public final class OcrProcessor {
    private OcrProcessor() {
    }
    public static String extract(Context c, File f)throws Exception {
        Store store = new Store(c);
        File cached = store.safe(store.indexes, f.getName()+".ocr.txt");
        if (cached.exists())return Store.read(cached);
        String result = extractUncached(c, f);
        Store.write(cached, result, false);
        return result;
    }
    private static String extractUncached(Context c, File f)throws Exception {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".pdf"))return pdf(c, f);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        int sample = 1;
        while (Math.max(bounds.outWidth/sample, bounds.outHeight/sample)>2400)sample *= 2;
        opts.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        if (b == null)throw new Exception("Unsupported image or unreadable file");
        int max = 2400;
        if (Math.max(b.getWidth(), b.getHeight())>max) {
            float scale = (float)max/Math.max(b.getWidth(), b.getHeight());
            Bitmap scaled = Bitmap.createScaledBitmap(b, Math.round(b.getWidth()*scale), Math.round(
                    b.getHeight()*scale), true);
            b.recycle();
            b = scaled;
        }
        TextRecognizer r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        try {
            Text t = Tasks.await(r.process(InputImage.fromBitmap(b, 0)));
            return t.getText().isEmpty() ? "No text detected.":t.getText();
        } finally {
            r.close();
            b.recycle();
        }
    }
    private static String pdf(Context c, File f)throws Exception {
        StringBuilder out = new StringBuilder();
        String[] embedded = PdfEditor.extractTextPages(c, f, 30);
        ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(fd);
        TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        try {
            int pages = Math.min(renderer.getPageCount(), 30);
            for (int i = 0; i<pages; i++) {
                String text = i<embedded.length ? embedded[i]:"";
                if (text.trim().isEmpty()) {
                    PdfRenderer.Page page = renderer.openPage(i);
                    float scale = Math.min(2f, 2000f/Math.max(page.getWidth(), page.getHeight()));
                    Bitmap b = Bitmap.createBitmap(Math.max(1, (int)(page.getWidth()*scale)),
                            Math.max(1, (int)(page.getHeight()*scale)), Bitmap.Config.ARGB_8888);
                    try {
                        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        Text t = Tasks.await(recognizer.process(InputImage.fromBitmap(b, 0)));
                        text = t.getText();
                    }
                    finally {
                        page.close();
                        b.recycle();
                    }
                }
                out.append("\n--- Page ").append(i+1).append(" ---\n").append(text);
                if (out.length()>100000)break;
            }
            if (renderer.getPageCount()>pages)out.append("\n[PDF truncated after 30 pages]");
        } finally {
            recognizer.close();
            renderer.close();
            fd.close();
        }
        return out.toString();
    }
}
