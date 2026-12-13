package com.tingshubox.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Native adapter for the public 275 website search and chapter pages. */
public final class Api275 {
    public interface Callback<T> { void onSuccess(T result); void onError(String message); }
    public interface Progress { void onMessage(String message); }

    private static final String HOST = "https://m.i275.com";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final Pattern BOOK_LINK = Pattern.compile("(?is)<a\\b[^>]*href=[\\\"']([^\\\"']*/book/(\\d+)\\.html)[\\\"'][^>]*>(.*?)</a>");
    private static final Pattern CHAPTER_LINK = Pattern.compile("(?is)<a\\b[^>]*href=[\\\"']([^\\\"']*/play/(\\d+)/(\\d+)\\.html)[\\\"'][^>]*>(.*?)</a>");

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> cookies = new LinkedHashMap<>();

    public Api275(Context context) { }

    private String encode(String value) throws Exception {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    }

    private synchronized String cookieHeader() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (out.length() > 0) out.append("; ");
            out.append(e.getKey()).append("=").append(e.getValue());
        }
        return out.toString();
    }

    private synchronized void rememberCookies(HttpURLConnection conn) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null) return;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey() == null || !"set-cookie".equalsIgnoreCase(entry.getKey()) || entry.getValue() == null) continue;
            for (String value : entry.getValue()) {
                if (value == null) continue;
                String first = value.split(";", 2)[0].trim();
                int equals = first.indexOf('=');
                if (equals > 0) cookies.put(first.substring(0, equals).trim(), first.substring(equals + 1).trim());
            }
        }
    }

    private String getPage(String path, String referer) throws Exception {
        String target = path.startsWith("http://") || path.startsWith("https://") ? path : HOST + path;
        HttpURLConnection conn = (HttpURLConnection) new URL(target).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
        String cookie = cookieHeader();
        if (!cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        try {
            int status = conn.getResponseCode();
            rememberCookies(conn);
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
        } finally {
            conn.disconnect();
        }
    }

    private static String decode(String value) {
        if (value == null) return "";
        return value.replace("&nbsp;", " ").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">");
    }

    private static String stripHtml(String html) {
        if (html == null) return "";
        String text = html.replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|li|h[1-6])\\s*>", "\n")
                .replaceAll("<[^>]+>", " ");
        return decode(text).replace('\u00a0', ' ').replaceAll("[\\t\\r\\f ]+", " ")
                .replaceAll(" *\\n *", "\n").trim();
    }

    private static String first(String text, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text == null ? "" : text);
        return m.find() ? stripHtml(m.group(1)) : "";
    }

    private static String field(String text, String label) {
        Matcher m = Pattern.compile(Pattern.quote(label) + "\\s*[：:]?\\s*([^\\n]+)", Pattern.CASE_INSENSITIVE).matcher(text == null ? "" : text);
        return m.find() ? m.group(1).trim() : "";
    }

    private static int count(String text) {
        Matcher m = Pattern.compile("(\\d{1,6})\\s*集").matcher(text == null ? "" : text);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String absolute(String value, String base) {
        try { return new URL(new URL(base), decode(value)).toString(); }
        catch (Exception ignored) { return value == null ? "" : value; }
    }

    private void report(Progress progress, String message) {
        if (progress != null) main.post(() -> progress.onMessage(message));
    }

    public void search(String keyword, Callback<List<Book>> callback) {
        io.execute(() -> {
            try {
                String html = getPage("/search.php?q=" + encode(keyword), HOST + "/");
                List<Book> results = new ArrayList<>();
                Matcher matcher = BOOK_LINK.matcher(html);
                while (matcher.find()) {
                    String id = matcher.group(2);
                    String block = matcher.group(3);
                    String title = first(block, "<h[23][^>]*>(.*?)</h[23]>");
                    if (title.isEmpty()) title = first(block, "<img[^>]*alt=[\\\"']([^\\\"']+)");
                    if (title.isEmpty()) continue;
                    Matcher img = Pattern.compile("(?is)<img[^>]*src=[\\\"']([^\\\"']+)[\\\"']").matcher(block);
                    String cover = img.find() ? absolute(img.group(1), HOST + "/") : "";
                    String text = stripHtml(block);
                    String teller = field(text, "演播");
                    String author = field(text, "作者");
                    int episodes = count(text);
                    boolean duplicate = false;
                    for (Book b : results) if (b.id.equals(id)) { duplicate = true; break; }
                    if (!duplicate) results.add(new Book(id, title, teller, author, cover, episodes));
                }
                if (results.isEmpty()) throw new Exception("275 搜索页没有解析到书目，网站可能调整了页面结构");
                main.post(() -> callback.onSuccess(results));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "搜索失败" : e.getMessage();
                main.post(() -> callback.onError(message));
            }
        });
    }

    public void loadTracks(Book book, Progress progress, Callback<List<Track>> callback) {
        io.execute(() -> {
            try {
                report(progress, "正在读取275专辑信息…");
                String bookUrl = HOST + "/book/" + book.id + ".html";
                String html = getPage(bookUrl, HOST + "/");
                report(progress, "正在读取章节目录…");
                List<Track> tracks = new ArrayList<>();
                Matcher matcher = CHAPTER_LINK.matcher(html);
                int number = 0;
                while (matcher.find()) {
                    number++;
                    String playPath = matcher.group(1);
                    String chapterTitle = stripHtml(matcher.group(4));
                    if (chapterTitle.isEmpty()) chapterTitle = "第" + number + "集";
                    tracks.add(new Track(number, chapterTitle, absolute(playPath, bookUrl)));
                }
                if (tracks.isEmpty()) throw new Exception("275 专辑页没有解析到章节，可能需要先在网站完成专辑提取");
                main.post(() -> callback.onSuccess(tracks));
            } catch (Exception e) {
                String message = e.getMessage() == null ? "读取章节失败" : e.getMessage();
                main.post(() -> callback.onError(message));
            }
        });
    }

    public void shutdown() { io.shutdownNow(); }
}
