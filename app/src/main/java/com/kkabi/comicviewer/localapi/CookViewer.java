package com.kkabi.comicviewer.localapi;

import android.app.Dialog;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.view.View;
import android.content.Intent;
import android.net.Uri;
import android.net.http.SslError;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.*;
import android.widget.*;

final class CookViewer {
    static void browser(Context c,String entry){
        if(CookLink.episode(entry,ApiSettings.cookOrigin())==null)return;
        try {
            // A web URL belongs to the user's browser, without transferring WebView cookies.
            Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(entry)).addCategory(Intent.CATEGORY_BROWSABLE);
            c.startActivity(Intent.createChooser(intent,"브라우저 선택"));
        } catch(RuntimeException e){Toast.makeText(c,"이 링크를 열 수 있는 브라우저가 없습니다.",Toast.LENGTH_LONG).show();}
    }
    static void open(Context c,String entry){
        Dialog dialog=new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        TextView status=new TextView(c);
        int pad=(int)(12*c.getResources().getDisplayMetrics().density);
        status.setPadding(pad,pad,pad,pad);
        panel.addView(status);
        TextView origin=new TextView(c);
        origin.setPadding(pad,0,pad,pad/2);
        origin.setText("요청 주소: "+CookDiagnostic.safeAddress(entry));
        panel.addView(origin);
        TextView resources=new TextView(c);
        resources.setPadding(pad,0,pad,pad/2);
        panel.addView(resources);
        LinearLayout actions=new LinearLayout(c);
        panel.addView(actions);
        Button copy=new Button(c); copy.setText("진단 복사"); copy.setAllCaps(false); copy.setVisibility(View.GONE); panel.addView(copy);
        Button again=new Button(c), close=new Button(c), browser=new Button(c);
        again.setText("다시 열기"); close.setText("닫기");
        actions.addView(again,new LinearLayout.LayoutParams(0,-2,1));
        browser.setText("브라우저로 열기"); browser.setAllCaps(false);
        actions.addView(browser,new LinearLayout.LayoutParams(0,-2,1.5f));
        browser.setOnClickListener(v->browser(c,entry));
        actions.addView(close,new LinearLayout.LayoutParams(0,-2,1));
        if(FirecrawlUi.enabled(c)){
            Button fallback=new Button(c);fallback.setText("Firecrawl로 열기");fallback.setAllCaps(false);
            panel.addView(fallback);fallback.setOnClickListener(v->FirecrawlUi.launch(c,entry));
        }
        WebView web=new WebView(c);
        panel.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        WebSettings s=web.getSettings();
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkImage(false);s.setLoadsImagesAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSafeBrowsingEnabled(true);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient());
        final class Observer extends WebViewClient {
            String active=entry, page="웹페이지 요청 중", apiProblem=null;
            boolean terminal, visible, closed, leftSite;
            int generation;
            int issue=SafeReport.NONE, errorCode=0, api=-1,total=-1,ok=-1,bad=-1;
            boolean waited=false;
            void visibility(){copy.setVisibility(SafeReport.problem(issue,ok,bad,waited,visible)?View.VISIBLE:View.GONE);}
            long started=android.os.SystemClock.uptimeMillis();
            final Runnable poll=this::sample;
            void paint(String body,String image){
                status.setText("페이지: "+page);
                resources.setText("회차 정보: "+body+"\n본문 이미지: "+image);
                visibility();
            }
            void stop(String detail){terminal=true;page=detail;web.removeCallbacks(poll);paint("확인 못함","확인 못함");}
            boolean applies(WebResourceRequest r){return CookDiagnostic.sameDocument(active,r.getUrl().toString());}
            void sample(){
                if(closed||terminal||!visible)return;
                int token=generation;
                wEval(web, result->{
                    if(closed||terminal||token!=generation)return;
                    waited=android.os.SystemClock.uptimeMillis()-started>=12000;
                    try{
                        org.json.JSONArray a=new org.json.JSONArray(result==null?"null":result);
                        api=a.getInt(0); total=a.getInt(1); ok=a.getInt(2); bad=a.getInt(3); int title=a.getInt(4);
                        if(issue==SafeReport.PROBE)issue=SafeReport.NONE;
                        if(ok>0 && api>=200 && api<400 && (issue==SafeReport.API_HTTP || issue==SafeReport.API_CONNECT || issue==SafeReport.API_SSL)){issue=SafeReport.NONE;errorCode=0;apiProblem=null;}
                        if(issue==SafeReport.NONE && api>=400){issue=SafeReport.API_HTTP;errorCode=api;}
                        String body=apiProblem!=null?apiProblem:api>=400?"조회 HTTP "+api:
                            title!=0||total>0?"회차 화면 확인":api>=200&&api<300?"응답 수신 · 회차 화면 대기":
                            api!=0?"조회 관측 · 응답 상태 미확인":waited?"회차 조회 또는 표시 미감지":"회차 조회 대기";
                        paint(body,CookDiagnostic.imageStatus(total,ok,bad,waited));
                    }catch(org.json.JSONException e){if(waited && issue==SafeReport.NONE)issue=SafeReport.PROBE;paint(apiProblem!=null?apiProblem:"회차 상태 확인 불가","이미지 상태 확인 불가");}
                    web.postDelayed(poll,waited?2100:850);
                });
            }
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame()||CookLink.sameSite(entry,r.getUrl().toString()))return false;
                leftSite=true; issue=SafeReport.REDIRECT; errorCode=0; visibility();
                if(!visible)stop("다른 도메인으로 이동 차단 · 설정한 주소와 비교하세요");
                else {page="웹페이지 표시 · 다른 도메인 이동 차단";status.setText("페이지: "+page);}
                return true;
            }
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){
                generation++;web.removeCallbacks(poll);
                terminal=false;visible=false;leftSite=false;apiProblem=null;active=url; issue=SafeReport.NONE;errorCode=0;api=-1;total=-1;ok=-1;bad=-1;waited=false;visibility();
                started=android.os.SystemClock.uptimeMillis();
                if(!CookLink.sameSite(entry,url)){issue=SafeReport.REDIRECT;w.stopLoading();stop("다른 도메인으로 이동 차단 · 설정한 주소와 비교하세요");return;}
                origin.setText("실제 주소: "+CookDiagnostic.safeAddress(url));
                page="웹페이지 요청 중";paint("대기","대기");
            }
            private void display(String url){
                if(!closed&&!terminal&&!visible&&CookDiagnostic.sameDocument(active,url)&&CookLink.sameSite(entry,url)){
                    visible=true;page=leftSite?"웹페이지 표시 · 다른 도메인 이동 차단":"웹페이지 표시";paint("회차 조회 확인 중","확인 중");sample();
                }
            }
            @Override public void onPageCommitVisible(WebView w,String url){display(url);}
            @Override public void onPageFinished(WebView w,String url){display(url);}
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse response){
                int code=response.getStatusCode();
                if(r.isForMainFrame()&&applies(r)){issue=SafeReport.HTTP;errorCode=code;stop("웹페이지 HTTP "+code);}
                else if(!r.isForMainFrame()&&CookDiagnostic.episodeApi(active,r.getUrl().toString())){issue=SafeReport.API_HTTP;errorCode=code;apiProblem="조회 HTTP "+code;visibility();}
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError error){
                int code=error.getErrorCode();
                if(r.isForMainFrame()&&applies(r)){issue=SafeReport.CONNECT;errorCode=code;stop("웹페이지 연결 실패 ("+code+") · 주소와 네트워크를 확인하세요");}
                else if(!r.isForMainFrame()&&CookDiagnostic.episodeApi(active,r.getUrl().toString())){issue=SafeReport.API_CONNECT;errorCode=code;apiProblem="회차 조회 연결 실패 ("+code+")";visibility();}
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                dialog.dismiss();Toast.makeText(c,"웹 화면이 닫혔습니다. 다시 열어 주세요.",Toast.LENGTH_LONG).show();return true;
            }
            @Override public void onReceivedSslError(WebView w,SslErrorHandler handler,SslError error){
                handler.cancel();
                if(CookDiagnostic.sameDocument(active,error.getUrl())){issue=SafeReport.SSL;errorCode=0;stop("웹페이지 보안 인증서 오류 · 주소와 기기 시간을 확인하세요");}
                else if(CookDiagnostic.episodeApi(active,error.getUrl())){issue=SafeReport.API_SSL;errorCode=0;apiProblem="회차 조회 보안 인증서 오류";visibility();}
            }
        }
        Observer observer=new Observer();
        web.setWebViewClient(observer);
        copy.setOnClickListener(v->{
            if(!SafeReport.problem(observer.issue,observer.ok,observer.bad,observer.waited,observer.visible))return;
            int reason=observer.issue;
            if(reason==SafeReport.NONE && observer.ok==0 && observer.waited)reason=SafeReport.NO_IMAGE;
            else if(reason==SafeReport.NONE && observer.bad>0)reason=SafeReport.IMAGE_ERROR;
            boolean keyFile=new java.io.File(c.getNoBackupFilesDir(),"firecrawl.bin").isFile();
            String text=SafeReport.reportForAndroid(ApiSettings.cookOrigin(),observer.errorCode,observer.api,observer.total,observer.ok,observer.bad,reason,s.getJavaScriptEnabled(),s.getDomStorageEnabled(),keyFile,android.os.Build.VERSION.SDK_INT);
            try { ClipboardManager cm=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE); if(cm==null)throw new IllegalStateException(); cm.setPrimaryClip(ClipData.newPlainText("클릭뷰어 진단",text)); Toast.makeText(c,"진단 정보를 복사했습니다. 내용을 확인한 뒤 공유하세요.",Toast.LENGTH_LONG).show(); }
            catch(RuntimeException e){Toast.makeText(c,"진단 정보를 복사하지 못했습니다.",Toast.LENGTH_SHORT).show();}
        });
        again.setOnClickListener(v->web.loadUrl(entry));
        close.setOnClickListener(v->dialog.dismiss());
        dialog.setOnDismissListener(x->{
            observer.closed=true;web.removeCallbacks(observer.poll);
            if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);
            web.destroy();
        });
        dialog.setContentView(panel);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null)window.setLayout(-1,-1);
        web.loadUrl(entry);
    }
    private static void wEval(WebView web,ValueCallback<String> callback){web.evaluateJavascript(CookDiagnostic.PROBE,callback);}
}
