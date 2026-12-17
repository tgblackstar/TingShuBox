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
    @Test public void excludeRomanceOnlyFromHome(){
        for(String label:List.of("言情","言情通俗","古代言情","都市言情","現言","幻想言情","甜宠小说","现代言 情")){
            Book b=book(81,"春日","甲",700);b.genre=label;
            assertTrue(Topics.NOVELS.accepts(b));
            for(int i=0;i<5;i++)assertFalse(label,Discovery.onHome(b,i));
        }
        for(String title:List.of("【言情】风起","听风丨古言重生","听风|都市甜寵","迷途｜悬疑言情","晨曦丨先婚后爱","评书·言情")){
            Book b=book(82,title,"甲",900);b.genre="有声小说";
            for(int i=0;i<5;i++)assertFalse(title,Discovery.onHome(b,i));
        }
        Book regular=book(84,"重生都市之修仙","甲",301);regular.genre="都市现代";
        regular.intro="在这里，他收获了友情与爱情。";
        assertTrue(Discovery.onHome(regular,0));
        assertFalse(Discovery.onHome(regular.withCount(300),0));
        assertFalse(Discovery.onHome(book(85,"儿童玄幻小说","甲",850),1));
        Book late=book(84,"","",310);late.genre="言情";
        assertFalse(Discovery.onHome(CardDetails.merge(regular,late).withCount(500),2));
        assertTrue(Discovery.onHome(regular,2));
        Book blurb=book(86,"穿越新世界","甲",370);blurb.intro="这是一部长篇古代言情小说。";
        assertFalse(Discovery.onHome(blurb,2));
    }
    @Test public void homeRequiresFictionAndRejectsOtherProgrammes(){
        String[][] blocked={
            {"新闻联播","头条"},{"新闻联播","有声小说"},{"新闻联播",""},{"央视新闻直播间","都市"},
            {"郭德纲相声精选","有声小说"},{"小品大全","综艺娱乐"},{"百家讲坛","历史军事"},
            {"大秦帝国","历史小说"},{"两京十五日|历史悬疑","悬疑"},{"重生大明","历史架空"},
            {"凡人修仙传解读","教育培训"},{"商业访谈","商业财经"},{"相聲合集","有聲小說"},
            {"中国通史","有声小说"},{"大唐兴亡录","歷史"},{"经济新闻",""},{"助眠白噪音","轻音清心"},
            {"都市生活指南","时尚生活"},{"周末读书会","文学"},{"二人转","民间曲艺"},
            {"未来科学课",""},{"青春校园英语",""},{"长篇评书","评书"},{"小说推荐榜","小说"},
            {"未知节目",""},{"口述回忆录","有声小说"},{"每天一课","教育培训"}
        };
        for(String[] item:blocked){
            Book b=book(10,item[0],"",320);b.genre=item[1];
            for(int tab=0;tab<4;tab++)assertFalse(item[0],Discovery.onHome(b,tab));
        }
        for(String label:List.of("都市现代","玄幻奇幻","刑侦反腐","武侠小说","科幻","仙侠","有声小说")){
            Book b=book(11,"新作品","",301);b.genre=label;
            for(int tab=0;tab<4;tab++)assertTrue(label,Discovery.onHome(b,tab));
            assertFalse(Discovery.onHome(b,4));
        }
        assertTrue(Discovery.onHome(book(12,"凡人修仙传","光合积木",510),2));
        assertTrue(Discovery.onHome(book(13,"三国演义","单田芳",125),4));
    }
}
