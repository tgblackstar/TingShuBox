package com.tingshubox.app;

import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.io.*;
import org.json.*;

/** Keep the public directories independent of the 275 rate limiter and player. */
final class SiteCatalog {
    private final ExecutorService io=Executors.newFixedThreadPool(2);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final Set<String> seen=new HashSet<>();
    final List<Book> loaded=new ArrayList<>();
    private boolean closed;
    private int generation;
    static final class Lane {
        int next,miss,errors;
        boolean busy,done;
        Future<?> job;
        long due;
        String key(){return "new_ps19";}
    }
    private final Lane ps=new Lane();
    SiteCatalog(SharedPreferences storage){prefs=storage;reset();}
    void cancelRequests(){
        generation++;
        if(ps.job!=null)ps.job.cancel(true);
        ps.busy=false;
    }
    void reset(){
        cancelRequests();loaded.clear();seen.clear();
        ps.next=Math.max(3,prefs.getInt(ps.key()+"_index",0));
        ps.done=false;ps.due=0;ps.miss=ps.errors=0;
    }
    static List<Book> bundled(AssetManager assets){return bundled(assets,"sites.json");}
    static List<Book> bundled(AssetManager assets,String file){
        List<Book> out=new ArrayList<>();
        try(InputStream in=assets.open(file);Scanner s=new Scanner(in,"UTF-8")){
            JSONArray a=new JSONArray(s.useDelimiter("\\A").next());
            for(int i=0;i<a.length();i++){
                Book b=Book.fromJson(a.getJSONObject(i));
                if(b.web&&!b.title.isEmpty()){Discovery.key(b);Discovery.genre(b);out.add(b);}
            }
        }catch(Exception ignored){}
        return out;
    }
    List<Book> cached(){
        return Listening.read(prefs,ps.key());
    }
    void include(List<Book> books){
        for(Book b:books)if(b.web&&seen.add(b.id))loaded.add(b);
    }
    void index(List<Book> books){for(Book b:books)if(b.web)seen.add(b.id);}
    boolean retrying(){return ps.errors>0;}
    boolean more(){return !ps.done;}
    void request(Consumer<List<Book>> callback,Runnable check){
        Lane lane=ps;
        if(closed||lane.busy||lane.done)return;
        long wait=lane.due-SystemClock.uptimeMillis();
        if(wait>0){main.removeCallbacks(check);main.postDelayed(check,wait);return;}
        int token=generation,idx=lane.next;
        String url=WebBooks.directory(idx);
        lane.busy=true;
        lane.job=io.submit(()->{
            try{
                String text=WebBooks.html(url);
                if(!text.contains("pagebar")&&!text.contains("/pingshu/"))throw new IOException();
                List<Book> batch=WebBooks.listing(url,text);
                for(Book b:batch){Discovery.key(b);Discovery.genre(b);}
                boolean last=!text.contains("1186-"+(idx+2)+".html");
                main.post(()->{
                    if(closed||token!=generation)return;
                    lane.busy=false;lane.errors=0;lane.next++;
                    batch.removeIf(b->seen.contains(b.id));
                    include(batch);
                    lane.miss=batch.isEmpty()?lane.miss+1:0;
                    lane.done=last||lane.miss>=3;
                    lane.due=SystemClock.uptimeMillis()+1800;
                    if(!batch.isEmpty()){
                        List<Book> copy=new ArrayList<>();
                        for(Book b:loaded)if(Topics.isStory(b))copy.add(b);
                        
                        int next=lane.next;
                        io.execute(()->{
                            String json=Listening.encode(copy);
                            main.post(()->{
                                if(token==generation&&next>=prefs.getInt(lane.key()+"_index",0))
                                    prefs.edit().putString(lane.key(),json).putInt(lane.key()+"_index",next).apply();
                            });
                        });
                    }
                    callback.accept(batch);
                });
            }catch(Exception failure){
                main.post(()->{
                    if(closed||token!=generation)return;
                    lane.busy=false;
                    if(failure instanceof FileNotFoundException){
                        lane.next++;
                        lane.done=true;
                        lane.due=SystemClock.uptimeMillis()+1800;
                    }else{
                        lane.due=SystemClock.uptimeMillis()+Math.min(60000,5000L<<Math.min(lane.errors++,4));
                        
                    }
                    callback.accept(Collections.emptyList());
                });
            }
        });
    }
    void close(){closed=true;cancelRequests();main.removeCallbacksAndMessages(null);io.shutdownNow();}
}
