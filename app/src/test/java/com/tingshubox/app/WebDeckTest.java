package com.tingshubox.app;

import android.net.Uri;
import android.widget.Switch;
import android.view.View;
import java.io.IOException;
import java.lang.reflect.Method;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=31,qualifiers="zh-rCN-w360dp-h760dp-xxhdpi")
public class WebDeckTest {
    Book book(String id){return new Book(id,"书名 & 续","","","",5241);}
    @Test public void selected275UsesNumberRatherThanRowIndex()throws Exception{
        Uri u=Uri.parse(WebDeck.page(book("album:149"),new Track(5201,"第五千二百零一集","https://m.i275.com/api/audio/33"),null));
        assertEquals("149",u.getQueryParameter("id"));assertEquals("5201",u.getQueryParameter("no"));
        assertEquals("书名 & 续",u.getQueryParameter("title"));assertEquals("/book.html",u.getPath());
    }
    @Test public void selectedPageNeverFetchesNativeStream()throws Exception{
        String url="https://www.ting13.cc/play/36283_1_237992.html";
        assertEquals(url,WebDeck.page(book("web:https://www.ting13.cc/youshengxiaoshuo/36283/"),new Track(1,"测试",url+"#tsb-play"),null));
        assertThrows(IOException.class,()->WebDeck.page(book("web:https://ting55.com/book/72"),new Track(1,"测试",url+"#tsb-play"),null));
    }
    @Test public void laterPageFindsExactChapter()throws Exception{
        String root="https://www.ting29.com";
        String chapter=WebDeck.page(book("web:"+root+"/book/997.html"),new Track(302,"测试",root+"/bookdir/z.html?page=2#tsb-row=1"),
            url->"<div id='playlist'><a href='/tingshu/997/301.html'>301</a><a href='/tingshu/997/302.html'>302</a></div>");
        assertEquals(root+"/tingshu/997/302.html",chapter);
    }
    @Test public void directAudioAndStoryPagesStayDistinct()throws Exception{
        String mp3="https://mp3.ytysxs.top/2025/50/abc.mp3";
        assertEquals(mp3,WebDeck.page(book("web:https://www.ytysxs.com/50.html"),new Track(1,"甲",mp3),null));
        String story=WebBooks.J+"/play/5239-0-1.html";
        assertEquals(story,WebDeck.page(book("web:"+WebBooks.J+"/pingshu/1185239.html"),new Track(2,"乙",story),null));
    }
    @Test public void switchIsOffByDefaultAndSavedOnlyForSelectedBook()throws Exception{
        try(var control=Robolectric.buildActivity(MainActivity.class)){
            UiTest helper=new UiTest();
            MainActivity a=helper.a=control.setup().get();
            Book b=book("album:777");
            var prefs=a.getSharedPreferences("tingbox_library",0);
            Method open=MainActivity.class.getDeclaredMethod("loadAlbum",Book.class,boolean.class);
            open.setAccessible(true);open.invoke(a,b,false);
            ((Api275)helper.f("api")).cancel();helper.layout();
            Switch sw=(Switch)helper.find((View)helper.f("root"),"网页");
            assertNotNull(sw);assertTrue(sw.getWidth()>0);assertFalse(sw.isChecked());
            sw.performClick();assertTrue(prefs.getBoolean(WebDeck.key(b),false));
            assertFalse(prefs.getBoolean(WebDeck.key(book("album:778")),false));
        }
    }
    @Test public void switchingPreservesQueueAndNeverStartsTwoPlayers(){
        var ctrl=Robolectric.buildService(PlaybackService.class).create();
        PlaybackService service=ctrl.get();
        try{
            Book b=book("album:451");
            var prefs=service.getSharedPreferences("tingbox_library",0);
            prefs.edit().putBoolean(WebDeck.key(b),true).apply();
            service.playList(b,java.util.List.of(new Track(501,"甲","https://m.i275.com/api/audio/31"),
                    new Track(502,"乙","https://m.i275.com/api/audio/32")),1,21500);
            assertTrue(service.webMode());assertFalse(service.player().getPlayWhenReady());
            assertEquals(502,service.currentTrack().number);assertEquals(21500,service.position());
            service.previous();assertEquals(501,service.currentTrack().number);
            service.next();assertEquals(502,service.currentTrack().number);
            service.toggle();assertFalse(service.running());
            service.seek(18000);
            prefs.edit().putBoolean(WebDeck.key(b),false).apply();service.changeMode(b);
            assertFalse(service.webMode());assertFalse(service.running());
            assertEquals(502,service.currentTrack().number);assertEquals(18000,service.position());
        }finally{ctrl.destroy();}
    }
}
