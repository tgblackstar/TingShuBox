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
            Shadows.shadowOf(Looper.getMainLooper()).idle();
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
                File dir = new File(a.getCacheDir(),"covers");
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
                until(() -> urls.size()==10);
                for (int i=98;i<108;i++) assertTrue(urls.contains("/row"+i+".png"));
                covers.prefetch(rows.subList(0,120),rows.subList(120,140),93,98,false,true);
                until(() -> urls.size()==15);
                assertTrue(urls.contains("/row112.png"));
                assertFalse(urls.contains("/row113.png"));
                covers.prefetch(rows,93,98,true);
                until(() -> urls.size()==25);
                for (int i=83;i<93;i++) assertTrue(urls.contains("/row"+i+".png"));
                assertEquals(25,requests.get());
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
            File file = new File(new File(a.getCacheDir(),"covers"),Covers.cacheKey(item.cover)+".img");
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
                    int expected = Math.min(rows.size(),first+20);
                    until(() -> requests.get()>=expected && Arrays.stream(cells)
                            .allMatch(cell -> cell.getChildAt(0).getVisibility()==View.INVISIBLE));
                    assertEquals("Unexpected repeat at row "+first,expected,requests.get());
                }
                assertEquals(rows.size(),requests.get());
            } finally { covers.close(); }
        }
    }
}
