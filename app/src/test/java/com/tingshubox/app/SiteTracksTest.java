package com.tingshubox.app;

import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SiteTracksTest {
    @Test public void homepageCountsContiguousDirectoryRangesWithoutDuplicates(){
        String u="https://www.ting29.com/book/7.html";
        String html="<div id='playlist'><a href='/tingshu/7/1.html'>1</a>"
            +"<a href='/tingshu/7/1.html'>重复</a><a href='/tingshu/7/2.html'>2</a></div>"
            +"<a href='?page=2'>3~902</a><a href='?page=3'>903~1802</a>"
            +"<a href='?page=5'>2701~3600</a><a href='/book/8.html?page=4'>1803~2200</a>";
        assertEquals(1802,CardDetails.parse(u,org.jsoup.Jsoup.parse(html,u)).count);
        assertEquals(0,CardDetails.parse(u,org.jsoup.Jsoup.parse(html+"<a class=dirurl href='/list'>完整目录</a>",u)).count);
    }

    @Test public void lianKeepsBookAndNumericOrder()throws Exception{
        String url="https://m.ting55.com/book/701";
        List<Track> tracks=SiteTracks.load(url,u->"<a href='/book/701-1'>开始</a><div class='plist'>"
            +"<a href='/book/701-2'>2</a><a href='/book/701-1'>1</a><a href='/book/701-1'>重复</a>"
            +"<a href='/book/707-8'>8</a><a href='https://example.org/book/701-3'>3</a></div>");
        assertEquals(2,tracks.size());assertEquals("第1集",tracks.get(0).title);
        assertTrue(WebBooks.episode(tracks.get(1).sourceUri));
        assertEquals(url+"-2",WebBooks.referer(tracks.get(1).sourceUri));
        assertFalse(WebBooks.episode(url));
        assertFalse(WebBooks.episode("https://fake.ting55.com/book/701-2#tsb-play"));
    }
    @Test public void t29RangeAndPublicPlayer()throws Exception{
        String root="https://www.ting29.com";
        List<Track> list=SiteTracks.load(root+"/book/7.html",u->u.contains("/book/")?
            "<a class='dirurl' href='/bookdir/b.html'>全部</a>":
            "<div id='playlist'><a href='/tingshu/7/131.html'>第1集</a></div>"
            +"<a href='/bookdir/b.html?page=2&sort=asc'>2~3</a>");
        assertEquals(3,list.size());
        String chapter=SiteTracks.chapter(list.get(2).sourceUri,u->"<div id='playlist'>"
            +"<a href='/tingshu/7/132.html'>第2集</a><a href='/tingshu/7/155.html'>第3集</a></div>");
        assertEquals(root+"/tingshu/7/155.html",chapter);
        assertEquals(root+"/tingshu/7/132.html",WebBooks.referer(list.get(1).sourceUri));
        assertEquals("https://music.example.org/abc.mp3?v=1",SiteTracks.direct(chapter,u->u.equals(chapter)?
            "<iframe id=play src='/player.html?c=1'></iframe>":
            "<script>murl123='.mp3';url123='https://music.example.org/abc'+murl123+'?v=1';var a={mp3:''+url123+''}</script>",0));
    }
    @Test public void syUsesChapterCountAndLiveMediaField()throws Exception{
        List<Track> list=SiteTracks.load("https://m.shuyinfm.com/album-42-123.html",
            u->"<a href='/audio/42-123-1.html'>1</a><script>{\\\"totalChapters\\\":320}</script>");
        assertEquals(320,list.size());
        String page=WebBooks.referer(list.get(319).sourceUri);
        assertTrue(page.endsWith("/audio/42-123-320.html"));
        assertEquals("https://stream.example.org/api?q=1&t=2",SiteTracks.direct(page,
            u->"<script>{\\\"audioUrl\\\":\\\"https://stream.example.org/api?q=1\\u0026t=2\\\"}</script>",0));
    }
    @Test public void ybCombinesDuplicatesAndChecksPage()throws Exception{
        List<Track> list=SiteTracks.load("http://www.yuetingba.cn/book/detail/abcd/0",u->
            "<a href='/book/ting/id'></a><a href='/book/ting/id'>第一集</a>"
            +"<a href='/book/detail/other/1'>2 - 20</a><a href='/book/detail/abcd/1'>2 - 3</a>");
        assertEquals(3,list.size());assertEquals("第一集",list.get(0).title);
        assertThrows(IOException.class,()->SiteTracks.chapter(list.get(2).sourceUri,u->"<html/>"));
    }
    @Test public void incompleteDirectoryNeverReplacesTotal()throws Exception{
        for(BookSource site:List.of(BookSource.T13)){
            List<Track> list=SiteTracks.load(site.home()+"youshengxiaoshuo/34/",u->
                u.contains("tingdirs")?"<html></html>":"<a class='dirurl' href='/tingdirs/a.html'>全部</a>"
                +"<div id='playlist'><a href='/play/34_1_2.html'>第800集</a></div>");
            assertTrue(list instanceof SiteTracks.Partial);assertEquals("第800集",list.get(0).title);
        }
    }
    @Test public void sameSiteAndPublicAudioOnly()throws Exception{
        for(String bad:List.of("file:///tmp/x.mp3","javascript:alert(1)","https://localhost/a.mp3",
            "https://127.0.0.1/foo.mp3","https://example.org@other.org/a.mp3","http://stream.example.org/1.mp3")){
            assertEquals("",SiteTracks.safeMedia(BookSource.LIAN.home(),bad));
        }
        assertEquals("",SiteTracks.direct(BookSource.T13.home()+"play/2",u->{
            assertTrue(BookSource.T13.accepts(u));return "<iframe id='play' src='https://other.org/player'></iframe>";},0));
        assertThrows(IOException.class,()->SiteTracks.load(BookSource.LIAN.home()+"book/1",u->"<html>无目录</html>"));
    }
    @Test public void otherCataloguesUseChapterReferences()throws Exception{
        for(BookSource site:BookSource.values()){
            if(!site.pageCatalog()||EnumSet.of(BookSource.YB,BookSource.SY,BookSource.T13,BookSource.LIAN,BookSource.T29).contains(site))continue;
            List<Track> list=SiteTracks.load(site.home()+"album/1",u->"<div class='playlist'><a href='/play/12'>第1集</a></div>");
            assertEquals(site.name(),1,list.size());String ref=list.get(0).sourceUri;
            assertTrue(WebBooks.episode(ref));
            assertEquals("https://audio.example.org/a.mp3",SiteTracks.direct(WebBooks.referer(ref),
                u->"<audio><source src='https://audio.example.org/a.mp3'></audio>",0));
        }
    }
}
