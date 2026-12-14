package com.tingshubox.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Main-thread bindings, coalesced downloads and a bounded, disposable thumbnail cache. */
final class Covers {
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final android.content.res.AssetManager assets;
    private final ExecutorService disk = Executors.newFixedThreadPool(2);
    private final ExecutorService network = Executors.newFixedThreadPool(6);
    private final ExecutorService maintenance = Executors.newSingleThreadExecutor();
    private final OkHttpClient http;
    private final LruCache<String,Long> failedAt = new LruCache<>(128);
    private final Map<String,Load> pending = new LinkedHashMap<>();
    private final Set<String> ahead = new LinkedHashSet<>();
    private final LruCache<String,Bitmap> memory;
    private boolean closed;
    private int writes;

    private static final class Load {
        final String url;
        final Set<FrameLayout> targets = new HashSet<>();
        Future<?> lookup;
        File file;
        Call call;
        Load(String url) { this.url = url; }
    }

    Covers(Context context) {
        this(context,new OkHttpClient.Builder()
                .connectTimeout(5,TimeUnit.SECONDS)
                .readTimeout(8,TimeUnit.SECONDS)
                .callTimeout(12,TimeUnit.SECONDS)
                .followSslRedirects(false).build());
    }

    Covers(Context context, OkHttpClient client) {
        http = client;
        assets = context.getAssets();
        dir = new File(context.getCacheDir(), "covers");
        int budget = (int)Math.min(24L*1024*1024,Runtime.getRuntime().maxMemory()/10);
        memory = new LruCache<String,Bitmap>(budget) {
            @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
        };
        maintenance.execute(this::trim);
    }

