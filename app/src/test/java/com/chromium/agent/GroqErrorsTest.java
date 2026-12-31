package com.chromium.agent;

import static org.junit.Assert.*;
import org.junit.Test;

public class GroqErrorsTest {
    @Test public void rateLimitCarriesWaitTime() {
        assertTrue(GroqErrors.message(429, "", "12.2").endsWith("retry_after_s=13"));
        assertEquals(0, GroqErrors.retryAfter("soon"));
        assertEquals(0, GroqErrors.retryAfter(null));
    }

    @Test public void badKeyModelAndServerErrorsAreClear() {
        assertTrue(GroqErrors.message(401, "x", null).contains("API key"));
        assertTrue(GroqErrors.message(404, "x", null).contains("model"));
        assertTrue(GroqErrors.message(503, "x", null).contains("503"));
    }
}
