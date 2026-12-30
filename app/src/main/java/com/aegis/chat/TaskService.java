package com.aegis.chat;

import android.app.*;
import android.content.*;
import android.os.*;
import android.content.SharedPreferences;
import org.json.*;
import java.io.File;

/** Runs persistent, resumable research and work tasks under Android foreground-service rules. */
public class TaskService extends Service {
  private static final String CHANNEL="chromium_tasks";
  private static volatile TaskService instance;
  private volatile boolean running;
  private volatile Agent activeAgent;
  private volatile String activeTaskId;
  private volatile String cancelledTaskId;
  private volatile String timedOutTaskId;
  private PowerManager.WakeLock wakeLock;

  public static void requestCancel(Context context,String taskId){
    TaskService service=instance;
    if(service!=null){service.cancelRequested(taskId);return;}
    try{Store store=new Store(context);store.safe(store.tasks,taskId+".json").delete();new TaskScheduler(context).cancel(taskId);}catch(Exception ignored){}
  }

  private void cancelRequested(String taskId){
    if(taskId==null)return;
    if(taskId.equals(activeTaskId)){cancelledTaskId=taskId;Agent agent=activeAgent;if(agent!=null)agent.cancel();return;}
    try{Store store=new Store(this);store.safe(store.tasks,taskId+".json").delete();new TaskScheduler(this).cancel(taskId);}catch(Exception ignored){}
  }

  @Override public void onCreate() {
    super.onCreate();
    instance=this;
    if(Build.VERSION.SDK_INT>=26) {
      NotificationChannel channel=new NotificationChannel(CHANNEL,"Chromium tasks",NotificationManager.IMPORTANCE_LOW);
      ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(channel);
    }
  }

  @Override public int onStartCommand(Intent intent,int flags,int startId) {
    startForeground(41,notification(running?"Background research is running":"Preparing queued work"));
    if(intent!=null&&"CANCEL_TASK".equals(intent.getAction())) {
      String id=intent.getStringExtra("task_id");
      cancelRequested(id);
      if(!running) { stopForeground(true);stopSelf(); }
      return START_NOT_STICKY;
    }
    if(running){String recoveryId=intent==null?null:intent.getStringExtra("task_id");if(recoveryId!=null)try{Store recoveryStore=new Store(this);File recoveryFile=recoveryStore.safe(recoveryStore.tasks,recoveryId+".json");if(recoveryFile.isFile()){String state=new JSONObject(Store.read(recoveryFile)).optString("state");if("queued".equals(state)||"retry".equals(state)||"running".equals(state))new TaskScheduler(this).schedule(recoveryId,System.currentTimeMillis()+300000L);}}catch(Exception ignored){}}
    if(!running) {
      running=true;
      acquireWakeLock();
      String requested=intent==null?null:intent.getStringExtra("task_id");
      new Thread(()->runQueue(requested),"Chromium-Task-Queue").start();
    }
    return START_STICKY;
  }

  private Notification notification(String message) {
    Notification.Builder builder=Build.VERSION.SDK_INT>=26
      ?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
    return builder.setContentTitle("Chromium").setContentText(message)
      .setSmallIcon(android.R.drawable.stat_notify_sync).setOngoing(true).build();
  }

  private void notifyProgress(String message) {
    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(41,notification(message));
  }

  private Notification completionNotification(String message) {
    Notification.Builder builder=Build.VERSION.SDK_INT>=26
      ?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
    return builder.setContentTitle("Chromium").setContentText(message)
      .setSmallIcon(android.R.drawable.stat_notify_sync).setAutoCancel(true).setOngoing(false).build();
  }

  private void notifyResult(String message) {
    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(42,completionNotification(message));
  }

