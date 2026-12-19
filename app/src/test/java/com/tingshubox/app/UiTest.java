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
 // Synthetic catalogue rows in these navigation tests have no network or cover.
 public static class FixtureActivity extends MainActivity {
    @Override void readChecked(){}
    @Override boolean homePrepared(Book b){return true;}
 }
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
    BookSource.defaults(prefs);for(BookSource site:BookSource.values())site.set(prefs,true);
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
    try (var control=Robolectric.buildActivity(FixtureActivity.class)) {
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
        Set<String> expected=new LinkedHashSet<>();
        for(Book row:Catalog275.parseBooks(data,true).books)
            if(Discovery.onHome(row,2))expected.add(Discovery.homeKey(row));
        assertFalse(expected.isEmpty());
        List<String> actual=new ArrayList<>();
        for(int i=0;i<list.getCount();i++)actual.add(Discovery.homeKey((Book)list.getItemAtPosition(i)));
        assertEquals(actual.size(),new HashSet<>(actual).size());
        assertTrue(actual.containsAll(expected));
        if(raw==R.raw.popular)assertEquals(new ArrayList<>(expected),actual.subList(0,expected.size()));
    }
 }
 @Test public void nav()throws Exception{
    Listening.save(prefs,b,t,9,267812,600000,true);
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();
        ListView list=(ListView)f("list");
        assertEquals("HOME",f("page").toString());
        assertEquals("",((EditText)f("searchInput")).getText().toString());
        assertFalse(prefs.contains("last_query"));
        assertNovelRank(list,R.raw.picks);
        click("热门");layout();assertNovelRank(list,R.raw.popular);
        click("推荐");layout();assertNovelRank(list,R.raw.picks);
        click("订阅");layout();assertEquals(1,list.getCount());
        assertEquals("旅行故事",((ViewGroup)list.getChildAt(0)).getChildAt(0).getContentDescription());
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();
        WaitingApi api=waitForNetwork();
        ListView list=(ListView)f("list");
        Runnable advance=(Runnable)f("loadNearEnd");
        Method acceptRank=MainActivity.class.getDeclaredMethod("acceptRank",List.class,boolean.class);
        acceptRank.setAccessible(true);
        ArrayList<Book> choices=new ArrayList<>();
        for(int i=0;i<40;i++)choices.add(new Book("album:"+(99110000+i),"单田芳评书 连载中 "+i,"","","",10));
        choices.add(new Book("album:99120000","已完结的玄幻小说","","","",500));
        choices.add(choices.get(0));
        for(int i=0;i<55;i++)choices.add(new Book("album:"+(99210000+i),"连载中 玄幻小说 "+i,"","","",310));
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
            assertTrue(channel,count>=(stories?40:55));
            assertTrue(((List<?>)f("reserve")).isEmpty());
            list.setSelection(Math.max(1,count-10));layout();
            int first=list.getFirstVisiblePosition();
            assertTrue(channel,list.getLastVisiblePosition()<count-3);
            String anchor=((Book)list.getItemAtPosition(first)).id;
            advance.run();layout();
            assertEquals(channel,count,list.getCount());
            assertEquals(channel,first,list.getFirstVisiblePosition());
            Book extra=new Book("album:99000001",stories?"返回较晚的评书 连载中":"返回较晚的玄幻小说 连载中","","","",510);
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
            assertEquals(channel,count,list.getCount());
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();setField("selection",Collections.emptyList());layout();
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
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
        check.run();assertEquals(1,api.calls);setField("nextBackup",0L);check.run();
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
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
        advance.run();assertEquals(1,api.calls);setField("nextBackup",0L);advance.run();
        assertEquals("刘兰芳",api.query);
        list.setSelection(18);layout();advance.run();layout();
        assertEquals(36,list.getCount());
        list.setSelection(35);layout();
        Catalog275.Results fresh=new Catalog275.Results();
        fresh.books.add(new Book("album:999001","岳飞传","刘兰芳","","",100));
        api.pending.onSuccess(fresh);
        advance.run();layout();
        assertEquals(37,list.getCount());
        click("推荐");layout();click("评书");layout();setField("nextBackup",0L);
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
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
        for(int i=0;i<35;i++)rows.add(new Book("album:"+(90123450+i),"玄幻新书"+i,"","","",310));
        rows.add(rows.get(2));
        offer.invoke(a,rows);
        Runnable check=(Runnable)f("loadNearEnd");
        assertEquals(initial,list.getCount());
        list.setSelection(initial-1);layout();
        check.run();layout();
        assertEquals(initial+35,list.getCount());
        assertEquals(first.id,((Book)list.getItemAtPosition(0)).id);
        assertEquals("玄幻新书0",((Book)list.getItemAtPosition(initial)).title);
        check.run();assertEquals(initial+35,list.getCount());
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();setField("selection",Collections.emptyList());layout();
        EditText input=(EditText)f("searchInput");
        input.setText("正在输入");
        click("分类");layout();
        assertEquals("TOPICS",f("page").toString());
        ScrollView directory=(ScrollView)f("directory");
        assertEquals(View.VISIBLE,directory.getVisibility());
        assertNotNull(find(directory,"37 项"));assertNotNull(find(directory,"17 项"));
        Set<String> labels=new HashSet<>();
        for(Topics.Topic t:Topics.ALL){
            assertTrue(labels.add(t.label));
            View button=find(directory,t.label);
            assertNotNull(t.label,button); assertTrue(button.isClickable());
            assertTrue(t.label,button.getWidth()>0);
        }
        assertEquals(54,labels.size());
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
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();setField("selection",Collections.emptyList());layout();click("分类");layout();click("玄幻奇幻");layout();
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
 private void seedExternalCount()throws Exception{
    Context context=RuntimeEnvironment.getApplication();
    Book row=SiteCatalog.bundled(context.getAssets(),"yue.json").stream()
        .filter(b->b.genre.equals("都市")&&b.siteState==2&&!Discovery.romance(b)).findFirst().orElseThrow();
    context.getSharedPreferences("book_cards_27",0).edit().putString(row.id,
        row.withCount(5900).toJson().put("saved",System.currentTimeMillis()).toString()).commit();
 }
 @Test public void externalSourcesOnHomeAndInPicker()throws Exception{
    seedExternalCount();
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();
        var io=(java.util.concurrent.ExecutorService)f("fileTasks");
        io.submit(()->{}).get(15,java.util.concurrent.TimeUnit.SECONDS);
        org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
        ListView list=(ListView)f("list");
        Runnable check=(Runnable)f("loadNearEnd");
        for(String channel:List.of("最新","热门","推荐","连载","评书")){
            click(channel);layout();check.run();layout();
            int external=0;Set<String> keys=new HashSet<>();
            for(int i=0;i<list.getCount();i++){
                Book book=(Book)list.getItemAtPosition(i);
                assertEquals(channel.equals("评书"),Topics.isStory(book));
                assertTrue(keys.add(Discovery.homeKey(book)));
                assertNotEquals("未分类",Discovery.genre(book));
                assertFalse(Discovery.romance(book));
                if(!channel.equals("评书"))assertTrue(((CardDetails)f("cardDetails")).show(book).count>300);
                if(book.web){
                    external++;
                    if(channel.equals("连载"))assertEquals(2,book.siteState);
                }
            }
            System.out.println("HOME "+channel+" rows="+list.getCount()+" external="+external);
            assertTrue(channel,external>0);
        }
        click("书源");layout();
        assertNull(find((View)f("root"),"单田芳评书网"));assertNull(find((View)f("root"),"听书网"));
        for(BookSource site:new BookSource[]{BookSource.BASE,BookSource.STORY,BookSource.YT}){
            click(site.label);layout();
            assertEquals("SEARCH",f("page").toString());assertTrue(site.label,list.getCount()>=(site==BookSource.YT?97:101));
            for(int pos=0;pos<list.getCount();pos++)assertEquals(site,BookSource.of((Book)list.getItemAtPosition(pos)));
            a.onBackPressed();layout();assertEquals("SOURCES",f("page").toString());
        }
        a.onBackPressed();layout();
        ((EditText)f("searchInput")).setText("白眉大侠");click("搜索");layout();
        assertTrue(list.getCount()>0);
        for(int k=0;k<list.getCount();k++){
            Book book=(Book)list.getItemAtPosition(k);
            if(book.teller.contains("单田芳")&&book.title.contains("白眉大侠")){
                list.performItemClick(list.getChildAt(0),k,k);layout();
                assertNotNull(find((View)f("root"),"换源"));return;
            }
        }
        fail("no storyteller edition");
    }
 }

 private void awaitBundle()throws Exception{
    ((java.util.concurrent.ExecutorService)f("fileTasks")).submit(()->{}).get(15,java.util.concurrent.TimeUnit.SECONDS);
    org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
    layout();
 }
 private Switch toggle(BookSource site)throws Exception{
    return ((View)f("directory")).findViewWithTag(site);
 }
 @Test public void sourceSwitchesPersistAndFilter()throws Exception{
    seedExternalCount();
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();awaitBundle();
        click("书源");layout();
        int[] expected=new int[17];expected[0]=601;expected[1]=227;expected[2]=97;
        assertArrayEquals(expected,(int[])f("bundledCounts"));
        for(BookSource site:BookSource.values()){
            Switch button=toggle(site);
            assertTrue(button.isChecked());button.performClick();
            assertFalse(button.isChecked());assertFalse(site.enabled(prefs));
        }
        assertNotNull(find((View)f("root"),"已启用 0 / 17"));
        a.onBackPressed();layout();
        ListView list=(ListView)f("list");
        for(String tab:List.of("最新","热门","推荐","连载","评书")){
            click(tab);layout();((Runnable)f("loadNearEnd")).run();assertEquals(0,list.getCount());
        }
        click("书源");layout();toggle(BookSource.STORY).performClick();a.onBackPressed();layout();
        assertTrue(list.getCount()>100);
        for(int i=0;i<list.getCount();i++)assertEquals(BookSource.STORY,BookSource.of((Book)list.getItemAtPosition(i)));
        ((EditText)f("searchInput")).setText("白眉大侠");click("搜索");layout();assertTrue(list.getCount()>0);
        for(int i=0;i<list.getCount();i++)assertEquals(BookSource.STORY,BookSource.of((Book)list.getItemAtPosition(i)));
        assertEquals(1,Listening.read(prefs,"shelf").size());
        list.performItemClick(list.getChildAt(0),0,0);layout();
        // One enabled site still has two editions (400 and 320 chapters).
        click("换源");
        android.app.AlertDialog picker=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        ListView choices=picker.getListView();
        assertTrue(choices.getCount()>=2);
        for(int i=0;i<choices.getCount();i++)assertTrue(choices.getItemAtPosition(i).toString().startsWith("我听评书网 · "));
        picker.dismiss();
        a.onBackPressed();layout();a.onBackPressed();layout();
        ((SharedPreferences)f("topicPrefs")).edit().putString("topic_单田芳_0",Listening.encode(List.of(
            new Book("album:412","隋唐演义","单田芳","","",100),
            new Book("web:https://www.pingshu5.net/pbook/1.html","旧源专辑","单田芳","","",60)))).apply();
        click("分类");layout();click("单田芳");layout();
        assertTrue(list.getCount()>0);assertEquals(0,f("topicNext"));
        for(int i=0;i<list.getCount();i++)assertEquals(BookSource.STORY,BookSource.of((Book)list.getItemAtPosition(i)));
    }
    try(var again=Robolectric.buildActivity(FixtureActivity.class)){
        a=again.setup().get();layout();awaitBundle();click("书源");layout();
        for(BookSource site:BookSource.values())assertEquals(site==BookSource.STORY,toggle(site).isChecked());
        toggle(BookSource.YT).performClick();a.onBackPressed();layout();
        ListView list=(ListView)f("list");assertTrue(list.getCount()>0);
        for(int i=0;i<list.getCount();i++)assertEquals(BookSource.YT,BookSource.of((Book)list.getItemAtPosition(i)));
    }
 }
 @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void renderSourceCards()throws Exception{
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();awaitBundle();click("书源");layout();
        View root=(View)f("root");
        for(int i=0;i<2;i++){
            if(i==1)toggle(BookSource.STORY).performClick();
            layout();toggle(BookSource.STORY).jumpDrawablesToCurrentState();
            assertTrue(toggle(BookSource.STORY).getWidth()>0);
            assertEquals(i==0,toggle(BookSource.STORY).isChecked());
            if(System.getProperty("web.test.dir")==null)continue;
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(720,1408,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);
            canvas.scale(2f/3f,2f/3f);
            root.draw(canvas);
            try(var output=new java.io.FileOutputStream(System.getProperty("web.test.dir")+"/sources"+i+".png")){
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);
            }
        }
    }
 }
 private void checkWindow(BookSource s,String url)throws Exception{
    SourceWindow dialog=(SourceWindow)f("window");
    assertTrue(dialog.isShowing());assertSame(s,dialog.site);
    assertTrue(s.label,s.accepts(dialog.start));
    if(url!=null)assertEquals(url,dialog.start);
    assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
    dialog.dismiss();
 }
 @Test public void websiteTabsUseSelectedSource() throws Exception {
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();awaitBundle();click("书源");layout();
        assertNotNull(find((View)f("root"),"随身听书 · 书源"));
        assertNull(find((View)f("root"),"起点有声网"));
        for(BookSource s:new BookSource[]{BookSource.T13,BookSource.LIAN,BookSource.YB,BookSource.TY,BookSource.YT}){
            click(s.label);layout();
            assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
            click("原站 · 验证");
            checkWindow(s,null);
            layout();a.onBackPressed();layout();
        }
    }
 }
 private List<String> head(ListView list,int size){
    List<String> ids=new ArrayList<>();
    for(int i=0;i<Math.min(size,list.getCount());i++)ids.add(((Book)list.getItemAtPosition(i)).id);
    return ids;
 }
 @Test public void rotationAcrossTabsAndRestarts()throws Exception{
    Map<String,List<String>> latest=new HashMap<>();
    for(int run=0;run<2;run++){
        try(var control=Robolectric.buildActivity(FixtureActivity.class)){
            a=control.setup().get();layout();waitForNetwork();awaitBundle();
            ListView list=(ListView)f("list");
            for(String tab:List.of("最新","推荐","连载","评书","热门")){
                click(tab);layout();
                List<String> now=head(list,12);
                assertTrue(tab,now.size()>=6);
                if(run==1){
                    if(tab.equals("热门"))assertEquals(latest.get(tab),now);
                    else assertNotEquals(tab,latest.get(tab).get(0),now.get(0));
                }
                click(tab);layout();
                List<String> next=head(list,12);
                if(tab.equals("热门"))assertEquals(now,next);
                else{
                    assertNotEquals(tab,now.get(0),next.get(0));
                    assertTrue(tab+" repeated: "+now+" / "+next,Collections.disjoint(now,next));
                }
                latest.put(tab,next);
            }
        }
    }
 }
 @Test public void sameWorkAcrossSourcesHasOneHomeRowAndAllAlternatives()throws Exception{
    for(BookSource site:BookSource.values())site.set(prefs,site==BookSource.T13||site==BookSource.LIAN);
    prefs.edit().putBoolean("source_enabled_mi",true).apply();
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();awaitBundle();
        assertFalse(prefs.contains("source_enabled_mi"));
        HomeSites c=(HomeSites)f("homeSites");
        Book one=new Book("web:"+BookSource.T13.home()+"book/7","重生:老婆又燃又飒","","","",571);
        Book two=new Book("web:"+BookSource.LIAN.home()+"book/7","重生：老婆又燃又飒","","","",571);
        Book most=new Book("web:"+BookSource.LIAN.home()+"book/8","重生:老婆又燃又飒｜多人剧","乙","","",672);
        c.remember(BookSource.T13,List.of(one));
        c.remember(BookSource.LIAN,List.of(two));
        ListView list=(ListView)f("list");
        click("推荐");layout();assertEquals(1,list.getCount());
        c.remember(BookSource.LIAN,List.of(most));
        click("推荐");layout();assertEquals(1,list.getCount());
        assertEquals(most.id,((Book)list.getItemAtPosition(0)).id);
        list.performItemClick(list.getChildAt(0),0,0);layout();
        click("换源");
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        ListView choices=dialog.getListView();
        assertEquals(3,choices.getCount());
        assertTrue(choices.getItemAtPosition(0).toString().contains("乙 · 672集"));
        dialog.dismiss();
        a.onBackPressed();layout();assertEquals(1,list.getCount());
    }
 }
 @Test public void importedSourcesRotateWithoutDisabledBooks()throws Exception{
    for(BookSource site:BookSource.values())site.set(prefs,site==BookSource.T13||site==BookSource.LIAN);
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();awaitBundle();
        HomeSites c=(HomeSites)f("homeSites");
        for(BookSource site:List.of(BookSource.T13,BookSource.LIAN)){
            List<Book> entries=new ArrayList<>();
            for(int i=0;i<40;i++){
                Book book=new Book("web:"+site.home()+"book/"+i,site.label+"小说"+i,"","","",320);
                book.genre="有声小说";book.siteState=2;entries.add(book);
            }
            c.remember(site,entries);
        }
        ListView list=(ListView)f("list");
        click("推荐");layout();assertEquals(80,list.getCount());
        BookSource first=BookSource.of((Book)list.getItemAtPosition(0));
        for(int i=1;i<12;i++)assertNotEquals(BookSource.of((Book)list.getItemAtPosition(i-1)),BookSource.of((Book)list.getItemAtPosition(i)));
        click("推荐");layout();assertNotEquals(first,BookSource.of((Book)list.getItemAtPosition(0)));
        BookSource.T13.set(prefs,false);
        click("连载");layout();assertEquals(40,list.getCount());
        for(int i=0;i<40;i++)assertEquals(BookSource.LIAN,BookSource.of((Book)list.getItemAtPosition(i)));
        click("评书");layout();assertEquals(0,list.getCount());
    }
 }
 @Test public void backgroundReopenAndTinyPool()throws Exception{
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();awaitBundle();
        click("推荐");layout();ListView list=(ListView)f("list");
        List<String> first=head(list,10);
        control.pause().stop().restart().start().resume();layout();
        assertNotEquals(first,head(list,10));
        List<Book> tiny=List.of(new Book("album:201","甲","作者","","",3),new Book("album:202","乙","作者","","",1));
        String last="";
        for(int i=0;i<12;i++){
            List<Book> feed=new ArrayList<>(tiny);
            new HomeRotation(prefs,4).arrange(feed);
            assertNotEquals(last,feed.get(0).id);last=feed.get(0).id;
            assertEquals(2,new HashSet<>(feed).size());
        }
    }
 }
 @Test public void albumHeaderFollowsSourceAndRefresh()throws Exception{
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();
        Method open=MainActivity.class.getDeclaredMethod("loadAlbum",Book.class,boolean.class);
        Method refresh=MainActivity.class.getDeclaredMethod("albumHeaderRefresh");
        open.setAccessible(true);refresh.setAccessible(true);
        String[] ids={"album:101","web:https://www.ytysxs.com/15129.html","web:https://www.jaqnjil.com/pingshu/11819525.html"};
        String[] names={"275听书","悦听有声书","我听评书网"};
        for(int i=0;i<ids.length;i++){
            Book book=new Book(ids[i],"测试专辑","播音","作者","",80);
            open.invoke(a,book,false);layout();
            ViewGroup h=(ViewGroup)f("header");
            TextView credit=(TextView)find(h,"书源："+names[i]);
            assertNotNull(names[i],credit);assertTrue(credit.getWidth()>0);
            assertEquals(0,credit.getLayout().getEllipsisCount(0));
            if(i>0)assertNull(find(h,"书源："+names[i-1]));
            refresh.invoke(a);layout();assertNotNull(find(h,"书源："+names[i]));
        }
    }
 }
 @Test public void hotRankingAndCachedProgrammeFiltering()throws Exception{
    List<Book> rows=new ArrayList<>();
    for(String title:List.of("新闻联播","修仙世界","相声小品","科幻小说第三部","百家讲坛","历史小说","校园甜宠小说")){
        Book b=new Book("album:"+(880010+rows.size()),title,"","","",410);
        b.genre="有声小说";b.siteState=2;rows.add(b);
    }
    prefs.edit().putString("popular",Listening.encode(rows)).putString("picks",Listening.encode(rows)).apply();
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();setField("selection",rows);
        ListView list=(ListView)f("list");
        Method add=MainActivity.class.getDeclaredMethod("addCandidates",List.class);add.setAccessible(true);
        for(String name:List.of("最新","热门","推荐","连载")){
            click(name);layout();
            add.invoke(a,List.of(new Book("album:880199","新闻联播","","","",2582)));
            ((Runnable)f("loadNearEnd")).run();layout();
            List<String> allowed=List.of("album:880011","album:880013");
            assertEquals(name,2,list.getCount());
            assertTrue(name,head(list,3).containsAll(allowed));
            if(name.equals("热门"))assertEquals(allowed,head(list,3));
        }
    }
 }
 @Test public void romanceHiddenInSeedsAndLatePagesButSearchable()throws Exception{
    Book apiBook=Book.fromJson(new org.json.JSONObject().put("id","album:985450")
            .put("title","旧城").put("genre","都市").put("tags",new org.json.JSONArray().put("现代言情")).put("count",512));
    assertFalse(Discovery.onHome(Book.fromJson(apiBook.toJson()),1));
    Book tagged=new Book("album:985445","春日山河","甲","","",800);
    tagged.genre="古代言情";
    Book normal=new Book("album:985447","都市修仙传","乙","","",899);
    String cache=Listening.encode(List.of(tagged,normal));
    prefs.edit().putString("popular",cache).putString("picks",cache)
            .putString("home_seed_0",cache).putString("home_seed_2",cache).putString("home_seed_3",cache).apply();
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();setField("selection",List.of(tagged,normal));
        ListView list=(ListView)f("list");
        Method add=MainActivity.class.getDeclaredMethod("addCandidates",List.class);add.setAccessible(true);
        for(String tab:List.of("最新","热门","推荐","连载")){
            click(tab);layout();
            assertEquals(tab,List.of(normal.id),head(list,20));
            assertNull(find((View)f("spotlight"),tagged.title));
            add.invoke(a,List.of(new Book("album:985448","春日山河丨都市异能","丙","","",998),
                new Book("album:985449","迷雾丨悬疑言情","丁","","",600)));
            ((Runnable)f("loadNearEnd")).run();layout();
            assertEquals(tab,List.of(normal.id),head(list,20));
            assertTrue(((List<?>)f("reserve")).isEmpty());
        }
        ((EditText)f("searchInput")).setText(tagged.title);click("搜索");layout();
        assertTrue(head(list,10).contains(tagged.id));
    }
 }
 @Test public void failureLinkRequiresExplicitChoice()throws Exception{
    try(var c=Robolectric.buildActivity(FixtureActivity.class)){
        a=c.setup().get();layout();awaitBundle();
        Method open=MainActivity.class.getDeclaredMethod("loadAlbum",Book.class,boolean.class);
        Method offer=MainActivity.class.getDeclaredMethod("offerOriginal",Book.class,String.class);
        open.setAccessible(true);offer.setAccessible(true);
        for(BookSource site:BookSource.values())if(site.pageCatalog()){
            Book book=new Book("web:"+site.home()+"book/701","斗破苍穹","","","",0);
            open.invoke(a,book,false);layout();
            assertEquals(site.label,"ALBUM",f("page").toString());
            assertNotNull(find((View)f("header"),"书源："+site.label));
            assertNull(find((View)f("root"),"原站"));
            assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
        }
        Book book=new Book("web:https://m.ting55.com/book/701","斗破苍穹","","","",0);
        open.invoke(a,book,false);
        ((Api275)f("api")).cancel();
        offer.invoke(a,book,"目录加载失败");layout();
        TextView link=(TextView)f("hint");
        assertTrue(link.getText().toString().contains("尝试打开原站"));
        assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());assertTrue(link.performClick());
        android.app.AlertDialog confirm=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(confirm.isShowing());assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
        confirm.getButton(-2).performClick();org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idle();
        assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
        link.performClick();
        confirm=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        confirm.getButton(-1).performClick();org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idle();
        checkWindow(BookSource.LIAN,"https://m.ting55.com/book/701");
        click("查看原站");
        checkWindow(BookSource.LIAN,"https://m.ting55.com/book/701");
    }
 }
 @Test public void typingProviderNameDoesNotOpenSite()throws Exception{
    try(var c=Robolectric.buildActivity(FixtureActivity.class)){
        a=c.setup().get();layout();awaitBundle();
        ((EditText)f("searchInput")).setText("听友FM");click("搜索");layout();
        assertNull(org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowActivity>extract(a).getNextStartedActivity());
        assertNull(find((View)f("root"),"原站 · 验证"));
        assertNull(find((View)f("root"),"书源首页"));
    }
 }

 @Test public void albumBackPreservesScrolledBookAndOffset()throws Exception{
    try(var control=Robolectric.buildActivity(FixtureActivity.class)){
        a=control.setup().get();layout();waitForNetwork();awaitBundle();
        ListView list=(ListView)f("list");
        for(String tab:List.of("最新","推荐","连载","热门")){
            click(tab);layout();
            int index=Math.min(33,list.getCount()-8);
            assertTrue(index>0);
            list.setSelectionFromTop(index,-37);layout();
            int row=list.getFirstVisiblePosition(),top=list.getChildAt(0).getTop();
            assertTrue(row>0);
            String id=((Book)list.getItemAtPosition(row)).id;
            List<String> before=head(list,12);
            list.performItemClick(list.getChildAt(1),row+1,row+1);layout();
            ((Api275)f("api")).cancel();
            assertEquals("ALBUM",f("page").toString());
            List<Track> tracks=(List<Track>)f("chapters");
            tracks.clear();
            for(int i=0;i<90;i++)tracks.add(new Track(i+1,"分集"+i,"https://m.i275.com/audio/"+i,100));
            BaseAdapter adapter=(BaseAdapter)f("adapter");
            adapter.notifyDataSetChanged();layout();list.setSelection(12);layout();
            a.onBackPressed();adapter.notifyDataSetChanged();layout();
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idle();layout();
            assertEquals(tab,before,head(list,before.size()));
            assertEquals(tab,id,((Book)list.getItemAtPosition(list.getFirstVisiblePosition())).id);
            assertEquals(tab,top,list.getChildAt(0).getTop());
        }
    }
 }
 @Test public void fourRoundsWithoutRepeatingWhenEnoughBooks() {
    for(int channel:new int[]{0,2,3}){
        Set<String> seen=new HashSet<>();
        for(int i=0;i<4;i++){
            List<Book> feed=new ArrayList<>();
            for(int j=0;j<120;j++)feed.add(new Book("album:"+(100+j),"小说"+j,"","","",100));
            HomeRotation r=new HomeRotation(prefs,channel);
            r.arrange(new ArrayList<>(feed.subList(0,20)));
            r.arrange(feed);
            assertEquals(120,new HashSet<>(feed).size());
            for(int j=0;j<12;j++)assertTrue(channel+" / "+i+" / "+j,seen.add(feed.get(j).id));
        }
    }
 }


 @Test public void realEditionSnapshotsUseLongestOnEveryNovelTab()throws Exception{
    Book shortOne=new Book("album:13331","捞尸人 | 民间奇谈&悬疑解谜 | 恐怖盗墓爽文丨多人有声剧","酒沏茶","侠名","",992);
    Book other=new Book("album:162","星痕之门","头陀渊讲故事","伪戒","",2145);other.genre="悬疑";
    Book third=new Book("album:149","剑来","大斌","","",5329);third.genre="仙侠修仙";
    Book unavailable=new Book("book:68504304","捞尸人|民俗悬疑","有声的周扒皮","","",5273);
    List<Book> editions=List.of(shortOne,other,third,unavailable);
    String saved=Listening.encode(editions);
    prefs.edit().putString("popular",saved).putString("picks",saved).apply();
    try(var c=Robolectric.buildActivity(FixtureActivity.class)){
        a=c.setup().get();layout();waitForNetwork();setField("selection",editions);
        ListView list=(ListView)f("list");
        for(String tab:List.of("热门","推荐","最新","连载")){
            click(tab);layout();((Runnable)f("loadNearEnd")).run();layout();
            Map<String,Book> rows=new LinkedHashMap<>();
            for(int i=0;i<list.getCount();i++){
                Book row=(Book)list.getItemAtPosition(i);
                assertNull(rows.put(Discovery.homeKey(row),row));
            }
            assertEquals(tab,3,rows.size());
            assertEquals("album:11412",rows.get("捞尸人").id);assertEquals(5241,rows.get("捞尸人").count);
            assertEquals("album:25004",rows.get("星痕之门").id);assertEquals(2707,rows.get("星痕之门").count);
            assertEquals("album:20979",rows.get("剑来").id);assertEquals(6264,rows.get("剑来").count);
            assertNotNull(find(list,"5241集"));
            System.out.println(tab+" 捞尸人 "+rows.get("捞尸人").count+" 星痕之门 "+rows.get("星痕之门").count+" 剑来 "+rows.get("剑来").count);
        }
        click("热门");layout();assertEquals(List.of("album:11412","album:25004","album:20979"),head(list,3));
        list.performItemClick(list.getChildAt(0),0,0);layout();
        assertEquals("album:11412",((Book)f("selectedBook")).id);
        click("换源");ListView picker=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertTrue(picker.getItemAtPosition(0).toString().contains("5241集"));
        boolean mid=false;
        for(int i=0;i<picker.getCount();i++)if(picker.getItemAtPosition(i).toString().contains("3054集"))mid=true;
        assertTrue(mid);
    }
 }
 @Test public void lateSearchAndStoredCountsPromoteAcrossEnabledProviders()throws Exception{
    Book row=new Book("album:881314","极北 | 悬疑","甲","","",520);
    Book longOne=new Book("web:"+BookSource.T13.home()+"book/713","极北","乙","","",400);
    Book unrelated=new Book("album:881316","极北外传","丙","","",8000);
    String saved=Listening.encode(List.of(row));
    prefs.edit().putString("popular",saved).putString("picks",saved).apply();
    for(int step=0;step<3;step++){
        if(step==2)BookSource.T13.set(prefs,false);
        try(var c=Robolectric.buildActivity(FixtureActivity.class)){
            a=c.setup().get();layout();waitForNetwork();setField("selection",List.of(row));
            ListView list=(ListView)f("list");click("热门");layout();
            if(step==0){
                assertEquals(List.of(row.id),head(list,5));
                BookStats info=new BookStats();info.total=4600;
                ((BrowseStats)f("metrics")).remember(longOne,info);
                ((EditionIndex)f("editionIndex")).remember(List.of(longOne,unrelated));
                Method update=MainActivity.class.getDeclaredMethod("updateEditions",List.class);
                update.setAccessible(true);update.invoke(a,List.of(longOne,unrelated));layout();
            }
            assertEquals(List.of(step==2?row.id:longOne.id),head(list,5));
            if(step<2)assertNotNull(find(list,"4600集"));
        }
    }
 }

 public static class WebHomeActivity extends MainActivity {
    @Override Book inspectHome(Book b,boolean cached)throws Exception{
        Field field=MainActivity.class.getDeclaredField("covers");field.setAccessible(true);
        return HomeStock.inspect(b,cached,(Covers)field.get(this),url->{
            if(!url.equals("https://ting55.com/book/701"))throw new java.io.IOException();
            return "<p>类型：玄幻奇幻</p><h2>共1208集</h2><a class=dirurl href='/book/701/list'>查看完整目录</a>";
        });
    }
 }
 @Test public void singleWebSwitchReachesActualListWithoutChapterDirectory()throws Exception{
    Context app=RuntimeEnvironment.getApplication();
    app.deleteDatabase("discover41.db");
    for(BookSource s:BookSource.values())s.set(prefs,s==BookSource.BASE);
    String image="https://i.ting55.com/701.jpg";
    java.io.File cache=new java.io.File(app.getNoBackupFilesDir(),"covers");
    cache.mkdirs();
    try(var out=new java.io.FileOutputStream(new java.io.File(cache,Covers.cacheKey(image)+".img"))){
        android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
    }
    try(var c=Robolectric.buildActivity(WebHomeActivity.class)){
        a=c.setup().get();layout();awaitBundle();
        HomeSites h=(HomeSites)f("homeSites");
        h.reader=(s,u)->OnlineCatalog.parse(s,u,"<li><a href='/book/701' title='斗破苍穹'><img src='"+image+"'>斗破苍穹</a></li>");
        click("书源");layout();toggle(BookSource.BASE).performClick();toggle(BookSource.LIAN).performClick();
        a.onBackPressed();layout();
        ListView list=(ListView)f("list");
        for(int i=0;i<200&&list.getCount()==0;i++){
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));Thread.sleep(8);
        }
        assertEquals(1,list.getCount());
        Book item=(Book)list.getItemAtPosition(0);
        assertEquals(BookSource.LIAN,BookSource.of(item));assertEquals(1208,item.count);
    }
 }
}
