package com.tingshubox.app;

import android.content.*;
import android.os.Handler;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One library for the five tabs. State belongs to the main thread, checks and storage to workers. */
final class HomeStock {
    static final int FRONT=1000,LOW=500,BACK=1000;
    static final long LIFE=24*3600000L;
    static int transfer(int ahead,int available){
        return ahead>LOW?0:Math.min(available,FRONT-Math.max(0,ahead));
    }
    static long delay(int misses){
        return Math.min(3600000L,30000L<<Math.min(7,Math.max(0,misses-1)));
    }
    interface Check {Book read(Book b,boolean countCached)throws Exception;}
    static Book inspect(Book b,boolean cached,Covers art)throws Exception{
        BookSource source=BookSource.of(b);
        return inspect(b,cached,art,url->source.online()?OnlineCatalog.read(source,url,null):WebBooks.html(url));
    }
    static Book inspect(Book b,boolean cached,Covers art,OnlineCatalog.Fetch fetch)throws Exception{
        if(!cached){
            if(b.web)b=HomeMetadata.read(b,fetch);
            else b=b.withCount(new Catalog275().count(b));
        }
        if(b.count<=0)throw new IOException("未识别集数");
        if(!eligible(b))return b;
        if(!art.prepare(b))throw new IOException("封面未加载成功");
        return b;
    }
    private final Map<BookSource,String> problems=new EnumMap<>(BookSource.class);
    String problem(BookSource s){return s==null?null:problems.get(s);}
    private static boolean eligible(Book b){
        return b.available()&&!b.title.trim().isEmpty()&&!b.title.trim().equals("未命名专辑")
                &&(Discovery.onHome(b,2)||Discovery.onHome(b,4));
    }
    private final Handler main;
    private final SharedPreferences prefs;
    private final StockStore store;
    private final Check check;
    private final Consumer<Book> change;
    private final Map<String,StockStore.Row> known=new LinkedHashMap<>();
    private final Map<String,Book> ready=new LinkedHashMap<>(),early=new LinkedHashMap<>(),jobs=new HashMap<>();
    private final Set<String> waiting=new HashSet<>();
    private final EnumMap<BookSource,ArrayDeque<Book>> queues=new EnumMap<>(BookSource.class);
    private final ArrayDeque<BookSource> turn=new ArrayDeque<>();
    private final Map<String,Future<?>> active=new HashMap<>();
    private final Map<BookSource,Long> cooldown=new EnumMap<>(BookSource.class);
    private final ExecutorService disk=Executors.newSingleThreadExecutor(),pool=Executors.newFixedThreadPool(3);
    private final Runnable tick=this::pump;
    private boolean paused=true,closed,restored,scheduled;
    private int generation;
    private final int[] passed=new int[5];
    private final Map<String,Integer> novels=new HashMap<>(),stories=new HashMap<>(),ongoing=new HashMap<>();
    private int total(int channel){return (channel==4?stories:channel==3?ongoing:novels).size();}
    private void count(Book b,int delta){
        if(b==null)return;
        boolean story=Discovery.matchesChannel(b,4);
        String key=Discovery.homeKey(b);
        adjust(story?stories:novels,key,delta);
        if(!story&&b.siteState!=1)adjust(ongoing,key,delta);
    }
    private void adjust(Map<String,Integer> map,String key,int delta){
        int n=map.getOrDefault(key,0)+delta;
        if(n<1)map.remove(key);else map.put(key,n);
    }
    private void admit(Book b){count(ready.put(b.id,b),-1);count(b,1);}
    private Book withdraw(String id){
        Book b=ready.remove(id);count(b,-1);return b;
    }
    private long seedChecked;
    HomeStock(Context app,Handler main,Check check,Consumer<Book> change){
        this.main=main;this.check=check;this.change=change;
        prefs=app.getSharedPreferences("tingbox_library",0);
        store=new StockStore(app);
        disk.execute(()->{
            List<StockStore.Row> saved=new ArrayList<>();
            try{saved.addAll(store.read());}catch(android.database.SQLException ignored){}
            main.post(()->{
                if(closed)return;
                for(StockStore.Row r:saved){
                    if(BookSource.of(r.book)==null||known.containsKey(r.book.id))continue;
                    if(r.misses>0&&withdraw(r.book.id)!=null)change.accept(r.book);
                    known.put(r.book.id,r);queue(r.book,r.checked>0&&r.misses==0);
                }
                restored=true;offer(early.values());early.clear();schedule(0);
            });
        });
    }
    private void save(List<StockStore.Row> rows,boolean onlyNew){
        if(rows.isEmpty()||closed)return;
        disk.execute(()->{try{store.save(rows,onlyNew);}catch(android.database.SQLException ignored){}});
    }
    void seed(Book b,long checked){
        seedChecked=checked;
        StockStore.Row prior=known.get(b.id);
        if(eligible(b)&&BookSource.of(b)!=null&&BookSource.of(b).enabled(prefs)
                &&!ready.containsKey(b.id)&&(prior==null||prior.misses==0))admit(b);
    }
    boolean tracked(Book b){return known.containsKey(b.id)||early.containsKey(b.id);}
    Book view(Book b){return ready.getOrDefault(b.id,b);}
    boolean contains(Book b){return ready.containsKey(b.id)&&BookSource.of(b).enabled(prefs);}
    Collection<Book> books(){return ready.values();}
    void offer(Collection<Book> books){
        if(closed)return;
        List<StockStore.Row> insert=new ArrayList<>();
        for(Book b:books){
            if(!b.available()||BookSource.of(b)==null||!BookSource.of(b).enabled(prefs)
                    ||!Discovery.homeCandidate(b,2)&&!Discovery.homeCandidate(b,4)
                      &&!(b.web&&!Discovery.hiddenGenre(b)&&!Discovery.forChildren(b)&&NovelFilter.unlabelled(b)))continue;
            if(!restored){early.putIfAbsent(b.id,b);continue;}
            StockStore.Row old=known.get(b.id);
            if(old!=null){
                if((old.book.cover.isEmpty()&&!b.cover.isEmpty()||b.count>old.book.count)
                        &&!active.containsKey(b.id)&&!ready.containsKey(b.id)){
                    known.put(b.id,new StockStore.Row(b,0,0,0));queue(b,true);
                }
                continue;
            }
            Book initial=ready.get(b.id);
            StockStore.Row row=new StockStore.Row(initial==null?b:initial,initial==null?0:seedChecked,0,0);
            known.put(b.id,row);insert.add(row);queue(row.book,initial!=null);
        }
        save(insert,true);schedule(100);
    }
    private void queue(Book b,boolean first){
        if(!waiting.add(b.id))return;
        BookSource s=BookSource.of(b);
        ArrayDeque<Book> q=queues.computeIfAbsent(s,k->new ArrayDeque<>());
        if(q.isEmpty())turn.add(s);
        if(first)q.addFirst(b);else q.addLast(b);
    }
    void sourcesChanged(){
        problems.clear();
        for(Book b:new ArrayList<>(ready.values()))if(!BookSource.of(b).enabled(prefs)){
            withdraw(b.id);
            if(known.containsKey(b.id))queue(b,true);
        }
        Arrays.fill(passed,0);
    }
    void depth(int channel,int available){passed[channel]=Math.max(0,total(channel)-available);}
    private boolean needs(int channel){return total(channel)-passed[channel]<FRONT+BACK;}
    private boolean room(Book b){
        if(Discovery.matchesChannel(b,4))return needs(4);
        return needs(0)||needs(1)||needs(2)||needs(3)&&b.siteState!=1;
    }
    private void schedule(long ms){
        if(closed||paused||!restored||scheduled)return;
        scheduled=true;main.postDelayed(tick,ms);
    }
    private void pump(){
        scheduled=false;
        if(closed||paused)return;
        long now=System.currentTimeMillis();
        int skips=turn.size();
        while(!turn.isEmpty()&&active.size()<3&&skips-->0){
            BookSource s=turn.remove();
            ArrayDeque<Book> q=queues.get(s);
            int used=0;for(Book b:jobs.values())if(BookSource.of(b)==s)used++;
            if(s.enabled(prefs)&&used<2&&cooldown.getOrDefault(s,0L)<=now){
                for(int n=q.size();n>0;n--){
                    Book b=q.remove();StockStore.Row row=known.get(b.id);
                    if(row.due>now||!room(b)&&row.checked==0){q.addLast(b);continue;}
                    waiting.remove(b.id);launch(row);skips=turn.size()+1;break;
                }
            }
            if(!q.isEmpty())turn.add(s);
        }
        if(!turn.isEmpty()&&active.isEmpty())schedule(5000);
    }
    private void launch(StockStore.Row row){
        Book b=row.book;
        int token=generation;
        long age=System.currentTimeMillis()-row.checked;
        boolean cached=row.checked>0&&age>=0&&age<LIFE;
        jobs.put(b.id,b);
        active.put(b.id,pool.submit(()->{
            Book value=null;long limited=0;String issue="";
            try{value=check.read(b,cached);}
            catch(Catalog275.RateLimited e){limited=Math.max(60000,e.retryMillis);}
            catch(OnlineCatalog.Verify ex){issue="详情页访问受限，请在书源中验证";}
            catch(Exception ex){
                String m=ex.getMessage();
                issue="未识别集数".equals(m)||"封面未加载成功".equals(m)?m:"详情请求失败";
            }
            String reason=limited>0?"请求频繁，稍后重试":issue;
            Book result=value;long wait=limited;
            main.post(()->{
                if(closed||token!=generation)return;
                jobs.remove(b.id);active.remove(b.id);
                BookSource source=BookSource.of(b);
                long now=System.currentTimeMillis();
                if(wait>0)cooldown.put(source,now+wait);
                if(!source.enabled(prefs)){
                    queue(b,false);schedule(250);return;
                }
                StockStore.Row next;
                if(result!=null&&b.id.equals(result.id)&&eligible(result)){
                    next=new StockStore.Row(result,cached?row.checked:now,0,0);
                    problems.remove(source);admit(result);change.accept(result);
                }else{
                    int misses=row.misses+1;


                    next=new StockStore.Row(b,cached?row.checked:0,now+(result!=null?LIFE:Math.max(wait,delay(misses))),misses);
                    String why=result==null?reason:result.count<=300&&!Discovery.matchesChannel(result,4)?"小说未超过300集":"分类不符合首页要求";
                    boolean removed=withdraw(b.id)!=null;
                    if(!why.equals(problems.put(source,why))||removed)change.accept(b);
                    queue(b,false);
                }
                known.put(b.id,next);save(Collections.singletonList(next),false);
                schedule(cached?0:350);
            });
        }));
    }
    void pause(){
        paused=true;main.removeCallbacks(tick);scheduled=false;generation++;
        for(Future<?> f:active.values())f.cancel(true);
        for(Book b:jobs.values())queue(b,false);
        jobs.clear();active.clear();
    }
    void resume(){paused=false;schedule(50);}
    void resetCovers(){
        pause();
        ready.clear();novels.clear();ongoing.clear();stories.clear();Arrays.fill(passed,0);
        for(StockStore.Row r:known.values())if(r.checked>0)queue(r.book,true);
    }
    void close(){
        closed=true;pause();
        pool.shutdownNow();disk.execute(store::close);disk.shutdown();
    }
}
