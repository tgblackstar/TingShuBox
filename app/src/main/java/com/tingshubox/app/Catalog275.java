package com.tingshubox.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Anonymous requests used by the mobile site's search form and album page. */
final class Catalog275 {
    static final String HOST = "https://m.i275.com";
    static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    static String albumUrl(Book book,int number){
        String base=HOST+"/book.html";
        if(book==null||book.web||!book.available())return base;
        String cover=book.cover.trim();
        if(cover.startsWith("//"))cover="https:"+cover;
        if(cover.startsWith("http://"))cover="https://"+cover.substring(7);
        if(!cover.startsWith("/")&&!cover.startsWith("https://"))cover="";
        return base+"?id="+book.id.substring(6)+"&title="+BookSource.encode(book.title)
                +"&cover="+BookSource.encode(cover)+"&teller="+BookSource.encode(book.teller)
                +"&author="+BookSource.encode(book.author)+(book.count>0?"&count="+book.count:"")
                +(number>0?"&no="+number:"");
    }

    interface Fetch { JSONObject read(String path, String referer) throws Exception; }
    interface Progress { void display(int count, int total); }
    private final Fetch fetch;
    Catalog275() { this(Catalog275::request); }
    Catalog275(Fetch fetch) { this.fetch = fetch; }

    static final class RateLimited extends IOException {
        final long retryMillis;
        RateLimited(long retryMillis) {
            super("搜索过于频繁，请稍后再试");
            this.retryMillis=retryMillis;
        }
    }
    static JSONObject parse(int status, String body) throws IOException {
        JSONObject obj = null;
        try { obj = new JSONObject(body); } catch (JSONException ignored) {}
        int code = obj == null ? status : obj.optInt("code", status);
        if (status == 429 || code == 429) throw new RateLimited(0);
        if (status < 200 || status >= 300 || (code != 200 && code != 0)) {
            String msg = obj == null ? "" : obj.optString("msg", "").trim();
            if (msg.contains("频繁") || msg.contains("请求过多")) throw new RateLimited(0);
            if (!msg.isEmpty() && !msg.contains("<") && msg.length() < 80) throw new IOException(msg);
            throw new IOException("275 服务返回错误 " + (status == 200 ? code : status));
        }
        if (obj == null) throw new IOException("275 暂时未返回有效数据");
        return obj;
    }

    private static JSONObject request(String path, String referer) throws Exception {
        HttpURLConnection c = (HttpURLConnection)new URL(HOST + path).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(26000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Referer", HOST + referer);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json");
        try {
            int status = c.getResponseCode();
            if (status==429) {
                long seconds=c.getHeaderFieldInt("Retry-After",-1);
                long delay=seconds>=0 ? seconds*1000L :
                        Math.max(0,c.getHeaderFieldDate("Retry-After",0)-System.currentTimeMillis());
                throw new RateLimited(delay);
            }
            InputStream stream = status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (stream == null) return parse(status, "");
            StringBuilder text = new StringBuilder();
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                char[] buf = new char[8192];
                for (int n; (n = reader.read(buf)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    text.append(buf, 0, n);
                    if (text.length() > 8000000) throw new IOException("275 返回的单页数据过大");
                }
            }
            return parse(status, text.toString());
        } catch (SocketTimeoutException e) {
            throw new IOException("连接超时，请重试", e);
        } catch (UnknownHostException e) {
            throw new IOException("无法连接 275，请检查网络", e);
        } finally { c.disconnect(); }
    }

    static final class Results {
        final List<Book> books = new ArrayList<>();
        boolean more;
    }
    Results search(String keyword, int page) throws Exception {
        if (keyword.trim().isEmpty()) throw new IOException("请输入关键词");
        String query = URLEncoder.encode(keyword.trim(), "UTF-8").replace("+", "%20");
        JSONObject data = fetch.read("/tingyou-app/search?keyword=" + query + "&page=" + page + "&client=h5", "/").optJSONObject("data");
        return parseBooks(data, false);
    }

    Results rank(boolean popular) throws Exception {
        return rank(popular,popular?10:20);
    }
    Results rank(boolean popular,int limit) throws Exception {
        String query = (popular ? "play" : "extract")+"&limit="+limit;
        return parseBooks(fetch.read("/tingyou-app/rank?type=" + query, "/").optJSONObject("data"), true);
    }

