package com.aegis.chat;

import android.app.*;
import android.content.*;
import android.os.*;

/** User-visible foreground runner. Durable queue state remains in Store for recovery. */
public class TaskService extends Service {
  private static final String CHANNEL="chromium_tasks";
  @Override public void onCreate(){super.onCreate();if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(CHANNEL,"Chromium tasks",NotificationManager.IMPORTANCE_LOW);getSystemService(NotificationManager.class).createNotificationChannel(c);}}
  @Override public int onStartCommand(Intent intent,int flags,int startId){Notification n=new Notification.Builder(this,Build.VERSION.SDK_INT>=26?CHANNEL:"").setContentTitle("Chromium is working").setContentText("A background task is running").setSmallIcon(android.R.drawable.stat_notify_sync).setOngoing(true).build();startForeground(41,n);return START_STICKY;}
  @Override public IBinder onBind(Intent i){return null;}
}
