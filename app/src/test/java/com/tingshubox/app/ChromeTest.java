package com.tingshubox.app;

import android.content.Intent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class ChromeTest {
    @Test public void everySourceHasAChromeHome(){
        for(BookSource site:BookSource.values()){
            assertFalse(site.label,SourceWindow.target(site,site.home()).isEmpty());
            assertFalse(site.label,SourceWindow.target(site,site.catalog()).isEmpty());
        }
    }
    @Test public void chapterUsesMobilePageWithoutTokensOrInternalFlags(){
        String target=SourceWindow.target(BookSource.LIAN,"https://ting55.com/book/701-3?token=private#tsb-play");
        assertEquals("https://m.ting55.com/book/701-3",target);
        assertEquals("https://m.i275.com/book.html?id=9&no=3",
            SourceWindow.target(BookSource.BASE,"https://m.i275.com/book.html?id=9&no=3"));
        assertEquals("https://www.jaqnjil.com/play/1-2-3.html",
            SourceWindow.target(BookSource.STORY,"https://www.jaqnjil.com/play/1-2-3.html"));
    }
    @Test public void noOffsiteRedirectsOrRawAudio(){
        for(String url:new String[]{"file:///data/file","javascript:alert(1)","https://ting55.com@evil.example/book/1",
                "https://ting55.com.evil.example/book/1","https://m.ting55.com/file.mp3?token=private",
                "https://m.ting55.com/glink","https://m.ting55.com/sound.m3u8","http://m.ting55.com/book/701-3"})
            assertEquals("",SourceWindow.target(BookSource.LIAN,url));
        assertEquals("",SourceWindow.target(BookSource.BASE,"https://m.i275.com.evil.example/book.html?id=9"));
    }
    @Test public void tabTargetsInstalledChromeEvenWithAnotherDefaultBrowser(){
        Intent tab=SourceWindow.tab(null).intent;
        assertEquals("com.android.chrome",tab.getPackage());
        assertEquals(Intent.ACTION_VIEW,tab.getAction());
        assertTrue(tab.hasExtra("android.support.customtabs.extra.SESSION"));
    }
}
