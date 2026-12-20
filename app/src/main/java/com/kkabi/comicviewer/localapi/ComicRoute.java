package com.kkabi.comicviewer.localapi;

import java.net.URI;

final class ComicRoute {
    static final String COOK = "https://cookmana.com", K = "https://kmana10.net";
    static String pageUrl(String original, String cook, String k) {
        if (original == null || (COOK.equals(cook) && K.equals(k))) return original;
        final URI u;
        try { u = new URI(original); }
        catch (java.net.URISyntaxException e) { return original; }
        String scheme = u.getScheme(), host = u.getHost(), path = u.getRawPath();
        if (host == null || path == null || u.getRawUserInfo() != null || !"https".equalsIgnoreCase(scheme)
            || (u.getPort() != -1 && u.getPort() != 443)) return original;
        final String target;
        if (("cookmana.com".equalsIgnoreCase(host) || "www.cookmana.com".equalsIgnoreCase(host))
            && path.matches("/(detail|episode)/[0-9]+/?") && !COOK.equals(cook)) target=cook;
        else if (("kmana10.net".equalsIgnoreCase(host) || "www.kmana10.net".equalsIgnoreCase(host))
            && path.matches("/(detail/[0-9]+/[0-9]+|episode/[0-9]+/[0-9]+/[0-9]+)/?") && !K.equals(k)) target=k;
        else return original;
        return target + path + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery())
            + (u.getRawFragment() == null ? "" : "#" + u.getRawFragment());
    }
}
