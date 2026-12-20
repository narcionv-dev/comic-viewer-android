package com.kkabi.comicviewer.localapi;

import java.net.URI;

final class CookDiagnostic {
    // Read only bounded counts/status, not HTML, image URLs, response bodies or cookies.
    static final String PROBE = "(function(){try{"
        +"var path=location.pathname.match(/^\\/(?:detail|episode)\\/([0-9]{1,20})\\/?$/);"
        +"if(!path)return [0,0,0,0,0];var endpoint='/api/detail/'+path[1];"
        +"var api=0,rs=performance.getEntriesByType('resource');"
        +"for(var j=rs.length-1;j>=0;j--){var r=rs[j];if(r.initiatorType!=='fetch'&&r.initiatorType!=='xmlhttprequest')continue;"
        +"var u=new URL(r.name);if(u.origin===location.origin&&u.pathname===endpoint){api=r.responseStatus||1;break;}}"
        +"var total=0,ok=0,bad=0;var imgs=document.querySelectorAll('.lazy-img-wrap img');"
        +"for(var i=0;i<Math.min(imgs.length,1000);i++){var e=imgs[i];total++;var src=e.currentSrc||e.src;"
        +"if(src&&src.indexOf('https://')===0&&e.complete){if(e.naturalWidth>0&&e.getClientRects().length&&e.getBoundingClientRect().width>0)ok++;else if(e.naturalWidth===0)bad++;}}"
        +"var h=document.querySelector('h2');return [api,total,ok,bad,h&&h.textContent.trim()?1:0];"
        +"}catch(e){return null;}})()";
    static boolean episodeApi(String page,String resource){
        if(!CookLink.sameSite(page,resource))return false;
        try{
            String ep=URI.create(page).getRawPath();
            if(!ep.matches("/(detail|episode)/[0-9]{1,20}/?"))return false;
            String id=ep.replaceFirst("^/(detail|episode)/([0-9]+).*","$2");
            return ("/api/detail/"+id).equals(URI.create(resource).getRawPath());
        }catch(IllegalArgumentException e){return false;}
    }
    static boolean sameDocument(String a,String b){
        if(a==null||b==null)return false;
        return a.split("#",2)[0].equals(b.split("#",2)[0]);
    }
    static String safeAddress(String entry){
        try{
            URI u=URI.create(entry);
            if(!CookLink.sameSite(entry,entry))return "표시하지 않음";
            String path=u.getRawPath();
            if(path==null||!path.matches("/(detail|episode)/[0-9]{1,20}/?"))path="/[경로 숨김]";
            String query=u.getRawQuery();
            if(query==null||query.isEmpty())query="";
            else if(query.matches("order=(asc|desc)"))query="?"+query;
            else query="?[기타 쿼리 숨김]";
            return "https://"+u.getHost()+path+query;
        }catch(IllegalArgumentException e){return "표시하지 않음";}
    }
    static String imageStatus(int total,int ok,int bad,boolean waited){
        if(ok>0)return "표시 확인 "+ok+"장"+(bad>0?" · 로드 실패 감지 "+bad+"장":"")+" · 스크롤하면 추가 로드";
        if(bad>0)return "첫 이미지 미표시 · 로드 실패 감지 "+bad+"장";
        if(total>0)return waited?"이미지 영역은 있으나 첫 장 미표시":"첫 이미지 로드 대기";
        return waited?"본문 이미지 영역 미감지":"본문 이미지 영역 확인 중";
    }
}
