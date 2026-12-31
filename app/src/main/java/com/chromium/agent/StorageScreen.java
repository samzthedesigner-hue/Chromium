package com.chromium.agent;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import java.io.File;

/** Storage usage, cache cleanup and conditions for background tasks. */
final class StorageScreen {
    static long size(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) total += size(c);
        return total;
    }

    private static String mb(long bytes) {
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    static void show(Activity a, Store s) {
        String text = "Library: " + mb(size(s.library)) + "\nChats: " + mb(size(s.chats))
            + "\nWorkspace files: " + mb(size(s.files)) + "\nTasks: " + mb(size(s.tasks))
            + "\nMemory: " + mb(size(s.memory)) + "\nCache: " + mb(size(a.getCacheDir()));
        new AlertDialog.Builder(a).setTitle("Storage").setMessage(text)
            .setPositiveButton("Clear cache", (d, w) -> {
                clear(a.getCacheDir());
                show(a, s);
            })
            .setNeutralButton("Task conditions", (d, w) -> conditions(a))
            .setNegativeButton("Close", null).show();
    }

    private static void clear(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (c.isDirectory()) clear(c);
            c.delete();
        }
    }

    private static void conditions(Activity a) {
        SharedPreferences p = a.getSharedPreferences("cfg", 0);
        String[] keys = {"task_unmetered", "task_charging", "task_battery"};
        String[] labels = {"Only on unmetered network (Wi-Fi)", "Only while charging",
            "Not when battery is low"};
        boolean[] on = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) on[i] = p.getBoolean(keys[i], false);
        new AlertDialog.Builder(a).setTitle("For newly scheduled tasks")
            .setMultiChoiceItems(labels, on, (d, i, checked) ->
                p.edit().putBoolean(keys[i], checked).apply())
            .setPositiveButton("Done", null).show();
    }
}
