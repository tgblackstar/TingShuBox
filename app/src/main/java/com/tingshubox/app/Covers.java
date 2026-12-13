package com.tingshubox.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Main-thread bindings, coalesced downloads and a bounded, disposable thumbnail cache. */
final class Covers {
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final HashMap<String,Set<FrameLayout>> pending = new HashMap<>();
    private final LruCache<String,Bitmap> memory = new LruCache<String,Bitmap>(10*1024*1024) {
        protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private boolean closed;
    Covers(Context context) {
        dir = new File(context.getCacheDir(), "covers");
        pool.submit(this::trim);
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
        return frame;
    }
    void bind(FrameLayout frame, Book book) {
        String key = book.cover.trim();
        if (key.startsWith("//")) key = "https:" + key;
        else if (key.startsWith("/")) key = Catalog275.HOST + key;
        else if (key.startsWith("http://")) key = "https://" + key.substring(7);
        String old = (String)frame.getTag();
        if (old != null && pending.containsKey(old)) pending.get(old).remove(frame);
        frame.setTag(key);
        int[] palette = {0xff357f82,0xff69526c,0xff945840,0xff416696,0xff8a703b,0xff446b59};
        int tint = palette[Math.floorMod(book.id.hashCode(),palette.length)];
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{tint,0xff1d343c});
        gradient.setCornerRadius((int)frame.getTag(R.id.cover_radius));
        frame.setBackground(gradient);
        String title = book.shortTitle();
        int n = Math.min(title.codePointCount(0,title.length()),6);
        ((TextView)frame.getChildAt(0)).setText(title.substring(0,title.offsetByCodePoints(0,n)));
        Bitmap cached = memory.get(key);
        set(frame,cached);
        if (closed || cached!=null || !key.startsWith("https://")) return;
        final String url = key;
        if (pending.containsKey(key)) { pending.get(key).add(frame); return; }
        HashSet<FrameLayout> targets = new HashSet<>();
        targets.add(frame);
        pending.put(key, targets);
        pool.submit(() -> {
            Bitmap bitmap = read(url);
            main.post(() -> {
                Set<FrameLayout> views = pending.remove(url);
                if (closed || views==null || bitmap==null) return;
                memory.put(url,bitmap);
                for (FrameLayout v:views) if (url.equals(v.getTag())) set(v,bitmap);
            });
        });
    }
    private static void set(FrameLayout view, Bitmap b) {
        view.getChildAt(0).setVisibility(b == null ? View.VISIBLE : View.INVISIBLE);
        ((ImageView)view.getChildAt(1)).setImageBitmap(b);
    }
    private Bitmap read(String key) {
        HttpURLConnection conn = null;
        File tmp = null;
        try {
            dir.mkdirs();
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes("UTF-8"));
            File f = new File(dir,new java.math.BigInteger(1,hash).toString(16)+".img");
            if (f.isFile()) {
                Bitmap cached = decode(f);
                if (cached != null) { f.setLastModified(System.currentTimeMillis()); return cached; }
                f.delete();
            }
            conn=(HttpURLConnection)new URL(key).openConnection();
            conn.setRequestProperty("User-Agent",Catalog275.UA);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            if (conn.getResponseCode()!=200) return null;
            tmp=File.createTempFile("pic",".part",dir);
            try(InputStream in=conn.getInputStream(); OutputStream out=new FileOutputStream(tmp)){
                byte[] buf=new byte[16384];
                int total=0;
                for(int n;(n=in.read(buf))!=-1;) {
                    if ((total+=n)>5*1024*1024 || Thread.currentThread().isInterrupted()) return null;
                    out.write(buf,0,n);
                }
            }
            Bitmap b=decode(tmp);
            if (b!=null && tmp.renameTo(f)) trim();
            return b;
        } catch(Exception ignored) { return null; }
        finally { if (tmp!=null) tmp.delete(); if (conn!=null) conn.disconnect(); }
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
    private synchronized void trim() {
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
    void close() { closed=true; pending.clear(); pool.shutdownNow(); memory.evictAll(); }
}
