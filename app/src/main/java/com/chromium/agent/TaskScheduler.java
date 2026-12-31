package com.chromium.agent;
import android.content.Context;
import androidx.work.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
/** WorkManager-backed durable scheduler. Work survives process death and device reboot. */
        public final class TaskScheduler {
    public static final String TAG = "chromium_tasks";
    private final Context context;
    public TaskScheduler(Context c) {
        context = c.getApplicationContext();
    }
    private String unique(String id) {
        return "chromium_task_"+id;
    }
    public void schedule(String id, long at) {
        enqueue(id, at, ExistingWorkPolicy.KEEP);
    }
    /** Queue a continuation after the current worker finishes, including after worker interruption. */
            public void scheduleContinuation(String id, long at) {
        enqueue(id, at, ExistingWorkPolicy.APPEND_OR_REPLACE);
    }
    private void enqueue(String id, long at, ExistingWorkPolicy policy) {
        long delay = Math.max(0L, at-System.currentTimeMillis());
        Data input = new Data.Builder().putString("task_id", id).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(TaskWorker.class)
                .setConstraints(constraints())
                .setInputData(input).setInitialDelay(delay, TimeUnit.MILLISECONDS).addTag(TAG)
                .addTag("chromium_task_id_"+id).build();
        WorkManager.getInstance(context).enqueueUniqueWork(unique(id), policy, request);
    }
    private Constraints constraints(){
    android.content.SharedPreferences p=context.getSharedPreferences("cfg",0);
    return new Constraints.Builder()
      .setRequiredNetworkType(p.getBoolean("task_unmetered",false)?NetworkType.UNMETERED:NetworkType.CONNECTED)
      .setRequiresCharging(p.getBoolean("task_charging",false))
      .setRequiresBatteryNotLow(p.getBoolean("task_battery",false))
      .build();
  }

    public void cancel(String id) {
        WorkManager manager = WorkManager.getInstance(context);
        manager.cancelUniqueWork(unique(id));
        manager.pruneWork();
    }
    /** IDs with an enqueued, blocked or actively running worker. */
            public Set<String> activeTaskIds() {
        HashSet<String> ids = new HashSet<>();
        try {
            List<WorkInfo> infos = WorkManager.getInstance(context).getWorkInfosByTag(TAG).get(5,
                    TimeUnit.SECONDS);
            for (WorkInfo info:infos) {
                WorkInfo.State state = info.getState();
                if (state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.RUNNING || state ==
                        WorkInfo.State.BLOCKED) {
                    for (String tag:info.getTags())if (tag.startsWith("chromium_task_id_")) {
                        String id = tag.substring("chromium_task_id_".length());
                        if (!id.isEmpty())ids.add(id);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return ids;
    }
}
