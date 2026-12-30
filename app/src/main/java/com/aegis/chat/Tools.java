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
  public void addDefs(JSONArray a)throws Exception{a.put(def("remember","Save a non-sensitive lasting user fact","fact"));a.put(def("list_files","List workspace files"));a.put(def("read_file","Read a workspace file","name"));a.put(def("write_file","Create or overwrite a workspace file","name","content"));a.put(def("append_file","Append to a workspace file","name","content"));a.put(def("delete_file","Delete a workspace file after confirmation","name"));a.put(def("fetch_url","Fetch a public HTTPS webpage or API","url"));a.put(def("web_search","Search the web using Chromium native search","query"));a.put(def("image_search","Search Wikimedia Commons for reusable images and return source and license details","query"));a.put(def("save_image","Save a Wikimedia Commons image and its source/license attribution into the persistent Library","image_url","title","source_page","license","artist"));a.put(def("calculate","Evaluate a basic arithmetic expression safely","expression"));a.put(def("run_code","Execute isolated JavaScript locally without Java, Android, network or filesystem access. Language must be javascript.","language","source"));a.put(def("csv_summary","Run local statistics on a CSV Library file","name","column"));a.put(def("json_query","Read a value from a JSON Library file using a dotted path","name","path"));a.put(def("library_search","Search reusable Library filenames and supported text","query"));a.put(def("ocr_file","Extract text from an image or PDF stored in the Library","name"));a.put(def("analyze_media","Analyze a Library image, transcribe audio with Android on-device speech recognition, or inspect video frames and embedded audio","name"));a.put(def("schedule_task","Queue a persistent research or task request for later execution","title","prompt","delay_hours","cadence"));a.put(def("list_tasks","List queued and completed tasks"));a.put(def("cancel_task","Cancel a queued task by ID","id"));new PluginManager(store.context,store).addToolDefinitions(a);a.put(def("list_library","List Library files"));}
  public String run(String name,String raw){try{JSONObject a=new JSONObject(raw==null||raw.isEmpty()?"{}":raw);
    if(name.equals("remember")){memory.remember(a.getString("fact"),"agent");return "Saved to persistent memory.";}
    if(name.equals("list_files")){return names(store.files.listFiles());}
    if(name.equals("list_library")){return names(library.list());}
    if(name.equals("library_search"))return library.searchText(a.getString("query"),5000);
    if(name.equals("ocr_file"))return OcrProcessor.extract(store.context,store.safe(store.library,a.getString("name")));
    if(name.equals("analyze_media"))return MediaAnalyzer.analyze(store.context,store.safe(store.library,a.getString("name")));
    if(name.equals("schedule_task")){long hours=Math.max(0,Long.parseLong(a.optString("delay_hours","0")));JSONObject t=new TaskQueue(store.context,store).enqueue(a.getString("title"),a.getString("prompt"),System.currentTimeMillis()+hours*3600000L+5000,a.optString("cadence","once"));return "Task queued: "+t.toString();}
    if(name.equals("list_tasks"))return new TaskQueue(store.context,store).list().toString(2);
    if(name.equals("cancel_task"))return new TaskQueue(store.context,store).remove(a.getString("id"))?"Task removed.":"Task not found.";
    if(name.startsWith("adapter_"))return new PluginManager(store.context,store).invokeTool(name,a);
    if(name.equals("fetch_url"))return fetch(a.getString("url"));
    if(name.equals("web_search"))return NativeResearch.search(a.getString("query"));
    if(name.equals("image_search"))return ImageSearch.search(a.getString("query"));
    if(name.equals("save_image"))return ImageSearch.save(store.context,library,a.getString("image_url"),a.getString("title"),a.optString("source_page"),a.optString("license"),a.optString("artist"));
    if(name.equals("calculate"))return String.valueOf(Calculator.eval(a.getString("expression")));
    if(name.equals("run_code")){String language=a.optString("language","javascript");if(!"javascript".equalsIgnoreCase(language)&&!"ecmascript".equalsIgnoreCase(language))return "Unsupported local interpreter language. Use javascript.";return CodeInterpreter.runJavaScript(a.getString("source"));}
    if(name.equals("csv_summary"))return csvSummary(a.getString("name"),a.getString("column"));
    if(name.equals("json_query"))return jsonQuery(a.getString("name"),a.getString("path"));
    File f=store.file(a.getString("name"));if(name.equals("read_file"))return f.exists()?cut(Store.read(f)):"File not found";
    if(name.equals("append_file")){Store.write(f,a.getString("content"),true);return "Appended.";}
    if(name.equals("write_file")){if(f.exists()&&(confirm==null||!confirm.ask("Overwrite "+f.getName()+"?")))return "User refused.";Store.write(f,a.getString("content"),false);return "Written.";}
    if(name.equals("delete_file")){if(confirm==null||!confirm.ask("Delete "+f.getName()+"?"))return "User refused.";return f.delete()?"Deleted.":"Could not delete.";}
    return "Unknown tool.";
  }catch(Exception e){return "Tool error: "+e.getMessage();}}
  private String csvSummary(String name,String column)throws Exception{File f=store.safe(store.library,name);String[] lines=Store.read(f).split("\\r?\\n");if(lines.length<2)return "CSV has no data rows.";String[] headers=lines[0].split(",",-1);int index=-1;try{index=Integer.parseInt(column);}catch(Exception ignored){}if(index<0){for(int i=0;i<headers.length;i++)if(headers[i].trim().equalsIgnoreCase(column)){index=i;break;}}if(index<0||index>=headers.length)throw new Exception("Column not found. Headers: "+java.util.Arrays.toString(headers));double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,sum=0;int count=0,bad=0;for(int i=1;i<lines.length;i++){String[] row=lines[i].split(",",-1);if(index>=row.length){bad++;continue;}try{double v=Double.parseDouble(row[index].trim().replace("\"",""));if(Double.isFinite(v)){min=Math.min(min,v);max=Math.max(max,v);sum+=v;count++;}else bad++;}catch(Exception e){bad++;}}if(count==0)return "No numeric values found in "+headers[index]+".";return "CSV column: "+headers[index]+"\\nNumeric rows: "+count+"\\nSkipped/non-numeric: "+bad+"\\nMinimum: "+min+"\\nMaximum: "+max+"\\nAverage: "+(sum/count);}
  private String jsonQuery(String name,String path)throws Exception{JSONObject root=new JSONObject(Store.read(store.safe(store.library,name)));Object v=root;for(String part:path.split("\\.")){if(v instanceof JSONObject)v=((JSONObject)v).get(part);else if(v instanceof JSONArray)v=((JSONArray)v).get(Integer.parseInt(part));else throw new Exception("Path does not resolve through an object or array");}return v instanceof JSONObject||v instanceof JSONArray?v.toString():String.valueOf(v);}
  private static String names(File[] fs){if(fs==null||fs.length==0)return "No files.";StringBuilder b=new StringBuilder();for(File f:fs)b.append(f.getName()).append(" ( ").append(f.length()).append(" bytes)\n");return b.toString();}
  private static String cut(String s){return s.length()>12000?s.substring(0,12000)+"\n[truncated]":s;}
  private static String fetch(String u)throws Exception{URL url=new URL(u);if(!"https".equalsIgnoreCase(url.getProtocol()))return "Only HTTPS URLs are allowed.";HttpURLConnection c=(HttpURLConnection)url.openConnection();try{c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setInstanceFollowRedirects(false);c.setRequestProperty("User-Agent","ChromiumAndroid/3.0");int code=c.getResponseCode();if(code>=300&&code<400)return "Redirect blocked; inspect destination before following.";if(code>=400)return "HTTP "+code;String s=Store.readStream(c.getInputStream(),300000);s=s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>"," ").replaceAll("(?is)<[^>]+>"," ").replaceAll("&nbsp;"," ").replaceAll("\\s+"," ");return cut(s);}finally{c.disconnect();}}
}
