package com.tingshubox.app;

import android.content.SharedPreferences;
import android.os.Handler;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** A paged directory for each provider, independent of interactive search. */
final class HomeSites {
    private final SharedPreferences settings,cache;
    private final Handler handler;
    private final Consumer<List<Book>> onReady;
    private final ExecutorService pool=Executors.newFixedThreadPool(4);
    private final EnumMap<BookSource,List<Book>> saved=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,Future<?>> tasks=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,Integer> versions=new EnumMap<>(BookSource.class);
    private boolean closed;
    private static final long HOUR=3600000L;
    private static String key(BookSource s){return "home_books_"+s.name();}
    HomeSites(SharedPreferences settings,SharedPreferences cache,Handler handler,Consumer<List<Book>> onReady){
        this.settings=settings;this.cache=cache;this.handler=handler;this.onReady=onReady;
    }
    Map<BookSource,List<Book>> read(){
        Map<BookSource,List<Book>> copy=new EnumMap<>(BookSource.class);
        for(BookSource site:BookSource.values())if(site.online()&&cache.contains(key(site))){
            List<Book> rows=Listening.read(cache,key(site));
            rows.removeIf(b->BookSource.of(b)!=site);
            // Before 0.4.23 all unrecognised directory entries used a generic novel label.
            boolean legacy=site.pageCatalog()&&!cache.getBoolean(key(site)+"_typed",false);
            for(Book b:rows){
                if(legacy&&b.genre.equals("有声小说"))b.genre="";
                Discovery.homeKey(b);Discovery.genre(b);
            }
            copy.put(site,rows);
        }
        return copy;
    }
    void restore(Map<BookSource,List<Book>> copy){
        for(BookSource s:copy.keySet())saved.putIfAbsent(s,copy.get(s));
    }
    void include(List<Book> dest){
        for(BookSource site:saved.keySet())if(site.enabled(settings))dest.addAll(saved.get(site));
    }
    void remember(BookSource site,List<Book> rows){remember(site,rows,null,0);}
    private void remember(BookSource site,List<Book> rows,String dest,long now){
        if(closed||!site.enabled(settings)||rows.isEmpty())return;
        LinkedHashMap<String,Book> unique=new LinkedHashMap<>();
        for(Book b:rows)if(BookSource.of(b)==site&&!b.title.isEmpty())unique.putIfAbsent(b.id,b);
        if(unique.isEmpty())return;
        List<Book> old=saved.get(site);
        if(old!=null)for(Book b:old)unique.putIfAbsent(b.id,b);
        List<Book> result=new ArrayList<>(unique.values());
        saved.put(site,result);
        String k=key(site);
        if(dest!=null)positions.put(site,dest);
        int token=revision.getOrDefault(site,0)+1;revision.put(site,token);
        writer.execute(()->{
            String json=Listening.encode(result);
            handler.post(()->{
                if(revision.getOrDefault(site,0)==token&&saved.get(site)==result){
                    SharedPreferences.Editor editor=cache.edit().putString(k,json).putBoolean(k+"_typed",true);
                    if(dest!=null)editor.putString(k+CURSOR,dest).putLong(k+DONE,dest.isEmpty()?now+4*HOUR:0);
                    editor.apply();
                }
            });
        });
    }
    private static final String CURSOR="_cursor43", DONE="_end44";
    private final EnumMap<BookSource,String> positions=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,String> errors=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,Set<String>> visited=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,Integer> misses=new EnumMap<>(BookSource.class);
    private final EnumMap<BookSource,Long> retry=new EnumMap<>(BookSource.class);
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    private final EnumMap<BookSource,Integer> revision=new EnumMap<>(BookSource.class);
    private boolean running;
    private int next;
    private int remaining;
    private final Runnable warm=this::refresh;
    interface Reader {OnlineCatalog.Page load(BookSource s,String url)throws Exception;}
    Reader reader=(s,url)->OnlineCatalog.parse(s,url,OnlineCatalog.read(s,url,null));
    void depth(int n){
        boolean refill=remaining>=HomeStock.FRONT+HomeStock.BACK&&n<HomeStock.FRONT+HomeStock.BACK;
        remaining=n;
        if(refill&&running)schedule();
    }
    void schedule(){
        if(closed)return;
        running=true;
        handler.removeCallbacks(warm);
        handler.post(warm);
    }
    boolean hasMore(){
        long now=System.currentTimeMillis();
        for(BookSource s:BookSource.values())if(s.online()&&s.enabled(settings)&&
                (!saved.containsKey(s)||cache.getLong(key(s)+DONE,0)<=now||tasks.containsKey(s)))return true;
        return false;
    }
    String status(){
        for(BookSource s:BookSource.values())if(s.online()&&s.enabled(settings)&&errors.containsKey(s))
            return s.label+" · "+errors.get(s);
        if(!hasMore())return "目录已读取，当前栏目暂无封面和集数齐全的作品，可先搜索";
        return "正在加载书源目录、封面和集数";
    }
    private void refresh(){
        if(!running||closed||remaining>=HomeStock.FRONT+HomeStock.BACK)return;
        boolean enabled=false;for(BookSource site:BookSource.values())if(site.online()&&site.enabled(settings)){enabled=true;break;}
        if(!enabled)return;
        long now=System.currentTimeMillis();
        BookSource[] sources=BookSource.values();
        for(int i=0;i<sources.length&&tasks.size()<4;i++){
            BookSource s=sources[next++%sources.length];
            if(!s.online()||!s.enabled(settings)||tasks.containsKey(s)||retry.getOrDefault(s,0L)>now)continue;
            String k=key(s);
            if(saved.containsKey(s)&&cache.getLong(k+DONE,0)>now)continue;
            String cursor=positions.getOrDefault(s,saved.containsKey(s)?cache.getString(k+CURSOR,""):"");
            String url=s.accepts(cursor)?cursor:s.catalog();
            int token=versions.getOrDefault(s,0);
            tasks.put(s,pool.submit(()->{
                OnlineCatalog.Page page=new OnlineCatalog.Page();
                String problem="";
                try{
                    page=reader.load(s,url);
                    for(Book b:page.books)Discovery.prepare(b);
                    if(page.verify)problem="请在书源中完成验证";
                    else if(page.books.isEmpty())problem="未识别到书目，稍后重试";
                }catch(OnlineCatalog.Verify ex){problem="访问受限，可在书源中查看";}
                catch(Exception ex){
                    String m=ex.getMessage();
                    problem=m!=null&&m.startsWith("网络返回 ")?m+"，稍后重试":"目录请求失败，稍后重试";
                }
                OnlineCatalog.Page result=page;String message=problem;
                handler.post(()->finish(s,url,token,result,message));
            }));
        }
        handler.removeCallbacks(warm);handler.postDelayed(warm,3000);
    }
    private void finish(BookSource s,String url,int token,OnlineCatalog.Page page,String problem){
        if(closed||!running||token!=versions.getOrDefault(s,0))return;
        tasks.remove(s);
        if(!s.enabled(settings))return;
        long now=System.currentTimeMillis();
        String k=key(s);
        if(!problem.isEmpty()){
            errors.put(s,problem);
            int n=misses.getOrDefault(s,0)+1;misses.put(s,n);
            retry.put(s,now+Math.min(300000L,5000L<<Math.min(n,6)));
            onReady.accept(Collections.emptyList());
        }else{
            errors.remove(s);misses.remove(s);
            Set<String> seen=visited.computeIfAbsent(s,x->new HashSet<>());
            if(url.equals(s.catalog()))seen.clear();
            seen.add(url);
            String dest=page.next;
            if(!s.accepts(dest)||seen.contains(dest))dest="";
            remember(s,page.books,dest,now);
            retry.put(s,now+(dest.isEmpty()?4*HOUR:3500));
            onReady.accept(page.books);
        }
        schedule();
    }
    void cancel(BookSource site){
        versions.put(site,versions.getOrDefault(site,0)+1);
        Future<?> task=tasks.remove(site);
        if(task!=null)task.cancel(true);
        retry.remove(site);errors.remove(site);
    }
    void pause(){
        running=false;handler.removeCallbacks(warm);
        for(BookSource s:BookSource.values())cancel(s);
    }
    void clear(){pause();saved.clear();positions.clear();visited.clear();revision.clear();remaining=0;}
    void close(){closed=true;pause();pool.shutdownNow();writer.shutdown();}
}
