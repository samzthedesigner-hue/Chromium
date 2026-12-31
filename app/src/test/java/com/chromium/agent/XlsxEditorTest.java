package com.chromium.agent;
import org.junit.Test;
import static org.junit.Assert.*;
public class XlsxEditorTest {
    @Test public void replacesSharedStringCellAndPreservesStyleAndOtherCells() throws Exception {
        String xml = ("<worksheet><sheetData><row r=\"1\"><c r=\"A1\" s=\"2\" t=\"s" +
                "\"><v>0</v></c><c r=\"B1\"><v>12</v></c></row></sheetData></" + "worksheet>");
        String updated = XlsxEditor.replaceCell(xml, "A1", "Hello & <world>", "text");
        assertTrue(updated.contains("r=\"A1\" s=\"2\" t=\"inlineStr\""));
        assertTrue(updated.contains("Hello &amp; &lt;world&gt;"));
        assertTrue(updated.contains("<c r=\"B1\"><v>12</v></c>"));
        assertFalse(updated.contains("t=\"s\""));
    }
    @Test public void writesNumericAndBlankCells() throws Exception {
        String xml = ("<worksheet><sheetData><row r=\"1\"><c r=\"C1\" s=\"3\"><v>2<" +
                "/v></c></row></sheetData></worksheet>");
        String numeric = XlsxEditor.replaceCell(xml, "C1", "42.5", "number");
        assertTrue(numeric.contains("t=\"n\"><v>42.5</v>"));
        String blank = XlsxEditor.replaceCell(xml, "C1", "", "blank");
        assertTrue(blank.contains("<c r=\"C1\" s=\"3\"/>"));
    }
    @Test public void rejectsMissingCell() throws Exception {
        try {
            XlsxEditor.replaceCell("<worksheet><sheetData/></worksheet>", "A1", "x", "text");
            fail("Expected missing cell to be rejected");
        }  catch (Exception expected) {
            assertTrue(expected.getMessage().contains("does not exist"));
        }
    }
}
