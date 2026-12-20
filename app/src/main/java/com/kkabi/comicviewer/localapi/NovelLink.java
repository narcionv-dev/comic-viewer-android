package com.kkabi.comicviewer.localapi;
import java.net.URI;
import java.util.Locale;
final class NovelLink {
    private static URI parse(String text){
        if(text==null||text.length()>2048) return null;
        try {
            URI u=new URI(text.trim());
            String h=u.getHost();
            if(h==null||!"https".equalsIgnoreCase(u.getScheme())||!h.equalsIgnoreCase(u.getRawAuthority())||(!ApiSettings.isNovelSiteHost(h)&&!h.toLowerCase(Locale.ROOT).matches("(?:www\\.)?marumaru[0-9]{1,8}\\.com")))return null;
            return u;
        } catch(java.net.URISyntaxException e){return null;}
    }
    static String episode(String text){
        URI u=parse(text);
        if(u==null || !u.getRawPath().matches("/novel/[0-9]{1,20}/[0-9]{1,20}/?"))return null;
        return u.toASCIIString();
    }
    static boolean sameSite(String entry,String next){
        URI first=parse(entry), second=parse(next);
        return first!=null && second!=null && first.getHost().equalsIgnoreCase(second.getHost());
    }
}
