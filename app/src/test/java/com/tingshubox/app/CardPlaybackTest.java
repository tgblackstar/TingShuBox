package com.tingshubox.app;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import android.net.Uri;
import android.webkit.CookieManager;
import androidx.media3.datasource.DataSpec;
import androidx.media3.common.C;
import okhttp3.*;
import org.jsoup.Jsoup;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class CardPlaybackTest {
    @Test public void titleOnlyEntryGetsCreditsAndCoverFromExactEdition(){
        String url="https://m.ting55.com/book/3090";
        Book b=new Book("web:"+url,"[玄幻]全职高手","","","",0);
        Book extra=CardDetails.parse(url,Jsoup.parse("<meta name=description content='网游故事'><img data-original='//i.ting55.com/x.jpg!300' src='/loading.gif'><p>作者：蝴蝶蓝</p><p>类型：玄幻</p><p>播音：刺儿</p><p>状态：全集完结</p><h2>分集收听(共1280集)</h2>",url));
        Book view=CardDetails.merge(b,extra);
        assertEquals("全职高手",CardDetails.title(view));
        assertEquals("刺儿 · 蝴蝶蓝",CardDetails.credits(view));
        assertEquals("https://i.ting55.com/x.jpg!300",view.cover);
        assertEquals("网游故事",view.intro);assertEquals(1280,view.count);assertEquals(1,view.siteState);
        Book other=new Book("web:"+url+"1",b.title,"","","",0);
        assertSame(other,CardDetails.merge(other,extra));
    }
    @Test public void shuyinPicturesAndPageData(){
        String url="https://m.shuyinfm.com/album-1-13652.html",image="https://img2.kuwo.cn/star/albumcover/240/25/18/2123114682.jpg";
        String html="<title>甲|乙|有声小说|末世重生之女修士</title><meta property='og:image' content='"+image+"'><p>完结</p><script>var data={\"totalChapters\":130}</script>";
        Book b=CardDetails.parse(url,Jsoup.parse(html,url));
        assertEquals("甲、乙",b.teller);assertEquals(130,b.count);assertEquals(image,b.cover);
        assertFalse(WebBooks.allowedCover("https://img2.kuwo.cn.example.org/cover.jpg"));
        assertFalse(WebBooks.allowedCover("https://user@img2.kuwo.cn/cover.jpg"));
        assertTrue(WebBooks.allowedCover("https://img.voxpie.com/cover.jpg"));
    }
    @Test public void hlsAndRedirectBoundary()throws Exception{
        String u="https://www.ting29.com/tingshu/1/2.html";
        String stream=SiteTracks.direct(u,x->"<audio><source src='//cdn.example.org/abc.m3u8?key=z'></audio>",0);
        assertTrue(new SiteTracks.Stream(stream,u).hls());
        assertTrue(PageAudio.dependency(BookSource.SY,"https://api.aikeu.com/abc"));
        assertFalse(PageAudio.dependency(BookSource.LIAN,"https://evilting55.com/abc"));
        assertFalse(PageAudio.dependency(BookSource.SY,"https://api.aikeu.com.external.org/abc"));
    }
    @Test public void streamReceivesOnlyItsOwnSessionAndResumes()throws Exception{
        String page="https://m.ting55.com/book/701-1";
        CookieManager.getInstance().setCookie(page,"sample=check; Path=/");
        AtomicInteger count=new AtomicInteger();
        OkHttpClient fake=new OkHttpClient.Builder().addInterceptor(chain->{
            Request request=chain.request();int step=count.incrementAndGet();
            assertEquals("bytes=2-4",request.header("Range"));
            Response.Builder builder=new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test");
            if(step==1){
                assertEquals(page,request.header("Referer"));assertTrue(request.header("Cookie").contains("sample=check"));
                return builder.code(302).header("Location","https://media.example.org/voice.mp3").body(ResponseBody.create(null,new byte[0])).build();
            }
            assertEquals("https://m.ting55.com/",request.header("Referer"));assertNull(request.header("Cookie"));
            return builder.code(200).body(ResponseBody.create(null,new byte[]{1,2,3,4,5,6})).build();
        }).build();
        ChapterData data=new ChapterData(page,fake);
        try{
            assertEquals(3,data.open(new DataSpec.Builder().setUri("https://m.ting55.com/stream").setPosition(2).setLength(3).build()));
            byte[] bytes=new byte[3];assertEquals(3,data.read(bytes,0,3));assertArrayEquals(new byte[]{3,4,5},bytes);
            assertEquals(C.RESULT_END_OF_INPUT,data.read(bytes,0,3));assertEquals(2,count.get());
        }finally{data.close();}
    }
    @Test public void jsonAudioAndMissingMedia()throws Exception{
        assertEquals("https://cdn.example.org/one.mp3",ChapterData.jsonMedia("{\"data\":{\"playUrl\":\"https://cdn.example.org/one.mp3\"}}"));
        assertEquals("",ChapterData.jsonMedia("{\"message\":\"please login\"}"));
        assertEquals("",ChapterData.jsonMedia("{\"url\":\"file:///data/secret\"}"));
        ChapterData data=new ChapterData("https://m.shuyinfm.com/audio/1-2-3.html",new OkHttpClient.Builder().addInterceptor(c->new Response.Builder()
            .request(c.request()).protocol(Protocol.HTTP_1_1).message("no").code(403).body(ResponseBody.create(null,"")).build()).build());
        assertThrows(FileNotFoundException.class,()->data.open(new DataSpec(Uri.parse("https://api.aikeu.com/api.php?kw=1"))));
    }

    @Test public void fourCoverSources(){
        for(BookSource site:List.of(BookSource.LE,BookSource.JZ)){
            String u=site.catalog();
            String html="<div class=row-b><li><div class=pic style=\"background-image:url('/uploads/001.jpg')\"></div><section><h2><a href='/book/832.html'>第一本</a></h2></section></li>"
                +"<li><img src='/images/loading.gif' data-lazy='//"+site.domain+"/upload/2.png'><section><h2><a href='/book/102.html'>第二本</a></h2></section></li></div>";
            List<Book> b=OnlineCatalog.parse(site,u,html).books;
            assertEquals(2,b.size());assertEquals(site.home()+"uploads/001.jpg",b.get(0).cover);
            assertEquals(site.home()+"upload/2.png",b.get(1).cover);
            assertEquals(site.home()+"uploads/new.jpg",CardDetails.parse(b.get(0).id.substring(4),Jsoup.parse("<div class=bookpic><img data-actualsrc='/uploads/new.jpg'></div>",u)).cover);
        }
        String sy=BookSource.SY.home();
        String html="<a href='/album-1-122.html'><img alt='书名' src='/_next/image?url=https%3A%2F%2Fcdnimg101.mlychee.com%2Fart.jpg&amp;w=256'></a>";
        assertEquals("https://cdnimg101.mlychee.com/art.jpg",OnlineCatalog.parse(BookSource.SY,sy,html).books.get(0).cover);
        String t="https://m.shuyinfm.com"+"/book/One/";
        Book b=CardDetails.parse(t,Jsoup.parse("<img src='/logo.jpg'><img class='img' src='/d/file/cover/yt/12/12.webp'>",t));
        assertEquals("https://m.shuyinfm.com"+"/d/file/cover/yt/12/12.webp",b.cover);
        assertEquals("",CoverLinks.resolve(t,"https://pic.jiongzei.com.bad.example/1.jpg"));
    }


    @Test public void opaqueStreamProbeDoesNotConsumeTheAudioOrOpenTwice()throws Exception{
        String page="https://m.shuyinfm.com/audio/2-23-4.html";
        String endpoint="https://api.aikeu.com/play.php?book=23";
        for(String body:List.of("#EXTM3U\n#EXT-X-VERSION:3\n", "ID3 audio data sample")){
            AtomicInteger calls=new AtomicInteger();
            OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
                int count=calls.incrementAndGet();
                Response.Builder b=new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200);
                if(count==1)return b.body(ResponseBody.create(MediaType.get("application/json"),
                    "{\"data\":{\"url\":\"https://media.example.org/file?id=1\"}}")).build();
                return b.body(ResponseBody.create(MediaType.get("application/octet-stream"),body)).build();
            }).build();
            ChapterSource.FirstOpen plan=new ChapterSource.FirstOpen(new SiteTracks.Stream(endpoint,page),new ChapterData(page,client));
            assertEquals(body.startsWith("#"),plan.playlist);
            var source=plan.createDataSource();
            try{
                assertEquals(body.length(),source.open(new DataSpec(Uri.parse(endpoint))));
                assertEquals("https://media.example.org/file?id=1",source.getUri().toString());
                byte[] bytes=new byte[body.length()];
                assertEquals(bytes.length,source.read(bytes,0,bytes.length));
                assertEquals(body,new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
                assertEquals(2,calls.get());
            }finally{source.close();plan.discard();}
        }
    }
    @Test public void opaqueResponseHeadersAndSeek()throws Exception{
        String page="https://m.shuyinfm.com"+"/book/Test/1.html",api="https://m.shuyinfm.com"+"/stream";
        AtomicInteger calls=new AtomicInteger();
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
            int n=calls.incrementAndGet();
            assertEquals(page,chain.request().header("Referer"));
            if(n==2)assertEquals("bytes=2-",chain.request().header("Range"));
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .header("Content-Type","application/vnd.apple.mpegurl")
                .body(ResponseBody.create(null,"0123456")).build();
        }).build();
        ChapterData d=new ChapterData(page,client);
        assertTrue(d.prime(api));
        try{
            assertEquals(5,d.open(new DataSpec.Builder().setUri(api).setPosition(2).build()));
            byte[] b=new byte[5];assertEquals(5,d.read(b,0,5));assertEquals("23456",new String(b));
            assertEquals(2,calls.get());
        }finally{d.close();}
    }
    @Test public void playbackReasonsDoNotDiscloseUrls(){
        assertEquals("访问受限 403",PlaybackIssue.describe(new androidx.media3.common.PlaybackException(
                "secret?sig=123",new FileNotFoundException("音频返回 403"),2000)));
        assertEquals("书源需要验证",PlaybackIssue.describe(new androidx.media3.common.PlaybackException(
                "error",new OnlineCatalog.Verify(),2000)));
        assertEquals("音频解码失败",PlaybackIssue.describe(new androidx.media3.common.PlaybackException("detail",null,4003)));
        assertFalse(BookSource.SY.allowsPage("https://www.tingshuwang.cc.example.org/music"));
        assertTrue(BookSource.SY.allowsPage("https://m.shuyinfm.com"+"/book/A/3.html"));
    }

    @Test public void homeCountsContiguousRangesWithoutPlaylistRequests()throws Exception{
        String url="https://www.ytysxs.com/50.html";
        Book b=new Book("web:"+url,"凡人修仙传","","","",0);
        Book result=HomeMetadata.read(b,u->{
            assertEquals(url,u);
            return "<h6>凡人修仙传001-500集</h6><div data-tracks-url='/?audioigniter_playlist_id=99'></div>"
                +"<h6>501-1000集</h6><h6>1001-2113集</h6><h6>4001-9999集</h6>";
        });
        assertEquals(2113,result.count);
    }
    @Test public void completeListingSkipsDetailsAndRespectsThreshold()throws Exception{
        Book b=new Book("web:https://www.ting13.cc/youshengxiaoshuo/36283/","水云剑侠录","","","https://image.itingshu.net/a.gif",301);
        b.genre="玄幻";
        assertSame(b,HomeMetadata.read(b,u->{throw new AssertionError(u);}));
        assertTrue(Discovery.onHome(b,1));assertFalse(Discovery.onHome(b.withCount(300),1));
    }
}
