package com.aegis.chat;

import android.app.*;
import android.content.*;
import android.os.*;

/** Foreground-service host for user-visible ongoing operations. */
public class TaskService extends Service {
  private static final String CHANNEL="chromium_tasks";
  @Override public void onCreate(){super.onCreate();if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel(CHANNEL,"Chromium tasks",NotificationManager.IMPORTANCE_LOW);getSystemService(NotificationManager.class).createNotificationChannel(c);}}
  @Override public int onStartCommand(Intent intent,int flags,int startId){
    Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
    Notification n=b.setContentTitle("Chromium is working").setContentText("A background task is running").setSmallIcon(android.R.drawable.stat_notify_sync).setOngoing(true).build();
    startForeground(41,n);return START_STICKY;
  }
  @Override public IBinder onBind(Intent i){return null;}
}
