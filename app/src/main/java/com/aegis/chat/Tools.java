package com.aegis.chat;

import org.json.*;
import java.io.File;
import java.net.*;

/** Native app-side tools. Optional hosted Groq tools are deliberately not required here. */
public class Tools {
  public interface Confirm { boolean ask(String what); }
  private final Store store; private final Confirm confirm; private final MemoryStore memory; private final LibraryStore library;
  public Tools(Store s,Confirm c){store=s;confirm=c;memory=new MemoryStore(s);library=new LibraryStore(s);}
  private static JSONObject def(String n,String d,String...args)throws Exception{JSONObject p=new JSONObject();JSONArray r=new JSONArray();for(String a:args){p.put(a,new JSONObject().put("type","string"));r.put(a);}return new JSONObject().put("type","function").put("function",new JSONObject().put("name",n).put("description",d).put("parameters",new JSONObject().put("type","object").put("properties",p).put("required",r)));}
  public void addDefs(JSONArray a)throws Exception{a.put(def("remember","Save a non-sensitive lasting user fact","fact"));a.put(def("list_files","List workspace files"));a.put(def("read_file","Read a workspace file","name"));a.put(def("write_file","Create or overwrite a workspace file","name","content"));a.put(def("append_file","Append to a workspace file","name","content"));a.put(def("delete_file","Delete a workspace file after confirmation","name"));a.put(def("fetch_url","Fetch a public HTTPS webpage or API","url"));a.put(def("web_search","Search the web using Chromium native search","query"));a.put(def("calculate","Evaluate a basic arithmetic expression safely","expression"));a.put(def("library_search","Search reusable Library filenames and supported text","query"));a.put(def("ocr_file","Extract text from an image or PDF stored in the Library","name"));new PluginManager(store.context,store).addToolDefinitions(a);a.put(def("list_library","List Library files"));}
  public String run(String name,String raw){try{JSONObject a=new JSONObject(raw==null||raw.isEmpty()?"{}":raw);
    if(name.equals("remember")){memory.remember(a.getString("fact"),"agent");return "Saved to persistent memory.";}
    if(name.equals("list_files")){return names(store.files.listFiles());}
    if(name.equals("list_library")){return names(library.list());}
    if(name.equals("library_search"))return library.searchText(a.getString("query"),5000);\n    if(name.equals("ocr_file"))return OcrProcessor.extract(store.context,store.safe(store.library,a.getString("name")));\n    if(name.startsWith("adapter_"))return new PluginManager(store.context,store).invokeTool(name,a);
    if(name.equals("fetch_url"))return fetch(a.getString("url"));\n    if(name.equals("web_search"))return NativeResearch.search(a.getString("query"));\n    if(name.equals("calculate"))return String.valueOf(Calculator.eval(a.getString("expression")));
    File f=store.file(a.getString("name"));if(name.equals("read_file"))return f.exists()?cut(Store.read(f)):"File not found";
    if(name.equals("append_file")){Store.write(f,a.getString("content"),true);return "Appended.";}
    if(name.equals("write_file")){if(f.exists()&&(confirm==null||!confirm.ask("Overwrite "+f.getName()+"?")))return "User refused.";Store.write(f,a.getString("content"),false);return "Written.";}
    if(name.equals("delete_file")){if(confirm==null||!confirm.ask("Delete "+f.getName()+"?"))return "User refused.";return f.delete()?"Deleted.":"Could not delete.";}
    return "Unknown tool.";
  }catch(Exception e){return "Tool error: "+e.getMessage();}}
  private static String names(File[] fs){if(fs==null||fs.length==0)return "No files.";StringBuilder b=new StringBuilder();for(File f:fs)b.append(f.getName()).append(" ( ").append(f.length()).append(" bytes)\n");return b.toString();}
  private static String cut(String s){return s.length()>12000?s.substring(0,12000)+"\n[truncated]":s;}
  private static String fetch(String u)throws Exception{URL url=new URL(u);if(!"https".equalsIgnoreCase(url.getProtocol()))return "Only HTTPS URLs are allowed.";HttpURLConnection c=(HttpURLConnection)url.openConnection();try{c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);c.setRequestProperty("User-Agent","ChromiumAndroid/3.0");int code=c.getResponseCode();if(code>=300&&code<400)return "Redirect blocked; inspect destination before following.";if(code>=400)return "HTTP "+code;String s=Store.readStream(c.getInputStream(),300000);s=s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>"," ").replaceAll("(?is)<[^>]+>"," ").replaceAll("&nbsp;"," ").replaceAll("\\s+"," ");return cut(s);}finally{c.disconnect();}}
}