    // Read only the two edge chapters for dates. Play totals require all chapter counts.
    BookStats details(Book book,BookStats previous,boolean withPlays) throws Exception {
        BookStats result=new BookStats(previous.json());
        if(book.web){result.last=book.siteDate;result.official=book.siteState;return result;}
        if(withPlays){
            result.collect(tracks(book,null));
            return result;
        }
        String id=book.id.substring(6);
        String path="/api/albums/"+id+"/tracks?user_id=-1&page=";
        String ref="/book.html?id="+id;
        JSONObject first=fetch.read(path+"1&page_size=1",ref);
        int total=first.optInt("total");
        if(total<1 || first.optJSONArray("data")==null || first.getJSONArray("data").length()==0)
            throw new IOException("暂时没有章节信息");
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        JSONObject last=total==1?first:fetch.read(path+total+"&page_size=1",ref);
        if(last.optInt("total")!=total || last.optJSONArray("data")==null ||
                last.getJSONArray("data").length()!=1)throw new IOException("章节有变化，请刷新");
        JSONObject a=first.getJSONArray("data").getJSONObject(0);
        JSONObject z=last.getJSONArray("data").getJSONObject(0);
        result.first=a.optString("created_at","");
        result.last=z.optString("created_at","");
        result.end=z.optString("title","");
        result.total=total;
        result.checked=System.currentTimeMillis();
        return result;
    }

    int count(Book book) throws Exception {
        if(book.web){
            List<Track> tracks=WebBooks.chapters(book);
            if(tracks instanceof SiteTracks.Partial)throw new IOException("未取得完整目录");
            return tracks.size();
        }
        if (!book.available()) throw new IOException("没有可用目录");
        String id = book.id.substring(6);
        int count = fetch.read("/api/albums/" + id + "/tracks?user_id=-1&page=1&page_size=1",
                "/book.html?id=" + id).optInt("total");
        if (count < 1) throw new IOException("没有获取到集数");
        return count;
    }

    static Results parseBooks(JSONObject data, boolean rank) throws IOException {
        JSONArray rows = data == null ? null : data.optJSONArray("items");
        if (rows == null) throw new IOException("书目数据暂不可用");
        Results result = new Results();
        result.more = rows.length() > 0 && data.optBoolean("has_more");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || row.optString("title").isEmpty()) continue;
            long albumId = row.optLong("album_id", 0);
            boolean available = row.optBoolean("extracted") && albumId > 0;
            if (rank && !available) continue;
            String key = available ? "album:" + albumId : "book:" + row.optString("id");
            result.books.add(new Book(key, row.optString("title").replaceFirst("[ |｜]+$", ""),
                    row.optString("teller"), row.optString("author"), row.optString("cover_url"), row.optInt("count")).describe(row));
        }
        if (rank && result.books.isEmpty()) throw new IOException("暂时没有榜单数据");
        result.books.sort(Comparator.comparing(b -> !b.available()));
        return result;
    }

    private static JSONObject readTrackPage(Fetch fetch, String album, int page, int size) throws Exception {
        return fetch.read("/api/albums/" + album + "/tracks?user_id=-1&page=" + page + "&page_size=" + size,
                "/book.html?id=" + album);
    }

    List<Track> preview(Book book, int size) throws Exception {
        if (!book.available()) throw new IOException("没有可用目录");
        JSONObject response = readTrackPage(fetch,book.id.substring(6),1,size);
        List<Track> tracks = new ArrayList<>();
        appendTracks(response,tracks,new HashSet<>());
        tracks.sort(Comparator.comparingInt(t -> t.number));
        return tracks;
    }

    private static int appendTracks(JSONObject response,List<Track> tracks,Set<Long> seen) throws IOException {
        JSONArray rows = response.optJSONArray("data");
        if (rows == null) throw new IOException("275 目录格式已改变");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            long id = row.optLong("id", 0);
            if (id <= 0 || !seen.add(id)) continue;
            tracks.add(Track.remote(row, tracks.size() + 1));
        }
        return rows.length();
    }

    List<Track> tracks(Book book, Progress progress) throws Exception {
        if(book.web)return WebBooks.chapters(book);
        if (!book.available()) throw new IOException("此版本暂无公开目录，请选择标有「打开听」的版本");
        String album = book.id.substring(6);
        List<Track> tracks = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int page = 1; page <= 100; page++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            JSONObject response = readTrackPage(fetch,album,page,2000);
            int before = tracks.size();
            int rowCount = appendTracks(response,tracks,seen);
            int total = response.optInt("total", -1);
            if (tracks.isEmpty()) throw new IOException("此版本暂无可播放章节");
            if (progress != null) progress.display(tracks.size(), total);
            if (tracks.size() >= total && total > 0 || total <= 0 && rowCount < 2000) {
                tracks.sort(Comparator.comparingInt(t -> t.number));
                return tracks;
            }
            if (before == tracks.size()) throw new IOException("目录不完整，请刷新章节");
        }
        throw new IOException("目录页数过多");
    }
}
