package com.tingshubox.app;

import android.net.Uri;
import android.webkit.*;
import org.junit.Test;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class SiteBrowserTest {
    final BookSource source=BookSource.LIAN;
    final String url="https://m.ting55.com/book/701-1";
    @Test public void exactChapterAndMobileHost()throws Exception{
        Book b=new Book("web:https://ting55.com/book/701","斗破苍穹","","","",1208);
        assertEquals(url,WebDeck.page(b,new Track(1,"第1章","https://ting55.com/book/701-1#tsb-play"),null));
        assertTrue(SiteBrowser.chapter(source,url+"?a=1"));
        assertFalse(SiteBrowser.chapter(source,"https://ting55.com.example.org/book/701-1"));
        assertFalse(SiteBrowser.chapter(source,"https://m.ting55.com/book/701"));
        assertEquals(url+"?id=1",SiteBrowser.mobile(source,"https://www.ting55.com/book/701-1?id=1"));
        assertEquals(url,SiteBrowser.mobile(source,url));
    }
    @Test public void mobileProfileScopedToLian(){
        String ua="Mozilla/5.0 (Linux; Android 12; wv) AppleWebKit/537.36 Version/4.0 Chrome/134.0 Mobile Safari/537.36";
        String result=SiteBrowser.agent(source,ua);
        assertFalse(result.contains("wv"));assertFalse(result.contains("Version/4.0"));
        assertTrue(result.contains("Chrome/134.0"));assertEquals(result,SiteBrowser.agent(source,result));
        assertEquals(ua,SiteBrowser.agent(BookSource.BASE,ua));
    }
    @Test public void bothViewsLoadScriptsAndImages(){
        for(boolean hidden:new boolean[]{true,false}){
            WebView view=new WebView(RuntimeEnvironment.getApplication());
            SiteBrowser.configure(view,source,hidden);
            WebSettings s=view.getSettings();
            assertTrue(s.getJavaScriptEnabled());assertTrue(s.getDomStorageEnabled());
            assertFalse(s.getBlockNetworkImage());assertTrue(s.getLoadsImagesAutomatically());
            assertFalse(s.getAllowFileAccess());assertFalse(s.getAllowContentAccess());
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW,s.getMixedContentMode());
            SiteBrowser.load(view,source,"https://ting55.com/book/701-1");
            assertEquals(url,view.getUrl());view.destroy();
        }
    }
    private WebResourceRequest request(String path){
        return new WebResourceRequest(){
            public Uri getUrl(){return Uri.parse("https://m.ting55.com/"+path);}
            public boolean isForMainFrame(){return false;}
            public boolean hasGesture(){return false;}
            public boolean isRedirect(){return false;}
            public String getMethod(){return "GET";}
            public Map<String,String> getRequestHeaders(){return Collections.emptyMap();}
        };
    }
    @Test public void distinguishMediaAndScriptFailuresFromArtwork(){
        assertEquals("音频接口返回 403",SiteBrowser.failure(source,request("glink"),"返回 403"));
        assertEquals("播放脚本请求超时",SiteBrowser.failure(source,request("js/mn.js?v=4"),"请求超时"));
        assertEquals("音频加载失败",SiteBrowser.failure(source,request("file.m4a"),"加载失败"));
        assertEquals("",SiteBrowser.failure(source,request("cover.jpg"),"返回 404"));
    }
}
