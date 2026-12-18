package com.tingshubox.app;

import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.source.*;
import androidx.media3.exoplayer.upstream.Allocator;
import java.util.concurrent.*;
import java.io.*;

/** Resolve on prepare, before Media3 selects its extractor. Keep the stable chapter for history. */
final class ChapterSource extends CompositeMediaSource<Integer> {
    interface Resolver { SiteTracks.Stream resolve(String ref)throws IOException; }
    private final MediaItem item;
    private final ExecutorService worker;
    private final Resolver resolver;
    private final ChapterData.Transport transport;
    private MediaSource child;
    private IOException failure;
    private Future<?> task;
    private volatile int generation;
    private FirstOpen first;
    static final class FirstOpen implements DataSource.Factory {
        private ChapterData ready;
        private final ChapterData prototype;
        final String referer;
        final boolean playlist;
        FirstOpen(SiteTracks.Stream stream,ChapterData data)throws IOException{
            prototype=data.fresh();
            referer=stream.referer;
            if(stream.hls())playlist=true;
            else if(android.net.Uri.parse(stream.url).getPath().matches("(?i).*[.](mp3|m4a|aac|ogg|opus|wav|mp4|webm|flac)"))playlist=false;
            else{
                playlist=data.prime(stream.url);ready=data;
            }
        }
        @Override public synchronized DataSource createDataSource(){
            if(ready==null)return prototype.fresh();
            ChapterData data=ready;ready=null;return data;
        }
        synchronized void discard(){
            if(ready!=null)ready.close();
            ready=null;
        }
    }
    ChapterSource(MediaItem item,ExecutorService worker,Resolver resolver){
        this(item,worker,resolver,null);
    }
    ChapterSource(MediaItem item,ExecutorService worker,Resolver resolver,ChapterData.Transport transport){
        this.item=item;this.worker=worker;this.resolver=resolver;this.transport=transport;
    }
    @Override public MediaItem getMediaItem(){return item;}
    @Override protected void prepareSourceInternal(TransferListener listener){
        super.prepareSourceInternal(listener);
        final int request=++generation;
        Handler h=new Handler(Looper.myLooper());
        task=worker.submit(()->{
            try{
                SiteTracks.Stream stream=resolver.resolve(item.localConfiguration.uri.toString());
                if(request!=generation||Thread.currentThread().isInterrupted())return;
                ChapterData data=transport==null?new ChapterData(stream.referer):new ChapterData(stream.referer,transport);
                FirstOpen prepared=new FirstOpen(stream,data);
                if(request!=generation){prepared.discard();return;}
                if(!h.post(()->{
                    if(request!=generation){prepared.discard();return;}
                    first=prepared;
                    try{
                        MediaItem.Builder b=item.buildUpon().setUri(stream.url);
                        if(prepared.playlist)b.setMimeType(MimeTypes.APPLICATION_M3U8);
                        child=new DefaultMediaSourceFactory(prepared).createMediaSource(b.build());
                        prepareChildSource(0,child);
                    }catch(RuntimeException e){prepared.discard();failure=new IOException("无法初始化本集",e);}
                }))prepared.discard();
            }catch(Exception e){
                h.post(()->{if(request==generation)failure=e instanceof IOException?(IOException)e:new IOException(e);});
            }
        });
    }
    @Override protected void onChildSourceInfoRefreshed(Integer id,MediaSource source,Timeline timeline){
        refreshSourceInfo(new ForwardingTimeline(timeline){
            @Override public Window getWindow(int i,Window window,long projection){
                super.getWindow(i,window,projection);
                window.mediaItem=item;return window;
            }
        });
    }
    @Override public void maybeThrowSourceInfoRefreshError()throws IOException{
        if(failure!=null)throw failure;
        super.maybeThrowSourceInfoRefreshError();
    }
    @Override public MediaPeriod createPeriod(MediaPeriodId id,Allocator allocator,long start){
        return child.createPeriod(id,allocator,start);
    }
    @Override public void releasePeriod(MediaPeriod period){child.releasePeriod(period);}
    @Override protected void releaseSourceInternal(){
        generation++;
        if(task!=null)task.cancel(true);
        super.releaseSourceInternal();
        if(first!=null)first.discard();
        first=null;task=null;child=null;failure=null;
    }
}
