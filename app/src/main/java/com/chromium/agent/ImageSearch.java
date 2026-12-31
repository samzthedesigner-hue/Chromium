package com.chromium.agent;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
/** Wikimedia Commons image search and explicitly licensed image import. */
        public final class ImageSearch {
    private ImageSearch() {
    }
    public static String search(String query) throws Exception {
        String q = URLEncoder.encode(query, "UTF-8");
        String api = ("https://commons.wikimedia.org/w/api.php?action=query&generat" +
                "or=search&gsrsearch=")+q+
                ("&gsrnamespace=6&gsrlimit=6&prop=imageinfo&iiprop=url%7Cextme" +
                "tadata&iiurlwidth=1200&format=json");
        JSONObject root = getJson(api);
        JSONObject pages = root.optJSONObject("query") == null ? null:root.getJSONObject("query")
                .optJSONObject("pages");
        if (pages == null)return "No Commons images found.";
        JSONArray out = new JSONArray();
        java.util.Iterator<String> it = pages.keys();
        while (it.hasNext()) {
            JSONObject p = pages.getJSONObject(it.next());
            JSONArray infos = p.optJSONArray("imageinfo");
            if (infos == null || infos.length() == 0)continue;
            JSONObject info = infos.getJSONObject(0), meta = info.optJSONObject("extmetadata");
            JSONObject item = new JSONObject();
            item.put("title", p.optString("title"));
            item.put("image_url", info.optString("thumburl", info.optString("url")));
            item.put("source_page", info.optString("descriptionurl"));
            item.put("license", meta == null ? "Check source page":meta.optJSONObject(
                    "LicenseShortName") == null ? "Check source page":meta.getJSONObject(
                    "LicenseShortName").optString("value"));
            item.put("artist", meta == null ? "":meta.optJSONObject("Artist") == null ? ""
                    :meta.getJSONObject("Artist").optString("value").replaceAll("<[^>]*>", ""));
            out.put(item);
        }
        return out.length() == 0 ? "No usable Commons images found.":out.toString(2);
    }
    public static String save(Context context, LibraryStore library, String imageUrl, String title,
            String sourcePage, String license, String artist) throws Exception {
        String source = sourcePage == null ? "":sourcePage.trim();
        String licence = license == null ? "":license.replaceAll("<[^>]*>", "").trim();
        if (source.isEmpty() || !source.startsWith("https://commons.wikimedia.org/"))throw new
                Exception("A valid Wikimedia Commons source page is required for attribution.");
        if (licence.isEmpty() || "Check source page".equalsIgnoreCase(licence))throw new Exception(
                "A verified licence label is required before importing an image.");
        if (title == null || title.trim().isEmpty())throw new Exception(
                "An image title is required.");
        URL u = new URL(imageUrl);
        if (!"https".equalsIgnoreCase(u.getProtocol()) || !("upload.wikimedia.org".equalsIgnoreCase(
                u.getHost())))
                throw new Exception("Only Wikimedia Commons image URLs can be imported.");
        HttpURLConnection c = (HttpURLConnection)u.openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent",
                    "ChromiumAndroid/3.0 (Wikimedia Commons image import)");
            int code = c.getResponseCode();
            if (code >= 300 && code<400)throw new Exception(
                    "Image redirect blocked; search result URL must be direct.");
            if (code<200 || code >= 300)throw new Exception("Image download HTTP "+code);
            String type = c.getContentType() == null ? "":c.getContentType().toLowerCase();
            if (!type.startsWith("image/"))throw new Exception(
                    "Downloaded resource is not an image.");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            try(InputStream in = c.getInputStream()) {
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total>10*1024*1024)throw new Exception(
                            "Image exceeds the 10 MiB import limit.");
                    bytes.write(buf, 0, n);
                }
            }
            String ext = type.contains("png") ? ".png":type.contains("webp") ? ".webp":type.contains
                    ("gif") ? ".gif":".jpg";
            String safe = title == null ? "commons-image":title.replaceAll("[^A-Za-z0-9._-]", "_");
            if (safe.length()>48)safe = safe.substring(0, 48);
            String name = safe+"-"+urlHash(imageUrl).substring(0, 12)+ext;
            if (library.exists(name)) {
                if (library.exists(name+".attribution.txt"))return "Already saved "+name+
                        " with its attribution record in Chromium Library.";
                throw new Exception(("An image with this content already exists but its attributio"
                        + "n record is missing. Repair or remove that Library item befo" +
                        "re importing again."));
            }
            try {
                library.importFile(name, new ByteArrayInputStream(bytes.toByteArray()), type);
                String attribution = "Title: "+title+"\nSource: "+source+"\nLicense: "+licence+
                        "\nArtist: "+(artist == null ? "":artist)+"\nImported: "+
                        System.currentTimeMillis()+"\n";
                library.importFile(name+".attribution.txt", new ByteArrayInputStream(
                        attribution.getBytes("UTF-8")), "text/plain");
            } catch (Exception failure) {
                try {
                    library.delete(name);
                } catch (Exception ignored) {
                }
                throw failure;
            }
            return "Saved "+name+" and its attribution record to Chromium Library.";
        } finally {
            c.disconnect();
        }
    }
    private static String urlHash(String value)throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(
                "UTF-8"));
        StringBuilder out = new StringBuilder();
        for (byte b:digest)out.append(String.format(java.util.Locale.US, "%02x", b&0xff));
        return out.toString();
    }
    private static JSONObject getJson(String address)throws Exception {
        HttpURLConnection c = (HttpURLConnection)new URL(address).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "ChromiumAndroid/3.0");
            return new JSONObject(Store.readStream(c.getInputStream(), 500000));
        }
        finally {
            c.disconnect();
        }
    }
}
