package com.aegis.chat;
import android.content.*;
/** Reinstates persisted task alarms after device restart. */
public class TaskBootReceiver extends BroadcastReceiver{
 @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))new TaskQueue(c,new Store(c));}
}
