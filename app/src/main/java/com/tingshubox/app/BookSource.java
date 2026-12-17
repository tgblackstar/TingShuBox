package com.tingshubox.app;

import android.content.SharedPreferences;
import java.net.*;
import java.util.Locale;

/** Stable preference keys, independent of display order and localized names. */
enum BookSource {
    BASE("i275","275听书","有声小说、评书","m.i275.com"),
    STORY("jaq","我听评书网","评书","jaqnjil.com"),
    YT("yt","悦听有声书","有声小说 · 合集","www.ytysxs.com"),
    LIAN("lian","恋听网","有声小说","ting55.com"),
    HY("hy","海洋听书","有声小说","www.79ting.com"),
    T13("t13","13听书网","小说、评书、相声","www.ting13.cc"),
    YB("yb","悦听吧","有声小说","www.yuetingba.cn"),
    T29("t29","29听书网","有声小说、评书","www.ting29.com"),
    LE("le","乐听吧","有声小说","www.leting8.com"),
    JZ("jz","囧贼听书网","有声小说、评书","jiongzei.com"),
    YE("ye","一夜幻听","有声小说","22ting.com"),
    TY("ty","听友FM","有声小说 · 双线路","tingyou.fm"),
    NY("ny","念音网","小说 · 部分需会员","www.nianyin.com"),
    YOU("you","有听网","小说 · 部分需会员","www.ting15.com"),
    PS("ps","评书随身听","长篇评书","www.psmp3.com"),
    XS("xs","相声随身听","相声曲艺","www.xsmp3.com"),
    SY("sy","书音FM","有声小说、评书","m.shuyinfm.com");

    final String key,label,kind,domain,root;
    BookSource(String id,String label,String kind,String domain){
        this.key="source_enabled_"+id;this.label=label;this.kind=kind;this.domain=domain;root=domain.replaceFirst("^(www|m)[.]","");
    }
    static BookSource named(String text){
        for(BookSource item:values())if(item.label.equals(text))return item;
        return null;
    }
    static BookSource of(Book book){
        if(book.web){
            if(book.id.startsWith("web:"+WebBooks.J+"/"))return STORY;
            return fromUrl(book.id.substring(4));
        }
        if(book.id.startsWith("album:")||book.id.startsWith("book:"))return BASE;
        return null;
    }
    static String credit(Book book){
        BookSource source=of(book);
        return "书源："+(source!=null?source.label:book.id.startsWith("local:")?"本地音频":"未知");
    }
    boolean enabled(SharedPreferences prefs){return prefs.getBoolean(key,this==BASE);}
    static void defaults(SharedPreferences prefs){
        if(prefs.getBoolean("single_provider_41",false))return;
        SharedPreferences.Editor e=prefs.edit().remove("source_enabled_ai");
        for(BookSource s:values())e.putBoolean(s.key,s==BASE);
        e.putBoolean("single_provider_41",true).apply();
    }
    void set(SharedPreferences prefs,boolean on){prefs.edit().putBoolean(key,on).apply();}
    boolean online(){return this!=BASE&&this!=STORY;}
    boolean pageCatalog(){return online()&&this!=YT;}
    String home(){return (this==YB?"http://":"https://")+domain+(this==TY?"/listening":"/");}
    String catalog(){
        switch(this){
            case T13:return home()+"yousheng/all/lastupdate/1/1.html";
            case T29:return home()+"book/all/lastupdate.html";
            case LE:return home()+"le/1.html";
            case JZ:return home()+"jiongzei/61.html";
            default:return home();
        }
    }
    boolean form(){return this==T13||this==T29;}
    static String encode(String word){
        try{return URLEncoder.encode(word,"UTF-8");}catch(Exception e){throw new IllegalArgumentException(e);}
    }
    String search(String word){
        String q=encode(word);
        switch(this){
            case YT:return home()+"?s="+q;
            case T13:return home()+"novelsearch/search/result.html";
            case T29:return home()+"search.html";
            case LIAN:return "https://m.ting55.com/search/"+q.replace("+","%20")+"/page/1";
            case YB:return home()+"search?type=1&name="+q+"&pageIndex=1";
            case LE:case YE:case JZ:return home()+"search.php?searchword="+q;
            case NY:case YOU:return home()+"?s=ting-search-wd-"+q+"-p-1.html";
            case PS:return home()+"search.php?q="+q+"&page=1";
            default:return home();
        }
    }
    boolean allowsPage(String url){
        if(url==null)return false;
        if(this==STORY)return url.startsWith(WebBooks.J+"/");
        return accepts(url);
    }
    static BookSource chapterSite(String url){
        if(STORY.allowsPage(url))return STORY;
        return fromUrl(url);
    }
    boolean accepts(String url){return fromUrl(url)==this;}
    static BookSource fromUrl(String url){
        if(url==null||url.length()>4096)return null;
        try{
            URI address=URI.create(url);
            String h=address.getHost();
            if(h==null||!h.equals(address.getRawAuthority()))return null;
            h=h.toLowerCase(Locale.ROOT);
            for(BookSource s:values()){
                if(!s.online())continue;
                if(!"https".equals(address.getScheme())&&!(s==YB&&"http".equals(address.getScheme())))continue;
                if(h.equals(s.root)||h.equals("www."+s.root)||h.equals("m."+s.root)
                    ||s==TY&&(h.equals("tingyoufm.com")||h.equals("www.tingyoufm.com"))
                    ||s==SY&&h.equals("m.mekui.com"))return s;
            }
        }catch(IllegalArgumentException ignored){}
        return null;
    }
}
