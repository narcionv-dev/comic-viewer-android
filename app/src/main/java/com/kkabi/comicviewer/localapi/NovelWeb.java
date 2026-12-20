package com.kkabi.comicviewer.localapi;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.net.http.SslError;
import android.os.Build;
import android.text.InputType;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.*;
import android.widget.*;

final class NovelWeb {
    static void addRow(Context c,LinearLayout list){
        Button b=new Button(c);
        b.setText("소설 회차 웹으로 열기");
        b.setAllCaps(false);
        list.addView(b);
        b.setOnClickListener(v->prompt(c));
    }
    static void prompt(Context c){
        EditText field=new EditText(c);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        field.setHint("https://…/novel/작품번호/회차번호");
        field.setContentDescription("소설 회차 링크");
        AlertDialog picker=new AlertDialog.Builder(c)
            .setTitle("소설 회차 웹으로 열기")
            .setMessage("회차 링크 전체를 붙여넣으세요. 기존 회차 API 주소는 바뀌지 않습니다.")
            .setView(field).setNegativeButton("취소",null).setPositiveButton("열기",null).create();
        picker.setOnShowListener(l->picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String entry=NovelLink.episode(field.getText().toString());
            if(entry==null){field.setError("HTTPS 소설 회차 링크를 입력하세요.");return;}
            picker.dismiss();
            try { open(c,entry); }
            catch(RuntimeException ex){Toast.makeText(c,"이 기기에서 웹 화면을 열지 못했습니다.",Toast.LENGTH_LONG).show();}
        }));
        picker.show();
    }
    private static void open(Context c,String entry){
        open(c,entry,NovelLink::sameSite,false);
    }
    interface SiteCheck { boolean allows(String entry,String next); }
    static void open(Context c,String entry,SiteCheck site,boolean cook){
        Dialog dialog=new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        TextView status=new TextView(c);
        int pad=(int)(12*c.getResources().getDisplayMetrics().density);
        status.setPadding(pad,pad,pad,pad);
        panel.addView(status);
        LinearLayout actions=new LinearLayout(c);
        panel.addView(actions);
        Button again=new Button(c), close=new Button(c);
        again.setText("다시 열기"); close.setText("닫기");
        actions.addView(again,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(close,new LinearLayout.LayoutParams(0,-2,1));
        WebView web=new WebView(c);
        panel.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        WebSettings s=web.getSettings();
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        if(cook){s.setBlockNetworkImage(false);s.setLoadsImagesAutomatically(true);}
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSafeBrowsingEnabled(true);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        final boolean[] blocked={false};
        web.setWebViewClient(new WebViewClient(){
            private void message(String str){blocked[0]=true;status.setText(str);}
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame()) return false;
                if(site.allows(entry,r.getUrl().toString()))return false;
                message("다른 사이트로 이동하지 않았습니다. 새 회차 링크가 있으면 주소 입력창에서 여세요.");
                return true;
            }
            @Override public void onPageStarted(WebView w,String url,android.graphics.Bitmap icon){
                blocked[0]=false;
                if(!site.allows(entry,url)){w.stopLoading();message("다른 사이트로 이동하지 않았습니다.");return;}
                status.setText("웹페이지를 불러오는 중입니다.");
            }
            @Override public void onPageFinished(WebView w,String url){
                if(!blocked[0]&&site.allows(entry,url))status.setText(cook
                    ? "쿡마나 웹 보기 · 이미지가 늦게 뜨면 잠시 기다리거나 아래로 스크롤하세요."
                    : "웹에서 보기 · 회차 표시 여부는 아래 화면에서 확인하세요.");
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse response){
                if(r.isForMainFrame())message("사이트에서 HTTP "+response.getStatusCode()+" 응답을 보냈습니다.");
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError error){
                if(r.isForMainFrame())message("웹페이지에 연결하지 못했습니다.");
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                if(!cook)return super.onRenderProcessGone(w,detail);
                dialog.dismiss();
                Toast.makeText(c,"웹 화면이 닫혔습니다. 다시 열어 주세요.",Toast.LENGTH_LONG).show();
                return true;
            }
            @Override public void onReceivedSslError(WebView w,SslErrorHandler handler,SslError error){
                handler.cancel();message("사이트의 보안 인증서를 확인할 수 없어 중단했습니다.");
            }
        });
        again.setOnClickListener(v->web.loadUrl(entry));
        close.setOnClickListener(v->dialog.dismiss());
        dialog.setOnDismissListener(x->{
            if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);
            web.destroy();
        });
        dialog.setContentView(panel);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null)window.setLayout(-1,-1);
        web.loadUrl(entry);
    }
}
