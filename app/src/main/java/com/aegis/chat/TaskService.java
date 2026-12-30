package com.aegis.chat;

import android.app.*;
import android.content.*;
import android.os.*;
import org.json.*;

/** Runs persistent, resumable research and work tasks under Android foreground-service rules. */
public class TaskService extends Service {
  private static final String CHANNEL="chromium_tasks";
  private volatile boolean running;\n  private volatile Agent activeAgent;\n  private volatile String activeTaskId;

  @Override public void onCreate() {
    super.onCreate();
    if(Build.VERSION.SDK_INT>=26) {
      NotificationChannel channel=new NotificationChannel(CHANNEL,"Chromium tasks",NotificationManager.IMPORTANCE_LOW);
      ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(channel);
    }
  }

  @Override public int onStartCommand(Intent intent,int flags,int startId) {
    startForeground(41,notification("Preparing queued work"));
    if(!running) {
      running=true;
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
        queue.update(id,"running","Executing");
        notifyProgress("Working: "+task.optString("title"));
        try {
          Agent agent=new Agent();
          JSONArray history=new JSONArray().put(new JSONObject().put("role","user").put("content",task.optString("prompt")));
          JSONArray resume=task.optJSONArray("messages");
          Tools tools=new Tools(store,what->false,true);
          String result=agent.runTask(prefs,store,tools,history,this::notifyProgress,resume,
            messages->queue.checkpoint(id,messages));

          activeAgent=null;activeTaskId=null;\n          if(Agent.CONTINUE_REQUIRED.equals(result)) {
            long next=System.currentTimeMillis()+30000L;
            queue.defer(id,"Progress checkpoint saved. Continuing automatically.",next);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
              .notify(42,notification("Research continues: "+task.optString("title")));
            continue;
          }

          queue.update(id,"completed",result);
          ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
            .notify(42,notification("Completed: "+task.optString("title")));

          String cadence=task.optString("cadence","once");
          if("daily".equals(cadence)||"weekly".equals(cadence)) {
            long next=System.currentTimeMillis()+("daily".equals(cadence)?86400000L:604800000L);
            JSONObject again=queue.enqueue(task.optString("title"),task.optString("prompt"),next,cadence);
            new TaskScheduler(this).schedule(again.getString("id"),next);
          }
        } catch(Exception error) {
          queue.defer(id,error.getMessage(),System.currentTimeMillis()+900000L);
          ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
            .notify(42,notification("Task paused; retry scheduled: "+error.getMessage()));
        }
      }
    } catch(Exception error) {
      notifyProgress("Queue error: "+error.getMessage());
    } finally {
      running=false;
      stopForeground(true);
      stopSelf();
    }
  }

  @Override public IBinder onBind(Intent intent) { return null; }
}
