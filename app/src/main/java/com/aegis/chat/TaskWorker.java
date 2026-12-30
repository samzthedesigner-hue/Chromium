package com.aegis.chat;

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
  private static final String CHANNEL="chromium_tasks";
  private static final int NOTIFICATION_ID=41;
  private static final Semaphore QUEUE_LOCK=new Semaphore(1,true);
  private volatile Agent activeAgent;
  private volatile String activeTaskId;
  private volatile boolean stopHandled;

  public TaskWorker(@NonNull Context context,@NonNull WorkerParameters params){
    super(context,params);
  }

  @NonNull @Override public ForegroundInfo getForegroundInfo(){
    Notification notification=notification("Preparing queued work",true);
    if(Build.VERSION.SDK_INT>=29)
      return new ForegroundInfo(NOTIFICATION_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    return new ForegroundInfo(NOTIFICATION_ID,notification);
  }

  @NonNull @Override public Result doWork(){
    String id=getInputData().getString("task_id");
    if(id==null||id.trim().isEmpty())return Result.failure();
    boolean locked=false;
    try{
      locked=QUEUE_LOCK.tryAcquire(1,TimeUnit.SECONDS);
      if(!locked)return Result.retry();
      setForegroundAsync(getForegroundInfo()).get(15,TimeUnit.SECONDS);
      Store store=new Store(getApplicationContext());
      TaskQueue queue=new TaskQueue(getApplicationContext(),store,false);
      File taskFile=store.safe(store.tasks,id+".json");
      if(!taskFile.isFile())return Result.success();
      JSONObject task=new JSONObject(Store.read(taskFile));
      String state=task.optString("state");
      if("completed".equals(state)||"cancelled".equals(state)||"paused".equals(state))return Result.success();
      long runAt=task.optLong("runAt",System.currentTimeMillis());
      if(runAt>System.currentTimeMillis()){
        new TaskScheduler(getApplicationContext()).scheduleContinuation(id,runAt);
        return Result.success();
      }
      if(!new AutonomyManager(getApplicationContext()).backgroundEnabled()){
        queue.update(id,"paused","Paused by Manual autonomy mode. Change autonomy mode and resume this task to allow unattended execution.");
        notifyResult("Task paused by Manual autonomy mode: "+task.optString("title"));
        return Result.success();
      }

      Agent agent=new Agent();
      activeAgent=agent;
      activeTaskId=id;
      if(!queue.markRunning(id)){activeAgent=null;activeTaskId=null;return Result.success();}
      if(isStopped()||stopHandled)return Result.success();
      notifyProgress("Working: "+task.optString("title"));
      SharedPreferencesProvider preferences=new SharedPreferencesProvider(getApplicationContext());
      JSONArray history=new JSONArray().put(new JSONObject().put("role","user").put("content",task.optString("prompt")));
      JSONArray resume=task.optJSONArray("messages");
      Tools tools=new Tools(store,what->false,true,id,task.optString("project",""));
      String result=agent.runTask(preferences.get(),store,tools,history,this::notifyProgress,
        resume,messages->queue.checkpoint(id,messages));
      activeAgent=null;
      if(isStopped()||stopHandled)return Result.success();
      if(!taskFile.isFile())return Result.success();
      if("Stopped.".equals(result)){
        queue.update(id,"cancelled","Task stopped.");
        return Result.success();
      }
      if(Agent.CONTINUE_REQUIRED.equals(result)){
        queue.defer(id,"Checkpoint saved. Continuing automatically.",System.currentTimeMillis()+300000L);
        notifyProgress("Continuing research: "+task.optString("title"));
        return Result.success();
      }
      queue.update(id,"completed",result);
      notifyResult("Completed: "+task.optString("title"));
      if(!taskFile.isFile())return Result.success();
      String cadence=task.optString("cadence","once");
      if("daily".equals(cadence)||"weekly".equals(cadence)){
        long next=System.currentTimeMillis()+("daily".equals(cadence)?86400000L:604800000L);
        queue.enqueue(task.optString("title"),task.optString("prompt"),next,cadence);
      }
      return Result.success();
    }catch(Exception error){
      activeAgent=null;
      if(stopHandled||isStopped())return Result.success();
      activeTaskId=null;
      try{
        Store store=new Store(getApplicationContext());
        TaskQueue queue=new TaskQueue(getApplicationContext(),store,false);
        File file=store.safe(store.tasks,id+".json");
        if(file.isFile()){
          JSONObject task=new JSONObject(Store.read(file));
          int attempts=task.optInt("attempts",0)+1;
          long delay=Math.min(21600000L,900000L*(1L<<Math.min(5,attempts-1)));
          int count=queue.deferRetry(id,error.getMessage(),System.currentTimeMillis()+delay);
          notifyResult("Task paused; retry "+count+" scheduled in "+(delay/60000L)+" minutes: "+error.getMessage());
        }
      }catch(Exception ignored){}
      return Result.success();
    }finally{
      activeAgent=null;
      activeTaskId=null;
      if(locked)QUEUE_LOCK.release();
    }
  }

  @Override public void onStopped(){
    stopHandled=true;
    Agent agent=activeAgent;
    if(agent!=null)agent.cancel();
    // WorkManager re-enqueues system-preempted work. User pause/cancel state is
    // already persisted by TaskQueue and must never be overwritten here.
    super.onStopped();
  }

  private Notification notification(String message,boolean ongoing){
    Context context=getApplicationContext();
    NotificationManager manager=(NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
    if(Build.VERSION.SDK_INT>=26&&manager!=null)
      manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Chromium tasks",NotificationManager.IMPORTANCE_LOW));
    Notification.Builder builder=Build.VERSION.SDK_INT>=26
      ?new Notification.Builder(context,CHANNEL):new Notification.Builder(context);
    android.content.Intent open=new android.content.Intent(context,MainActivity.class)
      .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP|android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
    android.app.PendingIntent tap=android.app.PendingIntent.getActivity(context,0,open,
      android.app.PendingIntent.FLAG_UPDATE_CURRENT|android.app.PendingIntent.FLAG_IMMUTABLE);
    return builder.setContentTitle("Chromium").setContentText(message)
      .setSmallIcon(android.R.drawable.stat_notify_sync).setContentIntent(tap)
      .setAutoCancel(!ongoing).setOngoing(ongoing).build();
  }

  private void notifyProgress(String message){
    try{new ActivityLog(new Store(getApplicationContext())).record(activeTaskId,"background-task","task-progress","",message,"running");}catch(Exception ignored){}
    NotificationManager manager=(NotificationManager)getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
    if(manager!=null)manager.notify(NOTIFICATION_ID,notification(message,true));
  }

  private void notifyResult(String message){
    NotificationManager manager=(NotificationManager)getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
    if(manager!=null)manager.notify(NOTIFICATION_ID+1,notification(message,false));
  }

  private static final class SharedPreferencesProvider{
    private final Context context;
    SharedPreferencesProvider(Context context){this.context=context;}
    android.content.SharedPreferences get(){return context.getSharedPreferences("cfg",Context.MODE_PRIVATE);}
  }
}
