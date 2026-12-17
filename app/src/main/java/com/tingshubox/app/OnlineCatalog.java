package com.tingshubox.app;
import android.webkit.CookieManager;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;
import okhttp3.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

final class OnlineCatalog {
    static final String Y="https://www.ytysxs.com/";
    static final Pattern YBOOK=Pattern.compile("https://www[.]ytysxs[.]com/[0-9]+[.]html");
    static final Pattern SOUND=Pattern.compile("https://mp3[.]ytysxs[.]top/[0-9]{4}/[0-9]+/[A-Za-z0-9_-]+[.]mp3");
    static final Pattern PLAYLIST=Pattern.compile("https://www[.]ytysxs[.]com/[?]audioigniter_playlist_id=[0-9]+");
    static final Pattern TITLE=Pattern.compile("《([^》]+)》");
    static final Pattern CHECK=Pattern.compile("验证码|驗證碼|验证你|人机验证|安全验证|搜索验证|搜索驗證|滑动滑块|拖動滑塊|请完成验证|Just a moment|Checking your browser|verify you are human|cf-chl-",Pattern.CASE_INSENSITIVE);
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(6,TimeUnit.SECONDS)
        .readTimeout(11,TimeUnit.SECONDS).callTimeout(17,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
    static volatile String ua=Catalog275.UA;
    static class Verify extends IOException { Verify(){super("需要在原站完成验证");} }
    static boolean challenge(String text){return CHECK.matcher(text).find();}
    static String read(BookSource site,String url,String post)throws IOException{
        return read(site,url,post,site.home());
    }
    static String read(BookSource site,String url,String post,String referer)throws IOException{
        for(int n=0;n<5;n++){
            if(!site.accepts(url))throw new IOException("站点已跳转，请打开原站");
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            Request.Builder req=new Request.Builder().url(url).header("User-Agent",SiteBrowser.agent(site,ua)).header("Referer",site.accepts(referer)?referer:site.home());
            if(post!=null)req.post(new FormBody.Builder().add("searchword",post).build())
                .header("Origin",site.home().replaceFirst("/$",""));
            CookieManager jar=CookieManager.getInstance();
            String cookie=jar.getCookie(url);
            if(cookie!=null&&!cookie.isEmpty())req.header("Cookie",cookie);
            try(Response r=HTTP.newCall(req.build()).execute()){
                for(String c:r.headers("Set-Cookie"))jar.setCookie(url,c);
                if(r.isRedirect()){
                    HttpUrl next=r.request().url().resolve(r.header("Location",""));
                    if(next==null)break;
                    url=next.toString();post=null;continue;
                }
                if(r.code()==403||r.code()==429)throw new Verify();
                if(!r.isSuccessful()||r.body()==null)throw new IOException("网络返回 "+r.code());
                try(Reader stream=r.body().charStream()){
                    StringBuilder out=new StringBuilder();char[] part=new char[8192];int len;
                    while((len=stream.read(part))!=-1){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        if(out.length()+len>4500000)throw new IOException("页面过大");
                        out.append(part,0,len);
                    }
                    return out.toString();
                }
            }
        }
        throw new IOException("网站跳转异常");
    }
    static final class Page {
        final List<Book> books=new ArrayList<>();String next="";boolean verify;
    }
    static Page parse(BookSource s,String url,String html){
        Page out=new Page();
        if(!s.accepts(url))return out;
        Document doc=Jsoup.parse(html,url);
        out.verify=challenge(doc.title())||challenge(doc.body().text())||doc.selectFirst("iframe[src*=captcha],#challenge-form,.cf-turnstile,.be-search-captcha-box")!=null;
        String selector;
        switch(s){
            case YT:selector="article .entry-title a,article .post-title a,article .grid-title a";break;
            case T13:selector="dt.list-book-dt > a, a[href*=/youshengxiaoshuo/]";break;
            case T29:selector="dt.list-book-dt > a, a[href~=/book/[0-9]+[.]html]";break;
            case LIAN:selector=".slist > a, a[href*=/book/]";break;
            case YB:selector=".box-list-item-text-title > a";break;
            case NY:case YOU:selector=".category-list .info h4 a";break;
            case LE:case JZ:case YE:selector=".row-b li section h2 a, .row-b li section .mb5 > a";break;
            case PS:case XS:selector=".post_list_li h2 a, .article a[href$=.html]";break;
            case SY:selector="a[href*=/album-]";break;
            default:selector="a[href*=/book/], a[href*=/album/], .book-list h3 a, .book-list h2 a";
        }
        Set<String> seen=new HashSet<>();
        for(Element a:doc.select(selector)){
            String link=a.absUrl("href").split("#",2)[0];
            if(!s.accepts(link)||link.equals(url)||link.equals(s.home())||seen.contains(link))continue;
            if(s==BookSource.YT&&!YBOOK.matcher(link).matches())continue;
            String title=a.attr("title").trim(),artist="",author="",cover="",genre="";
            if(title.isEmpty())title=a.text().trim();
            Element row=a.closest("article,li,.section-box-list-item");
            if(row==null)row=a;
            org.jsoup.select.Elements categories=row.select(".book-category a,.book-type a,.category a,.sort a,.classify a,.cat a,.book-class a,[itemprop=genre]");
            if(!categories.isEmpty())genre=categories.first().text().trim();
            if(genre.isEmpty()&&(title.endsWith("有声小说")||title.endsWith("有聲小說")))genre="有声小说";
            if(s==BookSource.YT){
                title=a.text();Matcher m=TITLE.matcher(title);
                for(String p:title.split("[|｜]")){
                    if(p.endsWith("播"))artist=p.substring(0,p.length()-1);
                    if(p.endsWith("著"))author=p.substring(0,p.length()-1);
                }
                if(m.find())title=m.group(1);
                String cat=row.select(".cat a").text().replaceFirst("有[声聲].*$","");
                if(!cat.isEmpty())genre=cat;
                if(genre.isEmpty()&&a.text().contains("有聲小說"))genre="有声小说";
            }else if(s==BookSource.LIAN&&a.selectFirst("dd > *")!=null)title=a.selectFirst("dd > *").text();
            else if(s==BookSource.YB){
                org.jsoup.select.Elements credits=row.select(".box-list-item-text-autspeaker span");
                if(credits.size()>0)author=credits.get(0).select("a").text();
                if(credits.size()>1)artist=credits.get(1).select("a").text();
            }else if(s==BookSource.PS||s==BookSource.XS)genre=s==BookSource.PS?"评书":"相声";
            else if(s==BookSource.T13||s==BookSource.T29){
                artist=row.select(".book-boyin a").text();author=row.select(".book-author a").text();
                title=title.replaceFirst("有声小说$","");
            }
            if(s==BookSource.SY){
                Element heading=a.selectFirst("h3,h2,img[alt]");
                if(heading!=null)title=heading.hasAttr("alt")?heading.attr("alt"):heading.text();
            }
            if(title.length()>90||title.trim().isEmpty()||title.matches("[0-9.万亿 ]+|更多|立即收听|首页|下一页"))continue;
            cover=CardDetails.image(a);
            if(cover.isEmpty())cover=CardDetails.image(row);
            if(s==BookSource.LIAN){
                for(Element line:a.select("dd p")){
                    if(line.text().startsWith("作者："))author=line.text().substring(3).trim();
                    if(line.text().startsWith("播音："))artist=line.text().substring(3).trim();
                }
            }
            String info=row.text();
            Book b=new Book("web:"+link,title.trim(),artist,author,cover,CardDetails.listedCount(info));
            if(!b.web)continue;
            b.intro=row.select(".desc,.book-intro,.book-desc,.excerpt,.intro").text().trim();
            b.genre=genre;
            b.romanceMetadata=Discovery.romanceTags(categories.text())||Discovery.romanceTags(row.select(".tags a,.book-tags a,[rel=tag]").text());
            b.siteState=url.contains("/tag/wanjie/")||info.contains("完结")||info.contains("完結")?1:
                info.contains("连载")||info.contains("連載")?2:0;
            seen.add(link);out.books.add(b);
            if(out.books.size()>=180)break;
        }
        for(Element a:doc.select("a[href]")){
            String next=a.absUrl("href");
            if(s.accepts(next)&&!next.equals(url)&&(a.hasClass("next")||a.attr("rel").equals("next")||a.text().trim().matches("(下一页|下一頁|下页|下頁|下一页[>›]?|››|»|Next|下一页 »)")||a.attr("title").matches("下一页|下页|下頁|下一頁")||a.hasClass("next-page"))){out.next=next;break;}
        }
        if(out.next.isEmpty()&&url.equals(s.catalog())&&(s==BookSource.LIAN||s==BookSource.YB)){
            Element first=doc.selectFirst(s==BookSource.LIAN?"a[href=/category/1]":"a[href=/book/1/1]");
            if(first!=null&&s.accepts(first.absUrl("href")))out.next=first.absUrl("href");
        }
        if(out.next.isEmpty()&&s==BookSource.YT&&url.matches("https://www[.]ytysxs[.]com/page/[0-9]{1,5}/")){
            int n=Integer.parseInt(url.split("/")[4]);
            String next=Y+"page/"+(n+1)+"/";
            for(Element a:doc.select("a.page-numbers[href]"))if(next.equals(a.absUrl("href")))out.next=next;
        }
        if(out.next.isEmpty()&&s==BookSource.LIAN){
            for(Element a:doc.select("a[href*=/page/]")){
                String href=a.absUrl("href");
                if(s.accepts(href)&&!href.equals(url)&&!a.text().contains("上")&&
                    (a.text().contains("下")||a.text().contains("更多")||a.attr("class").contains("next"))){out.next=href;break;}
            }
        }
        if(!out.books.isEmpty())out.verify=false;
        return out;
    }
    interface Fetch { String get(String url)throws IOException; }
    static List<Track> playlist(String url,Fetch fetch)throws IOException{
        if(!YBOOK.matcher(url).matches())throw new IOException("书目地址不正确");
        String bookId=url.substring(Y.length(),url.length()-5);
        Document doc=Jsoup.parse(fetch.get(url),url);
        CardDetails.capture(url,doc);
        LinkedHashSet<String> lists=new LinkedHashSet<>();
        for(Element e:doc.select("[data-tracks-url]")){
            String link=e.absUrl("data-tracks-url");
            if(PLAYLIST.matcher(link).matches())lists.add(link);
        }
        if(lists.isEmpty()&&challenge(doc.text()))throw new Verify();
        List<Track> tracks=new ArrayList<>();Set<String> seen=new HashSet<>();
        try{
            for(String list:lists){
                String data=fetch.get(list);
                if(!data.trim().startsWith("[")&&challenge(data))throw new Verify();
                JSONArray a=new JSONArray(data);
                for(int i=0;i<a.length();i++){
                    JSONObject item=a.getJSONObject(i);
                    String file=item.optString("audio");
                    if(!SOUND.matcher(file).matches()||!file.split("/")[4].equals(bookId))throw new IOException("音频地址变化，请打开原站");
                    if(seen.add(file))tracks.add(new Track(tracks.size()+1,item.optString("title","第"+(tracks.size()+1)+"段"),file));
                }
            }
        }catch(JSONException ex){throw new IOException("播放列表无法读取");}
        if(tracks.isEmpty())throw new IOException("没有公开分集，请打开原站");
        return tracks;
    }
}
