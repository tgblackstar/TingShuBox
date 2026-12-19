package com.tingshubox.app;

import android.content.*;
import android.os.*;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import java.util.concurrent.*;
import java.time.Duration;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class IndependentTest {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Context app=RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs=app.getSharedPreferences("tingbox_library",0);
    private Book item(BookSource s,int i){
        String id=s==BookSource.BASE?"album:"+i:s==BookSource.STORY?"web:"+WebBooks.J+"/pingshu/118"+i+".html":
                "web:"+s.home()+(s==BookSource.YT?i+".html":"book/"+i);
        Book b=new Book(id,"深海迷踪"+i,"","","https://example.org/cover.jpg",350+i);
        b.genre=s==BookSource.XS?"相声":s==BookSource.STORY||s==BookSource.PS?"评书":"玄幻";
        return b;
    }
    private void until(java.util.function.BooleanSupplier expected)throws Exception{
        for(int i=0;i<300&&!expected.getAsBoolean();i++){
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));Thread.sleep(5);
        }
        assertTrue(expected.getAsBoolean());
    }
    @Test public void onlySelectedSourceCanReachFeed()throws Exception{
        app.deleteDatabase("discover41.db");
        Set<BookSource> calls=ConcurrentHashMap.newKeySet();
        HomeStock stock=new HomeStock(app,main,(b,c)->{calls.add(BookSource.of(b));return b;},b->{});
        List<Book> all=new ArrayList<>();
        for(BookSource s:BookSource.values())all.add(item(s,s.ordinal()+1));
        try{
            for(Book b:all){
                BookSource target=BookSource.of(b);assertNotNull(target);
                stock.pause();calls.clear();
                for(BookSource s:BookSource.values())s.set(prefs,s==target);
                stock.sourcesChanged();stock.offer(all);stock.resume();
                until(()->stock.contains(b));
                assertEquals(target.name(),Set.of(target),calls);
                int tab=target==BookSource.STORY||target==BookSource.PS||target==BookSource.XS?4:2;
                HomeEditions editions=new HomeEditions(stock::view,x->x.count,(x,n)->Discovery.onHome(x,tab,n)&&stock.contains(x));
                List<Book> pending=new ArrayList<>();
                editions.merge(new ArrayList<>(),pending,all);
                assertEquals(target.name(),1,pending.size());
                assertEquals(target,BookSource.of(pending.get(0)));
            }
        }finally{stock.close();}
    }
    @Test public void independentPagingPersistsMoreThan72Rows()throws Exception{
        for(BookSource s:BookSource.values()){
            if(!s.online())continue;
            for(BookSource other:BookSource.values())other.set(prefs,other==s);
            var cache=app.getSharedPreferences("pages_test_"+s.name(),0);
            cache.edit().clear().commit();
            List<String> calls=new CopyOnWriteArrayList<>();
            List<Book> published=new ArrayList<>();
            HomeSites pages=new HomeSites(prefs,cache,main,published::addAll);
            String next=s.home()+"list/2";
            pages.reader=(provider,url)->{
                calls.add(provider.name());
                OnlineCatalog.Page result=new OnlineCatalog.Page();
                for(int i=1;i<=80;i++)result.books.add(item(provider,i));
                result.next=next;return result;
            };
            try{
                pages.schedule();
                until(()->cache.contains("home_books_"+s.name()+"_cursor43"));
                assertEquals(List.of(s.name()),calls);
                assertEquals(80,published.size());
                assertEquals(80,pages.read().get(s).size());
                assertEquals(next,cache.getString("home_books_"+s.name()+"_cursor43",""));
            }finally{pages.close();}
            HomeSites restart=new HomeSites(prefs,cache,main,published::addAll);
            restart.restore(restart.read());
            restart.reader=(provider,url)->{
                calls.add(url);
                var result=new OnlineCatalog.Page();result.books.add(item(s,81));return result;
            };
            try{
                restart.schedule();until(()->published.size()==81);
                assertEquals(next,calls.get(1));
                List<Book> all=new ArrayList<>();restart.include(all);assertEquals(81,all.size());
            }finally{restart.close();}
        }
    }
    @Test public void nextLinksAndSharedCovers(){
        assertNull(BookSource.named("爱听书"));
        assertTrue(WebBooks.allowedCover("https://image.itingshu.net/cover/yousheng/123.gif"));
        for(BookSource site:List.of(BookSource.T13,BookSource.T29,BookSource.YB)){
            var p=OnlineCatalog.parse(site,site.catalog(),"<div><a href='/list/2'>下页</a></div>");
            assertEquals(site.home()+"list/2",p.next);
        }
    }
}
