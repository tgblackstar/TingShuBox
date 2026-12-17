package com.tingshubox.app;

import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.Handler;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.JSONArray;

/** Keep versions discovered through search, directory pages and completed album loads.
 * A supplemental result can upgrade an existing work, never add a different search hit. */
final class EditionIndex {
    private static final String SAVED="known_editions_32";
    private final Map<String,Map<String,Book>> byTitle=new HashMap<>();
    private final LinkedHashMap<String,Book> recent=new LinkedHashMap<>();
    private final SharedPreferences prefs,cache;
    private final Handler main;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<String,Long> checked=new HashMap<>();
    private final Map<String,Integer> pages=new HashMap<>();
    private final LinkedHashSet<String> visible=new LinkedHashSet<>();
    private final Consumer<List<Book>> update;
    private final Catalog275 catalog;
    private long next;
    private boolean busy,closed;
    private int generation;
    EditionIndex(SharedPreferences prefs,SharedPreferences cache,Handler main,Catalog275 catalog,Consumer<List<Book>> update){
        this.prefs=prefs;this.cache=cache;this.main=main;this.catalog=catalog;this.update=update;
    }
    void restore(AssetManager assets){
        try(InputStream in=assets.open("editions.json");Scanner reader=new Scanner(in,"UTF-8")){
            JSONArray data=new JSONArray(reader.useDelimiter("\\A").next());
            for(int i=0;i<data.length();i++)index(Book.fromJson(data.getJSONObject(i)),false);
        }catch(Exception ignored){}
        for(Book b:Listening.read(cache,SAVED))index(b,true);
    }
    private void index(Book b,boolean remember){
        if(!b.available()||b.title.isEmpty())return;
        String title=Discovery.homeKey(b);
        Map<String,Book> versions=byTitle.computeIfAbsent(title,k->new LinkedHashMap<>());
        Book old=versions.get(b.id);
        if(old!=null&&old.count>b.count)return;
        versions.put(b.id,b);
        if(!remember)return;
        recent.remove(b.id);recent.put(b.id,b);
        if(recent.size()>720){
            Iterator<Book> it=recent.values().iterator();
            Book oldest=it.next();it.remove();
            String key=Discovery.homeKey(oldest);
            Map<String,Book> group=byTitle.get(key);
            group.remove(oldest.id);
            if(group.isEmpty())byTitle.remove(key);
        }
    }
    void remember(Collection<Book> rows){
        if(rows.isEmpty()||closed)return;
        for(Book b:rows)index(b,true);
        main.removeCallbacks(save);main.postDelayed(save,500);
    }
    private final Runnable save=this::persist;
    private void persist(){
        cache.edit().putString(SAVED,Listening.encode(new ArrayList<>(recent.values()))).apply();
    }
    Collection<Book> forBook(Book b){
        Map<String,Book> group=byTitle.get(Discovery.homeKey(b));
        return group==null?Collections.emptyList():group.values();
    }
    void expand(List<Book> rows){
        Set<String> seen=new HashSet<>();
        int n=rows.size();
        for(int i=0;i<n;i++){
            Book b=rows.get(i);
            if(seen.add(Discovery.homeKey(b)))rows.addAll(forBook(b));
        }
    }
    // One lookup at a time. Don't use the foreground API job that owns playback and search.
    void window(List<Book> rows,int first,int end){
        pause();
        if(closed||!BookSource.BASE.enabled(prefs))return;
        for(int i=Math.max(0,first);i<Math.min(rows.size(),end);i++){
            Book row=rows.get(i);
            String title=Discovery.homeKey(row);
            if(!title.equals(row.id)&&title.length()>=2&&title.length()<=40)visible.add(title);
        }
        if(!visible.isEmpty())main.postDelayed(pump,850);
    }
    private final Runnable pump=this::lookup;
    private void lookup(){
        if(closed||busy||visible.isEmpty()||!BookSource.BASE.enabled(prefs))return;
        long now=System.currentTimeMillis();
        if(next>now){main.postDelayed(pump,Math.min(next-now,120000));return;}
        String name=null;
        for(String key:visible)if(checked.getOrDefault(key,0L)<now){name=key;break;}
        if(name==null)return;
        String title=name;
        int token=generation,page=pages.getOrDefault(title,1);
        busy=true;next=now+18000;
        worker.execute(()->{
            List<Book> matches=new ArrayList<>();
            long delay=0;
            boolean more=false;
            try{
                Catalog275.Results result=catalog.search(title,page);
                more=result.more&&!result.books.isEmpty()&&page<5;
                for(Book b:result.books)if(b.available()&&title.equals(Discovery.homeKey(b)))matches.add(b);
            }catch(Catalog275.RateLimited limit){delay=Math.max(65000,limit.retryMillis);}
            catch(Exception ignored){delay=30000;}
            long retry=delay;
            boolean pending=more;
            main.post(()->{
                busy=false;
                if(closed)return;
                if(token==generation&&BookSource.BASE.enabled(prefs)){
                    long done=System.currentTimeMillis();
                    if(retry>0)next=done+retry;
                    else{
                        if(pending){
                            pages.put(title,page+1);
                            if(visible.remove(title))visible.add(title);
                        }else{
                            checked.put(title,done+6*3600000L);pages.remove(title);
                        }
                        if(!matches.isEmpty()){remember(matches);update.accept(matches);}
                    }
                }
                main.removeCallbacks(pump);lookup();
            });
        });
    }
    void pause(){visible.clear();main.removeCallbacks(pump);}
    void clear(){
        generation++;pause();main.removeCallbacks(save);
        checked.clear();pages.clear();recent.clear();byTitle.clear();cache.edit().remove(SAVED).apply();
    }
    void close(){
        closed=true;pause();main.removeCallbacks(save);
        if(!recent.isEmpty())persist();
        worker.shutdownNow();
    }
}
