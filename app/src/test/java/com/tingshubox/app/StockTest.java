package com.tingshubox.app;

import android.content.*;
import android.os.*;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.time.Duration;
import org.json.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31,qualifiers="zh-rCN-w360dp-h760dp-xxhdpi")
public class StockTest {
    Context ctx;
    SharedPreferences prefs;
    Handler main;
    @Before public void clean(){
        ctx=RuntimeEnvironment.getApplication();
        prefs=ctx.getSharedPreferences("tingbox_library",0);
        prefs.edit().clear().commit();
        
        ctx.deleteDatabase("discover41.db");
        main=new Handler(Looper.getMainLooper());
    }
    private void until(java.util.function.BooleanSupplier ok)throws Exception{
        for(int i=0;i<300&&!ok.getAsBoolean();i++){
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));Thread.sleep(10);
        }
        assertTrue(ok.getAsBoolean());
    }
    private Book book(int i){
        Book b=new Book("album:"+(90000+i),"玄幻小说第"+i+"册","张三","","https://example.org/"+i+".png",555);
        b.genre="玄幻奇幻";return b;
    }
    @Test public void migrationIsOnceAndPreservesManualSettings(){
        for(BookSource s:BookSource.values())s.set(prefs,s!=BookSource.BASE);
        prefs.edit().putString("shelf","original").apply();
        BookSource.defaults(prefs);
        for(BookSource s:BookSource.values())assertEquals(s==BookSource.BASE,s.enabled(prefs));
        BookSource.T13.set(prefs,true);BookSource.BASE.set(prefs,false);BookSource.defaults(prefs);
        assertTrue(BookSource.T13.enabled(prefs));assertFalse(BookSource.BASE.enabled(prefs));
        assertEquals("original",prefs.getString("shelf",""));
    }
    private Object field(Object a,String name)throws Exception{
        var f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(a);
    }
    @Test public void coldStartHasCheckedRowsWithNoNetworkCallback()throws Exception{
        try(var control=Robolectric.buildActivity(MainActivity.class)){
            MainActivity a=control.create().get();
            List<Book> list=(List<Book>)field(a,"feed");
            assertTrue(list.size()>=5);
            for(Book b:list){
                assertEquals(BookSource.BASE,BookSource.of(b));assertTrue(Discovery.onHome(b,2));
                if(b.id.equals("album:149"))assertEquals(5329,b.count);
                assertNotEquals("album:167",b.id);
            }
            for(BookSource s:BookSource.values())assertEquals(s==BookSource.BASE,s.enabled(prefs));
        }
    }
    @Test public void longScrollNeverLosesNextBatch()throws Exception{
        assertEquals(0,HomeStock.transfer(501,1000));
        assertEquals(500,HomeStock.transfer(500,1000));
        assertEquals(850,HomeStock.transfer(150,1000));
        assertEquals(12,HomeStock.transfer(486,12));
        try(var control=Robolectric.buildActivity(MainActivity.class)){
            MainActivity a=control.create().get();
            List<Book> rows=(List<Book>)field(a,"feed"),reserve=(List<Book>)field(a,"reserve");
            rows.clear();reserve.clear();
            var append=MainActivity.class.getDeclaredMethod("appendBatch",int.class);append.setAccessible(true);
            for(int i=0;i<4500;i++)(i<1000?rows:reserve).add(book(i));
            for(int i=500;i<=3500;i+=500){
                String anchor=rows.get(i-1).id;
                assertEquals(500,append.invoke(a,rows.size()-i));
                assertEquals(i+1000,rows.size());assertEquals(anchor,rows.get(i-1).id);
            }
            for(int i=0;i<4500;i++)assertEquals(book(i).id,rows.get(i).id);
        }
    }
    @Test public void slowFailedAndDisabledEditionsCannotEnterBeforeReady()throws Exception{
        Book slow=book(1),good=book(2),unavailable=book(3);
        Book off=new Book("web:https://www.ting13.cc/book/10","有声玄幻小说","","","",550);
        Set<String> touched=ConcurrentHashMap.newKeySet();
        CountDownLatch block=new CountDownLatch(1);
        HomeStock stock=new HomeStock(ctx,main,(b,cached)->{
            touched.add(b.id);
            if(b==slow)block.await(5,TimeUnit.SECONDS);
            return b==unavailable?null:b;
        },b->{});
        try{
            stock.offer(List.of(slow,good,off,unavailable));stock.resume();
            until(()->stock.contains(good)&&touched.contains(unavailable.id));
            assertFalse(stock.contains(slow));assertFalse(stock.contains(unavailable));assertFalse(touched.contains(off.id));
            assertTrue(stock.contains(good));
            assertFalse(stock.contains(slow));assertTrue(BookSource.BASE.enabled(prefs));
        }finally{block.countDown();stock.close();}
    }
    @Test public void retryAndCountCacheSurviveDatabaseReopen()throws Exception{
        Book ready=book(5),pending=book(6);
        long now=System.currentTimeMillis();
        try(StockStore db=new StockStore(ctx)){
            db.save(List.of(new StockStore.Row(ready,now,0,0),new StockStore.Row(pending,0,now+50000,1)),false);
        }
        Set<String> checked=ConcurrentHashMap.newKeySet();
        HomeStock stock=new HomeStock(ctx,main,(b,cached)->{
            if(cached)checked.add(b.id);return b;
        },b->{});
        try{
            stock.resume();until(()->stock.contains(ready));
            assertFalse(stock.contains(pending));assertEquals(Set.of(ready.id),checked);
            assertTrue(HomeStock.delay(1)<HomeStock.delay(2));
            assertEquals(3600000,HomeStock.delay(100));
        }finally{stock.close();}
    }
    @Test public void clearOnlyRemovesImagesAndKeepsLibrary()throws Exception{
        prefs.edit().putString("shelf","abc").putString(Listening.KEY,"history").apply();
        File old=new File(ctx.getCacheDir(),"covers");old.mkdirs();
        java.nio.file.Files.write(new File(old,"abc.img").toPath(),new byte[120]);
        File audio=new File(ctx.getFilesDir(),"download.mp3");
        java.nio.file.Files.write(audio.toPath(),new byte[125]);
        Covers covers=new Covers(ctx);
        try{
            AtomicLong size=new AtomicLong(-1);
            covers.usage(size::set);until(()->size.get()==120);
            assertTrue(new File(ctx.getNoBackupFilesDir(),"covers/abc.img").isFile());
            covers.clear(size::set);until(()->size.get()==0);
            assertEquals(125,audio.length());assertEquals("abc",prefs.getString("shelf",""));
            assertEquals("history",prefs.getString(Listening.KEY,""));
        }finally{covers.close();}
    }
    @Test public void bannedTagsAndInvalidVersionAreNotShown(){
        for(String label:List.of("新闻联播","都市言情","官场商战","儿童故事")){
            Book b=book(6);b.addTags(label);b.genre=label;
            assertFalse(Discovery.onHome(b,1));
        }
        HomeEditions h=new HomeEditions(x->x,x->x.count,(view,n)->n!=5241);
        List<Book> rows=new ArrayList<>(),pending=new ArrayList<>();
        for(int n:List.of(512,5241,3201))h.merge(rows,pending,List.of(new Book("album:"+n,"捞尸人","","","",n)));
        assertEquals(1,pending.size());assertEquals(3201,pending.get(0).count);
    }
    @Test public void originalLinkCarriesAlbumDetailsAndFailedEpisode(){
        Book b=new Book("album:149","捞尸人 & 续","刺儿","纯洁滴小龙","//example.org/p.jpg?a=1&b=2",5241);
        var uri=android.net.Uri.parse(Catalog275.albumUrl(b,5201));
        assertEquals("149",uri.getQueryParameter("id"));
        assertEquals(b.title,uri.getQueryParameter("title"));
        assertEquals("https:"+b.cover,uri.getQueryParameter("cover"));
        assertEquals(b.author,uri.getQueryParameter("author"));assertEquals(b.teller,uri.getQueryParameter("teller"));
        assertEquals("5241",uri.getQueryParameter("count"));assertEquals("5201",uri.getQueryParameter("no"));
    }
    @Test public void readsOnlyDirectoryTotal()throws Exception{
        List<String> requested=new ArrayList<>();
        Catalog275 catalog=new Catalog275((path,ref)->{
            requested.add(path);
            return new JSONObject().put("total",5329);
        });
        assertEquals(5329,catalog.count(new Book("album:149","剑来","","","",5330)));
        assertEquals(List.of("/api/albums/149/tracks?user_id=-1&page=1&page_size=1"),requested);
    }
    @Test public void strictNovelThresholdAndPositiveStoryCount(){
        assertFalse(Discovery.onHome(book(1).withCount(300),2));
        assertTrue(Discovery.onHome(book(1).withCount(301),2));
        Book story=new Book("album:233","三国演义","单田芳","","",1);
        assertTrue(Discovery.onHome(story,4));
        assertFalse(Discovery.onHome(story.withCount(0),4));
    }
}
