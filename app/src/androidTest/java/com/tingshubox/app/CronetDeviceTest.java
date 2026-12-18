package com.tingshubox.app;

import android.content.Context;
import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CronetDeviceTest {
    private static final String CLIP="https://storage.googleapis.com/exoplayer-test-media-0/play.mp3";
    private static final String PAGE="https://m.ting55.com/book/701-1";
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final CronetAudio http=new CronetAudio(context,PAGE,"TingShuBox-Android-Test");

    @Test public void nativeTransportReadsPublicSampleAtOffset()throws Exception{
        ChapterData d=new ChapterData(PAGE,http);
        try{
            d.open(new DataSpec.Builder().setUri(CLIP).setPosition(10).setLength(4).build());
            byte[] data=new byte[4];
            for(int pos=0;pos<4;){
                int n=d.read(data,pos,4-pos);assertTrue(n>0);pos+=n;
            }
            assertArrayEquals(new byte[]{84,88,88,88},data);
        }finally{d.close();}
    }
    @Test public void media3PlaysThroughCronet()throws Exception{
        ExecutorService worker=Executors.newSingleThreadExecutor();
        AtomicReference<ExoPlayer> ref=new AtomicReference<>();
        AtomicLong position=new AtomicLong();
        AtomicReference<Exception> failure=new AtomicReference<>();
        try{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                ExoPlayer p=new ExoPlayer.Builder(context).build();ref.set(p);
                p.setVolume(0);
                p.setMediaSource(new ChapterSource(MediaItem.fromUri(PAGE),worker,
                    ignored->new SiteTracks.Stream(CLIP,PAGE),http));
                p.prepare();p.play();
            });
            for(int i=0;i<100&&position.get()<1000&&failure.get()==null;i++){
                Thread.sleep(300);
                InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                    position.set(ref.get().getCurrentPosition());failure.set(ref.get().getPlayerError());
                });
            }
            if(failure.get()!=null)throw failure.get();
            assertTrue("Playback clock did not advance",position.get()>=1000);
        }finally{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(ref.get()!=null)ref.get().release();});
            worker.shutdownNow();
        }
    }
}