  private void runQueue(String requested) {
    Store store=new Store(this);
    TaskQueue queue=new TaskQueue(this,store);
    SharedPreferences prefs=getSharedPreferences("cfg",MODE_PRIVATE);
    boolean first=true;
    try {
      while(true) {
        JSONObject task=null;
        JSONArray all=queue.list();
        long now=System.currentTimeMillis();
        for(int i=0;i<all.length();i++) {
          JSONObject candidate=all.getJSONObject(i);
          String state=candidate.optString("state");
          boolean matches=first&&requested!=null
            ?requested.equals(candidate.optString("id"))
            :candidate.optLong("runAt")<=now;
          if(matches&&("queued".equals(state)||"retry".equals(state))&&candidate.optLong("runAt")<=now) {
            task=candidate;break;
          }
        }
        first=false;
        if(task==null) break;

        String id=task.getString("id");
        activeTaskId=id;
        queue.update(id,"running","Executing");
        notifyProgress("Working: "+task.optString("title"));
        try {
          Agent agent=new Agent();
          activeAgent=agent;if(id.equals(cancelledTaskId))agent.cancel();
          JSONArray history=new JSONArray().put(new JSONObject().put("role","user").put("content",task.optString("prompt")));
          JSONArray resume=task.optJSONArray("messages");
          Tools tools=new Tools(store,what->false,true);
          String result=agent.runTask(prefs,store,tools,history,this::notifyProgress,resume,
            messages->queue.checkpoint(id,messages));
          activeAgent=null;activeTaskId=null;
          if(id.equals(timedOutTaskId)){timedOutTaskId=null;continue;}

          if(id.equals(cancelledTaskId)||!store.safe(store.tasks,id+".json").isFile()){
            queue.update(id,"cancelled","Cancelled by user.");cancelledTaskId=null;notifyProgress("Cancelled: "+task.optString("title"));continue;
          }
          if("Stopped.".equals(result)) {
            queue.update(id,"cancelled","Cancelled by user.");
            cancelledTaskId=null;
            notifyProgress("Cancelled: "+task.optString("title"));
            continue;
          }
          if(Agent.CONTINUE_REQUIRED.equals(result)) {
            queue.update(id,"queued","Progress checkpoint saved. Continuing automatically.");
            new TaskScheduler(this).schedule(id,System.currentTimeMillis()+300000L);
            notifyProgress("Continuing research: "+task.optString("title"));
            continue;
          }

          queue.update(id,"completed",result);
          notifyResult("Completed: "+task.optString("title"));
          if(!store.safe(store.tasks,id+".json").isFile())continue;

          String cadence=task.optString("cadence","once");
          if("daily".equals(cadence)||"weekly".equals(cadence)) {
            long next=System.currentTimeMillis()+("daily".equals(cadence)?86400000L:604800000L);
            JSONObject again=queue.enqueue(task.optString("title"),task.optString("prompt"),next,cadence);
            new TaskScheduler(this).schedule(again.getString("id"),next);
          }
        } catch(Exception error) {
          activeAgent=null;activeTaskId=null;
          if(id.equals(timedOutTaskId)){timedOutTaskId=null;continue;}
          if(id.equals(cancelledTaskId)){queue.update(id,"cancelled","Cancelled by user.");cancelledTaskId=null;notifyProgress("Cancelled: "+task.optString("title"));continue;}
          int attempts=task.optInt("attempts",0)+1;
          long delay=Math.min(21600000L,900000L*(1L<<Math.min(5,attempts-1)));
          queue.deferRetry(id,error.getMessage(),System.currentTimeMillis()+delay);
          notifyResult("Task paused; retry "+attempts+" scheduled in "+(delay/60000L)+" minutes: "+error.getMessage());
        }
      }
    } catch(Exception error) {
      notifyResult("Queue error: "+error.getMessage());
    } finally {
      activeAgent=null;activeTaskId=null;
      running=false;
      stopForeground(true);
      releaseWakeLock();
      stopSelf();
    }
  }

  private void acquireWakeLock(){
    try{
      PowerManager manager=(PowerManager)getSystemService(POWER_SERVICE);
      if(manager!=null){
        wakeLock=manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Chromium:ResearchQueue");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(6L*60L*60L*1000L);
      }
    }catch(Exception ignored){}
  }

  private void releaseWakeLock(){
    try{if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();}catch(Exception ignored){}
    wakeLock=null;
  }

  /** Android 15+ limits data-sync foreground services to six hours per 24-hour window. */
  @Override public void onTimeout(int startId,int foregroundServiceType){
    String id=activeTaskId;
    if(id!=null){
      timedOutTaskId=id;
      Agent agent=activeAgent;
      if(agent!=null)agent.cancel();
      try{
        Store store=new Store(this);
        TaskQueue queue=new TaskQueue(this,store);
        queue.deferRetry(id,"Android foreground-service time limit reached; resuming from the last saved checkpoint.",System.currentTimeMillis()+60000L);
      }catch(Exception ignored){}
    }
    releaseWakeLock();
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf(startId);
  }

  @Override public void onDestroy(){releaseWakeLock();if(instance==this)instance=null;super.onDestroy();}

  @Override public IBinder onBind(Intent intent) { return null; }
}
