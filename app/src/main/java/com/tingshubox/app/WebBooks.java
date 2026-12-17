package com.tingshubox.app;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

/** Public HTML catalogues. A chapter page is the durable identity, never a CDN URL. */
final class WebBooks {
    static final String J="https://www.jaqnjil.com";
    static final String[] ACTORS={"单田芳","袁阔成","刘兰芳","连丽如","田连元"};
    private static final Pattern ALBUM=Pattern.compile("web:"+Pattern.quote(J)+"/pingshu/[0-9]+[.]html");
    private static final Pattern EP=Pattern.compile(Pattern.quote(J)+"/play/[0-9]+-[0-9]+-[0-9]+[.]html");
    private static final Pattern COUNT=Pattern.compile("[（(]([0-9]{1,5})[集回][)）]");
    private static final Pattern NOW=Pattern.compile("\\bvar\\s+now\\s*=\\s*['\"]([^'\"]+)['\"]");
    static boolean album(String id){if(id==null||!id.startsWith("web:"))return false;
        if(ALBUM.matcher(id).matches())return true;
        String url=id.substring(4);BookSource site=BookSource.fromUrl(url);
        return site!=null&&(site!=BookSource.YT||OnlineCatalog.YBOOK.matcher(url).matches());}
    static boolean episode(String uri){return uri!=null&&(SiteTracks.isTrack(uri)||EP.matcher(uri).matches()||OnlineCatalog.SOUND.matcher(uri).matches());}
    static String name(String id){
        if(id.startsWith("web:"+J))return "我听评书网";
        BookSource s=id.startsWith("web:")?BookSource.fromUrl(id.substring(4)):null;
        return s==null?"":s.label;
    }
    static String html(String url)throws IOException{
        URI endpoint=URI.create(url);
        if(!"https".equals(endpoint.getScheme())||!"www.jaqnjil.com".equals(endpoint.getAuthority()))
            throw new IOException("不支持的书源");
        HttpURLConnection c=(HttpURLConnection)endpoint.toURL().openConnection();
        c.setConnectTimeout(8500);c.setReadTimeout(14000);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent",Catalog275.UA);
        c.setRequestProperty("Referer","https://"+endpoint.getHost()+"/");
        try {
            int status=c.getResponseCode();
            if(status==404||status==410)throw new FileNotFoundException("书源已下架");
            if(status!=200)throw new IOException("书源返回 "+status);
            try(Reader in=new InputStreamReader(c.getInputStream(),"UTF-8")){
                StringBuilder out=new StringBuilder();char[] buf=new char[8192];int n;
                while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(out.length()+n>6000000)throw new IOException("书目过大");
                    out.append(buf,0,n);
                }
                return out.toString();
            }
        }finally{c.disconnect();}
    }
    private static String clean(String url){
        return url.replaceFirst("^http://","https://");
    }
    private static String cover(Element a){
        return CardDetails.image(a);
    }
    private static final Set<String> IMAGES=new HashSet<>(Arrays.asList(
        "cdnimg101.mlychee.com",
        "img.leting8.com","pic.leting8.com","static.leting8.com","img.jiongzei.com","pic.jiongzei.com","static.jiongzei.com",
        "img.shuyinfm.com","i.ting55.com","image.ting13.cc","image.itingshu.net","shuyinfm.oss-cn-hangzhou.aliyuncs.com",
        "img1.kuwo.cn","img2.kuwo.cn","img3.kuwo.cn","img4.kuwo.cn","img.voxpie.com","imge.kugou.com",
        "wkphoto.bj.bcebos.com","bossaudioandcomic-1252317822.image.myqcloud.com","mp3.ytysxs.top"));
    static boolean allowedCover(String u){
        try{
            URI uri=URI.create(u);String h=uri.getHost();
            return "https".equals(uri.getScheme())&&h!=null&&h.equals(uri.getRawAuthority())
                &&(IMAGES.contains(h)||h.endsWith(".xmcdn.com")||BookSource.fromUrl(u)!=null);
        }catch(IllegalArgumentException ignored){return false;}
    }
    static String directory(int index){
        return J+"/wt/1186"+(index==0?"":"-"+(index+1))+".html";
    }
    static List<Book> listing(String url,String html){
        Document d=Jsoup.parse(html,url);
        Map<String,Book> out=new LinkedHashMap<>();
        if(url.startsWith(J+"/")){
            String actor="";
            for(int i=0;i<ACTORS.length;i++)if(url.startsWith(J+"/wt/118"+(11+i)))actor=ACTORS[i];
            for(Element a:d.select("a[title][href]:has(img)")){
                String link=clean(a.absUrl("href")), id="web:"+link, title=a.attr("title").trim();
                if(!album(id)||title.isEmpty()||!link.startsWith(J+"/"))continue;
                String who=actor;
                for(String n:ACTORS)if(title.contains(n))who=n;
                if(!who.isEmpty())title=title.replace("("+who+")","").replace("（"+who+"）","");
                Matcher count=COUNT.matcher(title);
                Book b=new Book(id,title,who,"",cover(a),count.find()?Integer.parseInt(count.group(1)):0);
                b.genre="评书";out.put(id,b);
            }
        }
        return new ArrayList<>(out.values());
    }
    static List<Track> chapters(Book b)throws IOException{
        if(!album(b.id))throw new IOException("书目地址无效");
        if(BookSource.of(b)==BookSource.YT)return OnlineCatalog.playlist(b.id.substring(4),u->OnlineCatalog.read(BookSource.YT,u,null));
        if(BookSource.of(b).pageCatalog())return SiteTracks.load(b.id.substring(4),u->OnlineCatalog.read(BookSource.of(b),u,null));
        return chapters(b,b.id.substring(4),html(b.id.substring(4)));
    }
    static List<Track> chapters(Book b,String url,String text)throws IOException{
        Document d=Jsoup.parse(text,url);
        CardDetails.capture(url,d);
        List<Element> links=d.select("li[id] a[href^=/play/]");
        List<Track> rows=new ArrayList<>();Set<String> seen=new HashSet<>();
        String prefix=J+"/play/"+url.substring(url.lastIndexOf('/')+1,url.length()-5).replaceFirst("^118","")+"-0-";
        for(Element a:links){
            String page=clean(a.absUrl("href"));
            if(!page.startsWith(prefix)||!episode(page)||!seen.add(page))continue;
            String title=a.text().trim();
            int i=rows.size()+1;
            rows.add(new Track(i,title.isEmpty()?"第"+i+"集":title,page));
        }
        if(rows.isEmpty())throw new IOException(name(b.id)+" 暂未返回分集");
        return rows;
    }
    static String media(String page,String html)throws IOException{
        if(!episode(page))throw new IOException("无效分集");
        String raw="";
        Matcher match=NOW.matcher(html);
        if(match.find())raw=match.group(1).replace("\\/","/");
        try{
            URI u=URI.create(page).resolve(raw.replace("&amp;","&"));
            String host=u.getHost(),path=u.getPath();
            if("https".equals(u.getScheme())&&host!=null&&host.equals(u.getAuthority())&&path!=null){
                if(page.startsWith(J+"/")&&host.endsWith(".xmcdn.com")&&path.matches("(?i).*[.](m4a|mp3|aac|m3u8)"))return u.toString();
            }
        }catch(IllegalArgumentException ignored){}
        throw new IOException("此集暂无受支持的公开音频");
    }
    private static final LinkedHashMap<String,String> cache=new LinkedHashMap<String,String>(64,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>64;}
    };
    static String referer(String url){if(SiteTracks.isTrack(url))return SiteTracks.original(url);return OnlineCatalog.SOUND.matcher(url).matches()?OnlineCatalog.Y+url.split("/")[4]+".html":url;}
    static SiteTracks.Stream playbackStream(String ref)throws IOException{
        if(SiteTracks.isTrack(ref))return SiteTracks.stream(ref);
        if(!episode(ref))throw new IOException("无效分集");
        String target=OnlineCatalog.SOUND.matcher(ref).matches()?ref:media(ref,html(ref));
        return new SiteTracks.Stream(target,referer(ref));
    }
    static String resolve(String page)throws IOException{
        if(SiteTracks.isTrack(page))return SiteTracks.resolve(page);
        if(!episode(page)||OnlineCatalog.SOUND.matcher(page).matches())return page;
        synchronized(cache){String url=cache.get(page);if(url!=null)return url;}
        String url=media(page,html(page));
        if(!url.contains("?"))synchronized(cache){cache.put(page,url);}
        return url;
    }
}
