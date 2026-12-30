package com.aegis.chat;
import android.content.*;import android.os.Build;
/** Alarm entry point; hands work to the visible foreground task service. */
public class TaskAlarmReceiver extends BroadcastReceiver{
 @Override public void onReceive(Context c,Intent i){Intent s=new Intent(c,TaskService.class).setAction("RUN_TASK").putExtra("task_id",i.getStringExtra("task_id"));if(Build.VERSION.SDK_INT>=26)c.startForegroundService(s);else c.startService(s);}
}
