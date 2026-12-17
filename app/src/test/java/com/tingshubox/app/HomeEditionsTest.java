package com.tingshubox.app;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class HomeEditionsTest {
    private final Map<String,Book> details=new HashMap<>();
    private final HomeEditions home=new HomeEditions(b->details.getOrDefault(b.id,b),b->b.count);
    private final List<Book> feed=new ArrayList<>(),pending=new ArrayList<>();
    private Book source(String host,String name,String teller,int count){
        return new Book("web:https://"+host+"/book/11",name,teller,"","",count);
    }
    @Test public void same571WithoutNarrator(){
        Book logo=new Book("album:1","重生:老婆又燃又飒","","","https://example.org/logo.png",571);
        Book cover=new Book("album:2","重生：老婆又燃又飒","","","https://example.org/cover.jpg",571);
        for(List<Book> rows:List.of(List.of(logo,cover),List.of(cover,logo))){
            home.clear();pending.clear();
            home.merge(feed,pending,rows);
            assertEquals(List.of(cover),pending);
            assertEquals(2,home.alternatives(cover).size());
        }
        assertNotEquals(Discovery.key(logo),Discovery.key(cover));
    }
    @Test public void laterPageCanReplaceDifferentNarratorWithoutMovingOtherRows(){
        Book shortOne=source("www.ting13.cc","[都市]《全职高手》","甲",350);
        Book longOne=source("www.ting29.com","全职高手（多人剧）|完结","乙",400);
        Book second=new Book("album:3","全职高手｜第二季","乙","","",800);
        Book other=new Book("album:4","全职高手外传","乙","","",120);
        home.merge(feed,pending,List.of(other,shortOne,second));
        feed.addAll(pending);pending.clear();
        assertTrue(home.merge(feed,pending,List.of(longOne)));
        assertFalse(home.merge(feed,pending,List.of(shortOne,longOne)));
        assertEquals(List.of(other,longOne,second),feed);assertTrue(pending.isEmpty());
        assertEquals(2,home.alternatives(longOne).size());
        assertNotEquals(Discovery.key(shortOne),Discovery.key(longOne));
    }
    @Test public void romanceInSupplementalDetailsRemovesAllHomeCopies(){
        Book a=source("ting55.com","秋月","甲",710);
        Book b=source("www.ting13.cc","秋月｜都市","乙",830);
        home.merge(feed,pending,List.of(a,b));feed.addAll(pending);pending.clear();
        assertEquals(List.of(b),feed);
        Book updated=a.withCount(720);updated.genre="现代言情";details.put(a.id,updated);
        assertTrue(home.refresh(feed,pending,a));
        assertTrue(feed.isEmpty());assertTrue(pending.isEmpty());
        home.merge(feed,pending,List.of(b));assertTrue(pending.isEmpty());
    }
    @Test public void hiddenDetailsCanPromoteAnEdition(){
        Book unknown=source("ting55.com","斗破苍穹 免费","甲",0);
        Book known=source("www.ting13.cc","斗破苍穹","乙",700);
        home.merge(feed,pending,List.of(known,unknown));
        assertEquals(List.of(known),pending);
        assertEquals(List.of(known,unknown),home.window(pending,0,1));
        details.put(unknown.id,unknown.withCount(900));
        home.refresh(feed,pending,unknown);
        assertEquals(List.of(unknown),pending);
        details.put(known.id,known.withCount(1100));
        home.refreshAll(feed,pending);
        assertEquals(List.of(known),pending);
        home.clear();pending.clear();home.merge(feed,pending,List.of(unknown));
        assertEquals(List.of(unknown),pending);
        assertEquals(1,home.alternatives(unknown).size());
    }
    @Test public void refreshedIdAndReorderedReserveStayUnique(){
        Book a=source("ting55.com","斗破苍穹","甲",65);
        Book b=source("www.ting13.cc","斗破苍穹","乙",70);
        home.merge(feed,pending,List.of(a,b));
        List<Book> waiting=new ArrayList<>(pending);pending.clear();
        Book update=a.withCount(100);
        home.merge(feed,pending,List.of(update));home.merge(feed,pending,waiting);
        assertEquals(List.of(update),pending);
        assertEquals(2,home.alternatives(a).size());
    }

    @Test public void untaggedLongEditionInheritsOnlyFromSameEligibleWork(){
        HomeEditions h=new HomeEditions(x->x,x->x.count,(x,n)->Discovery.onHome(x,2,n));
        Book tagged=new Book("album:11","风雪夜归人 | 悬疑推理","甲","","",411);
        Book large=new Book("album:12","《风雪夜归人》（乙演播）","乙","","",3600);
        Book bare=new Book("album:13","归途","丙","","",8700);
        Book news=new Book("album:14","风雪夜归人 | 新闻联播","丁","","",9700);
        Book later=new Book("album:15","风雪夜归人 | 第二季","戊","","",8000);
        for(boolean reverse:List.of(false,true)){
            h.clear();pending.clear();feed.clear();
            h.merge(feed,pending,List.of(reverse?large:tagged,bare,news,later));
            if(reverse)assertTrue(pending.isEmpty());
            feed.addAll(pending);pending.clear();
            h.merge(feed,pending,List.of(reverse?tagged:large));
            feed.addAll(pending);pending.clear();
            assertEquals(1,feed.size());assertEquals(large.id,feed.get(0).id);
            assertEquals(3600,feed.get(0).count);assertTrue(Discovery.onHome(feed.get(0),2));
            assertEquals("",large.genre);
            h.merge(feed,pending,List.of(tagged,large.withCount(440)));
            assertEquals(3600,feed.get(0).count);
        }
    }
    @Test public void dataFromDetailsMustNotLowerTheListedTotal(){
        Book a=source("ting55.com","山海图","甲",3510);
        Book shortOne=a.withCount(342);
        assertEquals(3510,CardDetails.merge(a,shortOne).count);
        assertEquals(3510,CardDetails.merge(shortOne,a).count);
        assertEquals(3680,CardDetails.listedCount("全书共3680集，更新至第320集"));
    }

}
