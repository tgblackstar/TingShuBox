package com.tingshubox.app;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.lang.reflect.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=31,qualifiers="zh-rCN-w360dp-h760dp-xxhdpi")
public class UiTest {
 MainActivity a;
 SharedPreferences prefs;
 Book b=new Book("album:12","旅行故事","晨曦","行者","",512);
 Track t=new Track(10,"故事章节","https://example.org/audio/10",600);
 Object f(String key)throws Exception{
    Field field=MainActivity.class.getDeclaredField(key);field.setAccessible(true);return field.get(a);
 }
 View find(View v,String text){
    if(v.getVisibility()!=View.VISIBLE)return null;
    if(v instanceof TextView && text.contentEquals(((TextView)v).getText()))return v;
    if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
        View found=find(((ViewGroup)v).getChildAt(i),text);if(found!=null)return found;
    }
    return null;
 }
 void click(String text)throws Exception{
    View v=find((View)f("root"),text);assertNotNull(text,v);
    while(!v.isClickable())v=(View)v.getParent();
    assertTrue(v.performClick());
 }
 void layout()throws Exception{
    View root=(View)f("root");
    root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2112,View.MeasureSpec.EXACTLY));
    root.layout(0,0,1080,2112);
 }
 @Before public void setup(){
    AudioDownloads.prefs(RuntimeEnvironment.getApplication()).edit().clear().commit();
    prefs=RuntimeEnvironment.getApplication().getSharedPreferences("tingbox_library",0);
    prefs.edit().clear().putString("last_query","测试").putString("shelf",Listening.encode(List.of(b))).putLong("sync_picks",System.currentTimeMillis()).putLong("sync_popular",System.currentTimeMillis()).apply();
 }
 @Test public void downloadedFileDeletion() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    SharedPreferences storage = AudioDownloads.prefs(app);
    String key = AudioDownloads.PREFIX+"12345";
    org.json.JSONObject record = new org.json.JSONObject().put("title","测试下载").put("id",12)
            .put("state",AudioDownloads.READY).put("bytes",4);
    java.io.File file = new AudioDownloads.Item(key,record).file(app);
    file.getParentFile().mkdirs();
    java.nio.file.Files.write(file.toPath(),new byte[]{1,2,3,4});
    record.put("uri",android.net.Uri.fromFile(file).toString());
    AudioDownloads.Item item = new AudioDownloads.Item(key,record);
    assertTrue(item.save(storage));
    storage.edit().putString(AudioDownloads.DIRECTORY,"content://example/tree/primary%3AMusic").commit();
    assertEquals("内部存储/Music",AudioDownloads.directoryName(storage.getString(AudioDownloads.DIRECTORY,"")));
    assertEquals("",AudioDownloads.items(storage).get(0).tree);
    AudioDownloads.Item stale = new AudioDownloads.Item(key,record.put("id",999));
    assertFalse(AudioDownloads.delete(app,stale));
    assertTrue(file.exists());
    try (var control=Robolectric.buildActivity(MainActivity.class)) {
        a=control.setup().get();layout();click("下载");layout();
        ListView list=(ListView)f("list");
        assertEquals(1,list.getCount());
        assertNotNull(find(list,"删除"));
        assertNotNull(find((View)f("root"),"批量删除"));
        assertTrue(AudioDownloads.delete(app,item));
        assertFalse(file.exists());
        assertTrue(AudioDownloads.items(storage).isEmpty());
    }
 }
 @Test public void history(){
    Listening.save(prefs,b,t,9,267812,600000,true);
    Listening.save(prefs,b,t,9,279102,600000,true);
    Book c=Listening.local(t);Listening.save(prefs,c,t,0,340,10000,true);
    assertEquals(2,Listening.read(prefs,Listening.KEY).size());
    assertEquals(c.id,Listening.read(prefs,Listening.KEY).get(0).id);
    assertEquals(0,new Listening.Entry(prefs,b).resolve(List.of(t)));
    assertEquals(279102,new Listening.Entry(prefs,b).position);
    Listening.forget(prefs,c.id);
    assertEquals(1,Listening.read(prefs,Listening.KEY).size());
    assertEquals(0,new Listening.Entry(prefs,c).position);
    Listening.forget(prefs,null);
    assertTrue(Listening.read(prefs,Listening.KEY).isEmpty());
    assertEquals(1,Listening.read(prefs,"shelf").size());
 }
 private void assertNovelRank(ListView list,int raw) throws Exception {
    try (var input=a.getResources().openRawResource(raw);var scanner=new Scanner(input,"UTF-8")){
        var data=new org.json.JSONObject(scanner.useDelimiter("\\A").next()).getJSONObject("data");
        List<Book> expected=new ArrayList<>();
        for(Book row:Catalog275.parseBooks(data,true).books)
            if(Discovery.onHome(row,2))Discovery.merge(expected,List.of(row));
        assertFalse(expected.isEmpty());
        assertEquals(expected.size(),list.getCount());
        for(int i=0;i<expected.size();i++)assertEquals(expected.get(i).id,((Book)list.getItemAtPosition(i)).id);
    }
 }
 @Test public void nav()throws Exception{
    Listening.save(prefs,b,t,9,267812,600000,true);
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        ListView list=(ListView)f("list");
        assertEquals("HOME",f("page").toString());
        assertEquals("",((EditText)f("searchInput")).getText().toString());
        assertFalse(prefs.contains("last_query"));
        assertNovelRank(list,R.raw.picks);
        click("热门");layout();assertNovelRank(list,R.raw.popular);
        click("推荐");layout();assertNovelRank(list,R.raw.picks);
        click("订阅");layout();assertEquals(1,list.getCount());
        assertNotNull(find(list,"旅行故事"));
        click("主页");layout();assertEquals(1,list.getCount());assertNotNull(find(list,"故事章节"));
        assertNotNull(find(list,"续听"));
        click("下载");layout();assertEquals(0,list.getCount());
        a.onBackPressed();layout();assertEquals("HOME",f("page").toString());
        list.performItemClick(list.getChildAt(1),1,1);layout();
        assertEquals("ALBUM",f("page").toString());
        click("订阅");assertEquals(2,Listening.read(prefs,"shelf").size());
        a.onBackPressed();layout();assertEquals("HOME",f("page").toString());
        click("订阅");layout();assertEquals(1,list.getCount());assertEquals(3,((ViewGroup)list.getChildAt(0)).getChildCount());
    }
 }
 private void setField(String name,Object value) throws Exception {
    Field field=MainActivity.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(a,value);
 }
 private static final class WaitingApi extends Api275 {
    String query;
    int page,calls;
    Callback<Catalog275.Results> pending;
    WaitingApi(Context context){super(context);}
    @Override public void expandedRank(boolean popular,Callback<Catalog275.Results> cb){}
    @Override public void search(String keyword,int requested,Callback<Catalog275.Results> cb){
        query=keyword;
        page=requested;
        calls++;
        pending=cb;
    }
 }
 private WaitingApi waitForNetwork() throws Exception {
    ((Api275)f("api")).shutdown();
    WaitingApi api=new WaitingApi(a);
    setField("api",api);
    return api;
 }
 @Test public void allHomeChannelsAppendWhileNetworkIsBusy() throws Exception {
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        WaitingApi api=waitForNetwork();
        ListView list=(ListView)f("list");
        Runnable advance=(Runnable)f("loadNearEnd");
        Method acceptRank=MainActivity.class.getDeclaredMethod("acceptRank",List.class,boolean.class);
        acceptRank.setAccessible(true);
        ArrayList<Book> choices=new ArrayList<>();
        for(int i=0;i<40;i++)choices.add(new Book("album:"+(99110000+i),"单田芳评书 连载中 "+i,"","","",10));
        choices.add(new Book("album:99120000","已完结的玄幻小说","","","",50));
        choices.add(choices.get(0));
        for(int i=0;i<55;i++)choices.add(new Book("album:"+(99210000+i),"连载中 玄幻小说 "+i,"","","",10));
        setField("selection",choices);
        for(String channel:List.of("热门","最新","推荐","连载","评书")){
            boolean stories=channel.equals("评书");
            click(channel);layout();
            advance.run();layout();
            int count=list.getCount();
            if(count<=10){
                setField("feedMoved",true);
                advance.run();layout();
                count=list.getCount();
            }
            assertTrue(channel,count>=10);
            list.setSelection(Math.max(1,count-10));layout();
            int first=list.getFirstVisiblePosition();
            assertTrue(channel,list.getLastVisiblePosition()<count-3);
            String anchor=((Book)list.getItemAtPosition(first)).id;
            advance.run();layout();
            assertEquals(channel,count+20,list.getCount());
            assertEquals(channel,first,list.getFirstVisiblePosition());
            Book extra=new Book("album:99000001",stories?"返回较晚的评书 连载中":"返回较晚的玄幻小说 连载中","","","",100);
            if(stories){
                // Still plenty of material ahead, so another scroll callback must not fetch.
                assertTrue(api.calls<=1);
                list.setSelection(list.getCount()-1);layout();
                advance.run();layout();advance.run();
                assertEquals("评书",api.query);
                assertEquals(1,api.calls);
                assertEquals(View.GONE,((View)f("status")).getVisibility());
                Catalog275.Results result=new Catalog275.Results();
                result.books.addAll(List.of(extra,extra,choices.get(40)));
                api.pending.onSuccess(result);
                assertTrue((int)f("onlinePage")>0);
            }else{
                assertTrue((boolean)f("fetching"));
                acceptRank.invoke(a,List.of(extra,extra,(Book)list.getItemAtPosition(first)),false);
            }
            layout();
            assertEquals(channel,count+20,list.getCount());
            assertEquals(channel,anchor,((Book)list.getItemAtPosition(first)).id);
            for(int i=0;i<list.getCount();i++){
                Book onScreen=(Book)list.getItemAtPosition(i);
                assertEquals(channel,stories,Topics.isStory(onScreen));
                assertNotEquals("未分类",Discovery.genre(onScreen));
            }
            for(Object row:(List<?>)f("reserve"))assertEquals(channel,stories,Topics.isStory((Book)row));
            Set<String> ids=new HashSet<>();
            for(int i=0;i<list.getCount();i++)assertTrue(ids.add(((Book)list.getItemAtPosition(i)).id));
            for(Object row:(List<?>)f("reserve"))assertTrue(ids.add(((Book)row).id));
            assertTrue(channel,ids.contains(extra.id));
            if(channel.equals("评书")||channel.equals("连载"))assertFalse(ids.contains("album:99120000"));
        }
    }
 }
 @Test public void searchAndCategoryPrefetchOnceBeforeBottom() throws Exception {
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        WaitingApi api=waitForNetwork();
        ListView list=(ListView)f("list");
        Runnable advance=(Runnable)f("loadNearEnd");
        Catalog275.Results batch=new Catalog275.Results();
        batch.more=true;
        for(int i=0;i<30;i++)batch.books.add(new Book("album:"+(997000+i),"玄幻"+i,"","","",10));
        Book hybrid=new Book("album:554433","玄幻评书","","","",10);
        for(boolean category:new boolean[]{false,true}){
            if(category)batch.books.add(hybrid);
            if(category){
                click("分类");layout();click("玄幻奇幻");layout();
            }else{
                ((EditText)f("searchInput")).setText("玄幻");click("搜索");layout();
            }
            assertEquals(1,api.page);
            api.pending.onSuccess(batch);layout();
            int calls=api.calls;
            advance.run();
            assertEquals(calls,api.calls);
            list.setSelection(20);layout();
            assertTrue(list.getLastVisiblePosition()<list.getCount()-3);
            advance.run();advance.run();
            assertEquals(calls+1,api.calls);
            assertEquals(2,api.page);
            api.pending.onSuccess(batch);layout();
            advance.run();
            assertEquals(3,api.page);
            assertEquals(30,list.getCount());
        }
    }
 }
 @Test public void exhaustedStoryKeywordContinuesAtNextNarrator() throws Exception {
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        WaitingApi api=waitForNetwork();
        setField("selection",List.of(new Book("album:781","评书第一本","甲","","",10)));
        prefs.edit().putString("picks",Listening.encode(List.of(b))).apply();
        click("评书");layout();
        ListView list=(ListView)f("list");
        Runnable check=(Runnable)f("loadNearEnd");
        check.run();layout();check.run();
        assertEquals("评书",api.query);
        api.pending.onSuccess(new Catalog275.Results());
        check.run();
        assertEquals("刘兰芳",api.query);
        Catalog275.Results next=new Catalog275.Results();
        next.books.add(new Book("album:782","岳飞传","刘兰芳","","",100));
        api.pending.onSuccess(next);
        check.run();layout();
        assertEquals(2,list.getCount());
        assertEquals("岳飞传",((Book)list.getItemAtPosition(1)).title);
    }
 }
 @Test public void storyBufferContinuesWithoutAnotherGestureAndSurvivesTabSwitch() throws Exception {
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        WaitingApi api=waitForNetwork();
        prefs.edit().putString("picks",Listening.encode(List.of(b))).apply();
        ArrayList<Book> books=new ArrayList<>();
        for(int i=0;i<36;i++)books.add(new Book("album:"+(2000+i),"评书第"+i+"册","甲","","",50));
        setField("selection",books);
        click("评书");layout();
        Runnable advance=(Runnable)f("loadNearEnd");
        ListView list=(ListView)f("list");
        advance.run();
        assertEquals("评书",api.query);
        Catalog275.Results repeats=new Catalog275.Results();
        repeats.books.add(books.get(0));repeats.more=true;
        api.pending.onSuccess(repeats);
        advance.run();
        assertEquals("刘兰芳",api.query);
        list.setSelection(18);layout();advance.run();layout();
        assertEquals(36,list.getCount());
        list.setSelection(35);layout();
        Catalog275.Results fresh=new Catalog275.Results();
        fresh.books.add(new Book("album:999001","岳飞传","刘兰芳","","",100));
        api.pending.onSuccess(fresh);
        advance.run();layout();
        assertEquals(37,list.getCount());
        click("推荐");layout();click("评书");layout();
        advance.run();
        assertNotEquals("评书",api.query);
        assertNotEquals("刘兰芳",api.query);
        List<Book> combined=new ArrayList<>();
        for(Object row:(List<?>)f("feed"))combined.add((Book)row);
        for(Object row:(List<?>)f("reserve"))combined.add((Book)row);
        assertTrue(combined.stream().anyMatch(x->x.id.equals("album:999001")));
    }
 }
 @Test public void continuousFeed()throws Exception{
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        ListView list=(ListView)f("list");
        // Reopen the channel after installing the fixture so eager prefetch uses only these rows.
        waitForNetwork();
        setField("selection",Collections.emptyList());
        ((Map<?,?>)f("expandedLists")).clear();
        click("推荐");layout();
        int initial=list.getCount();
        Book first=(Book)list.getItemAtPosition(0);
        Method offer=MainActivity.class.getDeclaredMethod("addCandidates",List.class);
        offer.setAccessible(true);
        ArrayList<Book> rows=new ArrayList<>();rows.add(first);
        for(int i=0;i<35;i++)rows.add(new Book("album:"+(90123450+i),"玄幻新书"+i,"","","",10));
        rows.add(rows.get(2));
        offer.invoke(a,rows);
        Runnable check=(Runnable)f("loadNearEnd");
        assertEquals(initial,list.getCount());
        list.setSelection(initial-1);layout();
        check.run();layout();
        assertEquals(initial+20,list.getCount());
        assertEquals(first.id,((Book)list.getItemAtPosition(0)).id);
        assertEquals("玄幻新书0",((Book)list.getItemAtPosition(initial)).title);
        check.run();assertEquals(initial+20,list.getCount());
        list.setSelection(initial+19);layout();check.run();layout();
        assertEquals(initial+35,list.getCount());
        assertEquals("玄幻新书34",((Book)list.getItemAtPosition(initial+34)).title);
        list.setSelection(initial+15);layout();
        int before=list.getFirstVisiblePosition();
        list.performItemClick(list.getChildAt(0),before,before);layout();
        a.onBackPressed();layout();
        assertEquals(initial+35,list.getCount());assertEquals(before,list.getFirstVisiblePosition());
        click("热门");layout();assertNovelRank(list,R.raw.popular);
    }
 }
 @Test public void categories() throws Exception {
    SharedPreferences tp=RuntimeEnvironment.getApplication().getSharedPreferences("topic_books",0);
    tp.edit().clear()
        .putString("topic_玄幻奇幻_0",Listening.encode(List.of(b,new Book("album:456","玄幻评书","","","",52))))
        .putLong("topic_玄幻奇幻_0_time",System.currentTimeMillis())
        .putInt("topic_玄幻奇幻_0_next",2)
        .putString("topic_玄幻奇幻_1",Listening.encode(List.of(b.withCount(312))))
        .putLong("topic_玄幻奇幻_1_time",System.currentTimeMillis())
        .putString("topic_单田芳_0",Listening.encode(List.of(new Book("album:14","隋唐演义","单田芳","","",100))))
        .putLong("topic_单田芳_0_time",System.currentTimeMillis()).apply();
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();
        EditText input=(EditText)f("searchInput");
        input.setText("正在输入");
        click("分类");layout();
        assertEquals("TOPICS",f("page").toString());
        ScrollView directory=(ScrollView)f("directory");
        assertEquals(View.VISIBLE,directory.getVisibility());
        assertNotNull(find(directory,"36 项"));assertNotNull(find(directory,"17 项"));
        Set<String> labels=new HashSet<>();
        for(Topics.Topic t:Topics.ALL){
            assertTrue(labels.add(t.label));
            View button=find(directory,t.label);
            assertNotNull(t.label,button); assertTrue(button.isClickable());
            assertTrue(t.label,button.getWidth()>0);
        }
        assertEquals(53,labels.size());
        click("玄幻奇幻");layout();
        assertEquals("BROWSE",f("page").toString());
        ListView list=(ListView)f("list");
        assertEquals(1,list.getCount());assertNull(find(list,"更多专辑"));assertEquals(2,f("topicNext"));
        click("玄幻奇幻 ▾");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getListView().performItemClick(null,1,1);
        layout();assertEquals(1,list.getCount());
        assertEquals(312,((Book)list.getAdapter().getItem(0)).count);
        list.performItemClick(list.getChildAt(0),0,0);layout();
        assertEquals("ALBUM",f("page").toString());
        a.onBackPressed();layout();assertEquals("BROWSE",f("page").toString());
        assertEquals(1,f("part"));
        a.onBackPressed();layout();assertEquals("TOPICS",f("page").toString());
        directory.scrollTo(0,5000);
        assertTrue(directory.getScrollY()>0);
        click("单田芳");layout();assertNotNull(find(list,"隋唐演义"));
        a.onBackPressed();layout();assertEquals("TOPICS",f("page").toString());
        click("未分类");layout();
        assertTrue(list.getCount()>0);
        a.onBackPressed();layout();a.onBackPressed();layout();
        assertEquals("HOME",f("page").toString());
        assertEquals("正在输入",input.getText().toString());
    }
 }
 private void assertCleanBrowse()throws Exception{
    ViewGroup head=(ViewGroup)f("header");
    assertEquals(7,head.getChildCount());
    assertEquals(View.GONE,((View)f("status")).getVisibility());
    assertEquals(View.GONE,((View)f("browseEmpty")).getVisibility());
    assertEquals(head.getBottom(),((View)f("resultArea")).getTop());
    assertNull(find(head,"补充数据"));
    assertNull(find(head,"正在读取专辑信息"));
 }
 @Test public void browseSortAndFilter() throws Exception {
    long now=System.currentTimeMillis();
    List<Book> items=List.of(
        new Book("album:30001","书甲","甲播音","著者甲","",20),
        new Book("album:30002","书乙","乙播音","著者乙","",30),
        new Book("album:30003","书丙","丙播音","著者丙","",40));
    SharedPreferences tp=RuntimeEnvironment.getApplication().getSharedPreferences("topic_books",0);
    tp.edit().clear().putString("topic_玄幻奇幻_0",Listening.encode(items))
        .putLong("topic_玄幻奇幻_0_time",now).putString("topic_武侠小说_0",Listening.encode(items))
        .putLong("topic_武侠小说_0_time",now)
        .putString("topic_评书_全部分类_0",Listening.encode(List.of(new Book("album:14","隋唐演义","单田芳","","",100))))
        .putLong("topic_评书_全部分类_0_time",now)
        .putString("topic_全部分类_0",Listening.encode(items)).putLong("topic_全部分类_0_time",now).apply();
    SharedPreferences meta=RuntimeEnvironment.getApplication().getSharedPreferences("book_metrics",0);
    for(int i=0;i<items.size();i++){
        BookStats s=new BookStats();
        s.plays=new int[]{15,70,44}[i];s.checked=now;
        s.end=new String[]{"大结局","连载中","章节"}[i];s.total=items.get(i).count;
        s.first=new String[]{"2022-01-01","2022-03-01","2022-02-01"}[i];
        s.last=new String[]{"2022-05-01","2022-04-01","2022-06-01"}[i];
        meta.edit().putString(items.get(i).id,s.json().toString()).apply();
    }
    try(var control=Robolectric.buildActivity(MainActivity.class)){
        a=control.setup().get();layout();click("分类");layout();click("玄幻奇幻");layout();
        ListView list=(ListView)f("list");
        assertEquals(3,list.getCount());
        assertNotNull(find(list,"播音：甲播音"));assertNotNull(find(list,"作者：著者甲"));
        assertNotNull(find(list,"连载中"));
        assertNull(find(list,"未标注"));
        assertNull(find(list,"连载中 · 推测"));
        click("播放最多");layout();assertCleanBrowse();assertEquals("书乙",((Book)list.getItemAtPosition(0)).title);
        click("最近更新");layout();assertCleanBrowse();assertEquals("书丙",((Book)list.getItemAtPosition(0)).title);
        click("最新发布");layout();assertEquals("书乙",((Book)list.getItemAtPosition(0)).title);
        click("已完结");layout();assertCleanBrowse();assertEquals(2,list.getCount());assertEquals("书丙",((Book)list.getItemAtPosition(0)).title);
        assertEquals("书甲",((Book)list.getItemAtPosition(1)).title);
        click("连载中");layout();assertEquals(1,list.getCount());assertEquals("书乙",((Book)list.getItemAtPosition(0)).title);
        click("武侠小说");layout();assertEquals("武侠小说",((Topics.Topic)f("topic")).label);
        assertEquals(2,f("statusMode"));assertEquals(3,f("sortMode"));
        list.performItemClick(list.getChildAt(0),0,0);layout();a.onBackPressed();layout();
        assertEquals(1,list.getCount());assertEquals(2,f("statusMode"));
        click("全部状态");layout();click("综合排序");layout();
        assertEquals("书甲",((Book)list.getItemAtPosition(0)).title);
        click("评书");layout();assertCleanBrowse();assertTrue(((Topics.Topic)f("topic")).storytelling);
        assertNotNull(find((View)f("header"),"单田芳"));
        click("小说");layout();assertFalse(((Topics.Topic)f("topic")).storytelling);
        assertNotNull(find((View)f("header"),"未分类"));
        click("恐怖惊悚");layout();assertCleanBrowse();
        assertEquals(true,f("fetching"));
        click("播放最多");layout();assertCleanBrowse();
        a.onBackPressed();layout();assertEquals("TOPICS",f("page").toString());
    }
 }
}
