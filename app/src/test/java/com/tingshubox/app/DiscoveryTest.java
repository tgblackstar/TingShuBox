package com.tingshubox.app;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscoveryTest {
    static Book book(int id,String title,String teller,int count){
        return new Book("album:"+id,title,teller,"","",count);
    }
    @Test public void duplicateVersionsAcrossBatchesKeepBestAtOriginalPosition(){
        Book partial=book(157,"【非完整版】凡人修仙传","光合积木",2113);
        Book full=book(268,"凡人修仙传|杨洋主演影视原著|姜广涛配音多播版本","光合积木",2115);
        Book first=book(327,"圣殊 | 轻松搞笑丨热血玄幻丨历史权谋丨大斌演播","大斌",850);
        Book duplicate=book(10976,"圣殊","大斌，喜马拉雅",760);
        Book another=book(17,"圣殊","另一位演播",770);
        List<Book> shown=new ArrayList<>(Arrays.asList(partial,first));
        List<Book> pending=new ArrayList<>();
        assertTrue(Discovery.merge(shown,pending,Arrays.asList(duplicate,full,another,first)));
        assertEquals(Arrays.asList(full,first),shown);
        assertEquals(Collections.singletonList(another),pending);
        assertFalse(Discovery.better(partial,full));
    }
    @Test public void distinctBooksSeasonsAndPerformersSurvive(){
        List<Book> rows=new ArrayList<>();
        Discovery.merge(rows,Arrays.asList(book(1,"童林传（300回）","单田芳评书",300),
            book(2,"单田芳｜童林传｜无杂音","大家说书",250),book(3,"三国演义","单田芳",125),
            book(4,"三国演义","袁阔成",365),book(5,"玄幻故事|第一季","甲",1),
            book(6,"玄幻故事|第二季","甲",1)));
        assertEquals(5,rows.size());
    }
    @Test public void unclassifiedOnlyHiddenOnHome(){
        Book bare=book(3,"青山","甲",900);
        Book unknown=book(4,"玄幻作品","甲",1);
        unknown.genre="未分类";
        for(int channel=0;channel<5;channel++){
            assertFalse(Discovery.onHome(bare,channel));
            assertFalse(Discovery.onHome(unknown,channel));
        }
        assertTrue(Topics.NOVELS.accepts(bare));
        assertTrue(Arrays.stream(Topics.ALL).anyMatch(t->t.unclassified()&&t.accepts(bare)));
    }
    @Test public void storyCursorRotatesAndEndsOnRepeatedPages(){
        StoryPager p=new StoryPager();
        p.reset();
        Catalog275.Results rows=new Catalog275.Results();
        rows.books.add(book(12,"评书","甲",10));rows.more=true;
        p.accept(rows,true);
        assertNotEquals("评书",p.keyword());
        int visits=0;
        while(p.page()>0 && !p.keyword().equals("评书") && ++visits<50)p.accept(new Catalog275.Results(),false);
        assertEquals(2,p.page());
        p.accept(rows,true);
        assertEquals(0,p.page());
    }

    @Test public void restartKeepsNextSourceAndRetiresUnproductivePages(){
        StoryPager p=new StoryPager();
        p.reset();
        Catalog275.Results result=new Catalog275.Results();
        result.more=true;
        result.books.add(book(12,"评书","甲",10));
        p.accept(result,false);
        StoryPager next=new StoryPager();
        next.restore(p.snapshot());
        assertEquals(p.snapshot(),next.snapshot());
        assertEquals("刘兰芳",next.keyword());
        while(next.page()>0 && !next.keyword().equals("评书"))next.accept(new Catalog275.Results(),false);
        assertEquals(2,next.page());
        result.books.clear();
        result.books.add(book(13,"评书","乙",10));
        next.accept(result,false);
        assertEquals(0,next.page());
        p.restore(next.snapshot());
        assertEquals(0,p.page());
    }
}
