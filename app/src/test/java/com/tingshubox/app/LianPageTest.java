package com.tingshubox.app;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class LianPageTest {
    private final String page="https://m.ting55.com/book/701-1";
    @Test public void followsSameChapterOnly(){
        assertTrue(LianPage.same(page,"https://ting55.com/book/701-1/?via=album"));
        assertFalse(LianPage.same(page,page+"0"));
        assertFalse(LianPage.same(page,"https://m.ting55.com/book/702-1"));
        assertFalse(LianPage.same(page,"https://ting55.com.example.org/book/701-1"));
        assertFalse(LianPage.same(page,null));
        assertFalse(LianPage.same(page,"about:blank"));
    }
    @Test public void keepsSignedMediaOutOfDiagnostics() throws Exception{
        String u="https://stream.example.org/a.mp3?sign=private";
        JSONArray s=new JSONArray("[-1,0,0,0,3,4,200,1]").put(u);
        assertEquals(u,LianPage.media(page,s));
        assertFalse(LianPage.detail(s).contains("private"));
        assertFalse(LianPage.reason(s).contains("stream"));
        assertTrue(LianPage.reason(s).contains("(4)"));
        s.put(6,403);
        assertEquals("",LianPage.media(page,s));
        assertEquals("音频接口返回 403",LianPage.reason(s));
    }
    @Test public void noCleartextOrDocumentHandoff() throws Exception{
        for(String value:new String[]{page,"https://m.ting55.com/glink","https://localhost/file",
                "http://audio.example.org/file.mp3","file:///data/file","https://127.0.0.1/song","https://a.example.org/wrong.html"}){
            assertEquals("",LianPage.media(page,new JSONArray().put(8,value)));
        }
    }
    @Test public void distinguishesBlockedPlayFromMissingMedia() throws Exception{
        assertTrue(LianPage.reason(new JSONArray("[-4]")).contains("手动"));
        assertTrue(LianPage.reason(new JSONArray("[-5]")).contains("验证"));
        assertTrue(LianPage.reason(new JSONArray("[-3,0,0,0,0,0,200]")).contains("接口"));
        assertTrue(LianPage.reason(new JSONArray("[-2]")).contains("播放器"));
    }
    @Test public void temporaryPageParametersAreNotInjected(){
        String script=LianPage.script(page+"?token=private",LianPage.HIDDEN,1,1,0,true);
        assertFalse(script.contains("private"));
        assertTrue(script.contains("audio#player"));
    }
}
