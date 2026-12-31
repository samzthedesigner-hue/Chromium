package com.chromium.agent;
import android.content.Context;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import java.io.File;
import java.util.Locale;
/** Vector-preserving PDF page operations performed locally on Android. */
        public final class PdfEditor {
    private static boolean initialized;
    private PdfEditor() {
    }
    private static synchronized void init(Context context) {
        if (!initialized) {
            PDFBoxResourceLoader.init(context.getApplicationContext());
            initialized = true;
        }
    }
    private static PDDocument load(Context context, File file)throws Exception {
        MemoryUsageSetting memory = MemoryUsageSetting.setupTempFileOnly();
        memory.setTempDir(context.getCacheDir());
        return PDDocument.load(file, memory);
    }
    /** Extracts selectable PDF text page-by-page, preserving page boundaries. */
            public static String[] extractTextPages(Context context, File source, int maxPages)
            throws Exception {
        init(context);
        try(PDDocument doc = load(context, source)) {
            int count = Math.min(doc.getNumberOfPages(), Math.max(1, maxPages));
            String[] pages = new String[count];
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            for (int i = 0; i<count; i++) {
                stripper.setStartPage(i+1);
                stripper.setEndPage(i+1);
                pages[i] = stripper.getText(doc).trim();
            }
            return pages;
        }
    }
    public static String extractText(Context context, File source, int maxPages)throws Exception {
        String[] pages = extractTextPages(context, source, maxPages);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i<pages.length; i++)if (!pages[i].isEmpty()) {
            if (out.length()>0)out.append("\n");
            out.append("--- Page ").append(i+1).append(" ---\n").append(pages[i]);
            if (out.length()>100000)return out.substring(0, 100000)+"\n[Text extraction truncated]";
        }
        return out.toString();
    }
    public static String info(Context context, File source)throws Exception {
        init(context);
        try(PDDocument doc = load(context, source)) {
            StringBuilder out = new StringBuilder("Pages: ").append(doc.getNumberOfPages()).append(
                    '\n');
            for (int i = 0; i<doc.getNumberOfPages(); i++) {
                PDPage page = doc.getPage(i);
                PDRectangle box = page.getMediaBox();
                out.append(i).append(": ").append(String.format(Locale.US, "%.1f \u00d7 %.1f pt",
                        box.getWidth(), box.getHeight()))
                        .append(", rotation ").append(page.getRotation()).append("\u00b0\n");
            }
            return out.toString();
        }
    }
    public static File rotate(Context context, File source, int pageIndex, int degrees)throws
            Exception {
        init(context);
        int turn = ((degrees%360)+360)%360;
        if (turn != 90 && turn != 180 && turn != 270)throw new Exception(
                "Rotation must be 90, 180 or 270 degrees.");
        File output = File.createTempFile("chromium-pdf-rotated-", ".pdf", context.getCacheDir());
        try(PDDocument doc = load(context, source)) {
            if (pageIndex == -1) {
                for (int i = 0; i<doc.getNumberOfPages(); i++)rotatePage(doc.getPage(i), turn);
            }
            else {
                if (pageIndex<0 || pageIndex >= doc.getNumberOfPages())throw new Exception(
                        "Page index is outside the PDF; use -1 for all pages.");
                rotatePage(doc.getPage(pageIndex), turn);
            }
            doc.save(output);
            return output;
        } catch (Exception e) {
            output.delete();
            throw e;
        }
    }
    private static void rotatePage(PDPage page, int degrees) {
        page.setRotation((page.getRotation()+degrees)%360);
    }
    public static File merge(Context context, File first, File second)throws Exception {
        init(context);
        File output = File.createTempFile("chromium-pdf-merged-", ".pdf", context.getCacheDir());
        try {
            PDFMergerUtility merger = new PDFMergerUtility();
            merger.addSource(first);
            merger.addSource(second);
            merger.setDestinationFileName(output.getAbsolutePath());
            MemoryUsageSetting memory = MemoryUsageSetting.setupTempFileOnly();
            memory.setTempDir(context.getCacheDir());
            merger.mergeDocuments(memory);
            if (!output.isFile() || output.length()<100)throw new Exception(
                    "PDF merge produced an empty document.");
            return output;
        } catch (Exception e) {
            output.delete();
            throw e;
        }
    }
    public static File addText(Context context, File source, int pageIndex, String text, float x,
            float y, float size)throws Exception {
        init(context);
        if (text == null || text.trim().isEmpty() || text.length()>2000)throw new Exception(
                "Overlay text must contain 1\u20132,000 characters.");
        if (!Float.isFinite(size) || !Float.isFinite(x) || !Float.isFinite(y) || size<6 || size>72
                || x<0 || y<0)throw new Exception((
                "Font size must be 6\u201372 pt and coordinates must be finit" +
                "e and non-negative."));
        File output = File.createTempFile("chromium-pdf-annotated-", ".pdf", context.getCacheDir());
        try(PDDocument doc = load(context, source)) {
            if (pageIndex<0 || pageIndex >= doc.getNumberOfPages())throw new Exception(
                    "Page index is outside the PDF.");
            PDPage page = doc.getPage(pageIndex);
            PDRectangle box = page.getMediaBox();
            if (x>box.getWidth() || y>box.getHeight())throw new Exception(
                    "Text position is outside the page.");
            try(PDPageContentStream stream = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                stream.beginText();
                stream.setFont(PDType1Font.HELVETICA, size);
                stream.newLineAtOffset(x, box.getHeight()-y);
                String[] lines = text.split("\n", -1);
                for (int i = 0; i<lines.length; i++) {
                    stream.showText(lines[i]);
                    if (i+1<lines.length)stream.newLineAtOffset(0, -size*1.35f);
                }
                stream.endText();
            }
            doc.save(output);
            return output;
        } catch (Exception e) {
            output.delete();
            throw e;
        }
    }
}
