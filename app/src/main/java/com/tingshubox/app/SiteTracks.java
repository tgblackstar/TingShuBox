package com.tingshubox.app;

import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.regex.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

/** Persist chapter references, never a temporary CDN token. Page ranges are resolved on demand. */
final class SiteTracks {
    private static final String PLAY="#tsb-play", ROW="#tsb-row=", FILE="#tsb-file=";
    private static final Pattern RANGE=Pattern.compile("(\\d{1,5})\\s*[-~～至]\\s*(\\d{1,5})");
    private static final Pattern NUMBER=Pattern.compile("^第?\\s*(\\d{1,6})(?:[集章回段期]|\\b)");
    private static final Pattern SY=Pattern.compile("/album-(\\d+-\\d+)\\.html");
    private static final Pattern TOTAL=Pattern.compile("\"totalChapters\"\\s*:\\s*(\\d{1,5})\\b");
    private static final Pattern MARK=Pattern.compile("#tsb-(?:play|(?:row|file)=\\d{1,5})$");
    private static final int LIMIT=20000;
    private static final Map<String,String> chapters=Collections.synchronizedMap(new LinkedHashMap<String,String>(400,0.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>800;}
    });
    static boolean isTrack(String url){
        if(url==null||url.indexOf("#tsb-")<0||!MARK.matcher(url).find())return false;
        BookSource site=BookSource.fromUrl(url);
        return site!=null&&site.pageCatalog()&&url.indexOf('#')==url.lastIndexOf('#');
    }
    static String original(String uri){
        String resolved=chapters.get(uri);
        return resolved==null?uri.split("#",2)[0]:resolved;
    }
    static final class Partial extends ArrayList<Track>{
        Partial(List<Track> tracks){super(tracks);}
    }
    static List<Track> load(String url,OnlineCatalog.Fetch fetch)throws IOException{
        BookSource site=BookSource.fromUrl(url);
        if(site==null||!site.pageCatalog())throw new IOException("无效书源");
        url=url.split("#",2)[0];
        String html=fetch.get(url);
        Document doc=Jsoup.parse(html,url);
        CardDetails.capture(url,doc);
        if(site==BookSource.SY){
            Matcher id=SY.matcher(URI.create(url).getPath());
            Matcher total=TOTAL.matcher(clean(html));
            if(id.matches()&&total.find()){
                int n=Integer.parseInt(total.group(1));
                String prefix="/audio/"+id.group(1)+"-";
                if(n>0&&n<=LIMIT&&doc.selectFirst("a[href$="+prefix+"1.html]")!=null){
                    List<Track> out=new ArrayList<>(n);
                    for(int i=1;i<=n;i++)add(out,"",URI.create(url).resolve(prefix+i+".html")+PLAY);
                    return out;
                }
            }
        }
        Element d=doc.selectFirst("a.dirurl[href]");
        if(d!=null){
            String full=d.absUrl("href");
            if(site.accepts(full)&&!url.equals(full)){
                Document directory=null;
                try{directory=Jsoup.parse(fetch.get(full),full);}
                catch(InterruptedIOException e){throw e;}
                catch(IOException e){
                    List<Track> recent=rows(site,url,doc);
                    if(!recent.isEmpty())return new Partial(recent);
                    throw e;
                }
                if(rows(site,full,directory).isEmpty()){
                    List<Track> recent=rows(site,url,doc);
                    if(!recent.isEmpty())return new Partial(recent);
                }
                url=full;doc=directory;
            }
        }
        List<Track> out=rows(site,url,doc);
        if(out.isEmpty()){
            if(OnlineCatalog.challenge(doc.title()+" "+doc.body().text()))throw new OnlineCatalog.Verify();
            List<String> media=files(doc);
            for(int i=0;i<media.size()&&i<LIMIT;i++)add(out,"",url+FILE+i);
            if(out.isEmpty())throw new IOException("未找到公开分集");
            return out;
        }
        ranges(site,url,doc,out.size(),out);
        return out;
    }
    // Validate the same links and page boundaries as playback without requesting chapter pages.
    static int directoryCount(BookSource site,String url,Document doc){
        int size=links(site,url,doc).size();
        return size==0?0:ranges(site,url,doc,size,null);
    }
    private static int ranges(BookSource site,String url,Document doc,int size,List<Track> out){
        TreeMap<Integer,Element> ranges=new TreeMap<>();
        URI base=URI.create(url);
        for(Element a:doc.select("a[href]")){
            Matcher m=RANGE.matcher(a.text());
            if(!m.matches())continue;
            String more=a.absUrl("href");
            if(!site.accepts(more)||more.contains("#"))continue;
            URI dest=URI.create(more);
            int lo=Integer.parseInt(m.group(1)),hi=Integer.parseInt(m.group(2));
            if(lo<=size||hi<lo||hi>LIMIT||hi-lo>=1000)continue;
            if(site==BookSource.YB){
                if(!dest.getPath().equals(base.getPath().replaceFirst("/[0-9]+$","/"+(lo-1))))continue;
            }else if(!dest.getPath().equals(base.getPath())||!more.contains("page=")||more.contains("sort=desc"))continue;
            ranges.put(lo,a);
        }
        for(Map.Entry<Integer,Element> range:ranges.entrySet()){
            Element a=range.getValue();Matcher m=RANGE.matcher(a.text());
            if(!m.matches()||range.getKey()!=size+1)break;
            int hi=Integer.parseInt(m.group(2));
            if(out!=null){
                String ref=a.absUrl("href")+ROW;
                for(int i=0;out.size()<hi;i++)add(out,"",ref+i);
            }
            size=hi;
        }
        return size;
    }
    private static int number(String title){
        Matcher m=NUMBER.matcher(title);return m.find()?Integer.parseInt(m.group(1)):-1;
    }
    private static void add(List<Track> list,String title,String ref){
        int n=list.size()+1;
        if(title.isEmpty()||title.matches("[0-9]+"))title="第"+(title.isEmpty()?n:title)+"集";
        list.add(new Track(n,title,ref));
    }
    private static Map<String,String> links(BookSource site,String url,Document doc){
        String selector;
        switch(site){
            case LIAN:selector=".plist a[href],.playlist a[href]";break;
            case YB:selector="a[href*=/book/ting/]";break;
            case SY:selector="a[href*=/audio/]";break;
            case PS:case XS:selector=".post_list_li h2 a,.playlist a,.chapter-list a";break;
            default:selector="#playlist a,.playlist a,.plist a,.ul-36 li a,#yuedu li a,.play-list a,"
                +".chapter-list a,.chapter-list-data a,.list-chapter a,.episodes a,.episode-list a,"
                +"#chapterlist a,.book-listen a,.play_list a,.play-list-box a,.book-chapter a,a[data-episode]";
        }
        LinkedHashMap<String,String> links=new LinkedHashMap<>();
        String album=URI.create(url).getPath().replaceFirst("/$","");
        for(Element a:doc.select(selector)){
            String href=a.absUrl("href").split("#",2)[0];
            if(!site.accepts(href)||href.equals(url)||href.equals(site.home()))continue;
            String path=URI.create(href).getPath();
            if(site==BookSource.LIAN&&!path.matches(Pattern.quote(album)+"-\\d+"))continue;
            if((site==BookSource.T13||site==BookSource.T29)
                &&!path.matches("/(?:play|tingshu|ting)/.+"))continue;
            String title=a.text().trim();
            if(title.isEmpty())title=a.attr("title").trim();
            if(title.matches("下一页|上一页|升序|降序|倒序|正序|首页|尾页|更多|全部章节|立即收听|登录|注册|.*开通会员.*")
                ||RANGE.matcher(title).matches()&&href.contains("page="))continue;
            if(title.length()>180)continue;
            if(!links.containsKey(href)||links.get(href).isEmpty())links.put(href,title);
            if(links.size()>=LIMIT)break;
        }
        return links;
    }
    private static List<Track> rows(BookSource site,String url,Document doc){
        Map<String,String> links=links(site,url,doc);
        ArrayList<String> urls=new ArrayList<>(links.keySet());
        if(urls.size()>1&&number(links.get(urls.get(urls.size()-1)))>=0
            &&number(links.get(urls.get(0)))>number(links.get(urls.get(urls.size()-1))))Collections.reverse(urls);
        List<Track> out=new ArrayList<>();
        for(String u:urls)add(out,links.get(u),u+PLAY);
        return out;
    }
    static String chapter(String ref,OnlineCatalog.Fetch fetch)throws IOException{
        if(!isTrack(ref))throw new IOException("分集无效");
        if(!ref.contains(ROW))return original(ref);
        String cached=chapters.get(ref);
        if(cached!=null)return cached;
        String page=ref.substring(0,ref.indexOf(ROW));
        List<Track> part=rows(BookSource.fromUrl(page),page,Jsoup.parse(fetch.get(page),page));
        int index=Integer.parseInt(ref.substring(ref.indexOf(ROW)+ROW.length()));
        if(index>=part.size())throw new IOException("本页分集不可用");
        for(int i=0;i<part.size();i++)chapters.put(page+ROW+i,original(part.get(i).sourceUri));
        return original(part.get(index).sourceUri);
    }

    private static final Pattern FIELD=Pattern.compile("(?i)(?:^|[\\s,;{'\"])(?:audioUrl|audio_url|audioSrc|mp3|m4a|videourl|now|play_url|musicUrl|mp3url|file|audio|url)\\b['\"]?\\s*[:=]\\s*['\"]([^'\"\\s<>]{1,4096})['\"]");
    private static final Pattern EXT=Pattern.compile("(?i).*\\.(?:mp3|aac|m4a|ogg|opus|flac|wav|mp4|webm|m3u8)(?:\\?.*)?$");
    private static final Pattern PARTS=Pattern.compile("\\b(url\\d+)\\s*=\\s*['\"](https://[^'\"\\s]{1,2048})['\"]\\s*\\+\\s*(murl\\d+)\\s*\\+\\s*['\"]([^'\"\\s]{0,2048})['\"]");
    private static String clean(String text){
        return text.replace("\\\"","\"").replace("\\/","/").replace("\\u0026","&").replace("&amp;","&");
    }
    static String safeMedia(String page,String value){
        try{
            if(value==null||value.trim().isEmpty()||value.startsWith("#"))return "";
            URI u=URI.create(page).resolve(value.trim());
            String h=u.getHost();
            if(h==null||!h.equals(u.getRawAuthority())||!h.matches("(?i)[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.[a-z]{2,24}")
                ||h.matches("(?i).*\\.(?:local|internal|localhost|lan|home|test|invalid|onion)")||u.toString().length()>4096)return "";
            if(!"https".equals(u.getScheme())&&!(BookSource.YB.accepts(page)&&BookSource.YB.accepts(u.toString())))return "";
            if(u.getPath()==null||u.getPath().length()<2||u.getPath().matches("(?i).*\\.(html?|js|css|jpg|jpeg|gif|png|webp|svg)$"))return "";
            return u.toString();
        }catch(Exception e){return "";}
    }
    private static List<String> files(Document doc){
        String page=doc.location();
        LinkedHashSet<String> urls=new LinkedHashSet<>();
        for(Element e:doc.select("audio[src],audio source[src],video[src],video source[src],[data-audio],[data-mp3],a[download][href]")){
            String attr=e.hasAttr("data-audio")?"data-audio":e.hasAttr("data-mp3")?"data-mp3":e.hasAttr("href")?"href":"src";
            String media=safeMedia(page,e.absUrl(attr));
            if(!media.isEmpty()&&(!attr.equals("href")||EXT.matcher(media).matches()))urls.add(media);
        }
        for(Element e:doc.select("script:not([src])")){
            String text=clean(e.data());
            Matcher field=FIELD.matcher(text);
            while(field.find()){
                String v=field.group(1);
                if(!EXT.matcher(v).matches()&&!field.group().toLowerCase(Locale.ROOT).contains("audiourl"))continue;
                String media=safeMedia(page,v);if(!media.isEmpty())urls.add(media);
            }
            Matcher parts=PARTS.matcher(text);
            while(parts.find()){
                Matcher ext=Pattern.compile("\\b"+parts.group(3)+"\\s*=\\s*['\"](\\.(?:mp3|m4a|aac))['\"]").matcher(text);
                if(ext.find()&&text.contains("mp3:")&&text.contains("+"+parts.group(1)+"+")){
                    String media=safeMedia(page,parts.group(2)+ext.group(1)+parts.group(4));
                    if(!media.isEmpty())urls.add(media);
                }
            }
        }
        return new ArrayList<>(urls);
    }
    static String direct(String page,OnlineCatalog.Fetch fetch,int index)throws IOException{
        return direct(page,fetch,index,new String[]{page});
    }
    static String direct(String page,OnlineCatalog.Fetch fetch,int index,String[] origin)throws IOException{
        BookSource site=BookSource.fromUrl(page);
        if(site==null||!site.pageCatalog())throw new IOException("无效来源");
        if(EXT.matcher(page).matches())return safeMedia(page,page);
        Document doc=Jsoup.parse(fetch.get(page),page);
        List<String> audio=files(doc);
        if(index<audio.size())return audio.get(index);
        if(OnlineCatalog.challenge(doc.title())||doc.selectFirst("#challenge-form,iframe[src*=captcha]")!=null)throw new OnlineCatalog.Verify();
        Element frame=doc.selectFirst("iframe#play,iframe#player,iframe[src*=player],iframe[src*=/play/]");
        if(frame!=null){
            String child=frame.absUrl("src");
            if(site.accepts(child)&&!child.equals(page)){
                audio=files(Jsoup.parse(fetch.get(child),child));
                if(index<audio.size()){origin[0]=child;return audio.get(index);}
            }
        }
        return "";
    }
    static final class Stream {
        final String url,referer;
        Stream(String url,String referer){this.url=url;this.referer=referer;}
        boolean hls(){return url.toLowerCase(Locale.ROOT).matches(".*[.]m3u8(?:[?#].*)?");}
    }
    static String resolve(String ref)throws IOException{return stream(ref).url;}
    static Stream stream(String ref)throws IOException{
        BookSource site=BookSource.fromUrl(ref);
        OnlineCatalog.Fetch fetch=u->OnlineCatalog.read(site,u,null);
        String page=chapter(ref,fetch);
        // Use the selected mobile chapter directly. A separate desktop request could
        // fail or time out before the page had a chance to populate its player.
        if(site==BookSource.LIAN&&LianPage.chapter(page)&&!ref.contains(FILE)){
            String target=LianPage.mobile(page);
            String media=PageAudio.read(target);
            if(media.isEmpty())throw new LianPage.Failure("网页未取得音频地址");
            return new Stream(media,target);
        }
        int index=ref.contains(FILE)?Integer.parseInt(ref.substring(ref.indexOf(FILE)+FILE.length())):0;
        String[] origin={page};
        String audio=direct(page,u->OnlineCatalog.read(site,u,null,u.equals(page)?site.home():page),index,origin);
        if(audio.isEmpty()&&!ref.contains(FILE))audio=PageAudio.read(page);
        if(audio.isEmpty())throw new FileNotFoundException("未获得公开音频");
        return new Stream(audio,origin[0]);
    }
}
