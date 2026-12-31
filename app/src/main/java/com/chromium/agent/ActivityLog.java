package com.chromium.agent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
/** Append-only, privacy-conscious audit trail for user and background-agent activity. */
        public final class ActivityLog {
    private final Store store;
    private final File log;
    public ActivityLog(Store store)throws Exception {
        this.store = store;
        this.log = store.safe(store.activity, "activity.jsonl");
    }
    public synchronized void record(String taskId, String actor, String event, String resource,
            String summary, String status) {
        try {
            if (log.exists() && log.length()>2_000_000) {
                File old = store.safe(store.activity, "activity.previous.jsonl");
                if (old.exists())old.delete();
                log.renameTo(old);
            }
            JSONObject row = new JSONObject().put("at", System.currentTimeMillis())
                    .put("taskId", taskId == null ? "":taskId).put("actor", clip(actor, 32))
                    .put("event", clip(event, 48)).put("resource", clip(resource, 240))
                    .put("summary", clip(summary, 320)).put("status", clip(status, 32));
            Store.write(log, row.toString()+"\n", true);
        } catch (Exception ignored) {
        }
    }
    public synchronized JSONArray recent(int limit)throws Exception {
        int cap = Math.max(1, Math.min(300, limit));
        JSONArray result = new JSONArray();
        File previous = store.safe(store.activity, "activity.previous.jsonl");
        String raw = (previous.exists() ? Store.read(previous)+"\n":"")+(log.exists() ? Store.read(
                log):"");
        String[] lines = raw.split("\\r?\\n");
        for (int i = lines.length-1; i >= 0 && result.length()<cap; i--) {
            if (lines[i].trim().isEmpty())continue;
            try {
                result.put(new JSONObject(lines[i]));
            } catch (Exception ignored) {
            }
        }
        return result;
    }
    public synchronized void clear()throws Exception {
        if (log.exists() && !log.delete())throw new Exception("Could not clear the activity log.");
        File old = store.safe(store.activity, "activity.previous.jsonl");
        if (old.exists())old.delete();
    }
    private String clip(String value, int max) {
        if (value == null)return "";
        String safe = value.replaceAll("[\\r\\n\\t]", " ").trim();
        return safe.length()>max ? safe.substring(0, max):safe;
    }
}
