package com.aegis.chat;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** Streamable-HTTP MCP client. No remote plugin code is downloaded or executed locally. */
public final class McpClient {
  private static final AtomicInteger IDS=new AtomicInteger(1);
  private static final String PROTOCOL="2025-03-26";
  private McpClient(){}

  public static JSONArray discover(String query)throws Exception{
    if(query==null||query.trim().length()<3)throw new Exception("Enter at least three characters to search the MCP catalogue.");
    String address="https://registry.modelcontextprotocol.io/v0.1/servers?search="+
      URLEncoder.encode(query.trim(),"UTF-8")+"&version=latest&limit=30";
    JSONObject response=getJson(address);
    JSONArray servers=response.optJSONArray("servers"),results=new JSONArray();
    if(servers==null)return results;
    for(int i=0;i<servers.length();i++){
      JSONObject entry=servers.optJSONObject(i);if(entry==null)continue;
      JSONObject server=entry.optJSONObject("server");if(server==null)continue;
      JSONObject meta=entry.optJSONObject("_meta");
      JSONObject official=meta==null?null:meta.optJSONObject("io.modelcontextprotocol.registry/official");
      if(official!=null&&! "active".equalsIgnoreCase(official.optString("status","active")))continue;
      JSONArray remotes=server.optJSONArray("remotes");if(remotes==null||remotes.length()==0)continue;
      for(int j=0;j<remotes.length();j++){
        JSONObject remote=remotes.optJSONObject(j);if(remote==null)continue;
        String type=remote.optString("type","").toLowerCase(Locale.US);
        String endpoint=remote.optString("url","").trim();
        if(!"streamable-http".equals(type)||!validPublicHttps(endpoint))continue;
        results.put(new JSONObject().put("kind","mcp").put("title",server.optString("title",server.optString("name","MCP server")))
          .put("description",server.optString("description","")).put("registry_name",server.optString("name",""))
          .put("version",server.optString("version","latest")).put("url",endpoint));
      }
    }
    return results;
  }

  public static JSONArray listTools(JSONObject manifest,String credential)throws Exception{
    Session session=initialize(manifest,credential);
    JSONObject result=request(manifest,credential,session,"tools/list",new JSONObject(),true);
    JSONArray tools=result.optJSONArray("tools");
    return tools==null?new JSONArray():tools;
  }

  public static String callTool(JSONObject manifest,String credential,String toolName,JSONObject arguments)throws Exception{
    Session session=initialize(manifest,credential);
    JSONObject params=new JSONObject().put("name",toolName).put("arguments",arguments==null?new JSONObject():arguments);
    JSONObject result=request(manifest,credential,session,"tools/call",params,true);
    if(result.optBoolean("isError",false))throw new Exception(renderContent(result.optJSONArray("content")));
    JSONObject structured=result.optJSONObject("structuredContent");
    if(structured!=null)return structured.toString(2);
    return renderContent(result.optJSONArray("content"));
  }

  private static Session initialize(JSONObject manifest,String credential)throws Exception{
    JSONObject params=new JSONObject().put("protocolVersion",PROTOCOL)
      .put("capabilities",new JSONObject())
      .put("clientInfo",new JSONObject().put("name","Chromium Android").put("version","3.8.0"));
    LAST_SESSION.set("");
    JSONObject result=request(manifest,credential,new Session("",""),"initialize",params,true);
    String version=result.optString("protocolVersion",PROTOCOL);
    String session=LAST_SESSION.get();
    Session initialized=new Session(session,version);
    notifyInitialized(manifest,credential,initialized);
    return initialized;
  }

  private static final ThreadLocal<String> LAST_SESSION=new ThreadLocal<>();


  private static void notifyInitialized(JSONObject manifest,String credential,Session session)throws Exception{
    request(manifest,credential,session,"notifications/initialized",new JSONObject(),false);
  }

