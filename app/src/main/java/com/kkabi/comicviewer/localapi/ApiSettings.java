package com.kkabi.comicviewer.localapi;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.compose.runtime.Composable;
import androidx.compose.runtime.Composer;
import androidx.compose.ui.viewinterop.AndroidView_androidKt;
import kotlin.jvm.functions.Function1;

public final class ApiSettings {
    enum Target {
        SITE("novel_site_origin",NovelSite.DEFAULT,"소설 사이트 주소"),
        NOVEL("episode_api_origin",Origin.DEFAULT,"소설 회차 API 주소"),
        COOK("comic_cook_page_origin",ComicRoute.COOK,"만화 · 쿡마나 주소"),
        K("comic_k_page_origin",ComicRoute.K,"만화 · K만화 주소");
        final String key,base,label;
        volatile String origin;
        Target(String key,String base,String label){this.key=key;this.base=base;this.label=label;this.origin=base;}
    }
    private static final java.util.concurrent.atomic.AtomicLong ORIGIN_REVISION=new java.util.concurrent.atomic.AtomicLong(0);
    public static void init(Context c){
        CookTap.bind(c);
        for(Target t:Target.values()){
            try{t.origin=Origin.normalize(prefs(c).getString(t.key,t.base));}
            catch(RuntimeException ignored){t.origin=t.base;}
        }
        ORIGIN_REVISION.incrementAndGet();
    }
    /** 주소 4개가 바뀔 때마다 1씩 증가한다(파서·큐의 config.js 캐시·도메인 변경 감지용, 읽기 전용). */
    public static long originRevision(){return ORIGIN_REVISION.get();}
    /** 설정된 공통 parser source가 바뀌면 기존 origin별 config.js 캐시도 무효화한다. */
    public static void configuredSourcesChanged(){ORIGIN_REVISION.incrementAndGet();}
    /** 사용자가 입력한 HTTPS origin만 허용하고 경로·query·fragment·user info는 거부한다. */
    public static String normalizeConfiguredSourceBaseUrl(String raw){
        if(raw==null)throw new IllegalArgumentException("empty source URL");
        String value=raw.trim();
        if(value.isEmpty()||value.length()>512)throw new IllegalArgumentException("invalid source URL");
        final java.net.URI uri;
        try{uri=new java.net.URI(value);}catch(java.net.URISyntaxException e){throw new IllegalArgumentException("invalid source URL");}
        String host=uri.getHost();
        int port=uri.getPort();
        if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||host.isEmpty()||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||(!"".equals(uri.getRawPath())&&!"/".equals(uri.getRawPath()))||port==0||port>65535||port< -1){
            throw new IllegalArgumentException("invalid source URL");
        }
        String authority=uri.getRawAuthority();
        if(authority==null||authority.isEmpty())throw new IllegalArgumentException("invalid source URL");
        return "https://"+authority.toLowerCase(java.util.Locale.ROOT);
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("kkabi_api_settings_v1",Context.MODE_PRIVATE);}
    public static String novelReferer(){return Target.SITE.origin+"/";}
    public static String novelWorkBase(){return Target.SITE.origin+"/api/works/";}
    public static String novelChapterBase(){return Target.SITE.origin+"/novel/";}
    public static String novelLinkHint(){return "소설 회차 주소를 넣어 주세요. 예: "+novelChapterBase()+"48744/2383168";}
    public static boolean isNovelSiteHost(String host){return NovelSite.matches(Target.SITE.origin,host);}
    public static String episodeBase(){return Target.NOVEL.origin+Origin.PATH;}
    public static String comicPageUrl(String original){return ComicRoute.pageUrl(original,Target.COOK.origin,Target.K.origin);}
    /** P1 파서가 호출 시점에 읽는 설정 주소(하드코딩 금지). */
    public static String cookOrigin(){return Target.COOK.origin;}
    public static String kmanaOrigin(){return Target.K.origin;}
    public static String marumaruOrigin(){return Target.SITE.origin;}
    private static final Function1<Context,LinearLayout> FACTORY=new Function1<Context,LinearLayout>(){
        @Override public LinearLayout invoke(Context c){
            LinearLayout list=new LinearLayout(c);
            list.setOrientation(LinearLayout.VERTICAL);
            for(Target t:Target.values())addButton(c,list,t);
            NovelWeb.addRow(c,list);
            CookWeb.addRow(c,list);
            addAddressBackup(c,list);
            FirecrawlUi.addSettings(c,list);
            return list;
        }
    };
    private static final String BACKUP_HEADER="클릭뷰어 주소 설정 v1";
    static String exportAddresses(){
        StringBuilder b=new StringBuilder(BACKUP_HEADER);
        for(Target t:Target.values())b.append("\n").append(t.key).append("=").append(t.origin);
        return b.toString();
    }
    static boolean importAddresses(Context c,String raw){
        if(raw==null||raw.length()>2000)return false;
        try{
            String[] lines=raw.trim().split("\\r?\\n",-1);
            if(lines.length!=Target.values().length+1||!lines[0].equals(BACKUP_HEADER))return false;
            java.util.EnumMap<Target,String> incoming=new java.util.EnumMap<>(Target.class);
            for(int i=1;i<lines.length;i++){
                int e=lines[i].indexOf('=');if(e<=0)return false;
                Target found=null;
                for(Target t:Target.values())if(t.key.equals(lines[i].substring(0,e)))found=t;
                if(found==null||incoming.containsKey(found))return false;
                incoming.put(found,Origin.normalize(lines[i].substring(e+1)));
            }
            if(incoming.size()!=Target.values().length || incoming.get(Target.COOK).equals(incoming.get(Target.K)) || incoming.get(Target.COOK).equals(ComicRoute.K) || incoming.get(Target.K).equals(ComicRoute.COOK))return false;
            SharedPreferences.Editor ed=prefs(c).edit();
            for(Target t:Target.values()){
                String v=incoming.get(t);
                if(!v.equals(t.origin))ed.putString("previous_"+t.key,t.origin);
                if(v.equals(t.base))ed.remove(t.key);else ed.putString(t.key,v);
            }
            if(!ed.commit())return false;
            boolean changed=false;
            for(Target t:Target.values()){
                if(!incoming.get(t).equals(t.origin))changed=true;
                t.origin=incoming.get(t);
            }
            if(changed)ORIGIN_REVISION.incrementAndGet();
            return true;
        }catch(RuntimeException e){return false;}
    }
    private static void addAddressBackup(Context c,LinearLayout list){
        Button export=new Button(c); export.setText("주소 설정 백업 보기");export.setAllCaps(false);
        export.setOnClickListener(v->{
            TextView content=new TextView(c); content.setPadding(dp(c,20),dp(c,12),dp(c,20),dp(c,12));
            content.setText("아래 주소 설정을 길게 눌러 복사해 안전한 곳에 보관하세요. 즐겨찾기·기록·다운로드는 포함되지 않습니다.\n\n"+exportAddresses());
            content.setTextIsSelectable(true);
            new AlertDialog.Builder(c).setTitle("주소 설정 백업").setView(content).setPositiveButton("닫기",null).show();
        });
        list.addView(export);
        Button restore=new Button(c);restore.setText("주소 설정 백업에서 복원");restore.setAllCaps(false);
        restore.setOnClickListener(v->{
            LinearLayout panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(c,20),dp(c,8),dp(c,20),dp(c,4));
            TextView note=new TextView(c);note.setText("주소 4개만 바뀝니다. 즐겨찾기·기록·다운로드는 복원되지 않습니다. 신뢰하는 백업만 붙여 넣으세요.");panel.addView(note);
            EditText input=new EditText(c);input.setMinLines(5);input.setHint("클릭뷰어 주소 설정 v1부터 전체 붙여넣기");panel.addView(input);
            AlertDialog d=new AlertDialog.Builder(c).setTitle("주소 설정 복원").setView(panel).setNegativeButton("취소",null).setPositiveButton("복원",null).create();
            d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
                if(!importAddresses(c,input.getText().toString())){input.setError("주소 백업 형식과 HTTPS 주소를 확인하세요. 기존 설정은 유지됩니다.");return;}
                d.dismiss();Toast.makeText(c,"주소 설정을 복원했습니다. 다음 요청부터 적용됩니다.",Toast.LENGTH_LONG).show();
            }));d.show();
        });list.addView(restore);
    }
    private static void addButton(Context c,LinearLayout list,Target target){
        Button button=new Button(c);
        button.setText(target.label+" 변경"); button.setAllCaps(false);
        button.setMinHeight(dp(c,48)); button.setOnClickListener(v->edit(c,target));
        list.addView(button);
    }
    @Composable
    public static void row(Composer c){AndroidView_androidKt.AndroidView(FACTORY,null,null,c,0,6);}
    /** Kotlin Compose 래퍼(AndroidView)가 같은 설정 뷰를 만들 때 쓴다. */
    public static LinearLayout createView(Context c){return FACTORY.invoke(c);}

    // ---- Material 3 Compose UI(ApiSettingsSection)가 읽고 쓰는 최소 공개 헬퍼. 기존 시그니처·동작은 바꾸지 않는다. ----
    public static int targetCount(){return Target.values().length;}
    public static String targetKey(int i){return Target.values()[i].key;}
    public static String targetLabel(int i){return Target.values()[i].label;}
    public static String targetBase(int i){return Target.values()[i].base;}
    public static String targetOrigin(int i){return Target.values()[i].origin;}
    public static String[] targetOrigins(){
        Target[] all=Target.values(); String[] out=new String[all.length];
        for(int i=0;i<all.length;i++)out[i]=all[i].origin;
        return out;
    }
    public static boolean isComicTarget(int i){
        Target t=Target.values()[i]; return t==Target.COOK||t==Target.K;
    }
    public static String targetGuide(int i){
        Target t=Target.values()[i];
        boolean comic=t==Target.COOK||t==Target.K;
        return t==Target.SITE?"작품 정보·회차 목록과 링크에 적용됩니다. 본문을 받는 회차 API는 별도입니다. 같은 API 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요."
            :comic?"이 만화 사이트의 회차·작품 링크에만 적용됩니다. 같은 링크 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요."
            :"회차 본문을 가져오는 서버 주소입니다. 소설 사이트 주소와 다릅니다. 새 서버에 회차 ID가 전달되므로 신뢰하는 주소만 입력하세요.";
    }
    public static String previousOrigin(Context c,int i){return previous(c,Target.values()[i]);}
    /** 주소를 검증·정규화한다. 잘못된 값이면 IllegalArgumentException. */
    public static String normalizeTargetOrigin(int i,String raw){return Origin.normalize(raw);}
    /** 정규화된 주소가 다른 만화 사이트와 회차 링크 형식이 겹치는지 확인한다. */
    public static boolean isComicConflict(int i,String normalized){
        Target t=Target.values()[i];
        return (t==Target.COOK&&normalized.equals(ComicRoute.K))||(t==Target.K&&normalized.equals(ComicRoute.COOK));
    }
    public static boolean saveTargetOrigin(Context c,int i,String next){return store(c,Target.values()[i],next);}
    public static String backupText(){return exportAddresses();}
    public static boolean restoreBackup(Context c,String raw){return importAddresses(c,raw);}
    public static String novelEntry(String raw){return NovelLink.episode(raw);}
    public static String cookEntry(String raw){return CookLink.episode(raw,cookOrigin());}
    public static String cookEntryHint(){return cookOrigin()+"/detail/회차번호";}
    public static void openNovelEntry(Context c,String entry){
        try{NovelWeb.open(c,entry);}
        catch(RuntimeException ex){Toast.makeText(c,"이 기기에서 웹 화면을 열지 못했습니다.",Toast.LENGTH_LONG).show();}
    }
    public static void openCookEntry(Context c,String entry){CookWeb.open(c,entry);}
    public static boolean firecrawlEnabled(Context c){return FirecrawlUi.enabled(c);}
    public static void setFirecrawlEnabled(Context c,boolean on){FirecrawlUi.setEnabled(c,on);}
    public static boolean firecrawlHasKey(Context c){return FirecrawlUi.hasKey(c);}
    public static boolean validFirecrawlKey(String key){return FirecrawlCore.validKey(key);}
    public static boolean saveFirecrawlKey(Context c,String key){return FirecrawlUi.saveKey(c,key);}
    public static boolean deleteFirecrawlKey(Context c){return FirecrawlUi.deleteKey(c);}
    // ---- P0-3 Firecrawl 외부 전송 사전 고지·동의(Compose UI가 읽고 쓰는 최소 공개 헬퍼) ----
    public static boolean firecrawlConsent(Context c){return FirecrawlUi.consented(c);}
    public static void grantFirecrawlConsent(Context c){FirecrawlUi.grantConsent(c);}
    public static void revokeFirecrawlConsent(Context c){FirecrawlUi.revokeConsent(c);}
    public static String firecrawlNoticeTitle(){return FirecrawlConsent.NOTICE_TITLE;}
    public static String firecrawlNoticeMessage(){return FirecrawlConsent.NOTICE_MESSAGE;}
    public static String firecrawlNoticeConfirm(){return FirecrawlConsent.CONFIRM;}
    public static String firecrawlNoticeCancel(){return FirecrawlConsent.CANCEL;}
    public static String firecrawlNoticeReviewButton(){return FirecrawlConsent.REVIEW_BUTTON;}
    public static String firecrawlNoticeRevoke(){return FirecrawlConsent.REVOKE;}
    public static String firecrawlNoticeClose(){return FirecrawlConsent.CLOSE;}
    public static String firecrawlConsentOnLabel(){return FirecrawlConsent.CONSENT_ON;}
    public static String firecrawlConsentOffLabel(){return FirecrawlConsent.CONSENT_OFF;}
    public static String firecrawlConsentStatusPrefix(){return FirecrawlConsent.CONSENT_STATUS_PREFIX;}
    private static int dp(Context c,int value){return (int)(value*c.getResources().getDisplayMetrics().density+0.5f);}
    private static void edit(Context c,Target target){
        boolean comic=target==Target.COOK||target==Target.K;
        String label=target.label;
        LinearLayout panel=new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(c,24),dp(c,8),dp(c,24),dp(c,4));
        TextView title=new TextView(c);
        title.setText(target==Target.SITE?"작품 정보·회차 목록과 링크에 적용됩니다. 본문을 받는 회차 API는 별도입니다. 같은 API 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요.":comic?"이 만화 사이트의 회차·작품 링크에만 적용됩니다. 같은 링크 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요.":"회차 본문을 가져오는 서버 주소입니다. 소설 사이트 주소와 다릅니다. 새 서버에 회차 ID가 전달되므로 신뢰하는 주소만 입력하세요."); panel.addView(title);
        EditText field=new EditText(c);
        field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        field.setHint(target.base); field.setContentDescription(label);
        field.setText(target.origin); field.setSelectAllOnFocus(true); panel.addView(field);
        String prior=previous(c,target);
        if(prior!=null){
            Button undo=new Button(c);
            undo.setText("이전 주소 불러오기"); undo.setAllCaps(false);
            undo.setOnClickListener(v->{field.setText(prior);field.setSelection(field.length());});
            panel.addView(undo);
        }
        TextView safety=new TextView(c);
        safety.setText("이전 주소 불러오기 후 저장하면 적용됩니다. 즐겨찾기나 다운로드 백업 기능은 아닙니다.");
        panel.addView(safety);
        AlertDialog dialog=new AlertDialog.Builder(c).setTitle(label).setView(panel)
            .setNegativeButton("취소",null).setNeutralButton("기본값 복원",null).setPositiveButton("저장",null).create();
        dialog.setOnShowListener(x->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                final String next;
                try{next=Origin.normalize(field.getText().toString());}
                catch(IllegalArgumentException e){field.setError("경로나 포트 없이 HTTPS 도메인을 입력하세요.");return;}
                apply(c,dialog,field,target,next);
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->apply(c,dialog,field,target,target.base));
        });
        dialog.show();
    }
    static String previous(Context c,Target target){
        try {
            String p=prefs(c).getString("previous_"+target.key,null);
            return p==null?null:Origin.normalize(p);
        } catch(RuntimeException e){return null;}
    }
    static boolean store(Context c,Target target,String next){
        try{
            next=Origin.normalize(next);
            if((target==Target.COOK && next.equals(ComicRoute.K)) || (target==Target.K && next.equals(ComicRoute.COOK)))return false;
            SharedPreferences.Editor editor=prefs(c).edit();
            if(!next.equals(target.origin)) editor.putString("previous_"+target.key,target.origin);
            if(target.base.equals(next))editor.remove(target.key);else editor.putString(target.key,next);
            if(!editor.commit())return false;
            if(!next.equals(target.origin)){
                target.origin=next;
                ORIGIN_REVISION.incrementAndGet();
            }
            return true;
        }catch(RuntimeException e){return false;}
    }
    private static void apply(Context c,AlertDialog dialog,EditText field,Target target,String next){
        if((target==Target.COOK && next.equals(ComicRoute.K)) || (target==Target.K && next.equals(ComicRoute.COOK))){
            field.setError("두 사이트는 회차 링크 형식이 다릅니다. 각각의 항목에서 설정하세요.");return;
        }
        if(!store(c,target,next)){field.setError("저장하지 못했습니다. 다시 시도하세요.");return;}
        dialog.dismiss(); Toast.makeText(c,"다음 요청부터 적용됩니다.",Toast.LENGTH_SHORT).show();
    }
}
