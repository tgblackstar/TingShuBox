package com.tingshubox.app;

import java.util.regex.*;
import org.jsoup.nodes.Element;
import okhttp3.HttpUrl;

/** Resolve a site's relative URLs and lazy-loaded artwork against its own page. */
final class CoverLinks {
    private static final Pattern CSS=Pattern.compile("(?i)url\\(\\s*['\"]?([^'\")]+)");
    private static final Pattern BLANK=Pattern.compile("(?i)(?:^|[/_-])(?:blank|loading|placeholder|logo|default|nopic|lazyload|noimage|no_pic|spacer|load|none|nocover|transparent|defaultpic)\\d*\\.");
    static boolean usable(String url){return !url.isEmpty()&&!BLANK.matcher(url).find();}
    static String resolve(String base,String raw){
        raw=raw.trim().replace("\\/","/");
        if(raw.isEmpty()||raw.startsWith("#")||raw.startsWith("data:")||raw.length()>4096)return "";
        HttpUrl parent=HttpUrl.parse(base);
        HttpUrl target=parent==null?HttpUrl.parse(raw):parent.resolve(raw);
        if(target==null)return "";
        if(target.encodedPath().equals("/_next/image")&&target.queryParameter("url")!=null&&parent!=null)
            target=parent.resolve(target.queryParameter("url"));
        if(target==null||BLANK.matcher(target.encodedPath()).find())return "";
        String link=target.newBuilder().fragment(null).build().toString().replaceFirst("^http://","https://");
        return WebBooks.allowedCover(link)?link:"";
    }
    static String image(Element row){
        if(row==null)return "";
        for(Element img:row.select("img,meta[property=og:image],meta[property=og:image:secure_url],meta[property=og:novel:cover],meta[name=twitter:image],source[srcset],source[data-srcset],[data-background],[data-bg],[data-cover],[style*=url]")){
            for(String key:new String[]{"data-original","data-src","data-lazy-src","data-echo","data-url","data-lazy","data-actualsrc","data-original-src","data-pic","data-cover","data-background","data-bg","data-srcset","srcset","src","content","style"}){
                if(!img.hasAttr(key))continue;
                String raw=img.attr(key).trim();
                if(key.equals("style")||raw.startsWith("url(")){
                    Matcher m=CSS.matcher(raw);
                    if(!m.find())continue;
                    raw=m.group(1);
                }
                if(key.endsWith("srcset"))raw=raw.split("[\\s,]",2)[0];
                String url=resolve(img.baseUri(),raw);
                if(!url.isEmpty())return url;
            }
        }
        return "";
    }
    static String onPage(Element d){
        for(String selector:new String[]{
                "meta[property=og:image],meta[property=og:image:secure_url],meta[property=og:novel:cover],meta[name=twitter:image]",
                ".book-img,.book-cover,.cover,.book-detail-img,.book-info,.book-detail,dl:has(h1),.post-thumbnail,.wp-post-image,.book-pic,.bookpic,.fm,.album-cover",
                ".row-a .img,.row-a img,img.img,img[itemprop=image],img[data-nimg],.pic,div.img,div.poster,main img"}){
            for(Element e:d.select(selector)){
                String u=image(e);if(!u.isEmpty())return u;
            }
        }
        return "";
    }
}
