package com.chromium.agent;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.zip.*;
import java.util.regex.*;
/** Reusable private Library with durable metadata, checksums and extracted-text index. */
        public class LibraryStore {
    private final Store store;
    public LibraryStore(Store s) {
        store = s;
    }
    public synchronized JSONObject importFile(String name, InputStream input, String mime)throws
            Exception {
        File target = store.safe(store.library, name);
        String existingFolder = "";
        File existingMeta = store.safe(store.indexes, target.getName()+".json");
        if (existingMeta.exists())try {
            existingFolder = new JSONObject(Store.read(existingMeta)).optString("folder", "");
        } catch (Exception ignored) {
        }
        File tmp = new File(target.getParentFile(), target.getName()+".part");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long size = 0;
        try(InputStream in = input; OutputStream out = new FileOutputStream(tmp)) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) != -1) {
                out.write(b, 0, n);
                md.update(b, 0, n);
                size += n;
            }
            out.flush();
        } catch (Exception failure) {
            tmp.delete();
            throw failure;
        }
        File backup = new File(target.getParentFile(), target.getName()+".backup");
        if (backup.exists() && !backup.delete())throw new IOException(
                "Could not clear previous Library transaction backup.");
        if (target.exists() && !target.renameTo(backup))throw new IOException(
                "Could not preserve the existing Library file before replacement.");
        if (!tmp.renameTo(target)) {
            if (backup.exists())backup.renameTo(target);
            tmp.delete();
            throw new IOException("Could not commit Library file; the previous copy was restored.");
        }
        if (backup.exists())backup.delete();
        if (!name.endsWith(".attribution.txt")) {
            File side = store.safe(store.library, name+".attribution.txt");
            if (side.exists())delete(name+".attribution.txt");
        }
        String hash = hex(md.digest());
        for (String suffix:new String[] {
            ".txt", ".analysis.txt", ".ocr.txt"
        }) {
            File stale = store.safe(store.indexes, target.getName()+suffix);
            if (stale.exists())stale.delete();
        }
        JSONObject meta = new JSONObject().put("name", target.getName()).put("mime", mime == null ?
                "application/octet-stream":mime).put("bytes", size).put("sha256", hash).put(
                "modified", System.currentTimeMillis()).put("folder", existingFolder);
        Store.write(store.safe(store.indexes, target.getName()+".json"), meta.toString(), false);
        try {
            String text = extractIndex(target);
            if (text != null)Store.write(store.safe(store.indexes, target.getName()+".txt"), text,
                    false);
        }
        catch (Exception indexing) {
            meta.put("indexError", indexing.getMessage() == null ? "Indexing failed"
                    :indexing.getMessage());
            Store.write(store.safe(store.indexes, target.getName()+".json"), meta.toString(), false);
        }
        return meta;
    }
    public synchronized File[] list() {
        File[] f = store.library.listFiles();
        return f == null ? new File[0]:f;
    }
    public synchronized boolean exists(String name)throws Exception {
        return store.safe(store.library, name).isFile();
    }
    private File foldersFile()throws Exception {
        return store.safe(store.indexes, "folders.json");
    }
    public synchronized JSONArray folders()throws Exception {
        File file = foldersFile();
        if (!file.exists())return new JSONArray();
        JSONArray result = new JSONObject(Store.read(file)).optJSONArray("folders");
        return result == null ? new JSONArray():result;
    }
    public synchronized boolean createFolder(String name)throws Exception {
        String folder = name == null ? "":name.trim();
        if (folder.isEmpty() || folder.length()>120)throw new Exception(
                "Folder path must contain 1\u2013120 characters.");
        String[] segments = folder.split("/", -1);
        for (String segment:segments)if (!segment.matches("[A-Za-z0-9 _.-]{1,48}") || ".".equals(
                segment) || "..".equals(segment))throw new Exception((
                "Folder path segments must use safe letters, numbers, spaces," +
                " dots, underscores or hyphens."));
        JSONArray values = folders();
        boolean changed = false;
        String path = "";
        for (String segment:segments) {
            path = path.isEmpty() ? segment:path+"/"+segment;
            boolean exists = false;
            for (int i = 0; i<values.length(); i++)if (path.equalsIgnoreCase(values.getString(i)))
                    exists = true;
            if (!exists) {
                values.put(path);
                changed = true;
            }
        }
        if (changed)Store.write(foldersFile(), new JSONObject().put("version", 1).put("folders",
                values).toString(), false);
        return changed;
    }
    public synchronized boolean moveToFolder(String fileName, String folder)throws Exception {
        File file = store.safe(store.library, fileName);
        if (!file.isFile())throw new Exception("Library file not found.");
        String target = folder == null ? "":folder.trim();
        if (!target.isEmpty()) {
            boolean exists = false;
            JSONArray values = folders();
            for (int i = 0; i<values.length(); i++)if (target.equals(values.getString(i)))exists =
                    true;
            if (!exists)throw new Exception("Library folder does not exist.");
        }
        File meta = store.safe(store.indexes, fileName+".json");
        if (!meta.exists())throw new Exception("Library metadata not found.");
        JSONObject value = new JSONObject(Store.read(meta)).put("folder", target).put("modified",
                System.currentTimeMillis());
        Store.write(meta, value.toString(), false);
        if (!fileName.endsWith(".attribution.txt")) {
            String sideName = fileName+".attribution.txt";
            if (store.safe(store.library, sideName).exists())moveToFolder(sideName, target);
        }
        return true;
    }
    public synchronized File[] listInFolder(String folder)throws Exception {
        String wanted = folder == null ? "":folder;
        java.util.ArrayList<File> result = new java.util.ArrayList<>();
        for (File file:list())if (file.isFile()) {
            File meta = store.safe(store.indexes, file.getName()+".json");
            String current = "";
            if (meta.exists())try {
                current = new JSONObject(Store.read(meta)).optString("folder", "");
            } catch (Exception ignored) {
            }
            if (wanted.equals(current))result.add(file);
        }
        return result.toArray(new File[0]);
    }
    public synchronized boolean delete(String name)throws Exception {
        File file = store.safe(store.library, name);
        if (!name.endsWith(".attribution.txt")) {
            File side = store.safe(store.library, name+".attribution.txt");
            if (side.exists())delete(name+".attribution.txt");
        }
        for (String suffix:new String[] {
            ".json", ".txt", ".analysis.txt", ".ocr.txt"
        }) {
            File idx = store.safe(store.indexes, name+suffix);
            if (idx.exists())idx.delete();
        }
        return !file.exists() || file.delete();
    }
    public synchronized boolean rename(String oldName, String newName)throws Exception {
        File source = store.safe(store.library, oldName), target = store.safe(store.library, newName);
        if (!source.exists() || target.exists())return false;
        if (!oldName.endsWith(".attribution.txt") && store.safe(store.library, oldName+
                ".attribution.txt").exists() && store.safe(store.library, newName+".attribution.txt")
                .exists())return false;
        if (!source.renameTo(target))return false;
        for (String suffix:new String[] {
            ".json", ".txt", ".analysis.txt", ".ocr.txt"
        }) {
            File from = store.safe(store.indexes, oldName+suffix), to = store.safe(store.indexes,
                    newName+suffix);
            if (from.exists())from.renameTo(to);
        }
        File meta = store.safe(store.indexes, newName+".json");
        if (meta.exists()) {
            JSONObject value = new JSONObject(Store.read(meta)).put("name", newName).put("modified",
                    System.currentTimeMillis());
            Store.write(meta, value.toString(), false);
        }
        if (!oldName.endsWith(".attribution.txt")) {
            String oldSide = oldName+".attribution.txt", newSide = newName+".attribution.txt";
            File side = store.safe(store.library, oldSide);
            if (side.exists())rename(oldSide, newSide);
        }
        return true;
    }
    public synchronized String readText(String name)throws Exception {
        for (String suffix:new String[] {
            ".txt", ".analysis.txt", ".ocr.txt"
        }) {
            File idx = store.safe(store.indexes, name+suffix);
            if (idx.exists())return Store.read(idx);
        }
        File f = store.safe(store.library, name);
        String text = extractIndex(f);
        return text == null ? "No text preview available.":text;
    }
    public synchronized void saveOcr(String name, String text)throws Exception {
        File file = store.safe(store.library, name);
        if (!file.isFile())throw new Exception("Library file not found.");
        Store.write(store.safe(store.indexes, name+".ocr.txt"), text == null ? "":text, false);
    }
    public synchronized String searchText(String query, int limit)throws Exception {
        if (query == null || query.trim().isEmpty())return "Enter search terms.";
        java.util.LinkedHashSet<String> terms = new java.util.LinkedHashSet<>();
        for (String term:query.toLowerCase(java.util.Locale.US).split("[^a-z0-9]+"))if (term.length()
                >1)terms.add(term);
        java.util.ArrayList<JSONObject> results = new java.util.ArrayList<>();
        for (File file:list()) {
            if (!file.isFile())continue;
            String name = file.getName(), lowerName = name.toLowerCase(java.util.Locale.US), body =
                    "";
            for (String suffix:new String[] {
                ".txt", ".analysis.txt", ".ocr.txt"
            }) {
                File index = store.safe(store.indexes, name+suffix);
                if (index.exists()) {
                    body = Store.read(index);
                    if (!body.isEmpty())break;
                }
            }
            String lower = body.toLowerCase(java.util.Locale.US);
            int score = 0, first = -1;
            for (String term:terms) {
                if (lowerName.contains(term))score += 5;
                int at = lower.indexOf(term);
                if (at >= 0) {
                    if (first<0)first = at;
                    int count = 0, pos = at;
                    while (pos >= 0 && count<10) {
                        score++;
                        count++;
                        pos = lower.indexOf(term, pos+term.length());
                    }
                }
            }
            if (score == 0)continue;
            long age = Math.max(0, System.currentTimeMillis()-file.lastModified());
            score += (int)Math.max(0, 5-age/86400000L);
            String snippet = body.isEmpty() ? "Filename match":first<0 ? "Filename match"
                    :body.substring(Math.max(0, first-100), Math.min(body.length(), first+350))
                    .replaceAll("\\s+", " ");
            results.add(new JSONObject().put("name", name).put("score", score).put("snippet",
                    snippet));
        }
        java.util.Collections.sort(results, (a, b) -> Integer.compare(b.optInt("score"), a.optInt(
                "score")));
        StringBuilder out = new StringBuilder();
        for (JSONObject item:results) {
            String line = item.optString("name")+": "+item.optString("snippet")+"\n";
            if (out.length()+line.length()>limit)break;
            out.append(line);
        }
        return out.length() == 0 ? "No indexed matches.":out.toString();
    }
    public synchronized JSONArray duplicateGroups()throws Exception {
        java.util.LinkedHashMap<String, java.util.ArrayList<String>> groups = new
                java.util.LinkedHashMap<>();
        File[] files = store.indexes.listFiles();
        if (files != null)for (File file:files)if (file.isFile() && file.getName().endsWith(".json")) {
            try {
                JSONObject meta = new JSONObject(Store.read(file));
                String hash = meta.optString("sha256"), name = meta.optString("name");
                if (hash.isEmpty() || name.isEmpty())continue;
                groups.computeIfAbsent(hash, k -> new java.util.ArrayList<>()).add(name);
            } catch (Exception ignored) {
            }
        }
        JSONArray result = new JSONArray();
        for (java.util.Map.Entry<String, java.util.ArrayList<String>> entry:groups.entrySet())if (
                entry.getValue().size()>1)
                result.put(new JSONObject().put("sha256", entry.getKey()).put("files", new JSONArray
                (entry.getValue())));
        return result;
    }
    public synchronized int removeDuplicates()throws Exception {
        JSONArray groups = duplicateGroups();
        int removed = 0;
        for (int i = 0; i<groups.length(); i++) {
            JSONArray files = groups.getJSONObject(i).getJSONArray("files");
            for (int j = 1; j<files.length(); j++) {
                String name = files.getString(j);
                if (store.safe(store.library, name).exists() && delete(name))removed++;
            }
        }
        return removed;
    }
    private String extractIndex(File f)throws Exception {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv") || n.endsWith(".json") ||
                n.endsWith(".xml") || n.endsWith(".html") || n.endsWith(".htm")) {
            String x = Store.read(f);
            if (n.endsWith(".html") || n.endsWith(".htm"))x = x.replaceAll(
                    "(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("(?is)<[^>]+>", " ");
            return decodeXml(x).replaceAll("\\s+", " ").trim();
        }
        if (n.endsWith(".pdf")) {
            String text = PdfEditor.extractText(store.context, f, 100);
            return text.isEmpty() ? null:text;
        }
        if (n.endsWith(".docx"))return docx(f);
        if (n.endsWith(".xlsx"))return xlsx(f);
        if (n.endsWith(".pptx"))return pptx(f);
        if (n.endsWith(".odt") || n.endsWith(".ods"))return zippedXml(f, "content.xml");
        if (n.endsWith(".epub"))return epub(f);
        return null;
    }
    private String xlsx(File f)throws Exception {
        StringBuilder out = new StringBuilder();
        java.util.ArrayList<String> shared = new java.util.ArrayList<>();
        String sharedXml = zipEntry(f, "xl/sharedStrings.xml", 10*1024*1024);
        if (sharedXml != null) {
            Matcher item = Pattern.compile("<si[^>]*>(.*?)</si>", Pattern.DOTALL).matcher(sharedXml);
            while (item.find()) {
                StringBuilder value = new StringBuilder();
                Matcher part = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(
                        item.group(1));
                while (part.find())value.append(decodeXml(part.group(1)));
                shared.add(value.toString());
            }
        }
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName();
                if (!name.matches("xl/worksheets/sheet[0-9]+\\.xml"))continue;
                String xml = readZipEntry(z, buf, 10*1024*1024);
                Matcher cell = Pattern.compile("<c([^>]*)>(.*?)</c>", Pattern.DOTALL).matcher(xml);
                while (cell.find()) {
                    String attrs = cell.group(1), body = cell.group(2);
                    Matcher value = Pattern.compile("<v[^>]*>(.*?)</v>", Pattern.DOTALL).matcher(
                            body);
                    if (value.find()) {
                        String v = value.group(1);
                        if (attrs.contains("t=\"s\"")) {
                            try {
                                v = shared.get(Integer.parseInt(v));
                            } catch (Exception ignored) {
                            }
                        }
                        out.append(decodeXml(v)).append(' ');
                    }
                    Matcher inline = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL).matcher(
                            body);
                    while (inline.find())out.append(decodeXml(inline.group(1))).append(' ');
                }
                if (out.length()>1000000)break;
            }
        }
        return out.toString().trim();
    }
    private String zipEntry(File file, String target, int max)throws Exception {
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(file))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null)if (target.equals(e.getName()))return readZipEntry
                    (z, buf, max);
        }
        return null;
    }
    private String pptx(File f)throws Exception {
        StringBuilder out = new StringBuilder();
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                if (!e.getName().matches("ppt/slides/slide[0-9]+\\.xml"))continue;
                String xml = readZipEntry(z, buf, 5*1024*1024);
                Matcher m = Pattern.compile("<a:t[^>]*>(.*?)</a:t>", Pattern.DOTALL).matcher(xml);
                while (m.find())out.append(decodeXml(m.group(1))).append(' ');
                if (out.length()>1000000)break;
            }
        }
        return out.toString().trim();
    }
    private String zippedXml(File f, String target)throws Exception {
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null)if (target.equals(e.getName())) {
                String xml = readZipEntry(z, buf, 10*1024*1024);
                return decodeXml(xml.replaceAll("(?is)<[^>]+>", " ")).replaceAll("\\s+", " ").trim();
            }
        }
        return "";
    }
    private String epub(File f)throws Exception {
        StringBuilder out = new StringBuilder();
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName().toLowerCase();
                if (!(name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm")))
                        continue;
                String xml = readZipEntry(z, buf, 5*1024*1024);
                xml = xml.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll(
                        "(?is)<[^>]+>", " ");
                out.append(decodeXml(xml)).append(' ');
                if (out.length()>1000000)break;
            }
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }
    private String readZipEntry(ZipInputStream z, byte[] buf, int max)throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int n, total = 0;
        while ((n = z.read(buf)) != -1) {
            total += n;
            if (total>max)throw new IOException(
                    "Office document XML entry exceeds the indexing limit.");
            out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
    private String decodeXml(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;",
                "\"").replace("&apos;", "'");
    }
    private String docx(File f)throws Exception {
        StringBuilder out = new StringBuilder();
        try(ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                if ("word/document.xml".equals(e.getName())) {
                    String xml = readZipEntry(z, buf, 10*1024*1024);
                    Matcher m = Pattern.compile("<w:t[^>]*>(.*?)</w:t>", Pattern.DOTALL).matcher(xml);
                    while (m.find())out.append(decodeXml(m.group(1))).append(' ');
                    break;
                }
            }
        }
        return out.toString().trim();
    }
    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x:b)s.append(String.format("%02x", x));
        return s.toString();
    }
}
