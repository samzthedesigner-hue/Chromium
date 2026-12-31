package com.chromium.agent;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
        public class PdfEditorInstrumentedTest {
    @Test public void overlayMergeRotateAndExtractPreserveVectorPdfContent() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        PDFBoxResourceLoader.init(context);
        File source = File.createTempFile("chromium-pdf-source-", ".pdf", context.getCacheDir());
        File annotated = null, merged = null, rotated = null;
        try {
            try(PDDocument document = new PDDocument()) {
                PDPage page = new PDPage();
                document.addPage(page);
                try(PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(PDType1Font.HELVETICA, 12);
                    stream.newLineAtOffset(40, 740);
                    stream.showText("Original PDF text");
                    stream.endText();
                }
                document.save(source);
            }
            assertTrue(PdfEditor.info(context, source).contains("Pages: 1"));
            annotated = PdfEditor.addText(context, source, 0, "Overlay text", 40, 80, 12);
            try(PDDocument document = PDDocument.load(annotated)) {
                String text = new PDFTextStripper().getText(document);
                assertTrue(text.contains("Original PDF text"));
                assertTrue(text.contains("Overlay text"));
            }
            merged = PdfEditor.merge(context, source, annotated);
            assertTrue(PdfEditor.info(context, merged).contains("Pages: 2"));
            rotated = PdfEditor.rotate(context, merged, 1, 90);
            String info = PdfEditor.info(context, rotated);
            assertTrue(info.contains("rotation 90"));
            assertTrue(PdfEditor.extractText(context, rotated, 5).contains("Overlay text"));
        } finally {
            source.delete();
            if (annotated != null)annotated.delete();
            if (merged != null)merged.delete();
            if (rotated != null)rotated.delete();
        }
    }
    @Test public void pdfRejectsInvalidRotationAndOutOfBoundsOverlay() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        PDFBoxResourceLoader.init(context);
        File source = File.createTempFile("chromium-pdf-invalid-", ".pdf", context.getCacheDir());
        try(PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(source);
        }
        try {
            try {
                PdfEditor.rotate(context, source, 0, 45);
                fail("Invalid rotation must be rejected.");
            }
            catch (Exception expected) {
                assertTrue(expected.getMessage().contains("90, 180 or 270"));
            }
            try {
                PdfEditor.addText(context, source, 0, "Outside", 9999, 9999, 12);
                fail("Out-of-bounds text must be rejected.");
            }
            catch (Exception expected) {
                assertTrue(expected.getMessage().contains("outside the page"));
            }
        } finally {
            source.delete();
        }
    }
}
