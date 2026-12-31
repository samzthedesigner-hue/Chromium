package com.chromium.agent;
import android.content.Context;
import org.json.*;
import java.io.File;
import java.util.*;
/** Persistent priority queue with dependencies, checkpoints and durable WorkManager scheduling. */
        public class TaskQueue {
    private final Store store;
    private final Context context;
    private final ActivityLog activity;
    public TaskQueue(Context context, Store store) {
        this(context, store, true);
    }
    public TaskQueue(Context context, Store store, boolean restore) {
        this.store = store;
        this.context = context.getApplicationContext();
        ActivityLog log = null;
        try {
            log = new ActivityLog(store);
        } catch (Exception ignored) {
        }
        activity = log;
        if (restore)restoreSchedules();
    }
    private void restoreSchedules() {
        try {
            TaskScheduler scheduler = new TaskScheduler(context);
            Set<String> active = scheduler.activeTaskIds();
            File[] files = store.tasks.listFiles();
            if (files == null)return;
            for (File file:files)if (file.isFile() && file.getName().endsWith(".json"))try {
                JSONObject task = new JSONObject(Store.read(file));
                String id = task.optString("id"), state = task.optString("state");
                if ("running".equals(state) && !active.contains(id)) {
                    long at = System.currentTimeMillis()+30000L;
                    task.put("state", "retry").put("runAt", at).put("detail",
                            "Recovered after interrupted worker");
                    Store.write(file, task.toString(), false);
                    state = "retry";
                    log(id, "task-recovered", task.optString("title"), "retry");
                }
                if (("queued".equals(state) || "retry".equals(state)) && !active.contains(id))
                        scheduler.schedule(id, task.optLong("runAt", System.currentTimeMillis()));
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
    }
    public synchronized JSONObject enqueue(String title, String prompt, long runAt, String cadence)
            throws Exception {
        return enqueue(title, prompt, runAt, cadence, "normal", new JSONArray(), "");
    }
    public synchronized JSONObject enqueue(String title, String prompt, long runAt, String cadence,
            String priority, JSONArray dependencies, String project)throws Exception {
        long interval = "daily".equalsIgnoreCase(cadence) ? 86400000L :
                "weekly".equalsIgnoreCase(cadence) ? 604800000L : 0L;
        return enqueue(title, prompt, runAt, cadence, priority, dependencies, project, interval);
    }
    public synchronized JSONObject enqueue(String title, String prompt, long runAt, String cadence,
            String priority, JSONArray dependencies, String project, long intervalMillis)throws Exception {
        String cadenceValue = cadence == null ? "once":cadence.trim().toLowerCase(Locale.US);
        if (!Arrays.asList("once", "daily", "weekly", "interval").contains(cadenceValue))throw new Exception(
                "Cadence must be once, daily, weekly or interval.");
        if ("interval".equals(cadenceValue) && intervalMillis < 60000L)throw new Exception(
                "Repeat interval must be at least one minute.");
        if (intervalMillis > 157680000000L)throw new Exception("Repeat interval is too long.");
        String priorityValue = priority == null ? "normal":priority.trim().toLowerCase(Locale.US);
        if (!Arrays.asList("low", "normal", "high", "urgent").contains(priorityValue))throw new
                Exception("Priority must be low, normal, high or urgent.");
        String taskTitle = title == null ? "":title.trim(), taskPrompt = prompt == null ? ""
                :prompt.trim();
        if (taskTitle.isEmpty() || taskTitle.length()>160)throw new Exception(
                "Task title must contain 1\u2013160 characters.");
        if (taskPrompt.isEmpty() || taskPrompt.length()>12000)throw new Exception(
                "Task prompt must contain 1\u201312,000 characters.");
        String projectName = project == null ? "":project.trim();
        if (projectName.length()>80 || projectName.contains("\n") || projectName.contains("\r") ||
                projectName.contains("/") || projectName.contains("\\"))throw new Exception((
                "Project name must be 80 characters or fewer and cannot conta" +
                "in path separators."));
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        if (runAt>now+157680000000L)throw new Exception(
                "Task start time cannot be more than five years away.");
        JSONArray deps = dependencies == null ? new JSONArray():dependencies;
        if (deps.length()>20)throw new Exception("A task may depend on at most 20 earlier tasks.");
        JSONArray safeDeps = new JSONArray();
        HashSet<String> seen = new HashSet<>();
        for (int i = 0; i<deps.length(); i++) {
            String dependency = deps.optString(i, "").trim();
            if (!dependency.matches("[0-9a-fA-F-]{36}") || !seen.add(dependency))throw new Exception
                    ("Each dependency must be a unique task ID.");
            File dependencyFile = file(dependency);
            if (!dependencyFile.isFile())throw new Exception("Dependency task not found: "+
                    dependency);
            JSONObject parent = new JSONObject(Store.read(dependencyFile));
            if ("cancelled".equals(parent.optString("state")) || "blocked".equals(parent.optString(
                    "state")))throw new Exception("Cannot depend on a cancelled or blocked task.");
            safeDeps.put(dependency);
        }
        long scheduled = Math.max(now+1000, runAt);
        JSONObject task = new JSONObject().put("id", id).put("title", taskTitle).put("prompt",
                taskPrompt)
                .put("runAt", scheduled).put("cadence", cadenceValue).put("intervalMillis", intervalMillis).put("priority", priorityValue)
                .put("dependsOn", safeDeps).put("project", projectName).put("state", "queued")
                .put("created", now).put("attempts", 0).put("autonomyMode", new AutonomyManager(
                context).mode());
        Store.write(file(id), task.toString(), false);
        new TaskScheduler(context).schedule(id, scheduled);
        log(id, "task-queued", taskTitle, "queued");
        return task;
    }
    public synchronized JSONArray list()throws Exception {
        ArrayList<JSONObject> tasks = new ArrayList<>();
        File[] files = store.tasks.listFiles();
        if (files != null)for (File file:files)if (file.isFile() && file.getName().endsWith(".json"))
                try {
            tasks.add(new JSONObject(Store.read(file)));
        } catch (Exception ignored) {
        }
        tasks.sort((a, b) -> {
            int p = Integer.compare(priorityRank(b.optString("priority", "normal")), priorityRank(
                    a.optString("priority", "normal")));
            if (p != 0)return p;
            return Long.compare(a.optLong("runAt"), b.optLong("runAt"));
        });
        JSONArray result = new JSONArray();
        for (JSONObject task:tasks)result.put(task);
        return result;
    }
    /** Select the highest-priority due task whose dependencies have completed. */
            public synchronized JSONObject nextDueTask()throws Exception {
        File[] files = store.tasks.listFiles();
        if (files == null)return null;
        long now = System.currentTimeMillis();
        JSONObject best = null;
        for (File file:files)if (file.isFile() && file.getName().endsWith(".json"))try {
            JSONObject task = new JSONObject(Store.read(file));
            String state = task.optString("state");
            if (!"queued".equals(state) && !"retry".equals(state))continue;
            if (task.optLong("runAt", now)>now)continue;
            int dependencyState = dependencyState(task);
            if (dependencyState<0) {
                task.put("state", "blocked").put("updated", now).put("detail",
                        "A required dependency was removed, cancelled or blocked.");
                Store.write(file, task.toString(), false);
                log(task.optString("id"), "task-blocked", task.optString("title"), "blocked");
                continue;
            }
            if (dependencyState == 0)continue;
            if (best == null || priorityRank(task.optString("priority", "normal"))>priorityRank(
                    best.optString("priority", "normal"))
                    || (priorityRank(task.optString("priority", "normal")) == priorityRank(
                    best.optString("priority", "normal")) && task.optLong("runAt")<best.optLong(
                    "runAt")))best = task;
        } catch (Exception ignored) {
        }
        return best;
    }
    private int dependencyState(JSONObject task)throws Exception {
        JSONArray deps = task.optJSONArray("dependsOn");
        if (deps == null)return 1;
        for (int i = 0; i<deps.length(); i++) {
            File dep = file(deps.optString(i));
            if (!dep.isFile())return -1;
            JSONObject parent = new JSONObject(Store.read(dep));
            String state = parent.optString("state");
            if ("cancelled".equals(state) || "blocked".equals(state))return -1;
            if (!"completed".equals(state))return 0;
        }
        return 1;
    }
    /** Keep the due queue moving after any worker has finished or deferred a task. */
            public synchronized void scheduleNextDue(String triggerId)throws Exception {
        JSONObject next = nextDueTask();
        if (next == null)return;
        String id = next.optString("id");
        TaskScheduler scheduler = new TaskScheduler(context);
        if (id.equals(triggerId)) {
            scheduler.scheduleContinuation(id, System.currentTimeMillis()+1000L);
            return;
        }
        if (!scheduler.activeTaskIds().contains(id))scheduler.schedule(id, System.currentTimeMillis()
                +1000L);
    }
    public synchronized void releaseDependents(String completedId)throws Exception {
        File[] files = store.tasks.listFiles();
        if (files == null)return;
        TaskScheduler scheduler = new TaskScheduler(context);
        Set<String> active = scheduler.activeTaskIds();
        long now = System.currentTimeMillis();
        for (File file:files)if (file.isFile() && file.getName().endsWith(".json"))try {
            JSONObject task = new JSONObject(Store.read(file));
            String state = task.optString("state");
            if (!"queued".equals(state) && !"retry".equals(state))continue;
            JSONArray deps = task.optJSONArray("dependsOn");
            if (deps == null || !contains(deps, completedId))continue;
            if (dependencyState(task) != 1)continue;
            long at = Math.max(now+1000L, task.optLong("runAt", now));
            if (!active.contains(task.optString("id")))scheduler.schedule(task.optString("id"), at);
            log(task.optString("id"), "task-dependency-ready", task.optString("title"), "queued");
        } catch (Exception ignored) {
        }
    }
    private boolean contains(JSONArray array, String value) {
        for (int i = 0; i<array.length(); i++)if (value.equals(array.optString(i)))return true;
        return false;
    }
    private int priorityRank(String value) {
        switch (value) {
            case"urgent":return 4;
            case"high":return 3;
            case"normal":return 2;
            default:return 1;
        }
    }
    public synchronized boolean remove(String id)throws Exception {
        File file = file(id);
        if (!file.isFile()) {
            new TaskScheduler(context).cancel(id);
            return false;
        }
        JSONObject task = new JSONObject(Store.read(file)).put("state", "cancelled").put("updated",
                System.currentTimeMillis()).put("detail", "Cancelled by user");
        Store.write(file, task.toString(), false);
        new TaskScheduler(context).cancel(id);
        blockDependents(id);
        log(id, "task-removed", task.optString("title"), "cancelled");
        return file.delete();
    }
    private void blockDependents(String cancelledId)throws Exception {
        File[] files = store.tasks.listFiles();
        if (files == null)return;
        for (File file:files)if (file.isFile() && file.getName().endsWith(".json"))try {
            JSONObject task = new JSONObject(Store.read(file));
            JSONArray deps = task.optJSONArray("dependsOn");
            if (deps != null && contains(deps, cancelledId) && !"completed".equals(task.optString(
                    "state"))) {
                task.put("state", "blocked").put("updated", System.currentTimeMillis()).put("detail",
                        "Dependency was cancelled or removed: "+cancelledId);
                Store.write(file, task.toString(), false);
                new TaskScheduler(context).cancel(task.optString("id"));
                log(task.optString("id"), "task-blocked", task.optString("title"), "blocked");
            }
        } catch (Exception ignored) {
        }
    }
    public synchronized boolean pause(String id)throws Exception {
        File file = file(id);
        if (!file.isFile())return false;
        JSONObject task = new JSONObject(Store.read(file));
        String state = task.optString("state");
        if ("completed".equals(state) || "cancelled".equals(state) || "paused".equals(state))return
                false;
        task.put("state", "paused").put("updated", System.currentTimeMillis()).put("detail",
                "Paused by user");
        Store.write(file, task.toString(), false);
        new TaskScheduler(context).cancel(id);
        log(id, "task-paused", task.optString("title"), "paused");
        return true;
    }
    public synchronized boolean waitForApproval(String id, String tool, String detail)throws Exception {
        File file = file(id);
        if (!file.isFile())return false;
        JSONObject task = new JSONObject(Store.read(file));
        String state = task.optString("state");
        if ("cancelled".equals(state) || "completed".equals(state) || "failed".equals(state))return false;
        task.put("state", "waiting").put("waitingFor", tool == null ? "" : tool)
                .put("updated", System.currentTimeMillis())
                .put("detail", "User approval required for " + (tool == null ? "an action" : tool)
                        + (detail == null || detail.isEmpty() ? "" : ": " + detail));
        Store.write(file, task.toString(), false);
        new TaskScheduler(context).cancel(id);
        log(id, "task-waiting-approval", tool, "waiting");
        return true;
    }
    public synchronized boolean resume(String id)throws Exception {
        File file = file(id);
        if (!file.isFile())return false;
        JSONObject task = new JSONObject(Store.read(file));
        String current = task.optString("state");
        if (!"paused".equals(current) && !"waiting".equals(current))return false;
        long at = Math.max(System.currentTimeMillis()+1000L, task.optLong("runAt"));
        task.put("state", "queued").put("runAt", at).put("updated", System.currentTimeMillis()).put(
                "detail", "Resumed by user");
        Store.write(file, task.toString(), false);
        new TaskScheduler(context).scheduleContinuation(id, at);
        log(id, "task-resumed", task.optString("title"), "queued");
        return true;
    }
    public synchronized boolean markRunning(String id)throws Exception {
        File file = file(id);
        if (!file.isFile())return false;
        JSONObject task = new JSONObject(Store.read(file));
        String state = task.optString("state");
        if ("paused".equals(state) || "waiting".equals(state) || "cancelled".equals(state)
                || "completed".equals(state) || "failed".equals(state) || dependencyState(task) != 1)
            return false;
        task.put("state", "running").put("updated", System.currentTimeMillis()).put("detail",
                "Executing");
        Store.write(file, task.toString(), false);
        log(id, "task-started", task.optString("title"), "running");
        return true;
    }
    public synchronized void defer(String id, String detail, long runAt)throws Exception {
        File file = file(id);
        if (!file.exists())return;
        JSONObject task = new JSONObject(Store.read(file));
        String state = task.optString("state");
        if ("paused".equals(state) || "cancelled".equals(state) || "completed".equals(state))return;
        task.put("state", "retry").put("runAt", runAt).put("updated", System.currentTimeMillis())
                .put("detail", detail == null ? "":detail);
        Store.write(file, task.toString(), false);
        log(id, "task-deferred", task.optString("title"), "retry");
        new TaskScheduler(context).scheduleContinuation(id, runAt);
    }
    public synchronized int deferRetry(String id, String detail, long runAt)throws Exception {
        File file = file(id);
        if (!file.exists())return 0;
        JSONObject task = new JSONObject(Store.read(file));
        String state = task.optString("state");
        if ("paused".equals(state) || "cancelled".equals(state) || "completed".equals(state))return
                task.optInt("attempts", 0);
        int attempts = task.optInt("attempts", 0)+1;
        boolean permanentlyFailed = attempts >= 8;
        task.put("attempts", attempts).put("state", permanentlyFailed ? "failed" : "retry")
                .put("updated", System.currentTimeMillis()).put("detail", detail == null ? "" : detail);
        if (!permanentlyFailed) task.put("runAt", runAt);
        Store.write(file, task.toString(), false);
        log(id, permanentlyFailed ? "task-failed" : "task-retry", task.optString("title"),
                permanentlyFailed ? "failed" : "retry");
        if (!permanentlyFailed) new TaskScheduler(context).scheduleContinuation(id, runAt);
        return attempts;
    }
    public synchronized void checkpoint(String id, JSONArray messages)throws Exception {
        File file = file(id);
        if (!file.exists())return;
        JSONObject task = new JSONObject(Store.read(file)).put("messages", messages).put("updated",
                System.currentTimeMillis());
        Store.write(file, task.toString(), false);
    }
    public synchronized void update(String id, String state, String detail)throws Exception {
        File file = file(id);
        if (!file.exists())return;
        JSONObject task = new JSONObject(Store.read(file));
        String current = task.optString("state");
        if (("paused".equals(current) || "cancelled".equals(current) || "completed".equals(current))
                && !current.equals(state))return;
        task.put("state", state).put("updated", System.currentTimeMillis()).put("detail", detail ==
                null ? "":detail);
        if ("completed".equals(state))task.remove("messages");
        Store.write(file, task.toString(), false);
        log(id, "task-state", task.optString("title"), state);
        if ("completed".equals(state)) {
            new TaskScheduler(context).cancel(id);
            releaseDependents(id);
        }
        if ("cancelled".equals(state)) {
            new TaskScheduler(context).cancel(id);
            blockDependents(id);
        }
    }
    private File file(String id)throws Exception {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}"))throw new Exception("Invalid task ID.");
        return store.safe(store.tasks, id+".json");
    }
    private void log(String id, String event, String resource, String status) {
        if (activity != null)activity.record(id, "task-manager", event, resource,
                "Task lifecycle event", status);
    }
}
