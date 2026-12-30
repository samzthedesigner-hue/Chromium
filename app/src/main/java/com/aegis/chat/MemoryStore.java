package com.aegis.chat;

import org.json.*;
import java.io.File;
import java.util.UUID;

/** Persistent memory is independent of chat transcripts and Library files. */
public class MemoryStore {
  private final Store store;
  public MemoryStore(Store s){store=s;}
  private File data()throws Exception{return store.safe(store.memory,"facts.json");}
  public synchronized void remember(String fact,String source)throws Exception{
    if(fact==null||fact.trim().isEmpty())return;
    File f=data(); JSONArray a=f.exists()?new JSONObject(Store.read(f)).optJSONArray("facts"):null;if(a==null)a=new JSONArray();
    a.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("fact",fact.trim()).put("source",source==null?"user":source).put("created",System.currentTimeMillis()));
    Store.write(f,new JSONObject().put("version",1).put("facts",a).toString(),false);
  }
  public synchronized void forget(String id)throws Exception{JSONArray a=list(),b=new JSONArray();for(int i=0;i<a.length();i++)if(!a.getJSONObject(i).optString("id").equals(id))b.put(a.getJSONObject(i));Store.write(data(),new JSONObject().put("version",1).put("facts",b).toString(),false);}\n  public synchronized JSONArray list()throws Exception{File f=data();return f.exists()?new JSONObject(Store.read(f)).optJSONArray("facts"):new JSONArray();}
  public synchronized String context(int maxChars)throws Exception{JSONArray a=list();StringBuilder b=new StringBuilder();for(int i=Math.max(0,a.length()-40);i<a.length();i++){String x=a.getJSONObject(i).optString("fact");if(b.length()+x.length()>maxChars)break;b.append("- ").append(x).append('\n');}return b.toString();}
}
