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
    // Visible cache hits must not queue behind a full window of speculative decodes.
    private final ExecutorService visibleDisk = Executors.newSingleThreadExecutor();
    private final ExecutorService disk = Executors.newFixedThreadPool(2);
    private static final int MAX_ACTIVE = 6, MAX_AHEAD = 32, EDGE = 320;
    private static final long DISK_LIMIT = 256L * 1024 * 1024;
    private final ExecutorService network = Executors.newFixedThreadPool(MAX_ACTIVE);
    // Slow flash storage must not retain an unbounded queue of bitmaps.
    private final ExecutorService maintenance = new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(12), new ThreadPoolExecutor.DiscardPolicy());
    private final OkHttpClient http;
    private final LruCache<String,Long> failedAt = new LruCache<>(128);
    private final LruCache<String,Long> failedPrefetch = new LruCache<>(128);
    private final Map<String,Load> pending = new LinkedHashMap<>();
    private final Set<String> ahead = new LinkedHashSet<>();
    private final LruCache<String,Bitmap> memory;
    private boolean closed;
    // Only accessed from the serial maintenance worker. Avoid walking thousands of
    // cache entries during long scrolling sessions unless the budget is reached.
    private long diskBytes;

    private static final class Load {
        final String url;
        final Set<FrameLayout> targets = new HashSet<>();
        Future<?> lookup;
        File file;
        Call call;
        volatile boolean downloaded;
        boolean retiring;
        boolean invalid;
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
                retire(load);
                dispatch();
            }
        });
    }

    private void cancel(Load load) {
        pending.remove(load.url);
        if (load.lookup != null) load.lookup.cancel(false);
        if (load.call != null) load.call.cancel();
    }

    // A recycled row can come right back during a direction change. Keep an in-flight
    // transfer briefly, but never start a download outside the new window.
    private void retire(Load load) {
        if (load.call == null) { cancel(load); return; }
        if (load.retiring || load.downloaded) return;
        load.retiring = true;
        main.postDelayed(() -> {
            load.retiring = false;
            if (pending.get(load.url) == load && load.targets.isEmpty()
                    && !ahead.contains(load.url) && !load.downloaded) {
                cancel(load);
                dispatch();
            }
        },120);
    }

    void prefetch(List<Book> books,int first,int end,boolean backwards) {
        prefetch(books,Collections.emptyList(),first,end,backwards,false);
    }

    void prefetch(List<Book> books,List<Book> reserve,int first,int end,boolean backwards,boolean fast) {
        if (closed) return;
        ahead.clear();
        int limit = Math.min(MAX_AHEAD,Math.max(4,(end-first)*(fast ? 3 : 2)));
        int start = Math.min(books.size(),backwards ? first : end);
        for (int i=0; i<limit; i++) {
            int index = backwards ? start-1-i : start+i;
            if (index < 0 || index >= books.size()+reserve.size()) break;
            Book book = index < books.size() ? books.get(index) : reserve.get(index-books.size());
            String url = urlOf(book);
            if (url.startsWith("https://")) ahead.add(url);
        }
        for (Load load : new ArrayList<>(pending.values())) {
            if (load.targets.isEmpty() && !ahead.contains(load.url)) {
                if (books.isEmpty() && reserve.isEmpty()) cancel(load);
                else retire(load);
            }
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
        if (failed == null && frame == null) failed = failedPrefetch.get(url);
        if (failed != null && SystemClock.elapsedRealtime()-failed < 5000) return;
        Load load = pending.get(url);
        if (load == null) {
            load = new Load(url);
            pending.put(url,load);
            Load job = load;
            load.lookup = (frame == null ? disk : visibleDisk).submit(() -> lookup(job));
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
            } catch (IOException absent) { /* Online-only books have no bundled artwork. */ }
        }
        Bitmap result = cached;
        main.post(() -> {
            if (pending.get(load.url) != load) return;
            if (result != null) finish(load,result);
            else load.file = file;
            dispatch();
        });
    }

    // Give the viewport first choice. Lend up to four slots to prefetch when idle.
    // Under pressure reclaim out-of-window requests first, then the farthest ones.
    private void dispatch() {
        if (closed) return;
        int active = 0, speculative = 0, waiting = 0;
        for (Load load : pending.values()) {
            if (load.call == null) {
                if (!load.targets.isEmpty() && load.file != null && !load.invalid) waiting++;
                continue;
            }
            active++;
            if (load.targets.isEmpty()) speculative++;
        }
        if (waiting > MAX_ACTIVE-active && speculative > 0) {
            ArrayList<Load> candidates = new ArrayList<>();
            for (Load load : pending.values()) {
                if (load.call != null && load.targets.isEmpty() && !load.downloaded
                        && !ahead.contains(load.url)) candidates.add(load);
            }
            ArrayList<String> order = new ArrayList<>(ahead);
            Collections.reverse(order);
            for (String url : order) {
                Load load = pending.get(url);
                if (load != null && load.call != null && load.targets.isEmpty()
                        && !load.downloaded) candidates.add(load);
            }
            for (Load victim : candidates) {
                if (waiting <= MAX_ACTIVE-active) break;
                if (ahead.contains(victim.url) && speculative <= 2) break;
                cancel(victim);
                if (ahead.contains(victim.url)) enqueue(victim.url,null);
                active--;
                speculative--;
            }
        }
        for (Load load : pending.values()) {
            if (active >= MAX_ACTIVE) return;
            if (!load.targets.isEmpty() && start(load)) active++;
        }
        int allowed = active == speculative ? 4 : 2;
        for (String url : ahead) {
            if (active >= MAX_ACTIVE || speculative >= allowed) return;
            Load load = pending.get(url);
            if (load != null && load.targets.isEmpty() && start(load)) {
                active++;
                speculative++;
            }
        }
    }

    private boolean start(Load load) {
        if (load.file == null || load.call != null || load.invalid) return false;
        try {
            Request request = new Request.Builder().url(load.url).header("User-Agent",Catalog275.UA).build();
            load.call = http.newCall(request);
        } catch (IllegalArgumentException invalid) {
            load.invalid = true;
            main.post(() -> { finish(load,null); dispatch(); });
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
            // Avoid retrying a failed speculative image on every scroll frame.
            // A visible row gets a fresh attempt even after a failed prefetch.
            if (!load.targets.isEmpty()) failedAt.put(load.url,SystemClock.elapsedRealtime());
            else failedPrefetch.put(load.url,SystemClock.elapsedRealtime());
            return;
        }
        failedAt.remove(load.url);
        failedPrefetch.remove(load.url);
        memory.put(load.url,bitmap);
        for (FrameLayout view : load.targets) if (load.url.equals(view.getTag())) set(view,bitmap);
        if (load.call != null) maintenance.execute(() -> store(load.file,bitmap));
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
            load.downloaded = true;
            return decode(tmp);
        } catch (IOException | RuntimeException ignored) { return null; }
        finally { if (tmp != null) tmp.delete(); }
    }
    // Encode only after the image has been handed to the UI. Keep old .img files readable.
    private void store(File file, Bitmap bitmap) {
        File part = null;
        try {
            part = File.createTempFile("thumb",".part",dir);
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(part))) {
                if (!bitmap.compress(Bitmap.CompressFormat.WEBP,82,out)) return;
            }
            long delta = part.length() - file.length();
            if (part.renameTo(file)) {
                diskBytes += delta;
                if (diskBytes > DISK_LIMIT) trim();
            }
        } catch (IOException | RuntimeException ignored) {
            // Disk full or cache purged. The in-memory copy is still usable.
        } finally { if (part != null) part.delete(); }
    }

    private static Bitmap decode(File file) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),opts);
        int edge=Math.max(opts.outWidth,opts.outHeight);
        if(edge<1 || edge>12000) return null;
        opts.inSampleSize=1;
        while(edge / opts.inSampleSize >= 2*EDGE) opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(),opts);
        if (bitmap == null) return null;
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int side = Math.max(width,height);
        if (side <= EDGE) return bitmap;
        return Bitmap.createScaledBitmap(bitmap,Math.max(1,width*EDGE/side),Math.max(1,height*EDGE/side),true);
    }
    private void trim() {
        diskBytes=0;
        File[] files=dir.listFiles((d,n)->n.endsWith(".img"));
        if(files==null) return;
        for(File f:files) diskBytes+=f.length();
        if(diskBytes<=DISK_LIMIT) return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        for(File f:files) {
            if(diskBytes<=DISK_LIMIT*7/8) break;
            long length=f.length(); if (f.delete()) diskBytes-=length;
        }
    }
    void close() {
        closed = true;
        for (Load load : new ArrayList<>(pending.values())) cancel(load);
        ahead.clear();
        main.removeCallbacksAndMessages(null);
        visibleDisk.shutdownNow();
        disk.shutdownNow();
        network.shutdownNow();
        maintenance.shutdown();
        memory.evictAll();
    }
}
