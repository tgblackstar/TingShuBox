package com.tingshubox.app;
import org.junit.*;
import static org.junit.Assert.*;
import java.util.*;
import java.io.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class WebBooksTest {
    @Test public void hostAndSourceBoundaries()throws Exception{
        String p="https://www.pingshu5.net/pbook/1.html",j=WebBooks.J+"/play/333-0-2.html",t="https://www.tingshuwang.cc"+"/book/ABC/42.html";
        assertFalse(WebBooks.episode(p));assertFalse(WebBooks.album("web:"+p));assertTrue(WebBooks.episode(j));assertFalse(WebBooks.episode(t));
        assertFalse(WebBooks.episode("https://www.tingshuwang.cc"+".invalid/book/ABC/42.html"));
        assertFalse(WebBooks.album("web:"+"https://www.tingshuwang.cc"+"/book/../"));
        String x="https://aod.cos.tx.xmcdn.com/group/abc.m4a";
        assertEquals(x,WebBooks.media(j,"var now=\""+x+"\";var next=\"bad\";"));
        assertFalse(WebBooks.album("web:https://www.tingshuwang.cc/book/ABC/"));
        assertNull(BookSource.chapterSite(t));
        for(String target:new String[]{"http://bad.invalid/a.mp3","https://127.0.0.1/foo.m4a","https://xmcdn.com.invalid/a.mp3","https://a.xmcdn.com/a.html"}){
            try{WebBooks.media(j,"var now=\""+target+"\"");fail(target);}catch(IOException expected){}
        }
        assertEquals("content://test/3",WebBooks.resolve("content://test/3"));
    }
    @Test public void chapterOrderAndIdentity()throws Exception{
        String u=WebBooks.J+"/pingshu/118987.html";
        Book book=new Book("web:"+u,"测试","测试","","",0);
        String h="<li id=01><a href='/play/987-0-0.html'>第一回</a><a href='/play/987-0-0.html'>重复</a><a href='/play/234-0-1.html'>别的专辑</a></li>";
        assertEquals(1,WebBooks.chapters(book,u,h).size());
    }
    @Test public void seedRoundTripAndDedup()throws Exception{
        List<Book> books=SiteCatalog.bundled(RuntimeEnvironment.getApplication().getAssets());
        Map<String,Integer> count=new LinkedHashMap<>();
        for(Book b:books){
            assertTrue(b.available());assertTrue(b.web);
            assertEquals(!b.id.startsWith("web:"+"https://www.tingshuwang.cc"),Topics.isStory(b));
            assertEquals(b.id,Book.fromJson(b.toJson()).id);
            count.merge(WebBooks.name(b.id),1,Integer::sum);
        }
        System.out.println("BUNDLED "+count);
        assertEquals(1,count.size());assertTrue(count.values().stream().allMatch(n->n>100));
        List<Book> unique=new ArrayList<>();Discovery.merge(unique,books);
        assertEquals(unique.size(),unique.stream().map(Discovery::key).distinct().count());
        assertEquals(1,unique.stream().filter(b->b.title.startsWith("白眉大侠(")&&b.teller.equals("单田芳")).count());
        assertTrue(Topics.STORIES.filter(books).stream().noneMatch(b->b.id.contains("tingshuwang.cc")));
    }
}
