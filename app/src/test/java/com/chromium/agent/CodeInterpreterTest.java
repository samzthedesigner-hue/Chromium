package com.chromium.agent;
import org.junit.Test;
import static org.junit.Assert.*;
public class CodeInterpreterTest {
    @Test public void executesAndCapturesJavaScriptOutput() throws Exception {
        assertEquals("result=42\n", CodeInterpreter.runJavaScript("print('result=' + (6 * 7));"));
    }
    @Test public void deniesJavaPackageAccess() throws Exception {
        String output = CodeInterpreter.runJavaScript((
                "try { print(Packages.java.lang.System); } catch (e) { print(" + "'blocked'); }"));
        assertTrue(output.contains("blocked"));
    }
    @Test public void stopsInfiniteLoops() throws Exception {
        try {
            CodeInterpreter.runJavaScript("while (true) {}");
            fail("Expected execution timeout");
        }  catch (RuntimeException expected) {
            assertTrue(expected.getMessage().contains("time limit"));
        }
    }
}
