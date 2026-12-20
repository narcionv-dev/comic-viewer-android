package com.kkabi.comicviewer.localapi;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import java.lang.ref.WeakReference;

public final class CookTap {
    private static WeakReference<Activity> owner = new WeakReference<>(null);
    static void bind(Context c){if(c instanceof Activity)owner=new WeakReference<>((Activity)c);}
    public static boolean tryOpen(String original){
        String entry=CookLink.episode(original,ApiSettings.cookOrigin());
        if(entry==null||Looper.myLooper()!=Looper.getMainLooper())return false;
        Activity a=owner.get();
        if(a==null||a.isFinishing()||a.isDestroyed())return false;
        CookWeb.open(a,entry);
        return true;
    }
}
