package com.tingshubox.app;

import android.content.SharedPreferences;
import android.os.Handler;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.json.JSONObject;

/** Supplemental public album metadata, isolated by edition URL. */
final class CardDetails {
    private static final Pattern LABEL=Pattern.compile("^(作\\s*者|演\\s*播|播音|主播|讲述|类型|分\\s*类|状\\s*态|集\\s*数)\\s*[:：]\\s*(.+)$");
    private static final Pattern TOTAL=Pattern.compile("(?:共计?|下载\\s*[:：]|章节列表|全部章节|全书)\\s*(\\d{1,5})\\s*[集章回段]");
    private static final Pattern ROW_TOTAL=Pattern.compile(
        "(?:全书共?|共计?|總計|总计|全集|集数|章节数|更新至|连载至|更新到|更新到第|更新至第|连载至第)\\s*[:：]?\\s*第?\\s*(\\d{1,5})\\s*[集章回段]");
    static int listedCount(String text){
        Matcher match=ROW_TOTAL.matcher(text);
        int max=0;
        while(match.find())max=Math.max(max,Integer.parseInt(match.group(1)));
        return max;
    }
    private static final Pattern SY_TOTAL=Pattern.compile("\"totalChapters\"\\s*:\\s*(\\d{1,5})\\b");
    private static final Pattern PREFIX=Pattern.compile("^[\\[【](玄幻|都市|言情|武侠|推理|悬疑|科幻|穿越|恐怖|惊悚|历史|评书|仙侠)[】\\]]\\s*");
    private static final Map<String,Book> latest=Collections.synchronizedMap(new LinkedHashMap<String,Book>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,Book> e){return size()>360;}
    });
    static String title(Book b){return PREFIX.matcher(b.title).replaceFirst("");}
    static String credits(Book b){
        String a=b.author.trim().replaceFirst("^(?:作者|作家)[:：]\\s*","").replaceFirst("\\s+著$","");
        String t=b.teller.trim().replaceFirst("^(?:演播|播音|主播)[:：]\\s*","").replaceFirst("\\s+演播$","");
        if(a.matches("未知|暂无|有声书|佚名作者"))a="";
        if(t.matches("未知|暂无|有声书|佚名"))t="";
        return t.isEmpty()?a:a.isEmpty()||a.equals(t)?t:t+" · "+a;
    }
    static String image(Element row){return CoverLinks.image(row);}
    private static String clean(String value,int max){
        String s=value.replace('\u00a0',' ').replaceAll("\\s+"," ").trim();
        return s.substring(0,Math.min(max,s.length()));
    }
    static Book parse(String url,Document d){
        Book base=new Book("web:"+url,"","","","",0);
        BookSource site=BookSource.of(base);
        if(site==null||OnlineCatalog.challenge(d.title()))return base;
        String cover=CoverLinks.onPage(d);
        if(cover.isEmpty()&&(site!=BookSource.LE&&site!=BookSource.JZ&&site!=BookSource.SY
                ||d.select("img").size()==1))cover=image(d.body());
        String teller="",author="",genre="",state="";
        int count=0;
        String intro=d.select("meta[name=description],meta[property=og:description]").attr("content");
        if(intro.isEmpty())intro=d.select(".intro,.book-intro,.book-desc,.book-introduction,.description").text();
        for(Element line:d.select("p,dd,li,.author,.anchor,.book-author,.book-boyin,.info>div")){
            String text=clean(line.text(),150);
            Matcher m=LABEL.matcher(text);if(!m.matches()||text.length()>120)continue;
            String value=m.group(2).split("\\s+(?:更新|作者|播音|演播|状态|类型)[:：]",2)[0].trim();
            switch(m.group(1).replace(" ","")){
                case "作者":if(author.isEmpty())author=value;break;
                case "播音":case "主播":case "演播":case "讲述":if(teller.isEmpty())teller=value;break;
                case "类型":case "分类":if(genre.isEmpty()&&value.length()<15)genre=value;break;
                case "状态":if(state.isEmpty())state=value;break;
                case "集数":if(value.matches("\\d{1,5}集?"))count=Integer.parseInt(value.replace("集",""));break;
            }
            if(!author.isEmpty()&&!teller.isEmpty()&&!state.isEmpty()&&!genre.isEmpty())break;
        }
        if(genre.isEmpty()){
            for(Element e:d.select(".bread a,.breadcrumb a,.crumb a,.book-category a,meta[property=og:novel:category]")){
                String label=e.hasAttr("content")?e.attr("content"):e.text().trim();
                if(label.length()<22&&(NovelFilter.isNovelCategory(label)||label.contains("评书")
                    ||label.contains("言情")||label.contains("儿童")||Discovery.officeBusinessTags(label)))genre=label;
            }
        }
        if(genre.isEmpty()&&d.title().matches(".*有[声聲]小[说說].*"))genre="有声小说";
        String text=clean(d.body().text(),1300);
        Matcher total=TOTAL.matcher(text);
        if(total.find())count=Math.max(count,Integer.parseInt(total.group(1)));
        count=Math.max(count,listedCount(text));
        if(site==BookSource.SY){
            Matcher n=SY_TOTAL.matcher(d.select("script").html().replace("\\\"","\""));
            if(n.find())count=Integer.parseInt(n.group(1));
            String[] pieces=d.title().split("\\|");
            if(pieces.length>=3)teller=String.join("、",Arrays.copyOf(pieces,pieces.length-2));
            intro=intro.replaceFirst("^播音[:：][^。]{1,50}。\\s*","");
        }
        if(count==0&&site.pageCatalog()&&site!=BookSource.SY&&d.selectFirst("a.dirurl[href]")==null)
            count=Math.max(count,SiteTracks.directoryCount(site,url,d));
        if(state.isEmpty())state=text.substring(0,Math.min(90,text.length()));
        Book b=new Book(base.id,"",clean(teller,80),clean(author,60),cover,count);
        b.intro=clean(intro,260);b.genre=genre;
        b.romanceMetadata=Discovery.romanceTags(d.select(".book-tags a,.book-category a,.book-info .tags a,[itemprop=genre]").text())
                ||Discovery.romanceTags(d.select("meta[property=og:novel:category]").attr("content"));
        b.siteState=state.matches(".*(连载|連載|未完|更新中).*")?2:state.matches(".*(完结|完結|完本|全本).*")?1:0;
        return b;
    }
    static void capture(String url,Document doc){
        try{
            Book b=parse(url,doc);
            if(b.romanceMetadata||!b.genre.isEmpty()||!b.cover.isEmpty()||b.count>0||!b.teller.isEmpty()||!b.intro.isEmpty())latest.put(b.id,b);
        }catch(RuntimeException ignored){}
    }
    static Book captured(Book book){return merge(book,latest.get(book.id));}
    static Book merge(Book b,Book extra){
        if(extra==null||!extra.id.equals(b.id))return b;
        Book out=new Book(b.id,b.title,b.teller.isEmpty()?extra.teller:b.teller,b.author.isEmpty()?extra.author:b.author,
            extra.cover.isEmpty()?b.cover:extra.cover,Math.max(extra.count,b.count));
        out.alternateCover=!b.cover.isEmpty()&&!b.cover.equals(out.cover)?b.cover:b.alternateCover;
        out.genre=(b.genre.isEmpty()||b.genre.equals("未分类")||b.genre.equals("有声小说")&&!extra.genre.isEmpty())?extra.genre:b.genre;
        if(out.genre.equals("玄幻"))out.genre="玄幻奇幻";
        out.intro=b.intro.isEmpty()?extra.intro:b.intro;
        out.siteState=extra.siteState==0?b.siteState:extra.siteState;
        out.romanceMetadata=Discovery.romance(b)||Discovery.romance(extra);
        out.newsMetadata=Discovery.news(b)||Discovery.news(extra);
        out.officeBusinessMetadata=Discovery.officeBusiness(b)||Discovery.officeBusiness(extra);
        out.childMetadata=Discovery.forChildren(b)||Discovery.forChildren(extra);
        out.siteDate=b.siteDate;return out;
    }
    private final SharedPreferences prefs,cache;
    private final Handler main;
    private final java.util.function.Consumer<Book> changed;
    private final ExecutorService io=Executors.newFixedThreadPool(2);
    private final Set<String> loading=new HashSet<>();
    private final Map<String,Long> failed=new HashMap<>();
    private final Map<String,Book> stored=new HashMap<>();
    private final ArrayDeque<Book> next=new ArrayDeque<>();
    // One low-priority slot for books that cannot be shown until their total is known.
    private final Map<String,Book> checks=new LinkedHashMap<>();
    private final Set<String> attempted=new HashSet<>();
    private String checking="";
    private boolean closed;
    void resetChecks(){
        checks.clear();attempted.clear();
    }
    void checkCounts(Collection<Book> candidates,int budget){
        checks.clear();
        for(Book b:candidates){
            if(attempted.size()+checks.size()>=budget)break;
            if(!b.web||loading.contains(b.id)||attempted.contains(b.id)||latest.containsKey(b.id)
                    ||stored.get(b.id)!=null||failed.getOrDefault(b.id,0L)>System.currentTimeMillis())continue;
            checks.put(b.id,b);
        }
        pump();
    }
    private Book takeCheck(){
        Iterator<Book> it=checks.values().iterator();
        Book b=it.next();it.remove();attempted.add(b.id);return b;
    }
    CardDetails(SharedPreferences prefs,SharedPreferences cache,Handler main,java.util.function.Consumer<Book> changed){
        this.prefs=prefs;this.cache=cache;this.main=main;this.changed=changed;
    }
    Book show(Book b){
        if(!b.web)return b;
        Book details=latest.get(b.id);
        if(details==null){
            details=stored.get(b.id);
            if(details==null&&!stored.containsKey(b.id)){
                try{
                    JSONObject json=new JSONObject(cache.getString(b.id,"{}"));
                    if(System.currentTimeMillis()-json.optLong("saved")<8*3600000L)details=Book.fromJson(json);
                }catch(Exception ignored){}
                stored.put(b.id,details);
            }
        }
        return merge(b,details);
    }
    void visible(List<Book> list,int first,int end){
        next.clear();
        for(int i=Math.max(0,first);i<Math.min(list.size(),end);i++){
            Book b=list.get(i);
            BookSource site=BookSource.of(b);
            if(!b.web||site==null||loading.contains(b.id)||!site.enabled(prefs))continue;
            Book view=show(b);
            if(latest.containsKey(b.id)||stored.get(b.id)!=null||failed.getOrDefault(b.id,0L)>System.currentTimeMillis())continue;
            if(view.cover.isEmpty()||view.count<=0||view.intro.isEmpty()||credits(view).isEmpty())next.add(b);
        }
        pump();
    }
    private void pump(){
        while(!closed&&loading.size()<2){
            boolean background=next.isEmpty();
            if(background&&(!checking.isEmpty()||checks.isEmpty()))return;
            Book b=background?takeCheck():next.removeFirst();
            BookSource s=BookSource.of(b);
            checks.remove(b.id);
            if(!s.enabled(prefs)||!loading.add(b.id))continue;
            if(background)checking=b.id;
            io.execute(()->{
                String u=b.id.substring(4);
                try{
                    String html=s.online()?OnlineCatalog.read(s,u,null):WebBooks.html(u);
                    if(!Thread.currentThread().isInterrupted())capture(u,Jsoup.parse(html,u));
                }catch(Exception ignored){}
                main.post(()->{
                    if(closed)return;
                    loading.remove(b.id);
                    if(background)checking="";
                    Book extra=latest.get(b.id);
                    if(extra==null)failed.put(b.id,System.currentTimeMillis()+180000L);
                    else if(s.enabled(prefs)){
                        stored.put(b.id,extra);
                        try{
                            if(cache.getAll().size()>=450)cache.edit().clear().apply();
                            cache.edit().putString(b.id,extra.toJson().put("saved",System.currentTimeMillis()).toString()).apply();
                        }catch(Exception ignored){}
                        changed.accept(b);
                    }
                    pump();
                });
            });
        }
    }
    void close(){closed=true;io.shutdownNow();next.clear();}
}
