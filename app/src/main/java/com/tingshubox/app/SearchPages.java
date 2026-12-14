package com.tingshubox.app;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Shared across the home channels, topic browser and text search of one session. */
final class SearchPages {
    interface Clock {
        long now();
        void sleep(long millis) throws InterruptedException;
    }
    private static final long AGE = 15*60_000L;
    private static final long GAP = 1500;
    private final Clock clock;
    private final Catalog275 catalog;
    private long nextRequest;
    private long backoff = 15_000;
    private static final class Entry {
        final long time;
        final Catalog275.Results result;
        Entry(long time, Catalog275.Results result) { this.time=time; this.result=result; }
    }
    private final Map<String,Entry> pages = new LinkedHashMap<String,SearchPages.Entry>(64,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,SearchPages.Entry> eldest) {
            return size()>64;
        }
    };
    private int revision;

    SearchPages(Catalog275 catalog) {
        this(catalog,new Clock(){
            public long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
            public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
        });
    }
    SearchPages(Catalog275 catalog,Clock clock) { this.catalog=catalog; this.clock=clock; nextRequest=clock.now(); }

    // UI invalidation must never wait for a network request or delayed retry.
    void invalidate(String keyword) {
        synchronized(pages) {
            revision++;
            if(keyword==null)pages.clear();
            else pages.keySet().removeIf(k->k.startsWith(keyword.trim()+"\n"));
        }
    }

    // Worker only. Api275.cancel interrupts waits on navigation. Serialize even
    // when an old HTTP call takes time to notice a cancellation.
    synchronized Catalog275.Results search(String keyword,int page) throws Exception {
        String key=keyword.trim()+"\n"+page;
        int version;
        synchronized(pages) {
            Entry hit=pages.get(key);
            if(hit!=null && clock.now()-hit.time<AGE)return hit.result;
            version=revision;
        }
        for(int attempt=0;;attempt++){
            long wait=nextRequest-clock.now();
            if(wait>0)clock.sleep(wait);
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            nextRequest=clock.now()+GAP;
            try {
                Catalog275.Results result=catalog.search(keyword,page);
                backoff=15_000;
                synchronized(pages) {
                    if(revision==version)pages.put(key,new Entry(clock.now(),result));
                }
                return result;
            } catch(Catalog275.RateLimited limit) {
                nextRequest=clock.now()+Math.max(limit.retryMillis,backoff);
                backoff=Math.min(120_000,backoff*2);
                if(attempt>=2)throw new IOException("书源暂时不可用");
            }
        }
    }
}
