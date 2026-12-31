package com.chromium.agent;
import android.text.*;
import android.text.style.*;
import android.graphics.Typeface;
/** Dependency-free basic Markdown renderer with readable fenced code and pipe tables. */
        public final class Markdown {
    public static CharSequence render(String src) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = src.split("\\n", -1);
        boolean code = false;
        int codeStart = 0;
        for (int i = 0; i<lines.length; i++) {
            String line = lines[i];
            if (line.trim().startsWith("```")) {
                if (!code) {
                    code = true;
                    codeStart = out.length();
                } else {
                    out.setSpan(new TypefaceSpan("monospace"), codeStart, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(0xff252b38), codeStart, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.append("\n");
                    code = false;
                }
                continue;
            }
            if (code) {
                out.append(line).append("\n");
                continue;
            }
            if (line.matches("^\\s*\\|.*\\|\\s*$")) {
                out.append(line.replace("|", "  \u2502  ")).append("\n");
                continue;
            }
            int st = out.length();
            out.append(line).append("\n");
            if (line.startsWith("#")) {
                int n = 0;
                while (n<line.length() && line.charAt(n) == '#')n++;
                out.setSpan(new StyleSpan(Typeface.BOLD), st, st+line.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(n == 1 ? 1.35f:n == 2 ? 1.2f:1.08f), st, st+
                        line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\*\\*(.+?)\\*\\*")
                        .matcher(line);
                while (m.find())out.setSpan(new StyleSpan(Typeface.BOLD), st+m.start(1), st+m.end(1),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return out;
    }
}
