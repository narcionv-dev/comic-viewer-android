package com.kkabi.comicviewer.localapi;
import java.net.URI;
final class CookLink {
    private static URI https(String text){
        if(text==null||text.length()>2048)return null;
        try{
            URI u=new URI(text.trim());
            String h=u.getHost();
            if(h==null||!"https".equalsIgnoreCase(u.getScheme())||!h.equalsIgnoreCase(u.getRawAuthority()))return null;
            Origin.normalize("https://"+h);
            return u;
        }catch(java.net.URISyntaxException|IllegalArgumentException ex){return null;}
    }
    static String episode(String text,String selected){
        URI u=https(text), saved=https(selected);
        if(u==null||saved==null||!u.getRawPath().matches("/(detail|episode)/[0-9]{1,20}/?"))return null;
        String host=u.getHost();
        if(host.equalsIgnoreCase(saved.getHost()))return u.toASCIIString();
        if(!host.equalsIgnoreCase("cookmana.com")&&!host.equalsIgnoreCase("www.cookmana.com"))return null;
        return saved.toASCIIString()+u.getRawPath()+(u.getRawQuery()==null?"":"?"+u.getRawQuery())
            +(u.getRawFragment()==null?"":"#"+u.getRawFragment());
    }
    static boolean sameSite(String entry,String next){
        URI first=https(entry), second=https(next);
        return first!=null&&second!=null&&first.getHost().equalsIgnoreCase(second.getHost());
    }
}
