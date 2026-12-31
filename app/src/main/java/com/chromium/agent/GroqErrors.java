package com.chromium.agent;

/** Turns Groq HTTP failures into clear, testable messages. */
final class GroqErrors {
    /** Seconds from a Retry-After header, or 0 if absent or unreadable. */
    static long retryAfter(String header) {
        try {
            return header == null ? 0 : Math.max(0, (long) Math.ceil(Double.parseDouble(header.trim())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String message(int code, String body, String retryAfter) {
        if (code == 401) return "Groq rejected the API key. Check it in Settings.";
        if (code == 404) return "That model is not available to your key. Choose another. " + body;
        if (code == 429) return "Groq rate limit reached; scheduled tasks are checkpointed and retried."
            + " retry_after_s=" + retryAfter(retryAfter);
        if (code >= 500) return "Groq is having server trouble (HTTP " + code + "). Try again later.";
        return "Groq HTTP " + code + ": " + body;
    }
}
