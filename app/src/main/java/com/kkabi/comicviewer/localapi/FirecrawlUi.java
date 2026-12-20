package com.kkabi.comicviewer.localapi;
import android.app.*;
import android.content.*;
import android.security.keystore.*;
import android.text.InputType;
import android.view.Window;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;

final class FirecrawlUi {
 private static final String ALIAS="clickviewer_firecrawl_key_v1", FILE="firecrawl.bin", PREF="firecrawl_options";
 static boolean enabled(Context c){return c.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean("enabled",false);}
 static void setEnabled(Context c,boolean on){c.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putBoolean("enabled",on).apply();}
 static boolean hasKey(Context c){return file(c).exists();}
 static boolean deleteKey(Context c){java.io.File f=file(c);return !f.exists()||f.delete();}
 static void addSettings(Context c,LinearLayout list){
  Switch use=new Switch(c);use.setText("Firecrawl로 열기 사용");use.setChecked(enabled(c));
  use.setOnCheckedChangeListener((v,on)->c.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putBoolean("enabled",on).apply());list.addView(use);
  Button b=new Button(c);b.setText("Firecrawl API 키 설정");b.setAllCaps(false);list.addView(b);b.setOnClickListener(v->editKey(c));
 }
 private static java.io.File file(Context c){return new java.io.File(c.getNoBackupFilesDir(),FILE);}
 private static javax.crypto.SecretKey secret() throws Exception {
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  if(!store.containsAlias(ALIAS)){KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());gen.generateKey();}
  return (javax.crypto.SecretKey)store.getKey(ALIAS,null);
 }
 static boolean saveKey(Context c,String key){try{
  if(!FirecrawlCore.validKey(key))return false; Cipher cp=Cipher.getInstance("AES/GCM/NoPadding");cp.init(Cipher.ENCRYPT_MODE,secret());byte[] iv=cp.getIV(), enc=cp.doFinal(key.getBytes(StandardCharsets.UTF_8));
  java.io.File tmp=new java.io.File(c.getNoBackupFilesDir(),FILE+".tmp");try(FileOutputStream out=new FileOutputStream(tmp)){out.write(iv.length);out.write(iv);out.write(enc);out.getFD().sync();}return tmp.renameTo(file(c));
 }catch(Exception e){return false;}}
 static String readKey(Context c){try{
  if(!file(c).exists())return "";byte[] all;try(FileInputStream in=new FileInputStream(file(c));ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[1024];int n;while((n=in.read(b))!=-1){if(out.size()+n>4096)return "";out.write(b,0,n);}all=out.toByteArray();}
  int size=all[0]&255;if(size!=12||all.length<1+size+16)return "";Cipher cp=Cipher.getInstance("AES/GCM/NoPadding");cp.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,all,1,size));return new String(cp.doFinal(all,1+size,all.length-1-size),StandardCharsets.UTF_8);
 }catch(Exception e){return "";}}
 private static void editKey(Context c){
  EditText input=new EditText(c);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);input.setHint("새 API 키 입력");input.setSaveEnabled(false);input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
  AlertDialog d=new AlertDialog.Builder(c).setTitle("Firecrawl API 키").setMessage("키는 기기에 암호화해 보관합니다. 기존 키는 표시하지 않습니다. 쿡마나 회차 주소가 Firecrawl에 전달되며 이용량이 발생할 수 있습니다.").setView(input).setPositiveButton("저장",null).setNeutralButton("키 삭제",null).setNegativeButton("취소",null).create();
  d.setOnShowListener(x->{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String k=input.getText().toString().trim();if(!FirecrawlCore.validKey(k)){input.setError("키 형식을 확인하세요.");return;}if(!saveKey(c,k)){input.setError("키를 저장하지 못했습니다.");return;} input.setText("");d.dismiss();Toast.makeText(c,"키를 저장했습니다.",Toast.LENGTH_SHORT).show();});d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{if(file(c).exists()&&!file(c).delete()){input.setError("키 삭제에 실패했습니다.");return;}input.setText("");d.dismiss();});});d.show();
 }
 static void launch(Context c,String entry){
  String url=CookLink.episode(entry,ApiSettings.cookOrigin()); if(url==null){message(c,"쿡마나 회차 주소를 확인하세요.");return;}
  String key=readKey(c);if(key.isEmpty()){message(c,"Firecrawl API 키를 먼저 설정해 주세요.");return;} if(!FirecrawlCore.validKey(key)){message(c,"Firecrawl API 키 형식을 확인하세요.");return;}
  Dialog dialog=new Dialog(c);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);LinearLayout p=new LinearLayout(c);p.setOrientation(LinearLayout.VERTICAL);TextView status=new TextView(c);status.setPadding(18,18,18,18);status.setText("Firecrawl에서 회차 확인 중 · 이용량이 발생할 수 있습니다.");p.addView(status);Button close=new Button(c);close.setText("닫기");p.addView(close);WebView web=new WebView(c);p.addView(web,new LinearLayout.LayoutParams(-1,0,1));dialog.setContentView(p);dialog.getWindow().setLayout(-1,-1);close.setOnClickListener(v->dialog.dismiss());dialog.setOnDismissListener(v->{web.stopLoading();web.destroy();});dialog.show();dialog.getWindow().setLayout(-1,-1);
  new Thread(()->{FirecrawlCore.Reply r=FirecrawlCore.scrape(key,url,FirecrawlCore.HTTPS);new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{if(!dialog.isShowing())return;if(r.error!=FirecrawlCore.Error.NONE){status.setText(errorText(r.error));return;}render(web,status,r.images);});}).start();
 }
 private static String errorText(FirecrawlCore.Error e){switch(e){case MISSING_KEY:return "API 키를 먼저 설정해 주세요.";case BAD_KEY:return "API 키 형식을 확인하세요.";case REJECTED:return "인증 또는 접근 거부(401/403). 키와 서비스 권한을 확인하세요.";case LIMIT:return "사용량 한도 또는 요청 제한(402/429). Firecrawl 계정을 확인하세요.";case NETWORK:return "네트워크 연결에 실패했습니다.";case EMPTY:return "본문 이미지 후보를 찾지 못했습니다.";default:return "Firecrawl 응답을 처리하지 못했습니다.";}}
 private static void message(Context c,String s){new AlertDialog.Builder(c).setMessage(s).setPositiveButton("확인",null).show();}
 private static void render(WebView web,TextView status,java.util.List<String> urls){
  WebSettings s=web.getSettings();s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setJavaScriptEnabled(true);s.setDomStorageEnabled(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setJavaScriptCanOpenWindowsAutomatically(false);
  web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}});
  String arr=new JSONArray(urls).toString().replace("<","\\u003c").replace(">","\\u003e").replace("&","\\u0026");
  String page="<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src https:; script-src 'unsafe-inline'; style-src 'unsafe-inline'\"><style>body{background:#111;margin:0}img{width:100%;height:auto;display:none}</style></head><body><script>var total=0,done=0,failed=0;var urls="+arr+";urls.forEach(function(u){var i=new Image();i.onload=function(){done++;if(i.naturalWidth>=200&&i.naturalHeight>=200){i.style.display='block';total++}};i.onerror=function(){done++;failed++};i.src=u;document.body.appendChild(i)});</script></body></html>";
  status.setText("이미지 후보를 불러오는 중입니다. 실제 이미지가 확인되면 표시합니다.");web.loadDataWithBaseURL(null,page,"text/html","UTF-8",null);
  final long start=android.os.SystemClock.uptimeMillis(); final Runnable[] poll=new Runnable[1];poll[0]=()->{if(!web.isAttachedToWindow())return;web.evaluateJavascript("[total,done,failed,urls.length]",value->{try{JSONArray a=new JSONArray(value);int found=a.getInt(0),done=a.getInt(1),all=a.getInt(3);status.setText(found>0?"표시된 이미지 "+found+"장 · 확인 "+done+"/"+all:done>=all?"표시 가능한 본문 이미지를 찾지 못했습니다.":"이미지 확인 중 "+done+"/"+all);if(done<all&&android.os.SystemClock.uptimeMillis()-start<60000)web.postDelayed(poll[0],1000);else if(done<all)status.append(" · 일부 응답 지연");}catch(Exception ignored){status.setText("이미지 표시 상태를 확인하지 못했습니다.");}});};web.postDelayed(poll[0],1000);
 }
}
