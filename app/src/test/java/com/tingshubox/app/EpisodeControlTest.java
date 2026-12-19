package com.tingshubox.app;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import java.lang.reflect.*;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=31,qualifiers="zh-rCN-w360dp-h760dp-xxhdpi")
public class EpisodeControlTest {
    boolean ready=true;
    int state=Player.STATE_READY, plays, pauses, prepares;
    long pos=19000;
    Track track=new Track(1,"主题曲","https://m.i275.com/api/audio/101",280);
    Book book=new Book("album:26","测试专辑","","","",2);
    PlaybackService service;
    static void set(Object target,String key,Object value)throws Exception{
        Field f=target.getClass().getDeclaredField(key);f.setAccessible(true);f.set(target,value);
    }
    @Before public void before()throws Exception{
        service=new PlaybackService();
        ExoPlayer player=(ExoPlayer)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{ExoPlayer.class},(o,m,args)->{
            switch(m.getName()){
                case "getCurrentMediaItem":return MediaItem.fromUri(track.sourceUri);
                case "getCurrentMediaItemIndex":return 0;
                case "getCurrentPosition":return pos;
                case "getDuration":return 280000L;
                case "getPlaybackState":return state;
                case "getPlayWhenReady":return ready;
                case "isPlaying":return ready&&state==Player.STATE_READY;
                case "play":plays++;ready=true;break;
                case "pause":pauses++;ready=false;break;
                case "prepare":prepares++;break;
                case "seekTo":pos=(long)args[0];break;
            }
            return null;
        });
        set(service,"player",player);set(service,"book",book);set(service,"count",2);
    }
    @Test public void pauseDuringBufferingAndRecoverFromIdleOrEnd(){
        state=Player.STATE_BUFFERING;
        assertTrue(PlaybackService.showsPause(service.player()));
        service.toggle();assertFalse(ready);assertEquals(1,pauses);
        service.toggle();assertTrue(ready);assertEquals(19000,pos);
        state=Player.STATE_IDLE;
        service.toggle();assertEquals(1,prepares);
        state=Player.STATE_ENDED;
        assertFalse(PlaybackService.showsPause(service.player()));
        service.toggle();assertEquals(0,pos);assertEquals(3,plays);
    }
    @Test public void coverRowAndBarStayInSyncAfterReversing()throws Exception{
        try(var ctl=Robolectric.buildActivity(MainActivity.class)){
            UiTest helper=new UiTest();MainActivity a=helper.a=ctl.setup().get();helper.layout();
            Method open=MainActivity.class.getDeclaredMethod("loadAlbum",Book.class,boolean.class);
            open.setAccessible(true);open.invoke(a,book,false);
            ((Api275)helper.f("api")).cancel();
            set(a,"playback",service);set(a,"loadingAlbum",false);set(a,"reverse",true);
            List<Track> tracks=(List<Track>)helper.f("chapters");
            tracks.clear();tracks.add(track);tracks.add(new Track(2,"第二集","https://m.i275.com/api/audio/102",60));
            BaseAdapter adapter=(BaseAdapter)helper.f("adapter");
            Method tick=MainActivity.class.getDeclaredMethod("updatePlayer");tick.setAccessible(true);tick.invoke(a);
            adapter.notifyDataSetChanged();helper.layout();
            ListView list=(ListView)helper.f("list");
            View bottom=(View)helper.f("toggle");
            ViewGroup row=(ViewGroup)list.getChildAt(1);
            FrameLayout cover=(FrameLayout)((ViewGroup)row.getChildAt(0)).getChildAt(0);
            View icon=cover.getChildAt(2);
            assertEquals("暂停",icon.getContentDescription());assertEquals("暂停",bottom.getContentDescription());
            assertTrue(cover.getWidth()>=144);assertTrue(icon.getWidth()<72);assertTrue(icon.getWidth()-icon.getPaddingLeft()-icon.getPaddingRight()<=45);
            long now=android.os.SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                MotionEvent touch=MotionEvent.obtain(now,now+action*40,action,cover.getWidth()/2f,cover.getHeight()/2f,0);
                assertTrue(cover.dispatchTouchEvent(touch));touch.recycle();
            }
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idle();
            assertEquals(1,pauses);assertEquals("播放",bottom.getContentDescription());assertEquals("播放",icon.getContentDescription());
            bottom.performClick();assertEquals(1,plays);assertEquals("暂停",icon.getContentDescription());
            list.performItemClick(row,1,1);assertEquals(2,pauses);
            cover.performClick();assertEquals(2,plays);assertEquals(19000,pos);
            assertEquals("暂停",bottom.getContentDescription());
            ViewGroup other=(ViewGroup)list.getChildAt(0);
            assertEquals("播放 第二集",((ViewGroup)other.getChildAt(0)).getChildAt(0).getContentDescription());
            set(a,"playback",null);
        }
    }
}
