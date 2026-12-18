package com.tingshubox.app;

import android.net.Uri;
import android.webkit.*;
import java.util.Locale;
import java.util.Map;

/** Common settings for the visible source and the service's audio page. */
final class SiteBrowser {
    private SiteBrowser(){}
    static String mobile(BookSource source,String url){
        if(source!=BookSource.LIAN||!source.accepts(url))return url;
        return url.replaceFirst("^https://(?:www[.])?ting55[.]com(?=/|$)","https://m.ting55.com");
    }
    static String agent(BookSource source,String ua){
        if(source!=BookSource.LIAN||ua==null||!ua.contains("Chrome/"))return ua;
        return ua.replace("; wv)",")").replace(" Version/4.0 Chrome/"," Chrome/");
    }
    static boolean chapter(BookSource site,String url){
        return site==BookSource.LIAN&&site.accepts(url)&&url.matches("https://[^/]+/book/[0-9]+-[0-9]+/?([?#].*)?");
    }
    static void load(WebView view,BookSource site,String target){
        load(view,site,target,false);
    }
    static void load(WebView view,BookSource site,String target,boolean probeOnly){
        String url=mobile(site,target);
        if(chapter(site,url)){
            view.getSettings().setMediaPlaybackRequiresUserGesture(probeOnly);
            String album=url.split("[?#]",2)[0].replaceFirst("-[0-9]+/?$","");
            view.loadUrl(url,java.util.Collections.singletonMap("Referer",album));
        }else view.loadUrl(url);
    }
    static void configure(WebView view,BookSource site,boolean hidden){
        WebSettings s=view.getSettings();
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(!hidden||site!=BookSource.BASE);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(hidden);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        s.setMediaPlaybackRequiresUserGesture(!hidden);
        s.setLoadsImagesAutomatically(true);s.setBlockNetworkImage(false);
        if(site==BookSource.LIAN){
            s.setUserAgentString(agent(site,s.getUserAgentString()));
            s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view,false);
    }
    static String failure(BookSource site,WebResourceRequest r,String reason){
        if(r.isForMainFrame())return "网页"+reason;
        if(site!=BookSource.LIAN)return "";
        Uri u=r.getUrl();
        String path=u.getPath()==null?"":u.getPath().toLowerCase(Locale.ROOT);
        String kind="";
        Map<String,String> headers=r.getRequestHeaders();
        if(headers!=null)for(Map.Entry<String,String> h:headers.entrySet())
            if("sec-fetch-dest".equalsIgnoreCase(h.getKey()))kind=h.getValue();
        if(site.accepts(u.toString())){
            if(path.endsWith("/glink"))return "音频接口"+reason;
            if(path.matches(".*/(jquery|mn)([.][a-z0-9-]+)*[.]js"))return "播放脚本"+reason;
        }
        if("audio".equals(kind)||path.matches(".*[.](mp3|m4a|aac|m3u8|ogg)"))return "音频"+reason;
        return "";
    }
    static String network(int code){
        switch(code){
            case WebViewClient.ERROR_HOST_LOOKUP:return "域名解析失败";
            case WebViewClient.ERROR_TIMEOUT:return "请求超时";
            case WebViewClient.ERROR_FAILED_SSL_HANDSHAKE:return "安全连接失败";
            default:return "加载失败 ("+code+")";
        }
    }
    static String media(int code){
        switch(code){
            case 2:return "音频网络错误";
            case 3:return "音频解码失败";
            case 4:return "音频地址或格式不可用";
            default:return "未取得音频地址";
        }
    }
}
