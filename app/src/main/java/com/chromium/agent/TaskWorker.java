package com.chromium.agent;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
/** Persistent, resumable background task worker. WorkManager owns reboot and process recovery. */
        public final class TaskWorker extends Worker {
    private static final String CHANNEL = "chromium_tasks";
    private static final Semaphore QUEUE_LOCK = new Semaphore(1, true);
    private volatile Agent activeAgent;
    private volatile String activeTaskId;
    private volatile boolean stopHandled;
    public TaskWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }
    @NonNull @Override public ForegroundInfo getForegroundInfo() {
        return foregroundInfoFor(getInputData().getString("task_id"));
    }
    private ForegroundInfo foregroundInfoFor(String taskId) {
        int notificationId = notificationIdFor(taskId);
        Notification notification = notification("Preparing queued work", true, taskId);
        if (Build.VERSION.SDK_INT >= 29)
                return new ForegroundInfo(notificationId, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        return new ForegroundInfo(notificationId, notification);
    }
    @NonNull @Override public Result doWork() {
        String triggerId = getInputData().getString("task_id");
        if (triggerId == null || triggerId.trim().isEmpty())return Result.failure();
        boolean locked = false;
        String taskId = triggerId;
        TaskQueue queue = null;
        File taskFile = null;
        JSONObject task = null;
        try {
            locked = QUEUE_LOCK.tryAcquire(30, TimeUnit.SECONDS);
            if (!locked)return Result.retry();
            setForegroundAsync(getForegroundInfo()).get(15, TimeUnit.SECONDS);
            Store store = new Store(getApplicationContext());
            queue = new TaskQueue(getApplicationContext(), store, false);
            task = queue.nextDueTask();
            if (task == null)return Result.success();
            taskId = task.optString("id");
            activeTaskId = taskId;
            setForegroundAsync(foregroundInfoFor(taskId)).get(15, TimeUnit.SECONDS);
            taskFile = store.safe(store.tasks, taskId+".json");
            if (!taskFile.isFile())return Result.success();
            long runAt = task.optLong("runAt", System.currentTimeMillis());
            if (runAt>System.currentTimeMillis()) {
                new TaskScheduler(getApplicationContext()).scheduleContinuation(taskId, runAt);
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            if (!new AutonomyManager(getApplicationContext()).backgroundEnabled()) {
                queue.update(taskId, "paused", (
                        "Paused by Manual autonomy mode. Change autonomy mode and res" +
                        "ume this task to allow unattended execution."));
                notifyResult("Task paused by Manual autonomy mode: "+task.optString("title"));
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            Agent agent = new Agent();
            activeAgent = agent;
            activeTaskId = taskId;
            if (!queue.markRunning(taskId)) {
                activeAgent = null;
                activeTaskId = null;
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            if (isStopped() || stopHandled)return Result.success();
            notifyProgress("Working: "+task.optString("title"));
            SharedPreferencesProvider preferences = new SharedPreferencesProvider(
                    getApplicationContext());
            JSONArray history = new JSONArray().put(new JSONObject().put("role", "user").put(
                    "content", task.optString("prompt")));
            JSONArray resume = task.optJSONArray("messages");
            final String runningTaskId = taskId;
            final TaskQueue activeQueue = queue;
            Tools tools = new Tools(store, what -> false, true, runningTaskId, task.optString(
                    "project", ""));
            String result = agent.runTask(preferences.get(), store, tools, history,
                    this::notifyProgress,
                    resume, messages -> activeQueue.checkpoint(runningTaskId, messages));
            activeAgent = null;
            if (isStopped() || stopHandled)return Result.success();
            if (!taskFile.isFile())return Result.success();
            JSONObject afterRun = new JSONObject(Store.read(taskFile));
            if ("waiting".equals(afterRun.optString("state"))) {
                notifyResult("Approval required: " + task.optString("title")
                        + ". Open Chromium's Tasks and review the required permission.");
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            if ("Stopped.".equals(result)) {
                queue.update(taskId, "cancelled", "Task stopped.");
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            if (Agent.CONTINUE_REQUIRED.equals(result)) {
                queue.defer(taskId, "Checkpoint saved. Continuing automatically.",
                        System.currentTimeMillis()+300000L);
                notifyProgress("Continuing research: "+task.optString("title"));
                queue.scheduleNextDue(triggerId);
                return Result.success();
            }
            queue.update(taskId, "completed", result);
            notifyResult("Completed: "+task.optString("title"));
            String cadence = task.optString("cadence", "once");
            if ("daily".equals(cadence) || "weekly".equals(cadence) ||
                    "interval".equals(cadence)) {
                long interval = task.optLong("intervalMillis",
                        "daily".equals(cadence) ? 86400000L :
                        "weekly".equals(cadence) ? 604800000L : 0L);
                if (interval >= 60000L) {
                    long next = System.currentTimeMillis()+interval;
                    queue.enqueue(task.optString("title"), task.optString("prompt"), next, cadence,
                            task.optString("priority", "normal"), task.optJSONArray("dependsOn"),
                            task.optString("project", ""), interval);
                }
            }
            queue.scheduleNextDue(triggerId);
            return Result.success();
        } catch (Exception error) {
            activeAgent = null;
            if (stopHandled || isStopped())return Result.success();
            String failedId = activeTaskId == null ? taskId:activeTaskId;
            try {
                Store store = new Store(getApplicationContext());
                TaskQueue retryQueue = queue == null ? new TaskQueue(getApplicationContext(), store,
                        false):queue;
                File file = store.safe(store.tasks, failedId+".json");
                if (file.isFile()) {
                    JSONObject failedTask = new JSONObject(Store.read(file));
                    int attempts = failedTask.optInt("attempts", 0)+1;
                    long delay = Math.min(21600000L, 900000L*(1L<<Math.min(5, attempts-1)));
                    java.util.regex.Matcher wait = java.util.regex.Pattern.compile(
                            "retry_after_s=([1-9][0-9]{0,5})")
                            .matcher(String.valueOf(error.getMessage()));
                    if (wait.find())delay = Math.max(60000L, Long.parseLong(wait.group(1))*1000L+
                            1000L);
                    int count = retryQueue.deferRetry(failedId, error.getMessage(),
                            System.currentTimeMillis()+delay);
                    JSONObject afterRetry = new JSONObject(Store.read(file));
                    if ("failed".equals(afterRetry.optString("state"))) {
                        notifyResult("Task failed after " + count + " attempts: "
                                + failedTask.optString("title"));
                    } else {
                        notifyResult("Task retry " + count + " scheduled in " + (delay/60000L)
                                + " minutes: " + failedTask.optString("title"));
                        retryQueue.scheduleNextDue(triggerId);
                    }
                }
            } catch (Exception ignored) {
            }
            return Result.success();
        } finally {
            activeAgent = null;
            activeTaskId = null;
            if (locked)QUEUE_LOCK.release();
        }
    }
    @Override public void onStopped() {
        stopHandled = true;
        Agent agent = activeAgent;
        if (agent != null)agent.cancel();
        // WorkManager re-enqueues system-preempted work. User pause/cancel state is
        // already persisted by TaskQueue and must never be overwritten here.
        super.onStopped();
    }
    static int notificationIdFor(String taskId) {
        int id = taskId == null ? 0 : taskId.hashCode();
        id = (id & 0x3fffffff) + 1000;
        return id == 41 || id == 42 ? id + 1000 : id;
    }
    private Notification notification(String message, boolean ongoing, String taskId) {
        int notificationId = notificationIdFor(taskId);
        Context context = getApplicationContext();
        NotificationManager manager = (NotificationManager)context.getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && manager != null)
                manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Chromium tasks",
                NotificationManager.IMPORTANCE_LOW));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL):new Notification.Builder(context);
        android.content.Intent open = new android.content.Intent(context, MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP|
                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        android.app.PendingIntent tap = android.app.PendingIntent.getActivity(context, notificationId, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT|
                android.app.PendingIntent.FLAG_IMMUTABLE);
        return builder.setContentTitle("Chromium").setContentText(message)
                .setSmallIcon(android.R.drawable.stat_notify_sync).setContentIntent(tap)
                .setAutoCancel(!ongoing).setOngoing(ongoing).build();
    }
    private void notifyProgress(String message) {
        try {
            new ActivityLog(new Store(getApplicationContext())).record(activeTaskId,
                    "background-task", "task-progress", "", message, "running");
        } catch (Exception ignored) {
        }
        NotificationManager manager = (NotificationManager)getApplicationContext().getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (manager != null)manager.notify(notificationIdFor(activeTaskId),
                notification(message, true, activeTaskId));
    }
    private void notifyResult(String message) {
        NotificationManager manager = (NotificationManager)getApplicationContext().getSystemService(
                Context.NOTIFICATION_SERVICE);
        String id = activeTaskId == null ? getInputData().getString("task_id") : activeTaskId;
        if (manager != null)manager.notify(notificationIdFor(id), notification(message, false, id));
    }
    private static final class SharedPreferencesProvider {
        private final Context context;
        SharedPreferencesProvider(Context context) {
            this.context = context;
        }
        android.content.SharedPreferences get() {
            return context.getSharedPreferences("cfg", Context.MODE_PRIVATE);
        }
    }
}
