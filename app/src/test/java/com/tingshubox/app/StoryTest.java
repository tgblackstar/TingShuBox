package com.tingshubox.app;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.json.JSONObject;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class StoryTest {
    @Test public void unseenWorkPromotedAfterAutomaticLookup() throws Exception {
        var app=org.robolectric.RuntimeEnvironment.getApplication();
        var prefs=app.getSharedPreferences("autoLookup",0);
        var main=android.os.Looper.getMainLooper();
        var looper=org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(main);
        var handler=new android.os.Handler(main);
        Book shortOne=new Book("album:500011","北海旧闻 | 悬疑","甲","","",390);
        List<Book> feed=new ArrayList<>(),pending=new ArrayList<>();
        HomeEditions home=new HomeEditions(b->b,b->b.count,(b,n)->Discovery.onHome(b,1,n));
        home.merge(feed,pending,List.of(shortOne));
        feed.addAll(pending);pending.clear();
        assertEquals(1,feed.size());
        Catalog275 api=new Catalog275((path,ref)->new JSONObject(
            "{data:{items:[{album_id:500012,title:'北海旧闻（乙演播）',extracted:true,count:4130},"
            +"{album_id:500013,title:'北海旧闻外传',extracted:true,count:9000},"
            +"{album_id:500014,title:'北海旧闻',extracted:false,count:8000}]}}"));
        EditionIndex index=new EditionIndex(prefs,prefs,handler,api,rows->home.merge(feed,pending,rows));
        try{
            index.window(feed,0,1);
            looper.idleFor(java.time.Duration.ofMillis(900));
            for(int i=0;i<100&&index.forBook(shortOne).isEmpty();i++){Thread.sleep(10);looper.idle();}
            assertEquals(1,index.forBook(shortOne).size());
            assertEquals(1,feed.size());assertTrue(pending.isEmpty());
            assertEquals("album:500012",feed.get(0).id);assertEquals(4130,feed.get(0).count);
        }finally{index.close();}
    }

    @Test public void storyMarkersAreExclusiveAcrossEveryTopic() {
        Book byGenre=new Book("album:1","三国","","","",1);
        byGenre.genre="传统评书";
        Book ordinary=new Book("album:2","玄幻小说","孙一鸣","","",10);
        List<Book> stories=List.of(byGenre,new Book("album:3","玄幻评书版","","","",1),
                new Book("album:4","水浒传","单田芳","","",10),
                new Book("album:5","粤语讲古","","","",1));
        for(Book book:stories){
            assertTrue(Topics.STORIES.accepts(book));
            assertFalse(Topics.NOVELS.accepts(book));
            for(Topics.Topic topic:Topics.ALL)if(!topic.storytelling)assertFalse(topic.label,topic.accepts(book));
        }
        assertTrue(Topics.NOVELS.accepts(ordinary));
        for(Topics.Topic topic:Topics.ALL)if(topic.storytelling)assertFalse(topic.label,topic.accepts(ordinary));
    }

    static class Time implements SearchPages.Clock {
        long value;
        public long now(){return value;}
        public void sleep(long duration){value+=duration;}
    }
    private static JSONObject ok() throws Exception {
        return new JSONObject("{\"data\":{\"items\":[],\"has_more\":false}}");
    }
    @Test public void sharedPagesArePacedCachedAndRefreshable() throws Exception {
        Time time=new Time();
        List<Long> calls=new ArrayList<>();
        SearchPages pages=new SearchPages(new Catalog275((path,ref)->{calls.add(time.now());return ok();}),time);
        pages.search("评书",1);
        pages.search("评书",1);
        pages.search("评书",2);
        pages.search("小说",1);
        pages.invalidate("评书");
        pages.search("小说",1);
        pages.search("评书",1);
        assertEquals(Arrays.asList(0L,1500L,3000L,4500L),calls);
        time.value+=900001;
        pages.search("评书",1);
        assertEquals(5,calls.size());
    }
    @Test public void cooldownRetriesSamePageAndHonorsServerDelay() throws Exception {
        Time time=new Time();
        List<Long> calls=new ArrayList<>();
        SearchPages pages=new SearchPages(new Catalog275((path,ref)->{
            assertTrue(path.contains("page=4&"));
            calls.add(time.now());
            if(calls.size()==1)throw new Catalog275.RateLimited(45000);
            if(calls.size()==2)return Catalog275.parse(200,"{\"code\":429}");
            return ok();
        }),time);
        pages.search("评书",4);
        pages.search("评书",4);
        assertEquals(Arrays.asList(0L,45000L,75000L),calls);
    }
    @Test public void repeatedLimitsStopAndCarryOverToNextKeyword() throws Exception {
        Time time=new Time();
        List<Long> calls=new ArrayList<>();
        SearchPages pages=new SearchPages(new Catalog275((path,ref)->{
            calls.add(time.now());
            if(calls.size()<=3)return Catalog275.parse(429,"");
            return ok();
        }),time);
        try {pages.search("评书",1);fail();}
        catch(java.io.IOException error){assertFalse(error.getMessage().contains("频繁"));}
        assertEquals(3,calls.size());
        pages.search("小说",1);
        assertEquals(Arrays.asList(0L,15000L,45000L,105000L),calls);
    }
}
