package com.chromium.agent;
import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
/** Durable private storage. Library, memory, conversations and task state have separate roots. */
        public class Store {
    public static final String MEMORY = "memory.json";
    public final android.content.Context context;
    public final File root, files, chats, library, memory, tasks, plugins, indexes, activity;
    public Store(Context c) {
        context = c.getApplicationContext();
        root = new File(c.getFilesDir(), "chromium");
        files = dir("workspace");
        chats = dir("chats");
        library = dir("library");
        memory = dir("memory");
        tasks = dir("tasks");
        plugins = dir("plugins");
        indexes = dir("indexes");
        activity = dir("activity");
    }
    private File dir(String n) {
        File f = new File(root, n);
        if (!f.exists()) f.mkdirs();
        return f;
    }
    public File safe(File base, String name) throws Exception {
        if (name == null) throw new Exception("Missing file name");
        String n = name.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (n.isEmpty() || n.startsWith(".")) throw new Exception("Invalid file name");
        File f = new File(base, n).getCanonicalFile();
        if (!f.getParentFile().equals(base.getCanonicalFile())) throw new Exception(
                "Path outside storage area");
        return f;
    }
    public File file(String name) throws Exception {
        return safe(files, name);
    }
    public static String read(File f) throws Exception {
        return f.exists() ? readStream(new FileInputStream(f), 4_000_000) : "";
    }
    public static String readStream(InputStream in, int max) throws Exception {
        if (in == null)return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        try {
            while (out.size()<max && (n = in.read(b)) != -1) out.write(b, 0, Math.min(n, max-
                    out.size()));
        }
        finally {
            in.close();
        }
        return out.toString("UTF-8");
    }
    public static void write(File f, String text, boolean append)throws Exception {
        File p = f.getParentFile();
        if (p != null && !p.exists())p.mkdirs();
        File tmp = append ? f:new File(f.getParentFile(), f.getName()+".tmp");
        try(FileOutputStream o = new FileOutputStream(tmp, append)) {
            o.write(text.getBytes("UTF-8"));
            o.getFD().sync();
        }
        if (!append && !tmp.renameTo(f)) {
            copy(tmp, f);
            tmp.delete();
        }
    }
    private static void copy(File a, File b)throws Exception {
        try(InputStream i = new FileInputStream(a); OutputStream o = new FileOutputStream(b)) {
            byte[] x = new byte[8192];
            int n;
            while ((n = i.read(x)) != -1)o.write(x, 0, n);
        }
    }
    public void saveChat(String id, JSONObject chat)throws Exception {
        write(safe(chats, id+".json"), chat.toString(), false);
    }
    public synchronized boolean deleteChat(File candidate) throws Exception {
        if (candidate == null) return false;
        File target = candidate.getCanonicalFile();
        if (!target.getParentFile().equals(chats.getCanonicalFile()) ||
                !target.getName().endsWith(".json") || !target.isFile())
            throw new SecurityException("Invalid saved chat path.");
        return target.delete();
    }
    public File[] chatList() {
        File[] all = chats.listFiles();
        if (all == null)return new File[0];
        ArrayList<File> saved = new ArrayList<>();
        for (File file : all) if (file.isFile() && file.getName().endsWith(".json"))
            saved.add(file);
        File[] a = saved.toArray(new File[0]);
        Arrays.sort(a, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        return a;
    }
    public JSONObject loadJson(File f)throws Exception {
        return new JSONObject(read(f));
    }
}
