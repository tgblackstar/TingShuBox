package com.tingshubox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Independent, cancellable metadata job. The foreground catalog and player take precedence. */
final class BrowseStats {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Catalog275 api=new Catalog275();
    private final SharedPreferences saved;
    private final Context context;
    private Future<?> job;
    private volatile int token;
    private long cooldown;
    private JSONObject bundled;
    final Map<String,BookStats> data=new HashMap<>();

    BrowseStats(Context app){
        context=app;
        saved=app.getSharedPreferences("book_metrics",Context.MODE_PRIVATE);
    }
    BookStats get(Book book){
        BookStats value=data.get(book.id);
        if(value!=null)return value;
        if(bundled==null){
            try(InputStream input=context.getAssets().open("metrics.json");
                java.util.Scanner reader=new java.util.Scanner(input,"UTF-8")){
                bundled=new JSONObject(reader.useDelimiter("\\A").next());
            } catch(Exception ignored){bundled=new JSONObject();}
        }
        JSONObject record=bundled.optJSONObject(book.id);
        if(saved.contains(book.id)){
            try {record=new JSONObject(saved.getString(book.id,"{}"));}catch(JSONException ignored){}
        }
        value=new BookStats(record);
        if(book.web){ value.official=book.siteState;if(value.last.isEmpty())value.last=book.siteDate; }
        data.put(book.id,value);
        return value;
    }
    void remember(Book book,BookStats value){
        data.put(book.id,value);
        saved.edit().putString(book.id,value.json().toString()).apply();
    }
    void opened(Book book,List<Track> tracks){
        BookStats value=get(book);
        value.collect(tracks);remember(book,value);
    }
    void cancel(){
        token++;
        if(job!=null)job.cancel(true);
        job=null;
    }
    void close(){ cancel();worker.shutdownNow();ui.removeCallbacksAndMessages(null); }

    boolean needs(Book b,int sort,int state){
        if(b.web)return false;
        BookStats s=get(b);
        if(!s.measured(sort))return true;
        boolean stale=s.checked>0&&System.currentTimeMillis()-s.checked>24*3600000L;
        if(state!=0 && !s.statusMeasured(b) && (s.end.isEmpty()||s.total!=b.count||stale))return true;
        return (sort!=0||state!=0) && (stale || s.total>0&&s.total!=b.count);
    }
    void request(List<Book> books,int sort,int state,Runnable finished){
        cancel();
        if(android.os.SystemClock.elapsedRealtime()<cooldown){
            finished.run();return;
        }
        List<Book> batch=new ArrayList<>();
        List<BookStats> known=new ArrayList<>();
        int rows=0;
        for(Book b:books){
            if(!needs(b,sort,state))continue;
            if(sort==1 && !batch.isEmpty() && rows+b.count>6000)break;
            batch.add(b);known.add(new BookStats(get(b).json()));rows+=b.count;
            if(batch.size()>=(sort==1?4:8))break;
        }
        if(batch.isEmpty()){finished.run();return;}
        int generation=token;
        job=worker.submit(()->{
            int failed=0;
            for(int i=0;i<batch.size();i++){
                if(generation!=token||Thread.currentThread().isInterrupted())return;
                Book b=batch.get(i);
                try {
                    BookStats fresh=api.details(b,known.get(i),sort==1);
                    ui.post(()->{
                        if(generation!=token)return;
                        remember(b,fresh);
                    });
                }catch(Exception e){
                    if(generation!=token||Thread.currentThread().isInterrupted())return;
                    if(String.valueOf(e.getMessage()).contains("频繁")){
                        ui.post(()->{
                            if(generation!=token)return;
                            cooldown=android.os.SystemClock.elapsedRealtime()+60000;
                            finished.run();
                        });return;
                    }
                    if(++failed>=2)break;
                }
            }
            ui.post(()->{if(generation==token)finished.run();});
        });
    }
}
