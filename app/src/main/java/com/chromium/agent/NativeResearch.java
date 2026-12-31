package com.chromium.agent;
import java.net.*;
import java.io.*;
import java.util.regex.*;
import org.json.*;
/** Lightweight app-side HTTPS web search fallback and structured result source. */
        public final class NativeResearch {
    private NativeResearch() {
    }
    public static JSONArray searchResults(String query)throws Exception {
        if (query == null || query.trim().isEmpty())throw new Exception("Enter a search query.");
        if (query.trim().length()>500)throw new Exception(
                "Search query is limited to 500 characters.");
        String u = "https://html.duckduckgo.com/html/?q="+URLEncoder.encode(query.trim(), "UTF-8");
        HttpURLConnection c = (HttpURLConnection)new URL(u).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 Chromium Android");
            String html = Store.readStream(c.getInputStream(), 700000);
            Matcher m = Pattern.compile(
                    "(?is)<a[^>]+class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>").matcher(
                    html);
            JSONArray results = new JSONArray();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            while (m.find() && results.length()<10) {
                String title = clean(m.group(2)), link = resolve(m.group(1));
                if (title.isEmpty() || link.isEmpty() || !seen.add(link))continue;
                results.put(new JSONObject().put("title", title).put("url", link));
            }
            return results;
        } finally {
            c.disconnect();
        }
    }
    public static String search(String query)throws Exception {
        JSONArray results = searchResults(query);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i<results.length(); i++) {
            JSONObject item = results.getJSONObject(i);
            out.append(i+1).append(". ").append(item.optString("title")).append("\n")
                    .append(item.optString("url")).append("\n");
        }
        return out.length() == 0 ?
                "No search results parsed. Try another query or open a source URL.":out.toString();
    }
    private static String resolve(String href) {
        try {
            String link = decode(href.trim());
            URL parsed;
            if (link.startsWith("//"))parsed = new URL("https:"+link);
            else if (link.startsWith("/"))parsed = new URL("https://html.duckduckgo.com"+link);
            else parsed = new URL(link);
            String host = parsed.getHost().toLowerCase(java.util.Locale.US);
            if (host.endsWith("duckduckgo.com") && parsed.getQuery() != null) {
                boolean destinationFound = false;
                for (String part:parsed.getQuery().split("&"))if (part.startsWith("uddg=")) {
                    link = URLDecoder.decode(part.substring(5), "UTF-8");
                    destinationFound = true;
                    break;
                }
                if (!destinationFound)return "";
            } else link = parsed.toString();
            URL resolved = new URL(link);
            return ("https".equalsIgnoreCase(resolved.getProtocol()) || "http".equalsIgnoreCase(
                    resolved.getProtocol())) ? resolved.toString():"";
        } catch (Exception ignored) {
            return "";
        }
    }
    private static String clean(String x) {
        return decode(x.replaceAll("(?is)<[^>]+>", ""))
                .replaceAll("\\s+", " ").trim();
    }
    private static String decode(String x) {
        return x.replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">");
    }
}
