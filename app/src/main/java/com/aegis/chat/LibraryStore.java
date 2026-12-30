package com.aegis.chat;

import org.json.*;
import java.io.*;
import java.security.MessageDigest;

/** User-owned reusable Library with metadata and content index, separate from chats/workspace. */
public class LibraryStore {
  private final Store store;
  public LibraryStore(Store s){store=s;}
  public synchronized JSONObject importFile(String name,InputStream input,String mime)throws Exception{
    File target=store.safe(store.library,name); File tmp=new File(target.getParentFile(),target.getName()+".part");
    MessageDigest md=MessageDigest.getInstance("SHA-256"); long size=0;
    try(InputStream in=input;OutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);md.update(b,0,n);size+=n;}}
    if(target.exists())target.delete();if(!tmp.renameTo(target))throw new IOException("Could not commit Library file");
    JSONObject meta=new JSONObject().put("name",target.getName()).put("mime",mime==null?"application/octet-stream":mime).put("bytes",size).put("sha256",hex(md.digest())).put("modified",System.currentTimeMillis());
    Store.write(store.safe(store.indexes,target.getName()+".json"),meta.toString(),false);return meta;
  }
  public synchronized File[] list(){File[] f=store.library.listFiles();return f==null?new File[0]:f;}
  public synchronized boolean delete(String name)throws Exception{File f=store.safe(store.library,name);File idx=store.safe(store.indexes,name+".json");if(idx.exists())idx.delete();return !f.exists()||f.delete();}
  public synchronized String searchText(String query,int limit)throws Exception{
    String q=query.toLowerCase();StringBuilder out=new StringBuilder();for(File f:list()){if(!f.isFile())continue;String n=f.getName().toLowerCase();if(n.contains(q)){out.append(f.getName()).append('\n');continue;}if(f.length()<=1_000_000 && (f.getName().endsWith(".txt")||f.getName().endsWith(".md"))){String body=Store.read(f);if(body.toLowerCase().contains(q))out.append(f.getName()).append(": ").append(body.substring(Math.max(0,body.toLowerCase().indexOf(q)-100),Math.min(body.length(),body.toLowerCase().indexOf(q)+300))).append('\n');}if(out.length()>limit)break;}return out.toString();
  }
  private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02x",x));return s.toString();}
}
