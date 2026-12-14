package com.tingshubox.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.*;

public final class Api275 {
    public interface Callback<T> { void onSuccess(T result); void onError(String message); }
    private final Catalog275 catalog = new Catalog275();
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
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
        submit(() -> catalog.rank(popular,100), cb);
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
    public void search(String keyword, int page, Callback<Catalog275.Results> cb) {
        submit(() -> catalog.search(keyword, page), cb);
    }
    public void loadTracks(Book book,Callback<List<Track>> cb) {
        submit(() -> catalog.tracks(book,null),cb);
    }
    public void shutdown() { cancel(); io.shutdownNow(); main.removeCallbacksAndMessages(null); }
}
