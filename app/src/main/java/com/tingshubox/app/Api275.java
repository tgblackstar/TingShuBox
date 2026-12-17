package com.tingshubox.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.function.Consumer;
import java.util.List;
import java.util.concurrent.*;

public class Api275 {
    public interface Callback<T> { void onSuccess(T result); void onError(String message); }
    private final Catalog275 catalog = new Catalog275();
    private final SearchPages pages = new SearchPages(catalog);
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private static final int PREVIEW_SIZE = 48;
    private static final long TRACK_CACHE_AGE = 10 * 60_000L;
    private static final class CachedTracks {
        final int listedCount;
        final long loadedAt = SystemClock.elapsedRealtime();
        final List<Track> tracks;

        CachedTracks(Book book, List<Track> tracks) {
            listedCount = book.count;
            this.tracks = tracks;
        }
    }
    private final LruCache<String,CachedTracks> trackCache = new LruCache<String,CachedTracks>(20_000) {
        @Override protected int sizeOf(String id, CachedTracks value) { return value.tracks.size(); }
    };
    private Future<?> running;
    private volatile int generation;

    public Api275(Context context) { }
    public void cancel() {
        generation++;
        if (running != null) running.cancel(true);
    }
    private <T> void submit(Callable<T> job, Callback<T> cb) {
        cancel();
        int token = generation;
        running = io.submit(() -> {
            try {
                T value = job.call();
                main.post(() -> { if (generation == token) cb.onSuccess(value); });
            } catch (Exception e) {
                String text = e.getMessage() == null ? "连接失败，请重试" : e.getMessage();
                main.post(() -> { if (generation == token) cb.onError(text); });
            }
        });
    }
    public void rank(boolean popular, Callback<Catalog275.Results> cb) {
        submit(() -> catalog.rank(popular), cb);
    }
    public void expandedRank(boolean popular, Callback<Catalog275.Results> cb) {
        submit(() -> catalog.rank(popular,20), cb);
    }
    public void checkSubscriptions(List<Book> books, Callback<java.util.Map<String,Integer>> cb) {
        submit(() -> {
            java.util.Map<String,Integer> updates = new java.util.HashMap<>();
            int failed = 0;
            for (Book book : books) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                try { updates.put(book.id, catalog.count(book)); failed=0; }
                catch (java.io.IOException e) { if (++failed>=2) break; }
            }
            if (updates.isEmpty()) throw new java.io.IOException("暂时无法获取订阅更新");
            return updates;
        }, cb);
    }
    void invalidateSearch(String keyword) { pages.invalidate(keyword); }
    void clearSearchCache() { pages.invalidate(null); }
    public void search(String keyword, int page, Callback<Catalog275.Results> cb) {
        submit(() -> pages.search(keyword, page), cb);
    }
    public void loadTracks(Book book, boolean refresh, Consumer<List<Track>> preview, Callback<List<Track>> cb) {
        CachedTracks cached = trackCache.get(book.id);
        if (!refresh && cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < TRACK_CACHE_AGE
                && (book.count == cached.listedCount || book.count == cached.tracks.size())) {
            cancel();
            cb.onSuccess(cached.tracks);
            return;
        }

        int token = generation + 1;
        submit(() -> {
            if (!book.web && preview != null && book.count > PREVIEW_SIZE) {
                List<Track> first = catalog.preview(book,PREVIEW_SIZE);
                if (!first.isEmpty()) {
                    main.post(() -> { if (generation == token) preview.accept(first); });
                }
            }
            return catalog.tracks(book,null);
        }, new Callback<List<Track>>() {
            public void onSuccess(List<Track> tracks) {
                if(!(tracks instanceof SiteTracks.Partial))trackCache.put(book.id,new CachedTracks(book,tracks));
                cb.onSuccess(tracks);
            }
            public void onError(String message) { cb.onError(message); }
        });
    }
    public void shutdown() { cancel(); io.shutdownNow(); main.removeCallbacksAndMessages(null); }
}
