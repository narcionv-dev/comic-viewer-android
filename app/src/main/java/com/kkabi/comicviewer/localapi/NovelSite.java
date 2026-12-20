package com.kkabi.comicviewer.localapi;
final class NovelSite {
    static final String DEFAULT="https://marumaru118.com";
    static boolean matches(String origin,String host){
        return host!=null && origin.substring(8).equalsIgnoreCase(host.trim());
    }
}
