package com.kkabi.comicviewer.localapi;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class FirecrawlCore {
 static final String ENDPOINT="https://api.firecrawl.dev/v2/scrape";
 enum Error { NONE, MISSING_KEY, BAD_KEY, REJECTED, LIMIT, NETWORK, EMPTY, RESPONSE }
 static final class Reply { final Error error; final List<String> images; Reply(Error e,List<String> i){error=e;images=i;} }
 interface Transport { Response post(String url,String auth,String body) throws IOException; }
 static final class Response { final int code; final String body; Response(int c,String b){code=c;body=b;} }
 static boolean validKey(String key){return key!=null && key.matches("[A-Za-z0-9_-]{8,256}");}
 static JSONObject request(String url) throws JSONException { JSONObject body=new JSONObject();body.put("url",url);body.put("formats",new JSONArray().put("html").put("images"));return body; }
 static Reply scrape(String key,String url,Transport transport){
   if(key==null||key.trim().isEmpty())return new Reply(Error.MISSING_KEY,Collections.emptyList());
   if(!validKey(key))return new Reply(Error.BAD_KEY,Collections.emptyList());
   try{
    Response r=transport.post(ENDPOINT,"Bearer "+key,request(url).toString());
    if(r.code==401||r.code==403)return new Reply(Error.REJECTED,Collections.emptyList());
    if(r.code==402||r.code==429)return new Reply(Error.LIMIT,Collections.emptyList());
    if(r.code<200||r.code>=300)return new Reply(Error.RESPONSE,Collections.emptyList());
    JSONObject root=new JSONObject(r.body); if(!root.optBoolean("success",false))return new Reply(Error.RESPONSE,Collections.emptyList());
    JSONObject data=root.optJSONObject("data"); if(data==null)return new Reply(Error.RESPONSE,Collections.emptyList());
    List<String> result=extract(data,url); return new Reply(result.isEmpty()?Error.EMPTY:Error.NONE,result);
   }catch(IOException e){return new Reply(Error.NETWORK,Collections.emptyList());}
    catch(JSONException|RuntimeException e){return new Reply(Error.RESPONSE,Collections.emptyList());}
 }
 static boolean unwanted(String s){return s!=null && s.toLowerCase(Locale.ROOT).matches(".*(logo|icon|avatar|comment|banner|advert|doubleclick|tracking|pixel|sprite|profile|favicon).*?");}
 static String safeUrl(String raw,String base){
  try {if(raw==null||raw.length()>4096)return null; URI u=new URI(base).resolve(raw.trim()); if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getPort()!=-1||u.getFragment()!=null||u.getHost().equalsIgnoreCase("localhost")||u.getHost().endsWith(".local"))return null;Origin.normalize("https://"+u.getHost());return u.toASCIIString();}catch(Exception e){return null;}
 }
 static void add(Set<String> out,String raw,String base){String s=safeUrl(raw,base);if(s!=null&&!unwanted(s))out.add(s);}
 static List<String> extract(JSONObject data,String base){
  LinkedHashSet<String> images=new LinkedHashSet<>(); String html=data.optString("html","");
  if(!html.isEmpty()){
   Document doc=Jsoup.parse(html,base);doc.select("nav, header, footer, aside, [class*=comment], [id*=comment], [class*=advert], [class*=banner]").remove();
   for(Element img:doc.select("img")){
    if(images.size()>=1000)break;
    if(unwanted(img.className())||unwanted(img.id())||unwanted(img.attr("alt")))continue;
    int w=dimension(img.attr("width")),h=dimension(img.attr("height")); if((w>0&&w<200)||(h>0&&h<200))continue;
    String src=img.attr("data-src");if(src.isEmpty())src=img.attr("data-original");if(src.isEmpty())src=img.attr("src"); add(images,src,base);
   }
  }
  // Structured image list is used only when HTML has no candidate: avoid mixing page logos with ordered chapter images.
  if(images.isEmpty()){ JSONArray a=data.optJSONArray("images");if(a!=null)for(int i=0;i<a.length()&&i<1000;i++) add(images,a.optString(i,null),base); }
  return new ArrayList<>(images);
 }
 static int dimension(String x){try{return Integer.parseInt(x.replaceAll("[^0-9]",""));}catch(Exception e){return 0;}}
 static final Transport HTTPS=(url,auth,body)->{
   HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000);c.setReadTimeout(90000); c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Authorization",auth);c.setRequestProperty("Content-Type","application/json");
   try{try(OutputStream out=c.getOutputStream()){out.write(body.getBytes(StandardCharsets.UTF_8));}int status=c.getResponseCode();InputStream stream=status>=400?c.getErrorStream():c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream();if(stream!=null)try(InputStream in=stream){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>10*1024*1024)throw new IOException("response too large");out.write(b,0,n);}}return new Response(status,new String(out.toByteArray(),StandardCharsets.UTF_8));}finally{c.disconnect();}
 };
}
