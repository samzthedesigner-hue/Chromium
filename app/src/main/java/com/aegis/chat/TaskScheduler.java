package com.aegis.chat;
import android.app.*;import android.content.*;import android.os.Build;
/** Battery-aware persistent task scheduling. Android may defer background work under Doze. */
public final class TaskScheduler{
 private final Context c; public TaskScheduler(Context c){this.c=c.getApplicationContext();}
 public void schedule(String id,long at){Intent i=new Intent(c,TaskAlarmReceiver.class).setAction("com.chromium.RUN_TASK").putExtra("task_id",id);PendingIntent p=PendingIntent.getBroadcast(c,id.hashCode(),i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);AlarmManager a=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);if(a!=null){if(Build.VERSION.SDK_INT>=23)a.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,Math.max(System.currentTimeMillis()+1000,at),p);else a.set(AlarmManager.RTC_WAKEUP,Math.max(System.currentTimeMillis()+1000,at),p);}}
 public void cancel(String id){Intent i=new Intent(c,TaskAlarmReceiver.class).setAction("com.chromium.RUN_TASK");PendingIntent p=PendingIntent.getBroadcast(c,id.hashCode(),i,PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);if(p!=null){AlarmManager a=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);if(a!=null)a.cancel(p);p.cancel();}}
}
