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

/** Main-thread bindings, coalesced downloads and a bounded RAM and persistent thumbnail storage. */
final class Covers {
    private final File dir,legacy;
    private final CountDownLatch migrated=new CountDownLatch(1);
    private final Object fileLock=new Object();
    private volatile long epoch;
    private final android.content.SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final android.content.res.AssetManager assets;
    // Visible cache hits must not queue behind a full window of speculative decodes.
    private final ExecutorService visibleDisk = Executors.newSingleThreadExecutor();
    private final ExecutorService disk = Executors.newFixedThreadPool(2);
    private static final int MAX_ACTIVE = 6, MAX_AHEAD = 50, EDGE = 320;
    private final ExecutorService network = Executors.newFixedThreadPool(MAX_ACTIVE);
    private final ExecutorService maintenance=Executors.newSingleThreadExecutor();
    private final OkHttpClient http;
    private final LruCache<String,Long> failedAt = new LruCache<>(128);
    private final LruCache<String,Long> failedPrefetch = new LruCache<>(128);
    private final Map<String,Load> pending = new LinkedHashMap<>();
    private final Set<String> ahead = new LinkedHashSet<>();
    private final LruCache<String,Bitmap> memory;
    private final LruCache<String,Book> editions=new LruCache<>(192);
    private final Context context;
    private final android.content.SharedPreferences artwork;
    private final ExecutorService renders=Executors.newSingleThreadExecutor();
    private final LruCache<String,Long> triedPage=new LruCache<>(96);
    private volatile org.json.JSONObject bundledIndex;
    private volatile PageCover activePage;
    private volatile boolean closed,paused;
    private final class Load {
        final long generation=epoch;
        final String url;
        final Set<FrameLayout> targets = new HashSet<>();
        Future<?> lookup;
        File file;
        volatile Call call;
        volatile boolean cancelled,visible;
        boolean recovering;
        volatile Book edition;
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
                .followSslRedirects(false)
                .addNetworkInterceptor(chain->{
                    Request request=chain.request();
                    String address=request.url().toString();
                    BookSource firstParty=BookSource.fromUrl(address);
                    if(firstParty==BookSource.SY||firstParty==BookSource.LE||firstParty==BookSource.JZ){
                        try{
                            String cookie=android.webkit.CookieManager.getInstance().getCookie(address);
                            if(cookie!=null&&!cookie.isEmpty())
                                request=request.newBuilder().header("Cookie",cookie).build();
                        }catch(RuntimeException ignored){}
                    }
                    return chain.proceed(request);
                }).build());
    }

    Covers(Context context, OkHttpClient client) {
        this.context=context.getApplicationContext();
        artwork=context.getSharedPreferences("album_cover_index",Context.MODE_PRIVATE);
        prefs = context.getSharedPreferences("tingbox_library", Context.MODE_PRIVATE);
        http = client;
        assets = context.getAssets();
        legacy=new File(context.getCacheDir(),"covers");
        dir=new File(context.getNoBackupFilesDir(),"covers");
        int budget = (int)Math.min(24L*1024*1024,Runtime.getRuntime().maxMemory()/10);
        memory = new LruCache<String,Bitmap>(budget) {
            @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
        };
        maintenance.execute(()->{
            try{
                dir.mkdirs();
                for(File f:images(legacy)){
                    File dest=new File(dir,f.getName());
                    if(dest.isFile())f.delete();else f.renameTo(dest);
                }
            }finally{migrated.countDown();}
        });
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
    private String urlOf(Book book) {
        String key = book.cover.trim();
        if(PageCover.supports(book)&&(key.isEmpty()||!key.startsWith("asset:")&&CoverLinks.resolve(book.id.substring(4),key).isEmpty())){
            String id="edition:"+cacheKey(book.id);
            editions.put(id,book);return id;
        }
        if(book.web&&!key.isEmpty()&&!key.startsWith("asset:")){
            String fixed=CoverLinks.resolve(book.id.substring(4),key);
            if(fixed.isEmpty())return "asset:"+cacheKey(key);
            key=fixed;
            Book old=editions.put(key,book);
            if(!book.alternateCover.isEmpty()&&(old==null||!old.alternateCover.equals(book.alternateCover)))
                failedAt.remove(key);
        }
        if (key.startsWith("//")) key = "https:" + key;
        else if (key.startsWith("/")) key = Catalog275.HOST + key;
        else if (key.startsWith("http://")) key = "https://" + key.substring(7);
        // Old saved editions may refer to a third-party thumbnail. Only use a local copy.
        BookSource source=BookSource.of(book);
        if (key.startsWith("https://") && ((source!=null && !source.enabled(prefs))
                || (book.web && !WebBooks.allowedCover(key)))) return "asset:"+cacheKey(key);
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
        TextView fallback=(TextView)frame.getChildAt(0);
        fallback.setTag(book.id);
        String name=CardDetails.title(book).split("[|丨｜]",2)[0].trim();
        fallback.setText(name.substring(0,Math.min(name.length(),8)));
        fallback.setAutoSizeTextTypeUniformWithConfiguration(8,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        fallback.setContentDescription(name);
        frame.setTag(key);
        if(frame.getBackground()==null){
            GradientDrawable surface=new GradientDrawable();surface.setColor(0xffbfbfbf);
            surface.setCornerRadius((int)frame.getTag(R.id.cover_radius));
            frame.setBackground(surface);
        }
        int[] palette={0xff315879,0xff486956,0xff704c46,0xff476476,0xff594875};
        ((GradientDrawable)frame.getBackground()).setColor(palette[Math.floorMod(book.id.hashCode(),palette.length)]);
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
        load.cancelled=true;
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
        int limit = Math.min(MAX_AHEAD,Math.max(fast?50:30,(end-first)*(fast ? 3 : 2)));
        int start = Math.min(books.size(),backwards ? first : end);
        for (int i=0; i<limit; i++) {
            int index = backwards ? start-1-i : start+i;
            if (index < 0 || index >= books.size()+reserve.size()) break;
            Book book = index < books.size() ? books.get(index) : reserve.get(index-books.size());
            String url = urlOf(book);
            if (url.startsWith("https://") || url.startsWith("asset:")) ahead.add(url);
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
        if (closed || url == null || (!url.startsWith("https://") && !url.startsWith("asset:") && !url.startsWith("edition:"))) return;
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
            load.edition=editions.get(url);
            Load job = load;
            load.lookup = (frame == null ? disk : visibleDisk).submit(() -> lookup(job));
        }
        Book edition=editions.get(url);
        if(edition!=null)load.edition=edition;
        if(frame!=null)load.visible=true;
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

    private Bitmap bundled(String key){
        for(String name:new String[]{"covers/"+key+".webp","artwork/"+key}){
            try(InputStream in=assets.open(name)){
                Bitmap art=BitmapFactory.decodeStream(in);
                if(art!=null)return art;
            }catch(IOException ignored){}
        }
        return null;
    }
    private String indexed(String album){
        if(bundledIndex==null)synchronized(this){
            if(bundledIndex==null){
                try(InputStream in=assets.open("albumcovers.json"); Scanner scan=new Scanner(in,"UTF-8")){
                    bundledIndex=new org.json.JSONObject(scan.useDelimiter("\\A").next());
                }catch(Exception ignored){bundledIndex=new org.json.JSONObject();}
            }
        }
        return bundledIndex.optString(album,"");
    }
    private Bitmap fromAlbum(Book b){
        if(!PageCover.supports(b))return null;
        String album=cacheKey(b.id);
        String prior=artwork.getString(album,"");
        if(prior.matches("[0-9a-f]{1,64}")){
            File f=new File(dir,prior+".img");
            if(f.isFile()){
                Bitmap old=decode(f);if(old!=null)return old;
            }
        }
        String saved=indexed(album);
        return saved.isEmpty()?null:bundled(saved);
    }
    private void lookup(Load load) {
        try{migrated.await();}catch(InterruptedException e){return;}
        String key = load.url.matches("asset:[0-9a-f]{1,64}") ? load.url.substring(6) : cacheKey(load.url);
        File file = new File(dir,key+".img");
        Bitmap cached = null;
        if (file.isFile()) {
            cached = decode(file);
            if (cached != null) file.setLastModified(System.currentTimeMillis());
        }
        if(cached==null)cached=bundled(key);
        if(cached==null)cached=fromAlbum(load.edition);
        Bitmap result = cached;
        main.post(() -> {
            if (pending.get(load.url) != load) return;
            if (result != null || load.url.startsWith("asset:") || load.url.startsWith("edition:")){
                load.file=file;finish(load,result);
            }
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
        if (load.recovering || load.file == null || load.call != null || load.invalid) return false;
        try {
            load.call = imageCall(load.url,load.edition,true);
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

    void pause(boolean value){
        paused=value;
        PageCover task=activePage;
        if(value&&task!=null)task.close();
    }
    private boolean recover(Load job){
        Book b=job.edition;
        if(closed||paused||job.recovering||!PageCover.supports(b)||job.targets.isEmpty()
                ||!BookSource.of(b).enabled(prefs))return false;
        Long stamp=triedPage.get(b.id);
        if(stamp!=null&&SystemClock.elapsedRealtime()-stamp<60000)return false;
        job.recovering=true;job.call=null;
        main.postDelayed(()->{
            if(closed||job.cancelled||pending.get(job.url)!=job)return;
            job.targets.removeIf(v->!v.isAttachedToWindow()||!v.isShown()||!job.url.equals(v.getTag()));
            if(paused||job.targets.isEmpty()){cancel(job);return;}
            job.lookup=renders.submit(()->{
                Bitmap bitmap=null;
                try{
                    if(!closed&&!paused&&!job.cancelled&&BookSource.of(b).enabled(prefs)){
                        PageCover page=new PageCover(context,b);
                        activePage=page;
                        String raw=page.resolve();
                        if(raw.startsWith("data:image/jpeg;base64,")){
                            byte[] bytes=android.util.Base64.decode(raw.substring(raw.indexOf(',')+1),android.util.Base64.DEFAULT);
                            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                            BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
                            if(o.outWidth>0&&o.outHeight>0&&o.outWidth<=320&&o.outHeight<=320)
                                bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                        }else if(!raw.isEmpty()){
                            bitmap=bundled(cacheKey(raw));
                            if(bitmap==null)bitmap=retry(job,raw,true);
                        }
                    }
                }catch(InterruptedException e){Thread.currentThread().interrupt();}
                catch(RuntimeException ignored){}
                finally{activePage=null;}
                Bitmap result=bitmap;
                main.post(()->{
                    if(closed||job.cancelled)return;
                    if(!paused)triedPage.put(b.id,SystemClock.elapsedRealtime());
                    finish(job,result);dispatch();
                });
            });
        },450);
        return true;
    }
    private void finish(Load load,Bitmap bitmap) {
        if (pending.get(load.url) != load) return;
        if(bitmap==null&&recover(load))return;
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
        if ((load.call != null||load.recovering)&&load.file!=null) maintenance.execute(() -> {
            store(load.file,bitmap,load.generation);
            if(load.file.isFile()&&PageCover.supports(load.edition)){
                String name=load.file.getName();
                artwork.edit().putString(cacheKey(load.edition.id),name.substring(0,name.length()-4)).apply();
            }
        });
    }

    private static void set(FrameLayout view,Bitmap b) {
        view.getChildAt(0).setVisibility(b == null ? View.VISIBLE : View.INVISIBLE);
        ((ImageView)view.getChildAt(1)).setImageBitmap(b);
    }

    private Call imageCall(String url,Book edition,boolean withReferrer){
        Request.Builder req=new Request.Builder().url(url).header("User-Agent",OnlineCatalog.ua)
                .header("Accept","image/webp,image/png,image/jpeg,image/*;q=0.8");
        BookSource site=edition==null?BookSource.fromUrl(url):BookSource.of(edition);
        String host=android.net.Uri.parse(url).getHost();
        // Kuwo's public cover hosts reject an external Referer. Start without it.
        if(host!=null && host.endsWith(".kuwo.cn"))withReferrer=!withReferrer;
        if(withReferrer){
            if("i.ting55.com".equals(host))req.header("Referer","https://m.ting55.com/");
            else if(site==BookSource.STORY)req.header("Referer",WebBooks.J+"/");
            else if(site!=null)req.header("Referer",site.home());
        }
        return http.newCall(req.build());
    }
    private Bitmap download(Load load) {
        Bitmap result=readImage(load);
        if(result!=null||load.cancelled||!load.visible)return result;
        Book book=load.edition;
        if(book==null||!book.web||!BookSource.of(book).enabled(prefs))return null;
        String alt=CoverLinks.resolve(book.id.substring(4),book.alternateCover);
        if(!alt.isEmpty()&&!alt.equals(load.url)){
            result=bundled(cacheKey(alt));
            if(result==null)result=retry(load,alt,true);
            if(result!=null||load.cancelled)return result;
        }
        // Some image hosts reject site referrers.
        return retry(load,load.url,false);
    }
    private Bitmap retry(Load load,String url,boolean withReferrer){
        if(load.cancelled||!WebBooks.allowedCover(url))return null;
        try{
            load.call=imageCall(url,load.edition,withReferrer);
            return load.cancelled?null:readImage(load);
        }catch(IllegalArgumentException invalid){return null;}
    }
    private Bitmap readImage(Load load) {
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
            Bitmap bitmap=decode(tmp);
            if(bitmap!=null)load.downloaded=true;
            return bitmap;
        } catch (IOException | RuntimeException ignored) { return null; }
        finally { if (tmp != null) tmp.delete(); }
    }
    // Encode only after the image has been handed to the UI. Keep old .img files readable.
    private void store(File file, Bitmap bitmap,long generation) {
        File part = null;
        try {
            part = File.createTempFile("thumb",".part",dir);
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(part))) {
                if (!bitmap.compress(Bitmap.CompressFormat.WEBP,82,out)) return;
            }
            synchronized(fileLock){if(epoch==generation)part.renameTo(file);}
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
    private File[] images(File folder){
        File[] files=folder.listFiles((parent,name)->name.endsWith(".img"));
        return files==null?new File[0]:files;
    }
    private long size(){
        long bytes=0;
        for(File folder:new File[]{dir,legacy})for(File f:images(folder))bytes+=f.length();
        return bytes;
    }
    void usage(java.util.function.LongConsumer result){
        maintenance.execute(()->{
            long n=size();main.post(()->{if(!closed)result.accept(n);});
        });
    }
    void clear(java.util.function.LongConsumer result){
        synchronized(fileLock){epoch++;}
        for(Load job:new ArrayList<>(pending.values()))cancel(job);
        ahead.clear();memory.evictAll();failedAt.evictAll();failedPrefetch.evictAll();triedPage.evictAll();
        maintenance.execute(()->{
            for(File folder:new File[]{dir,legacy})for(File f:images(folder))f.delete();
            artwork.edit().clear().apply();
            long remaining=size();
            main.post(()->{if(!closed)result.accept(remaining);});
        });
    }
    boolean prepare(Book b)throws InterruptedException{
        long generation=epoch;
        migrated.await();
        if(closed||BookSource.of(b)==null||!BookSource.of(b).enabled(prefs))return false;
        String url=urlOf(b);
        if(!CoverLinks.usable(url))return false;
        String key=url.startsWith("asset:")?url.substring(6):cacheKey(url);
        File file=new File(dir,key+".img");
        Bitmap bitmap=memory.get(url);
        if(bitmap==null&&file.isFile())bitmap=decode(file);
        if(bitmap==null)bitmap=bundled(key);
        if(bitmap==null)bitmap=fromAlbum(b);
        if(bitmap==null&&url.startsWith("https://")&&!Thread.currentThread().isInterrupted()){
            Load job=new Load(url);job.edition=b;job.visible=true;job.file=file;
            job.call=imageCall(url,b,true);bitmap=download(job);
            if(bitmap!=null)store(file,bitmap,generation);
        }
        return generation==epoch&&bitmap!=null&&!bitmap.isRecycled()&&Math.min(bitmap.getHeight(),bitmap.getWidth())>=40;
    }
    void close() {
        closed = true;pause(true);renders.shutdownNow();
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
