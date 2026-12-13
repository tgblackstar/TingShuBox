package com.tingshubox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Client for the published 275/拾音盘 API workflow. Never bypasses DRM or account restrictions. */
public final class Api275 {
    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }
    public interface Progress { void onMessage(String message); }

    private static final String BASE = "https://api.365ting.com";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;

    public Api275(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("tingbox_library", Context.MODE_PRIVATE);
    }

    private String encode(String value) {
        try { return URLEncoder.encode(value, StandardCharsets.UTF_8.name()); }
        catch (Exception ignored) { return value; }
    }

    private JSONObject call(String method, String path, JSONObject body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", UA);
        conn.setUseCaches(false);
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        try {
            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
            if (stream == null) throw new Exception("HTTP " + status);
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = reader.read(buf)) != -1) {
                    text.append(buf, 0, n);
                    if (text.length() > 16_000_000) throw new Exception("服务器返回数据超过限制");
                }
            }
            if (status < 200 || status >= 300) throw new Exception("服务器 HTTP " + status + "：" + text.substring(0, Math.min(160, text.length())));
            JSONObject json = new JSONObject(text.toString());
            return json;
        } finally {
            conn.disconnect();
        }
    }

    private JSONObject body(String key1, Object value1) throws JSONException {
        return new JSONObject().put(key1, value1);
    }

    private void status(Progress progress, String message) {
        if (progress != null) main.post(() -> progress.onMessage(message));
    }

    private <T> void deliver(Callback<T> callback, T value) { main.post(() -> callback.onSuccess(value)); }
    private <T> void error(Callback<T> callback, Exception e) {
        String text = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        main.post(() -> callback.onError(text));
    }

    public void search(String keyword, Callback<List<Book>> callback) {
        io.execute(() -> {
            try {
                JSONObject json = call("GET", "/tingyou-app/search?keyword=" + encode(keyword), null);
                Object data = json.opt("data");
                JSONArray arr = data instanceof JSONArray ? (JSONArray) data
                        : data instanceof JSONObject ? ((JSONObject) data).optJSONArray("items") : null;
                List<Book> items = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        Book b = Book.fromJson(item);
                        if (!b.id.isEmpty() && !b.title.isEmpty()) items.add(b);
                    }
                }
                deliver(callback, items);
            } catch (Exception e) { error(callback, e); }
        });
    }

    public void loadTracks(Book book, Progress progress, Callback<List<Track>> callback) {
        io.execute(() -> {
            try {
                status(progress, "正在连接275书源…");
                String album = prefs.getString("album_" + book.id, "");
                String uid = uid();
                if (album.isEmpty()) {
                    album = importAlbum(uid, book.id, progress);
                    prefs.edit().putString("album_" + book.id, album).apply();
                }
                status(progress, "正在读取章节目录…");
                List<Track> tracks;
                try { tracks = tracksWithRetry(album, uid); }
                catch (Exception e) {
                    status(progress, "旧专辑索引失效，尝试重新提取…");
                    album = importAlbum(uid, book.id, progress);
                    prefs.edit().putString("album_" + book.id, album).apply();
                    tracks = tracksWithRetry(album, uid);
                }
                if (tracks.isEmpty()) {
                    status(progress, "曲目暂时为空，正在重新提取…");
                    album = importAlbum(uid, book.id, progress);
                    prefs.edit().putString("album_" + book.id, album).apply();
                    tracks = tracksWithRetry(album, uid);
                }
                if (tracks.isEmpty()) throw new Exception("该版本没有返回可播放章节");
                deliver(callback, tracks);
            } catch (Exception e) { error(callback, e); }
        });
    }

    private String uid() throws Exception {
        String deviceId = prefs.getString("device_id", "");
        if (deviceId.isEmpty()) {
            deviceId = "tingshubox-" + UUID.randomUUID().toString();
            prefs.edit().putString("device_id", deviceId).commit();
        }
        JSONObject json = call("POST", "/api/auth/device-login", body("device_id", deviceId));
        JSONObject data = json.optJSONObject("data");
        String uid = data == null ? "" : data.optString("user_id", "");
        if (uid.isEmpty()) throw new Exception("设备登录未返回 user_id");
        return uid;
    }

    private String importAlbum(String uid, String albumId, Progress progress) throws Exception {
        status(progress, "正在提取专辑（首次会较慢）…");
        Object userIdValue = uid.matches("[0-9]{1,17}") ? Long.valueOf(uid) : uid;
        JSONObject payload = new JSONObject().put("user_id", userIdValue).put("album_id", albumId);
        JSONObject response = call("POST", "/tingyou-app/import", payload);
        JSONObject data = response.optJSONObject("data");
        String task = data == null ? "" : data.optString("task_id", "");
        if (task.isEmpty()) throw new Exception("提取接口未返回任务编号");
        for (int i = 0; i < 45; i++) {
            JSONObject json = call("GET", "/tingyou-app/import/status?task_id=" + encode(task), null);
            JSONObject st = json.optJSONObject("data");
            String state = st == null ? "" : st.optString("status", "");
            if ("done".equals(state)) {
                String id = st.optString("album_id", "");
                if (!id.isEmpty()) return id;
            }
            if ("failed".equals(state)) throw new Exception("专辑提取失败，可能上游已下架");
            if (i % 5 == 0) status(progress, "正在获取章节，请稍候…（" + (i + 1) + "/45）");
            Thread.sleep(1000);
        }
        throw new Exception("专辑提取超时，可重新打开再试");
    }

    private List<Track> tracksWithRetry(String album, String uid) throws Exception {
        List<Track> out = new ArrayList<>();
        for (int n = 0; n < 3; n++) {
            out = tracks(album, uid);
            if (!out.isEmpty()) return out;
            Thread.sleep(700);
        }
        return out;
    }

    private List<Track> tracks(String album, String uid) throws Exception {
        JSONObject json = call("GET", "/api/albums/" + encode(album) + "/tracks?user_id=" + encode(uid), null);
        Object data = json.opt("data");
        JSONArray arr = data instanceof JSONArray ? (JSONArray) data
                : data instanceof JSONObject ? ((JSONObject) data).optJSONArray("tracks") : null;
        if (arr == null && data instanceof JSONObject) arr = ((JSONObject) data).optJSONArray("list");
        List<Track> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it != null) out.add(Track.remote(it, i + 1));
            }
        }
        return out;
    }

    public void shutdown() { io.shutdownNow(); }
}
