package com.chromium.agent;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
        public class DocxEditorInstrumentedTest {
    @Test public void replacementSpansWordRunsAndPreservesPackageParts() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File source = File.createTempFile("chromium-docx-source-", ".docx", context.getCacheDir());
        File output = File.createTempFile("chromium-docx-output-", ".docx", context.getCacheDir());
        byte[] imageBytes = new byte[] {
            1, 3, 5, 7, 9, 11
        };
        String documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"+
                ("<w:document xmlns:w=\"http://schemas.openxmlformats.org/word" +
                "processingml/2006/main\"><w:body>")+
                ("<w:p><w:r><w:t>Hello </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><" +
                "w:t>world</w:t></w:r></w:p>")+
                "<w:p><w:r><w:t>Hello world</w:t></w:r></w:p></w:body></w:document>";
        String headerXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"+
                ("<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/wordproce" +
                "ssingml/2006/main\"><w:p><w:r><w:t>Hello world</w:t></w:r></" + "w:p></w:hdr>");
        try {
            try(ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(source))) {
                put(zip, "word/document.xml", documentXml.getBytes("UTF-8"));
                put(zip, "word/header1.xml", headerXml.getBytes("UTF-8"));
                put(zip, "word/media/image1.png", imageBytes);
                put(zip, "docProps/core.xml", "<coreProperties/>".getBytes("UTF-8"));
            }
            int count = DocxEditor.replaceText(source, output, "Hello world", "Chromium & AI");
            assertEquals(3, count);
            try(ZipFile zip = new ZipFile(output)) {
                String edited = read(zip.getInputStream(zip.getEntry("word/document.xml")));
                String header = read(zip.getInputStream(zip.getEntry("word/header1.xml")));
                assertTrue(edited.contains("Chromium &amp; AI"));
                assertFalse(edited.contains("Hello"));
                assertTrue(header.contains("Chromium &amp; AI"));
                assertArrayEquals(imageBytes, readBytes(zip.getInputStream(zip.getEntry(
                        "word/media/image1.png"))));
                assertNotNull(zip.getEntry("docProps/core.xml"));
            }
        } finally {
            source.delete();
            output.delete();
        }
    }
    @Test public void noMatchLeavesAValidCopyAndReportsZero() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File source = File.createTempFile("chromium-docx-nomatch-", ".docx", context.getCacheDir());
        File output = File.createTempFile("chromium-docx-copy-", ".docx", context.getCacheDir());
        try {
            try(ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(source))) {
                put(zip, "word/document.xml", ((
                        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/word" +
                        "processingml/2006/main\"><w:body><w:p><w:r><w:t>Nothing here" +
                        "</w:t></w:r></w:p></w:body></w:document>")).getBytes("UTF-8"));
            }
            assertEquals(0, DocxEditor.replaceText(source, output, "missing", "replacement"));
            assertTrue(output.isFile() && output.length()>0);
        } finally {
            source.delete();
            output.delete();
        }
    }
    private static void put(ZipOutputStream zip, String name, byte[] bytes)throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
    private static String read(InputStream input)throws Exception {
        return new String(readBytes(input), "UTF-8");
    }
    private static byte[] readBytes(InputStream input)throws Exception {
        try(InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1)out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
}