  private static JSONObject request(JSONObject manifest,String credential,Session session,
                                     String method,JSONObject params,boolean hasParams)throws Exception{
    String endpoint=manifest.optString("url","");
    if(!validPublicHttps(endpoint))throw new Exception("MCP endpoint must be a public HTTPS URL.");
    URL url=new URL(endpoint);
    HttpURLConnection connection=(HttpURLConnection)url.openConnection();
    try{
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(12000);
      connection.setReadTimeout(45000);
      connection.setRequestMethod("POST");
      connection.setDoOutput(true);
      connection.setRequestProperty("Content-Type","application/json");
      connection.setRequestProperty("Accept","application/json, text/event-stream");
      connection.setRequestProperty("User-Agent","Chromium-Android/3.8.0");
      if(!session.protocol.isEmpty())connection.setRequestProperty("MCP-Protocol-Version",session.protocol);
      if(!session.id.isEmpty())connection.setRequestProperty("MCP-Session-Id",session.id);
      if(credential!=null&&!credential.isEmpty()){
        String header=manifest.optString("authHeader","Authorization");
        String prefix=manifest.optString("authPrefix","Bearer");
        if(!header.matches("[A-Za-z0-9-]{1,64}")||prefix.contains("\\r")||prefix.contains("\\n"))
          throw new Exception("Invalid MCP credential header configuration.");
        connection.setRequestProperty(header,prefix.isEmpty()?credential:prefix+" "+credential);
      }
      JSONObject body=new JSONObject().put("jsonrpc","2.0").put("method",method);
      if(!method.startsWith("notifications/"))body.put("id",IDS.getAndIncrement());
      if(hasParams)body.put("params",params==null?new JSONObject():params);
      try(OutputStream output=connection.getOutputStream()){output.write(body.toString().getBytes("UTF-8"));}
      int status=connection.getResponseCode();
      if(status==401||status==403)throw new Exception("MCP server requires authentication. Bind a compatible token in Chromium Vault.");
      if(status>=300&&status<400)throw new Exception("MCP endpoint redirect blocked for security.");
      if(status==202)return new JSONObject();
      if(method.startsWith("notifications/")&&status<300)return new JSONObject();
      if(status>=400)throw new Exception("MCP HTTP "+status+": "+read(connection.getErrorStream(),500000));
      String sessionId=connection.getHeaderField("MCP-Session-Id");
      if(sessionId!=null&&!sessionId.isEmpty())LAST_SESSION.set(sessionId);
      String response=read(connection.getInputStream(),2000000);
      JSONObject envelope=parseJsonOrSse(response);
      JSONObject error=envelope.optJSONObject("error");
      if(error!=null)throw new Exception("MCP "+error.optInt("code")+": "+error.optString("message","Request failed"));
      JSONObject result=envelope.optJSONObject("result");
      if(result==null)throw new Exception("MCP server returned no JSON-RPC result.");
      return result;
    }finally{connection.disconnect();}
  }

  private static JSONObject parseJsonOrSse(String response)throws Exception{
    String text=response==null?"":response.trim();
    if(text.startsWith("{"))return new JSONObject(text);
    String[] lines=text.split("\\r?\\n");JSONObject last=null;StringBuilder data=new StringBuilder();
    for(String line:lines){
      if(line.startsWith("data:")){if(data.length()>0)data.append('\\n');data.append(line.substring(5).trim());}
      else if(line.isEmpty()&&data.length()>0){try{last=new JSONObject(data.toString());}catch(Exception ignored){}data.setLength(0);}
    }
    if(data.length()>0)try{last=new JSONObject(data.toString());}catch(Exception ignored){}
    if(last==null)throw new Exception("MCP server returned an unsupported response format.");
    return last;
  }

  private static String renderContent(JSONArray content)throws Exception{
    if(content==null||content.length()==0)return "MCP tool completed without text output.";
    StringBuilder out=new StringBuilder();
    for(int i=0;i<content.length();i++){
      JSONObject item=content.optJSONObject(i);if(item==null)continue;
      String type=item.optString("type");
      if("text".equals(type)){if(out.length()>0)out.append('\\n');out.append(item.optString("text",""));}
      else if("resource".equals(type)){JSONObject resource=item.optJSONObject("resource");if(resource!=null){if(out.length()>0)out.append('\\n');out.append(resource.optString("text",resource.optString("uri","")));}}
      else if("image".equals(type)){if(out.length()>0)out.append('\\n');out.append("[MCP tool returned an image resource; image payload omitted from text response.]");}
    }
    return out.length()==0?content.toString():out.toString();
  }

  private static JSONObject getJson(String address)throws Exception{
    if(!validPublicHttps(address))throw new Exception("Only public HTTPS registry endpoints are allowed.");
    HttpURLConnection connection=(HttpURLConnection)new URL(address).openConnection();
    try{
      connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(12000);connection.setReadTimeout(25000);
      connection.setRequestProperty("Accept","application/json");connection.setRequestProperty("User-Agent","Chromium-Android/3.8.0");
      int code=connection.getResponseCode();if(code>=300&&code<400)throw new Exception("Registry redirects are blocked.");
      if(code>=400)throw new Exception("MCP registry HTTP "+code+": "+read(connection.getErrorStream(),300000));
      return new JSONObject(read(connection.getInputStream(),1000000));
    }finally{connection.disconnect();}
  }

  private static boolean validPublicHttps(String address){
    try{
      URL url=new URL(address);
      if(!"https".equalsIgnoreCase(url.getProtocol())||url.getUserInfo()!=null||url.getHost().isEmpty())return false;
      String host=url.getHost().toLowerCase(Locale.US);
      if("localhost".equals(host)||host.endsWith(".local"))return false;
      for(InetAddress ip:InetAddress.getAllByName(host))
        if(ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isLinkLocalAddress()||ip.isSiteLocalAddress())return false;
      return true;
    }catch(Exception e){return false;}
  }

  private static String read(InputStream input,int max)throws Exception{
    if(input==null)return "";
    try(InputStream in=input;java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
      byte[] buffer=new byte[8192];int n;
      while((n=in.read(buffer))!=-1){if(out.size()+n>max)throw new Exception("MCP response exceeds the size limit.");out.write(buffer,0,n);}
      return out.toString("UTF-8");
    }
  }

  private static final class Session{
    final String id,protocol;
    Session(String id,String protocol){this.id=id==null?"":id;this.protocol=protocol==null?"":protocol;}
  }
}
