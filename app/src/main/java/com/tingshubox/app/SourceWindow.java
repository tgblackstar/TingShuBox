package com.tingshubox.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.net.Uri;
import androidx.browser.customtabs.CustomTabsIntent;
import java.net.URI;

/** All user-visible original pages are explicitly addressed to stable Chrome. */
final class SourceWindow {
    static final String CHROME="com.android.chrome";
    private SourceWindow(){}

    static String target(BookSource site,String raw){
        if(site==null||raw==null||raw.length()>8192)return "";
        String url=raw.split("#",2)[0];
        try{
            URI u=URI.create(url);
            String host=u.getHost();
            if(host==null||!host.equals(u.getRawAuthority())||u.getPath()==null)return "";
            if(site==BookSource.BASE){
                if(!url.equals(site.home())&&!url.startsWith(Catalog275.HOST+"/book.html?"))return "";
            }else if(site==BookSource.STORY){
                if(!url.equals(site.home())&&!site.allowsPage(url))return "";
            }else if(!site.allowsPage(url))return "";
            if(u.getPath().matches("(?i).*[.](mp3|m3u8|m4a|aac|ogg|opus|flac|wav|webm|mp4|ts)$"))return "";
            if(site==BookSource.LIAN){
                if("/glink".equals(u.getPath()))return "";
                if(LianPage.chapter(url))return "https://m.ting55.com"+u.getRawPath();
            }
            return SiteBrowser.mobile(site,url);
        }catch(IllegalArgumentException e){return "";}
    }
    static CustomTabsIntent tab(PendingIntent sync){
        CustomTabsIntent.Builder builder=new CustomTabsIntent.Builder().setShowTitle(true);
        if(sync!=null)builder.addMenuItem("同步到听书盒子",sync);
        CustomTabsIntent tab=builder.build();
        tab.intent.setPackage(CHROME);
        return tab;
    }
    static void launch(Activity host,String target,PendingIntent sync){
        tab(sync).launchUrl(host,Uri.parse(target));
    }
}
