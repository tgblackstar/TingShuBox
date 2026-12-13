package com.tingshubox.app;

import android.net.Uri;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.ResolvingDataSource;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolve a public 275 chapter page to the audio URL returned by its ordinary play endpoint. */
public final class I275ResolvingDataSource {
    private static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final Pattern IDS = Pattern.compile("/play/(\\d+)/(\\d+)\\.html");
    private static final Pattern AUDIO = Pattern.compile("(?is)\\baudio\\s*:\\s*\\[\\s*\\{[\\s\\S]{0,2000}?\\burl\\s*:\\s*[\\\"']([^\\\"']+)[\\\"']");

    private I275ResolvingDataSource() {}

    public static ResolvingDataSource.Resolver resolver() {
        return dataSpec -> {
            Uri page = dataSpec.uri;
            if (!"m.i275.com".equalsIgnoreCase(page.getHost()) || page.getPath() == null || !page.getPath().startsWith("/play/")) return dataSpec;
            Matcher ids = IDS.matcher(page.getPath());
            if (!ids.find()) throw new IOException("无法识别275章节地址");
            String bookUrl = "https://m.i275.com/book/" + ids.group(1) + ".html";
            String cookie = readCookies(bookUrl);
            String html = getText(page.toString(), bookUrl, cookie);
            Matcher audio = AUDIO.matcher(html);
            if (!audio.find()) throw new IOException("275播放页未提供可直接访问的音频地址；该章节可能需要原平台授权");
            String ref = decode(audio.group(1));
            String audioUrl;
            if (ref.startsWith("http://") || ref.startsWith("https://")) audioUrl = ref;
            else if (ref.startsWith("lrts$")) audioUrl = resolveLrts(ref);
            else throw new IOException("275返回的音频格式暂不支持");
            if (!audioUrl.startsWith("http://") && !audioUrl.startsWith("https://")) throw new IOException("上游没有返回有效音频地址");
            java.util.HashMap<String, String> headers = new java.util.HashMap<>(dataSpec.httpRequestHeaders);
            headers.put("User-Agent", UA);
            headers.put("Referer", page.toString());
            return dataSpec.buildUpon().setUri(Uri.parse(audioUrl)).setHttpRequestHeaders(headers).build();
        };
    }

    private static String readCookies(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(15000); c.setRequestProperty("User-Agent", UA);
        try {
            int status = c.getResponseCode();
            if (status < 200 || status >= 400) throw new IOException("275专辑页 HTTP " + status);
            List<String> values = c.getHeaderFields().get("Set-Cookie");
            if (values == null) values = c.getHeaderFields().get("set-cookie");
            StringBuilder out = new StringBuilder();
            if (values != null) for (String value : values) {
                String pair = value.split(";", 2)[0].trim();
                if (pair.contains("=")) { if (out.length() > 0) out.append("; "); out.append(pair); }
            }
            return out.toString();
        } finally { c.disconnect(); }
    }

    private static String getText(String url, String referer, String cookie) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*");
        if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
        try {
            int status = c.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? c.getInputStream() : c.getErrorStream();
            if (stream == null) throw new IOException("读取275播放页失败，HTTP " + status);
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192]; int n;
                while ((n = reader.read(buf)) != -1) { out.append(buf, 0, n); if (out.length() > 2_000_000) throw new IOException("播放页内容过大"); }
            }
            if (status < 200 || status >= 300) throw new IOException("读取275播放页失败，HTTP " + status);
            return out.toString();
        } finally { c.disconnect(); }
    }

    private static String resolveLrts(String token) throws IOException {
        String[] p = token.split("#");
        if (p.length < 3 || !p[0].startsWith("lrts$")) throw new IOException("章节音频标识无效");
        String entity = p[0].substring(5), track = p[1], section = p[2];
        String q = "entityId=" + enc(entity) + "&entityType=3&opType=1&sections=" + enc("[" + section + "]") + "&type=0&id=" + enc(track) + "&section=" + enc(section);
        String last = "";
        for (String endpoint : new String[]{"getPlayPath", "getListenPath"}) {
            String response = getText("https://m.lrts.me/ajax/" + endpoint + "?" + q, "https://m.lrts.me/", "");
            try {
                JSONObject json = new JSONObject(response);
                if (!"0".equals(json.optString("status"))) { last = json.optString("msg", "上游未提供播放权限"); continue; }
                String path = "";
                if ("getPlayPath".equals(endpoint)) {
                    JSONArray list = json.optJSONArray("list");
                    if (list != null && list.length() > 0 && list.optJSONObject(0) != null) path = list.optJSONObject(0).optString("path", "");
                } else {
                    JSONObject data = json.optJSONObject("data");
                    if (data != null) path = data.optString("path", "");
                }
                if (path.startsWith("http://") || path.startsWith("https://")) return path;
                last = "上游未返回可播放地址";
            } catch (Exception e) { last = e.getMessage() == null ? last : e.getMessage(); }
        }
        throw new IOException(last.isEmpty() ? "上游未提供播放地址；如需会员请在原平台授权收听" : last);
    }

    private static String enc(String value) throws IOException {
        try { return URLEncoder.encode(value, StandardCharsets.UTF_8.name()); }
        catch (Exception e) { throw new IOException(e); }
    }

    private static String decode(String value) {
        return value.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&");
    }
}
