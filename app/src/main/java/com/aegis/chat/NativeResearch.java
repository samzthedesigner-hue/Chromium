package com.aegis.chat;
import java.net.*;import java.io.*;import java.util.regex.*;import org.json.*;
/** Lightweight app-side web research fallback using public HTML search. */
public final class NativeResearch{
 public static String search(String query)throws Exception{String u="https://html.duckduckgo.com/html/?q="+URLEncoder.encode(query,"UTF-8");URL url=new URL(u);HttpURLConnection c=(HttpURLConnection)url.openConnection();try{c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","Mozilla/5.0 Chromium Android");String html=Store.readStream(c.getInputStream(),500000);Matcher m=Pattern.compile("(?is)<a[^>]+class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>").matcher(html);StringBuilder out=new StringBuilder();int n=0;while(m.find()&&n++<8){String link=m.group(1),title=clean(m.group(2));out.append(n).append(". ").append(title).append("\n").append(link).append("\n");}return out.length()==0?"No search results parsed. Try another query or open a source URL.":out.toString();}finally{c.disconnect();}}
 private static String clean(String x){return x.replaceAll("<[^>]+>","").replace("&amp;","&").replaceAll("\\s+"," ").trim();}
}
