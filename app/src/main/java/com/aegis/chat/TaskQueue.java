package com.aegis.chat;
import android.content.Context;import org.json.*;import java.io.File;import java.util.UUID;
/** Persistent queue; enqueue persists first, then schedules unique WorkManager requests. */
public class TaskQueue{
 private final Store store;private final Context context;
 public TaskQueue(Context c,Store s){this(c,s,true);}
 public TaskQueue(Context c,Store s,boolean restore){store=s;context=c.getApplicationContext();if(restore)restoreSchedules();}
 private void restoreSchedules(){try{TaskScheduler scheduler=new TaskScheduler(context);java.util.Set<String> active=scheduler.activeTaskIds();File[] fs=store.tasks.listFiles();if(fs==null)return;for(File f:fs)if(f.isFile()&&f.getName().endsWith(".json"))try{JSONObject t=new JSONObject(Store.read(f));String id=t.optString("id"),state=t.optString("state");if("running".equals(state)&&!active.contains(id)){long at=System.currentTimeMillis()+30000L;t.put("state","retry").put("runAt",at).put("detail","Recovered after interrupted worker");Store.write(f,t.toString(),false);state="retry";}if(("queued".equals(state)||"retry".equals(state))&&!active.contains(id)){long at=t.optLong("runAt",System.currentTimeMillis());scheduler.schedule(id,at);}}catch(Exception ignored){}}catch(Exception ignored){}}
 public synchronized JSONObject enqueue(String title,String prompt,long runAt,String cadence)throws Exception{String cadenceValue=cadence==null?"once":cadence.trim().toLowerCase(java.util.Locale.US);if(!"once".equals(cadenceValue)&&!"daily".equals(cadenceValue)&&!"weekly".equals(cadenceValue))throw new Exception("Cadence must be once, daily or weekly.");String taskTitle=title==null?"":title.trim();String taskPrompt=prompt==null?"":prompt.trim();if(taskTitle.isEmpty()||taskTitle.length()>160)throw new Exception("Task title must contain 1–160 characters.");if(taskPrompt.isEmpty()||taskPrompt.length()>12000)throw new Exception("Task prompt must contain 1–12,000 characters.");String id=UUID.randomUUID().toString();long now=System.currentTimeMillis();if(runAt>now+157680000000L)throw new Exception("Task start time cannot be more than five years away.");long scheduled=Math.max(now+1000,runAt);JSONObject t=new JSONObject().put("id",id).put("title",taskTitle).put("prompt",taskPrompt).put("runAt",scheduled).put("cadence",cadenceValue).put("state","queued").put("created",System.currentTimeMillis()).put("attempts",0);Store.write(store.safe(store.tasks,id+".json"),t.toString(),false);new TaskScheduler(context).schedule(id,scheduled);return t;}
 public synchronized JSONArray list()throws Exception{JSONArray a=new JSONArray();File[] fs=store.tasks.listFiles();if(fs!=null)for(File f:fs)if(f.isFile()&&f.getName().endsWith(".json"))try{a.put(new JSONObject(Store.read(f)));}catch(Exception ignored){}return a;}
 public synchronized boolean remove(String id)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.isFile()){new TaskScheduler(context).cancel(id);return false;}try{JSONObject t=new JSONObject(Store.read(f)).put("state","cancelled").put("updated",System.currentTimeMillis()).put("detail","Cancelled by user");Store.write(f,t.toString(),false);}catch(Exception ignored){}new TaskScheduler(context).cancel(id);return !f.exists()||f.delete();}
 public synchronized boolean pause(String id)throws Exception{
  File f=store.safe(store.tasks,id+".json");if(!f.isFile())return false;
  JSONObject task=new JSONObject(Store.read(f));String state=task.optString("state");
  if("completed".equals(state)||"cancelled".equals(state)||"paused".equals(state))return false;
  task.put("state","paused").put("updated",System.currentTimeMillis()).put("detail","Paused by user");
  Store.write(f,task.toString(),false);new TaskScheduler(context).cancel(id);return true;
 }
 public synchronized boolean resume(String id)throws Exception{
  File f=store.safe(store.tasks,id+".json");if(!f.isFile())return false;
  JSONObject task=new JSONObject(Store.read(f));if(!"paused".equals(task.optString("state")))return false;
  long at=System.currentTimeMillis()+1000L;
  task.put("state","queued").put("runAt",at).put("updated",System.currentTimeMillis()).put("detail","Resumed by user");
  Store.write(f,task.toString(),false);new TaskScheduler(context).scheduleContinuation(id,at);return true;
 }
 public synchronized boolean markRunning(String id)throws Exception{
  File f=store.safe(store.tasks,id+".json");if(!f.isFile())return false;
  JSONObject task=new JSONObject(Store.read(f));String state=task.optString("state");
  if("paused".equals(state)||"cancelled".equals(state)||"completed".equals(state))return false;
  task.put("state","running").put("updated",System.currentTimeMillis()).put("detail","Executing");
  Store.write(f,task.toString(),false);return true;
 }
 public synchronized void defer(String id,String detail,long runAt)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.exists())return;JSONObject t=new JSONObject(Store.read(f));String state=t.optString("state");if("paused".equals(state)||"cancelled".equals(state)||"completed".equals(state))return;t.put("state","retry").put("runAt",runAt).put("updated",System.currentTimeMillis()).put("detail",detail==null?"":detail);Store.write(f,t.toString(),false);log(id,"task-deferred",t.optString("title"),"retry");new TaskScheduler(context).scheduleContinuation(id,runAt);}
 public synchronized int deferRetry(String id,String detail,long runAt)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.exists())return 0;JSONObject t=new JSONObject(Store.read(f));String state=t.optString("state");if("paused".equals(state)||"cancelled".equals(state)||"completed".equals(state))return t.optInt("attempts",0);int attempts=t.optInt("attempts",0)+1;t.put("attempts",attempts).put("state","retry").put("runAt",runAt).put("updated",System.currentTimeMillis()).put("detail",detail==null?"":detail);Store.write(f,t.toString(),false);log(id,"task-retry",t.optString("title"),"retry");new TaskScheduler(context).scheduleContinuation(id,runAt);return attempts;}
 public synchronized void checkpoint(String id,JSONArray messages)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.exists())return;JSONObject t=new JSONObject(Store.read(f)).put("messages",messages).put("updated",System.currentTimeMillis());Store.write(f,t.toString(),false);}
 public synchronized void update(String id,String state,String detail)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.exists())return;JSONObject t=new JSONObject(Store.read(f));String current=t.optString("state");if(("paused".equals(current)||"cancelled".equals(current)||"completed".equals(current))&&!current.equals(state))return;t.put("state",state).put("updated",System.currentTimeMillis()).put("detail",detail==null?"":detail);if("completed".equals(state))t.remove("messages");Store.write(f,t.toString(),false);log(id,"task-state",state,detail);if("completed".equals(state)||"cancelled".equals(state))new TaskScheduler(context).cancel(id);}
 private void log(String id,String event,String resource,String status){
  if(activity!=null)activity.record(id,"task-manager",event,resource,"Task lifecycle event",status);
 }

}