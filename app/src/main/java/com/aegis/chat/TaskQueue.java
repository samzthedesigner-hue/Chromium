package com.aegis.chat;
import android.content.Context;import org.json.*;import java.io.File;import java.util.UUID;
/** Persistent queue; enqueue persists first, then schedules via Android alarms. */
public class TaskQueue{
 private final Store store;private final Context context;
 public TaskQueue(Context c,Store s){store=s;context=c.getApplicationContext();}
 public synchronized JSONObject enqueue(String title,String prompt,long runAt,String cadence)throws Exception{String id=UUID.randomUUID().toString();JSONObject t=new JSONObject().put("id",id).put("title",title).put("prompt",prompt).put("runAt",runAt).put("cadence",cadence==null?"once":cadence).put("state","queued").put("created",System.currentTimeMillis()).put("attempts",0);Store.write(store.safe(store.tasks,id+".json"),t.toString(),false);new TaskScheduler(context).schedule(id,runAt);return t;}
 public synchronized JSONArray list()throws Exception{JSONArray a=new JSONArray();File[] fs=store.tasks.listFiles();if(fs!=null)for(File f:fs)if(f.isFile()&&f.getName().endsWith(".json"))try{a.put(new JSONObject(Store.read(f)));}catch(Exception ignored){}return a;}
 public synchronized boolean remove(String id)throws Exception{new TaskScheduler(context).cancel(id);File f=store.safe(store.tasks,id+".json");return !f.exists()||f.delete();}\n public synchronized void update(String id,String state,String detail)throws Exception{File f=store.safe(store.tasks,id+".json");if(!f.exists())return;JSONObject t=new JSONObject(Store.read(f)).put("state",state).put("updated",System.currentTimeMillis()).put("detail",detail==null?"":detail);Store.write(f,t.toString(),false);}
}