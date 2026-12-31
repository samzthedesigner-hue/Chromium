package com.chromium.agent;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
public class CsvCodecTest {
    @Test public void parsesQuotedCommasAndEscapedQuotes() throws Exception {
        List<List<String>> rows = CsvCodec.parse((
                "name,note\r\nAlice,\"hello, world\"\r\nBob,\"He said \"\"hi" + "\"\"\"\r\n"));
        assertEquals("hello, world", rows.get(1).get(1));
        assertEquals("He said \"hi\"", rows.get(2).get(1));
    }
    @Test public void roundTripsMultilineCells() throws Exception {
        List<List<String>> source = Arrays.asList(
                Arrays.asList("name", "note"),
                Arrays.asList("Boss", "first line\nsecond line"),
                Arrays.asList("A", "comma, quote \" and value")
                );
        assertEquals(source, CsvCodec.parse(CsvCodec.encode(source)));
    }
    @Test public void rejectsUnclosedQuotedField() throws Exception {
        try {
            CsvCodec.parse("name,note\nAlice,\"unfinished");
            fail("Expected malformed CSV to be rejected");
        }  catch (Exception expected) {
            assertTrue(expected.getMessage().contains("unclosed"));
        }
    }
}
