package com.kkabi.comicviewer.localapi;
import java.net.URI;
import java.util.Locale;
final class Origin {
    static final String DEFAULT="https://api.storagewebtoon.store";
    static final String PATH="/api/v1/reader/A2/episodes/";
    static String normalize(String raw){
        if(raw==null)throw new IllegalArgumentException();
        String s=raw.trim();
        if(s.isEmpty()||s.length()>300)throw new IllegalArgumentException();
        if(!s.contains("://"))s="https://"+s;
        final URI uri;
        try{uri=new URI(s);}catch(java.net.URISyntaxException e){throw new IllegalArgumentException();}
        String host=uri.getHost();
        if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||(!"".equals(uri.getRawPath())&&!"/".equals(uri.getRawPath()))||uri.getPort()!=-1)throw new IllegalArgumentException();
        host=host.toLowerCase(Locale.ROOT);
        if(!host.equalsIgnoreCase(uri.getRawAuthority())||host.length()>253||!host.matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")||!host.substring(host.lastIndexOf('.')+1).matches("[a-z][a-z0-9-]+")||host.matches(".*\\.(local|localhost|internal|lan|home|onion)$"))throw new IllegalArgumentException();
        for(String l:host.split("\\."))if(l.length()>63||l.startsWith("-")||l.endsWith("-"))throw new IllegalArgumentException();
        return "https://"+host;
    }
}
