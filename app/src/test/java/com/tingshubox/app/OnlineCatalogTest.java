package com.tingshubox.app;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class OnlineCatalogTest {
    @Test public void providerBoundaries(){
        Set<String> names=new HashSet<>();
        for(BookSource s:BookSource.values()){
            assertTrue(names.add(s.label)); assertTrue(names.add(s.key));
            if(!s.online())continue;
            for(String u:new String[]{s.home(),s.catalog(),s.search("捞尸人 & 方片K")})assertSame(u,s,BookSource.fromUrl(u));
            assertEquals(s==BookSource.YB,s.accepts("http://"+s.domain+"/"));
            assertFalse(s.accepts("https://"+s.domain+".example.com/"));
            assertFalse(s.accepts("https://example.com@"+s.domain+"/"));
        }
        assertEquals(17,BookSource.values().length);assertNull(BookSource.named("爱听书"));
        assertNull(BookSource.named("听书网"));
        assertEquals(BookSource.T13,BookSource.named("13听书网"));
        assertEquals(BookSource.T29,BookSource.named("29听书网"));
        assertFalse(WebBooks.allowedCover("https://www.tingshuwang.cc/cover.jpg"));
        assertNull(BookSource.named("米听书"));assertNull(BookSource.fromUrl("https://www.ting78.com/"));
        assertFalse(new Book("web:https://www.ting78.com/book/12.html","旧缓存","","","",571).available());
        assertNull(BookSource.named("起点有声网"));assertNull(BookSource.named("单田芳评书网"));
        assertNull(BookSource.fromUrl("https://www.qdysw.com/"));
        assertSame(BookSource.TY,BookSource.fromUrl("https://tingyoufm.com/listening"));
        assertNull(BookSource.fromUrl("file:///etc/hosts"));
    }
    @Test public void verifyAndResume(){
        BookSource s=BookSource.T13;
        for(String gate:List.of("搜索驗證","请输入验证码","拖動滑塊以完成驗證","Just a moment"))
            assertTrue(OnlineCatalog.parse(s,s.home(),"<title>"+gate+"</title>").verify);
        String item="<li><dt class=list-book-dt><a href='/youshengxiaoshuo/38715/'>捞尸人有声小说</a></dt><span class=book-boyin><a>方片K</a></span></li>";
        OnlineCatalog.Page page=OnlineCatalog.parse(s,s.home(),item+item+"<a href='https://example.org/youshengxiaoshuo/123/'>广告</a><div class=pagebar><a href='/2.html'>下一页</a></div>");
        assertFalse(page.verify);assertEquals(1,page.books.size());assertEquals("捞尸人",page.books.get(0).title);
        assertEquals("方片K",page.books.get(0).teller);assertEquals(s.home()+"2.html",page.next);
        assertSame(s,BookSource.of(page.books.get(0)));
        assertEquals(1,OnlineCatalog.parse(BookSource.T29,BookSource.T29.home(),"<a href='/book/123.html'>评书</a>").books.size());
        assertEquals(1,OnlineCatalog.parse(BookSource.YB,BookSource.YB.home(),"<div class='box-list-item-text-title'><a href='/book/15'>书名</a></div>").books.size());
        assertEquals(1,OnlineCatalog.parse(BookSource.LIAN,BookSource.LIAN.home(),"<a href='/book/15'>书名</a>").books.size());
    }
    @Test public void mergedPlaylists() throws Exception {
        String book=OnlineCatalog.Y+"15129.html",stem="https://mp3.ytysxs.top/2025/15129/";
        String body="<div data-tracks-url='/?audioigniter_playlist_id=1'></div><div data-tracks-url='/?audioigniter_playlist_id=2'></div>";
        String one="{\"title\":\"第001-005集\",\"audio\":\""+stem+"001-005.mp3\"}";
        String two=one.replace("001-005","006-010");
        List<Track> tracks=OnlineCatalog.playlist(book,url->url.equals(book)?body:url.endsWith("1")?"["+one+"]":"["+one+","+two+"]");
        assertEquals(2,tracks.size());assertEquals(2,tracks.get(1).number);
        assertEquals("第006-010集",tracks.get(1).title);assertEquals(book,WebBooks.referer(tracks.get(0).sourceUri));
        for(String invalid:List.of(one.replace("15129","345"),one.replace("ytysxs.top","example.org"))){
            try{OnlineCatalog.playlist(book,url->url.equals(book)?body:"["+invalid+"]");fail();}
            catch(IOException expected){assertTrue(expected.getMessage().contains("音频地址"));}
        }
    }
    @Test public void secondaryCategorySurvivesTitleCleaning(){
        BookSource s=BookSource.T13;
        String row="<li><span class='book-category'><a>玄幻</a><a>古代言情</a></span>"
            +"<a href='/youshengxiaoshuo/22/'>春风</a>共620集</li>";
        Book b=OnlineCatalog.parse(s,s.home(),row).books.get(0);
        assertEquals("玄幻",b.genre);
        assertTrue(Discovery.romance(b));
        assertFalse(Discovery.onHome(b,0));
        assertTrue(Topics.NOVELS.accepts(b));
    }
    @Test public void webDirectoriesDoNotInventFictionLabels(){
        BookSource s=BookSource.T13;
        String items="<li><a href='/youshengxiaoshuo/1/'>不明节目</a></li>"
          +"<li><span class='book-category'><a>历史</a></span><a href='/youshengxiaoshuo/2/'>长篇历史小说</a></li>"
          +"<li><span class='book-category'><a>玄幻奇幻</a></span><a href='/youshengxiaoshuo/3/'>新作</a>共380集</li>";
        List<Book> books=OnlineCatalog.parse(s,s.home(),items).books;
        assertEquals(3,books.size());assertEquals("",books.get(0).genre);
        assertFalse(Discovery.onHome(books.get(0),2));assertFalse(Discovery.onHome(books.get(1),2));
        assertTrue(Discovery.onHome(books.get(2),2));
    }
}
