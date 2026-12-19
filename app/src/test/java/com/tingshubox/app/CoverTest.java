package com.tingshubox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=31)
public class CoverTest {
    @org.junit.Before public void fixtures(){
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("tingbox_library",0);
        for(BookSource site:BookSource.values())site.set(prefs,true);
    }
    private static Book book(String id) {
        return new Book("album:"+id,"书"+id,"","","https://example.org/"+id+".png",1);
    }
    private static byte[] png() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Bitmap bitmap = Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888);
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
        return out.toByteArray();
    }
    private static Response reply(Interceptor.Chain chain,byte[] bytes) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(MediaType.get("image/png"),bytes)).build();
    }
    private static void until(BooleanSupplier ready) throws Exception {
        long until = System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!ready.getAsBoolean() && System.nanoTime()<until) {
            org.robolectric.shadow.api.Shadow.<org.robolectric.shadows.ShadowLooper>extract(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(ready.getAsBoolean());
    }
    @Test public void cachedCoverBypassesSixBlockedDownloads() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        byte[] bytes = png();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            try { release.await(12,TimeUnit.SECONDS); }
            catch(InterruptedException e) { throw new InterruptedIOException(); }
            return reply(chain,bytes);
        }).build();
        try(var activity = Robolectric.buildActivity(Activity.class)) {
            Activity a = activity.setup().get();
            LinearLayout list = new LinearLayout(a);
            a.setContentView(list);
            Covers covers = new Covers(a,client);
            try {
                for(int i=0;i<6;i++){
                    FrameLayout frame = covers.create(a,2,12);
                    list.addView(frame);
                    covers.bind(frame,book("slow"+i));
                }
                until(() -> requests.get()==6);
                Book cached = book("local");
                File dir = new File(a.getNoBackupFilesDir(),"covers");
                dir.mkdirs();
                java.nio.file.Files.write(new File(dir,Covers.cacheKey(cached.cover)+".img").toPath(),bytes);
                FrameLayout view = covers.create(a,2,12);
                list.addView(view);
                covers.bind(view,cached);
                until(() -> view.getChildAt(0).getVisibility()==View.INVISIBLE);
                assertEquals(6,requests.get());
                assertEquals(1,release.getCount());
            } finally {
                release.countDown();
                covers.close();
            }
        }
    }
    @Test public void prefetchSharesRequestAndRecycledViewIgnoresLateImage() throws Exception {
        byte[] bytes = png();
        AtomicInteger requests = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            try { release.await(10,TimeUnit.SECONDS); }
            catch(InterruptedException e) { throw new InterruptedIOException(); }
            return reply(chain,bytes);
        }).build();
        try(var activity = Robolectric.buildActivity(Activity.class)) {
            Activity a = activity.setup().get();
            Covers covers = new Covers(a,client);
            try {
                Book next = book("ahead");
                covers.prefetch(Arrays.asList(book("shown"),next,next),0,1,false);
                until(() -> requests.get()==1);
                LinearLayout list = new LinearLayout(a);
                a.setContentView(list);
                FrameLayout first = covers.create(a,2,12);
                FrameLayout second = covers.create(a,2,12);
                list.addView(first);
                list.addView(second);
                covers.bind(first,next);
                covers.bind(second,next);
                covers.bind(first,new Book("album:other","其他","","","",1));
                release.countDown();
                until(() -> second.getChildAt(0).getVisibility()==View.INVISIBLE);
                assertEquals(View.VISIBLE,first.getChildAt(0).getVisibility());
                assertEquals(1,requests.get());
            } finally {
                release.countDown();
                covers.close();
            }
        }
    }

    @Test public void windowCrossesReserveAndReversesWithoutRequestingDuplicates() throws Exception {
        byte[] bytes = png();
        Set<String> urls = ConcurrentHashMap.newKeySet();
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            urls.add(chain.request().url().encodedPath());
            return reply(chain,bytes);
        }).build();
        try (var activity = Robolectric.buildActivity(Activity.class)) {
            Covers covers = new Covers(activity.setup().get(),client);
            try {
                List<Book> rows = new ArrayList<>();
                for (int i=0;i<140;i++) rows.add(book("row"+i));
                // The viewport ends two rows before the end of the published page.
                covers.prefetch(rows.subList(0,100),rows.subList(100,140),93,98,false,false);
                until(() -> urls.size()==30);
                for (int i=98;i<128;i++) assertTrue(urls.contains("/row"+i+".png"));
                covers.prefetch(rows.subList(0,120),rows.subList(120,140),93,98,false,true);
                until(() -> urls.size()==42);
                assertTrue(urls.contains("/row139.png"));
                assertFalse(urls.contains("/row92.png"));
                covers.prefetch(rows,93,98,true);
                until(() -> urls.size()==72);
                for (int i=63;i<93;i++) assertTrue(urls.contains("/row"+i+".png"));
                assertEquals(72,requests.get());
            } finally { covers.close(); }
        }
    }

    @Test public void idlePrefetchBorrowsFourSlotsButLeavesRoomForVisibleImages() throws Exception {
        byte[] bytes = png();
        AtomicInteger background = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (chain.request().url().encodedPath().contains("background")) {
                background.incrementAndGet();
                try { release.await(10,TimeUnit.SECONDS); }
                catch (InterruptedException ex) { throw new InterruptedIOException(); }
            }
            return reply(chain,bytes);
        }).build();
        try (var activity = Robolectric.buildActivity(Activity.class)) {
            Activity a = activity.setup().get();
            Covers covers = new Covers(a,client);
            try {
                List<Book> rows = new ArrayList<>();
                for (int i=0;i<20;i++) rows.add(book("background"+i));
                covers.prefetch(rows,0,5,false);
                until(() -> background.get()==4);
                LinearLayout list = new LinearLayout(a);
                a.setContentView(list);
                FrameLayout one = covers.create(a,2,12), two = covers.create(a,2,12);
                list.addView(one);
                list.addView(two);
                covers.bind(one,book("here1"));
                covers.bind(two,book("here2"));
                until(() -> one.getChildAt(0).getVisibility()==View.INVISIBLE
                        && two.getChildAt(0).getVisibility()==View.INVISIBLE);
                assertEquals(4,background.get());
                assertEquals(1,release.getCount());
            } finally { release.countDown(); covers.close(); }
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void diskThumbnailSurvivesNewLoaderWithoutNetwork() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Bitmap large = Bitmap.createBitmap(1000,750,Bitmap.Config.ARGB_8888);
        large.eraseColor(android.graphics.Color.BLUE);
        assertTrue(large.compress(Bitmap.CompressFormat.PNG,100,out));
        byte[] bytes = out.toByteArray();
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return reply(chain,bytes);
        }).build();
        try (var activity = Robolectric.buildActivity(Activity.class)) {
            Activity a = activity.setup().get();
            Book item = book("persist");
            File file = new File(new File(a.getNoBackupFilesDir(),"covers"),Covers.cacheKey(item.cover)+".img");
            Covers first = new Covers(a,client);
            try {
                first.prefetch(List.of(book("before"),item),0,1,false);
                until(file::isFile);
                Bitmap saved = android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath());
                assertNotNull(saved);
                assertEquals(320,saved.getWidth());
                assertEquals(240,saved.getHeight());
            } finally { first.close(); }
            Covers second = new Covers(a,client);
            try {
                FrameLayout frame = second.create(a,2,12);
                a.setContentView(frame);
                second.bind(frame,item);
                until(() -> frame.getChildAt(0).getVisibility()==View.INVISIBLE);
                assertEquals(1,requests.get());
            } finally { second.close(); }
        }
    }

    @Test public void fortyScreensReuseRowsAcrossTenPageBoundaries() throws Exception {
        byte[] bytes = png();
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            requests.incrementAndGet();
            return reply(chain,bytes);
        }).build();
        try (var activity = Robolectric.buildActivity(Activity.class)) {
            Activity a = activity.setup().get();
            Covers covers = new Covers(a,client);
            try {
                LinearLayout list = new LinearLayout(a);
                a.setContentView(list);
                FrameLayout[] cells = new FrameLayout[5];
                for (int i=0;i<cells.length;i++) {
                    cells[i] = covers.create(a,2,12);
                    list.addView(cells[i]);
                }
                List<Book> rows = new ArrayList<>();
                for (int i=0;i<205;i++) rows.add(book("deep"+i));
                for (int first=0;first<rows.size();first+=5) {
                    for (int i=0;i<cells.length;i++) covers.bind(cells[i],rows.get(first+i));
                    int boundary = Math.min(rows.size(),(first/20+1)*20);
                    int available = Math.min(rows.size(),boundary+20);
                    covers.prefetch(rows.subList(0,boundary),rows.subList(boundary,available),
                            first,first+5,false,true);
                    int expected = Math.min(available,first+55);
                    until(() -> requests.get()>=expected && Arrays.stream(cells)
                            .allMatch(cell -> cell.getChildAt(0).getVisibility()==View.INVISIBLE));
                    assertEquals("Unexpected repeat at row "+first,expected,requests.get());
                }
                assertEquals(rows.size(),requests.get());
            } finally { covers.close(); }
        }
    }

    @Test public void disabledAndLegacyCoversUseLocalCopiesOnly() throws Exception {
        try (var control=Robolectric.buildActivity(Activity.class)) {
            Activity a=control.setup().get();
            var prefs=a.getSharedPreferences("tingbox_library",0);
            Covers covers=new Covers(a);
            try{
                FrameLayout frame=covers.create(a,8,12);
                Book novel=new Book("web:"+BookSource.LE.home()+"book/A/","作品","","",BookSource.LE.home()+"cover.jpg",1);
                covers.bind(frame,novel);assertEquals(novel.cover,frame.getTag());
                BookSource.LE.set(prefs,false);
                covers.bind(frame,novel);assertEquals("asset:"+Covers.cacheKey(novel.cover),frame.getTag());
                Book saved=new Book("web:"+WebBooks.J+"/pingshu/118123.html","作品","","","https://www.pingshu5.net/uploads/test.jpg",1);
                covers.bind(frame,saved);assertEquals("asset:"+Covers.cacheKey(saved.cover),frame.getTag());
                Book removed=new Book("web:https://www.pingshu5.net/pbook/1.html","旧作品","","",saved.cover,1);
                covers.bind(frame,removed);assertEquals("",frame.getTag());assertFalse(removed.available());
            }finally{covers.close();prefs.edit().remove(BookSource.LE.key).commit();}
        }
    }

    @Test public void threeSitesRetryWithMatchingEditionAndReferrer()throws Exception{
        byte[] bytes=png();
        try(var ctl=Robolectric.buildActivity(Activity.class)){
            Activity a=ctl.setup().get();
            LinearLayout list=new LinearLayout(a);a.setContentView(list);
            for(BookSource site:java.util.List.of(BookSource.SY,BookSource.LE,BookSource.JZ)){
                String base=site.home();
                String art=site==BookSource.SY?"https://img2.kuwo.cn/":base;
                String page=base+"book/Example/";
                AtomicInteger calls=new AtomicInteger();
                java.util.List<Request> requests=new java.util.concurrent.CopyOnWriteArrayList<>();
                Covers c=new Covers(a,new OkHttpClient.Builder().addInterceptor(chain->{
                    requests.add(chain.request());
                    return calls.getAndIncrement()==0?reply(chain,bytes).newBuilder().code(404).build():reply(chain,bytes);
                }).build());
                try{
                    Book first=new Book("web:"+page,"作品","","",art+"old-cover.jpg",1);
                    Book changed=new Book(first.id,"","","",art+"new-cover.jpg",0);
                    FrameLayout view=c.create(a,3,11);list.addView(view);
                    c.bind(view,CardDetails.merge(first,changed));
                    until(()->view.getChildAt(0).getVisibility()==View.INVISIBLE);
                    assertEquals(2,calls.get());
                    assertEquals(site==BookSource.SY?null:base,requests.get(0).header("Referer"));
                    assertEquals(art+"old-cover.jpg",requests.get(1).url().toString());
                }finally{c.close();}
            }
        }
    }
    @Test public void bundledWebArtworkNeedsNoNetwork() throws Exception {
        try(var ctl=Robolectric.buildActivity(Activity.class)){
            Activity a=ctl.setup().get();
            AtomicInteger calls=new AtomicInteger();
            Covers c=new Covers(a,new OkHttpClient.Builder().addInterceptor(chain->{calls.incrementAndGet();throw new IOException();}).build());
            try{
                LinearLayout list=new LinearLayout(a);a.setContentView(list);
                for(Book b:java.util.List.of(
                    new Book("web:https://m.shuyinfm.com/album-8-126560.html","测试","","","https://img4.kuwo.cn/star/albumcover/500/s4s85/3/1344182270.png",0))){
                    FrameLayout frame=c.create(a,4,10);list.addView(frame);c.bind(frame,b);
                    until(()->frame.getChildAt(0).getVisibility()==View.INVISIBLE);
                }
                assertEquals(0,calls.get());
            }finally{c.close();}
        }
    }


    @Test public void missingOrExpiredCoverMatchesOnlyTheSameBook()throws Exception {
        try(var ctl=Robolectric.buildActivity(Activity.class)){
            Activity a=ctl.setup().get();
            AtomicInteger count=new AtomicInteger();
            Covers covers=new Covers(a,new OkHttpClient.Builder().addInterceptor(c->{
                count.incrementAndGet();throw new IOException("offline");
            }).build());
            LinearLayout list=new LinearLayout(a);a.setContentView(list);
            try{
                for(String album:List.of("https://m.shuyinfm.com/album-8-126560.html")){
                    FrameLayout frame=covers.create(a,4,10);list.addView(frame);
                    for(String link:List.of("", "/changed-image-2026.png")){
                        Book b=new Book("web:"+album,"书名","","",link,0);
                        covers.bind(frame,b);
                        until(()->frame.getChildAt(0).getVisibility()==View.INVISIBLE);
                        assertNotNull(((android.widget.ImageView)frame.getChildAt(1)).getDrawable());
                    }
                }
                assertEquals(0,count.get());
            }finally{covers.close();}
        }
    }
    @Test public void successfulCoverSurvivesChangedLinkAfterRestart()throws Exception{
        byte[] data=png();
        try(var ctl=Robolectric.buildActivity(Activity.class)){
            Activity a=ctl.setup().get();
            AtomicInteger count=new AtomicInteger();
            OkHttpClient client=new OkHttpClient.Builder().addInterceptor(c->{count.incrementAndGet();return reply(c,data);}).build();
            LinearLayout list=new LinearLayout(a);a.setContentView(list);
            for(BookSource site:List.of(BookSource.JZ,BookSource.LE)){
                String id="web:"+site.home()+"book/cover-test.html";
                for(String link:List.of("/art/one.jpg","")){
                    Covers cache=new Covers(a,client);
                    FrameLayout frame=cache.create(a,4,10);list.addView(frame);
                    try{
                        cache.bind(frame,new Book(id,"封面测试","","",link,10));
                        until(()->frame.getChildAt(0).getVisibility()==View.INVISIBLE);
                        until(()->a.getSharedPreferences("album_cover_index",0).contains(Covers.cacheKey(id)));
                    }finally{cache.close();list.removeView(frame);}
                }
            }
            assertEquals(2,count.get());
        }
    }

}
