package com.tingshubox.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Native adapter for public 275 search, album and chapter pages. */
public final class Api275 {
    public interface Callback<T> { void onSuccess(T result); void onError(String message); }
    public interface Progress { void onMessage(String message); }

    private static final String HOST = "https://m.i275.com";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final Pattern BOOK_ID = Pattern.compile("/book/(\\d+)\\.html");
    private static final Pattern PLAY_ID = Pattern.compile("/play/(\\d+)/(\\d+)\\.html");
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    public Api275(Context context) { }

    private String getPage(String path, String referer) throws Exception {
        String target = path.startsWith("http://") || path.startsWith("https://") ? path : HOST + path;
        HttpURLConnection conn = (HttpURLConnection) new URL(target).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null) conn.setRequestProperty("Referer", referer);
        try {
            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
            if (stream == null) throw new Exception("275 返回 HTTP " + status);
            StringBuilder html = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buffer = new char[8192];
                int n;
                while ((n = reader.read(buffer)) != -1) {
                    html.append(buffer, 0, n);
                    if (html.length() > 8_000_000) throw new Exception("网页内容过大，已停止读取");
                }
            }
            if (status < 200 || status >= 300) throw new Exception("275 HTTP " + status + "：" + html.substring(0, Math.min(120, html.length())));
            return html.toString();
        } finally { conn.disconnect(); }
    }

    private static String text(Element element) {
        return element == null ? "" : element.text().replace('\u00a0', ' ').trim();
    }

    private static String firstGroup(String value, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(value == null ? "" : value);
        return m.find() ? m.group(1).trim() : "";
    }

    private static int episodeCount(String value) {
        String n = firstGroup(value, "(\\d{1,6})\\s*集");
        try { return n.isEmpty() ? 0 : Integer.parseInt(n); }
        catch (Exception ignored) { return 0; }
    }

    private static String attr(Element image, String... names) {
        if (image == null) return "";
        for (String name : names) {
            String value = image.attr(name);
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static Element cardFor(Element anchor) {
        Element best = anchor;
        Element current = anchor;
        for (int i = 0; i < 5 && current.parent() != null; i++) {
            current = current.parent();
            String value = current.text();
            if (value.length() > 1800) break;
            if (value.contains("集") || value.contains("演播") || value.contains("作者")) best = current;
        }
        return best;
    }

    private static String cleanTitle(String title, String fallback) {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty()) value = fallback == null ? "" : fallback.trim();
        value = value.replaceAll("\\s*(演播|主播)\\s*[:：]?.*$", "");
        value = value.replaceAll("\\s*作者\\s*[:：]?.*$", "");
        String[] pieces = value.split("[|｜]");
        if (pieces.length > 0) value = pieces[0].trim();
        return value;
    }

    private void postError(Callback<?> callback, Exception error) {
        String message = error.getMessage() == null ? "请求失败" : error.getMessage();
        main.post(() -> callback.onError(message));
    }

    public void search(String keyword, Callback<List<Book>> callback) {
        io.execute(() -> {
            try {
                // The current 275 mobile site uses the public /search.php?q= page.
                String html = getPage("/search.php?q=" + URLEncoder.encode(keyword, "UTF-8"), HOST + "/");
                Document doc = Jsoup.parse(html, HOST);
                List<Book> results = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (Element anchor : doc.select("a[href]")) {
                    String href = anchor.absUrl("href");
                    Matcher idMatch = BOOK_ID.matcher(href);
                    if (!idMatch.find()) continue;
                    String id = idMatch.group(1);
                    if (!seen.add(id)) continue;
                    Element card = cardFor(anchor);
                    Element image = card.selectFirst("img");
                    String title = text(card.selectFirst("h1,h2,h3,h4,.title,.book-title,.book-name"));
                    if (title.isEmpty()) title = attr(image, "alt", "title");
                    String cardText = card.text();
                    if (title.isEmpty()) title = firstGroup(cardText, "^(.+?)(?:演播|作者|\\d+\\s*集)");
                    title = cleanTitle(title, text(anchor));
                    if (title.isEmpty()) { seen.remove(id); continue; }
                    String teller = firstGroup(cardText, "演播\\s*[:：]?\\s*(.+?)(?:作者|\\d+\\s*集|连载中|已完结|$)");
                    String author = firstGroup(cardText, "作者\\s*[:：]?\\s*(.+?)(?:演播|\\d+\\s*集|连载中|已完结|$)");
                    String cover = image == null ? "" : attr(image, "data-original", "data-src", "src");
                    if (!cover.isEmpty() && cover.startsWith("//")) cover = "https:" + cover;
                    else if (!cover.isEmpty() && cover.startsWith("/")) cover = HOST + cover;
                    results.add(new Book(id, title, teller, author, cover, episodeCount(cardText)));
                }
                if (results.isEmpty()) throw new Exception("275 搜索页没有解析到书目，可能网站刚调整了页面结构");
                main.post(() -> callback.onSuccess(results));
            } catch (Exception e) { postError(callback, e); }
        });
    }

    public void loadTracks(Book book, Progress progress, Callback<List<Track>> callback) {
        io.execute(() -> {
            try {
                List<Track> all = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                int emptyPages = 0;
                int maxPages = book.count > 0 ? Math.min(80, Math.max(2, (book.count / 30) + 3)) : 40;
                for (int page = 1; page <= maxPages; page++) {
                    if (progress != null) {
                        final int current = page;
                        main.post(() -> progress.onMessage("正在读取章节目录…第 " + current + " 页"));
                    }
                    String path = "/book/" + book.id + ".html" + (page == 1 ? "" : "?page=" + page);
                    String html = getPage(path, HOST + "/");
                    Document doc = Jsoup.parse(html, HOST);
                    int before = all.size();
                    for (Element anchor : doc.select("a[href]")) {
                        String href = anchor.absUrl("href");
                        Matcher match = PLAY_ID.matcher(href);
                        if (!match.find() || !book.id.equals(match.group(1)) || !seen.add(href)) continue;
                        String title = text(anchor);
                        if (title.isEmpty()) title = "第" + (all.size() + 1) + "集";
                        int number = all.size() + 1;
                        String n = firstGroup(title, "第\\s*(\\d+)\\s*集");
                        try { if (!n.isEmpty()) number = Integer.parseInt(n); } catch (Exception ignored) { }
                        all.add(new Track(number, title, href));
                    }
                    if (all.size() == before) {
                        emptyPages++;
                        if (emptyPages >= 1) break;
                    } else emptyPages = 0;
                    if (book.count > 0 && all.size() >= book.count) break;
                }
                if (all.isEmpty()) throw new Exception("275 专辑页没有解析到章节，可能网站页面结构已变化");
                main.post(() -> callback.onSuccess(all));
            } catch (Exception e) { postError(callback, e); }
        });
    }

    public void shutdown() { io.shutdownNow(); }
}