    FrameLayout create(Context context, int radius, int sp) {
        FrameLayout frame = new FrameLayout(context);
        frame.setClipToOutline(true);
        frame.setTag(R.id.cover_radius, radius);
        TextView fallback = new TextView(context);
        fallback.setTextSize(sp);
        fallback.setTextColor(Color.WHITE);
        fallback.setGravity(Gravity.CENTER);
        fallback.setTypeface(Typeface.DEFAULT_BOLD);
        fallback.setMaxLines(3);
        fallback.setPadding(4,2,4,2);
        frame.addView(fallback,-1,-1);
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(image,-1,-1);
        frame.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { request(frame); }
            @Override public void onViewDetachedFromWindow(View view) { unbind(frame); }
        });
        return frame;
    }
    private static String urlOf(Book book) {
        String key = book.cover.trim();
        if (key.startsWith("//")) key = "https:" + key;
        else if (key.startsWith("/")) key = Catalog275.HOST + key;
        else if (key.startsWith("http://")) key = "https://" + key.substring(7);
        return key;
    }

    void bind(FrameLayout frame, Book book) {
        String key = urlOf(book);
        String old = (String)frame.getTag();
        if (key.equals(old) && book.id.equals(((TextView)frame.getChildAt(0)).getTag())) {
            if (frame.isAttachedToWindow()) request(frame);
            return;
        }
        unbind(frame);
        frame.getChildAt(0).setTag(book.id);
        frame.setTag(key);
        int[] palette = {0xff357f82,0xff69526c,0xff945840,0xff416696,0xff8a703b,0xff446b59};
        int tint = palette[Math.floorMod(book.id.hashCode(),palette.length)];
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{tint,0xff1d343c});
        gradient.setCornerRadius((int)frame.getTag(R.id.cover_radius));
        frame.setBackground(gradient);
        String title = book.shortTitle();
        int n = Math.min(title.codePointCount(0,title.length()),6);
        ((TextView)frame.getChildAt(0)).setText(title.substring(0,title.offsetByCodePoints(0,n)));
        set(frame,memory.get(key));
        if (frame.isAttachedToWindow()) request(frame);
    }
    private void unbind(FrameLayout frame) {
        Load load = pending.get(frame.getTag());
        if (load == null) return;
        load.targets.remove(frame);
        // ListView may detach and reattach the same view in one layout pass.
        if (load.targets.isEmpty()) main.post(() -> {
            if (pending.get(load.url) == load && load.targets.isEmpty() && !ahead.contains(load.url)) {
                cancel(load);
                dispatch();
            }
        });
    }

    private void cancel(Load load) {
        pending.remove(load.url);
        if (load.lookup != null) load.lookup.cancel(false);
        if (load.call != null) load.call.cancel();
    }

    void prefetch(List<Book> books,int first,int end,boolean backwards) {
        if (closed) return;
        ahead.clear();
        int limit = Math.min(10,Math.max(4,end-first+2));
        for (int i=0; i<limit; i++) {
            int index = backwards ? first-1-i : end+i;
            if (index < 0 || index >= books.size()) break;
            String url = urlOf(books.get(index));
            if (url.startsWith("https://")) ahead.add(url);
        }
        for (Load load : new ArrayList<>(pending.values())) {
            if (load.targets.isEmpty() && !ahead.contains(load.url)) cancel(load);
        }
        for (String url : ahead) if (memory.get(url) == null) enqueue(url,null);
        dispatch();
    }

    private void request(FrameLayout frame) {
        String url = (String)frame.getTag();
        if (closed || url == null || !url.startsWith("https://")) return;
        if (frame.getChildAt(0).getVisibility() == View.INVISIBLE) return;
        Bitmap cached = memory.get(url);
        if (cached != null) set(frame,cached);
        else enqueue(url,frame);
    }

    private void enqueue(String url,FrameLayout frame) {
        Long failed = failedAt.get(url);
        if (failed != null && SystemClock.elapsedRealtime()-failed < 5000) return;
        Load load = pending.get(url);
        if (load == null) {
            load = new Load(url);
            pending.put(url,load);
            Load job = load;
            load.lookup = disk.submit(() -> lookup(job));
        }
        if (frame != null && load.targets.add(frame) && load.file != null) dispatch();
    }

    // Retain the on-disk filename used by older versions.
    static String cacheKey(String url) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new java.math.BigInteger(1,hash).toString(16);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private void lookup(Load load) {
        String key = cacheKey(load.url);
        File file = new File(dir,key+".img");
        Bitmap cached = null;
        if (file.isFile()) {
            cached = decode(file);
            if (cached != null) file.setLastModified(System.currentTimeMillis());
        }
        if (cached == null) {
            try (InputStream in = assets.open("covers/"+key+".webp")) {
                cached = BitmapFactory.decodeStream(in);
            } catch (IOException absent) { /* Only the initial book lists ship with artwork. */ }
        }
        Bitmap result = cached;
        main.post(() -> {
            if (pending.get(load.url) != load) return;
            if (result != null) finish(load,result);
            else load.file = file;
            dispatch();
        });
    }

    // All scheduling and view changes run on the UI thread. Reserve four slots for visible covers.
    private void dispatch() {
        if (closed) return;
        int active = 0, speculative = 0;
        for (Load load : pending.values()) {
            if (load.call == null) continue;
            active++;
            if (load.targets.isEmpty()) speculative++;
        }
        for (Load load : pending.values()) {
            if (active >= 6) return;
            if (!load.targets.isEmpty() && start(load)) active++;
        }
        for (String url : ahead) {
            if (active >= 6 || speculative >= 2) return;
            Load load = pending.get(url);
            if (load != null && load.targets.isEmpty() && start(load)) {
                active++;
                speculative++;
            }
        }
    }

    private boolean start(Load load) {
        if (load.file == null || load.call != null) return false;
        try {
            Request request = new Request.Builder().url(load.url).header("User-Agent",Catalog275.UA).build();
            load.call = http.newCall(request);
        } catch (IllegalArgumentException invalid) {
            main.post(() -> finish(load,null));
            return false;
        }
        network.execute(() -> {
            Bitmap result = download(load);
            main.post(() -> {
                finish(load,result);
                dispatch();
            });
        });
        return true;
    }

    private void finish(Load load,Bitmap bitmap) {
        if (pending.get(load.url) != load) return;
        pending.remove(load.url);
        if (bitmap == null) {
            if (!load.targets.isEmpty()) failedAt.put(load.url,SystemClock.elapsedRealtime());
            return;
        }
        memory.put(load.url,bitmap);
        for (FrameLayout view : load.targets) if (load.url.equals(view.getTag())) set(view,bitmap);
        if (load.call != null && ++writes % 12 == 0) maintenance.execute(this::trim);
    }

    private static void set(FrameLayout view,Bitmap b) {
        view.getChildAt(0).setVisibility(b == null ? View.VISIBLE : View.INVISIBLE);
        ((ImageView)view.getChildAt(1)).setImageBitmap(b);
    }

    private Bitmap download(Load load) {
        File tmp = null;
        try (Response response = load.call.execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            dir.mkdirs();
            tmp = File.createTempFile("pic",".part",dir);
            try (InputStream in = response.body().byteStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[16384];
                int total = 0;
                for (int n; (n = in.read(buffer)) != -1;) {
                    total += n;
                    if (total > 5*1024*1024 || load.call.isCanceled()) return null;
                    out.write(buffer,0,n);
                }
            }
            if (load.call.isCanceled()) return null;
            Bitmap bitmap = decode(tmp);
            if (bitmap != null && !load.call.isCanceled()) tmp.renameTo(load.file);
            return bitmap;
        } catch (IOException | RuntimeException ignored) { return null; }
        finally { if (tmp != null) tmp.delete(); }
    }
    private static Bitmap decode(File file) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),opts);
        int edge=Math.max(opts.outWidth,opts.outHeight);
        if(edge<1 || edge>12000) return null;
        opts.inSampleSize=1;
        while(edge / opts.inSampleSize > 512) opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;
        return BitmapFactory.decodeFile(file.getPath(),opts);
    }
    private void trim() {
        File[] files=dir.listFiles((d,n)->n.endsWith(".img"));
        if(files==null) return;
        long size=0;
        for(File f:files) size+=f.length();
        if(size<40L*1024*1024) return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        for(File f:files) {
            if(size<32L*1024*1024) break;
            size-=f.length(); f.delete();
        }
    }
    void close() {
        closed = true;
        for (Load load : new ArrayList<>(pending.values())) cancel(load);
        ahead.clear();
        main.removeCallbacksAndMessages(null);
        disk.shutdownNow();
        network.shutdownNow();
        maintenance.shutdownNow();
        memory.evictAll();
    }
}
