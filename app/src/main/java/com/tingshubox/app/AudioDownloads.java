package com.tingshubox.app;

import android.app.DownloadManager;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import androidx.work.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** DownloadManager owns the network transfer. Each request keeps its own destination. */
public final class AudioDownloads extends BroadcastReceiver {
    static final String DIRECTORY = "audio_directory";
    static final String PREFIX = "audio_download_";
    static final String READY = "ready", WAITING = "waiting", BLOCKED = "blocked", FAILED = "failed";

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("audio_downloads", Context.MODE_PRIVATE);
    }

    static String directoryName(String tree) {
        if (tree.isEmpty()) return "应用专属目录 · Music";
        String id = DocumentsContract.getTreeDocumentId(Uri.parse(tree));
        return id.startsWith("primary:") ? "内部存储/" + id.substring(8) : id;
    }

    static Uri folder(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
    }

    static final class Item {
        final String key, title, tree, ext;
        final long id;
        String uri, state, partial;
        long bytes;

        Item(String key, JSONObject row) {
            this.key = key;
            title = row.optString("title");
            ext=row.optString("ext").matches("m4a|aac")?row.optString("ext"):"mp3";
            tree = row.optString("tree");
            id = row.optLong("id");
            state = row.optString("state", WAITING);
            uri = row.optString("uri");
            partial = row.optString("partial");
            bytes = row.optLong("bytes");
        }

        boolean save(SharedPreferences storage) {
            try {
                JSONObject row = new JSONObject().put("title",title).put("ext",ext).put("tree",tree).put("id",id)
                        .put("state",state).put("uri",uri).put("partial",partial).put("bytes",bytes);
                return storage.edit().putString(key,row.toString()).commit();
            } catch (JSONException invalid) { return false; }
        }

        File file(Context context) throws IOException {
            File dir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
            if (dir == null || !key.matches(PREFIX + "[0-9]+")) throw new IOException();
            return new File(dir,key.substring(PREFIX.length()) + "." + ext);
        }
    }

    static List<Item> items(SharedPreferences storage) {
        List<Item> out = new ArrayList<>();
        for (Map.Entry<String,?> entry : storage.getAll().entrySet()) {
            if (!entry.getKey().startsWith(PREFIX)) continue;
            try { out.add(new Item(entry.getKey(),new JSONObject(entry.getValue().toString()))); }
            catch (JSONException ignored) { }
        }
        out.sort(Comparator.comparingLong(item -> item.id));
        return out;
    }

    static synchronized String enqueue(Context context, Track track, String title, boolean mobile) {
        boolean web=WebBooks.episode(track.sourceUri);
        String source=track.sourceUri;
        String number=Uri.parse(source).getLastPathSegment();
        if(web){
            try{
                number="9"+new java.math.BigInteger(Covers.cacheKey(source),16).toString();
                source=WebBooks.resolve(source);
                if(source.toLowerCase(java.util.Locale.ROOT).matches(".*[.]m3u8(?:[?#].*)?"))return "此集为分段音频，仅支持在线播放";
            }catch(IOException e){return "无法获取音频，"+e.getMessage();}
        }
        String path=Uri.parse(source).getPath();
        String ext=path!=null&&path.endsWith(".m4a")?"m4a":path!=null&&path.endsWith(".aac")?"aac":"mp3";
        if (number == null || !number.matches("[0-9]+")) return "音频地址无效";
        SharedPreferences storage = prefs(context);
        String key = PREFIX + number;
        String tree = storage.getString(DIRECTORY,"");
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        try {
            if (storage.contains(key)) {
                Item old = new Item(key,new JSONObject(storage.getString(key,"{}")));
                if (BLOCKED.equals(old.state)) {
                    schedule(context);
                    return "正在重试保存，请查看下载页";
                }
                if (READY.equals(old.state) && missing(context,old)) {
                    storage.edit().remove(key).apply();
                } else if (FAILED.equals(old.state)) {
                    manager.remove(old.id);
                } else return "已加入下载，请查看下载页";
            }
            String filename = number + "." + ext;
            File dir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
            if (dir == null || new File(dir,filename).exists()) return "文件已存在或存储不可用";
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(source))
                    .setTitle(title).addRequestHeader("Referer",web?WebBooks.referer(track.sourceUri):Catalog275.HOST+"/book.html")
                    .addRequestHeader("User-Agent",Catalog275.UA)
                    .setAllowedOverMetered(mobile)
                    .setDestinationInExternalFilesDir(context,Environment.DIRECTORY_MUSIC,filename);
            long id = manager.enqueue(request);
            Item item = new Item(key,new JSONObject().put("title",title).put("ext",ext).put("tree",tree).put("id",id));
            if (!item.save(storage)) {
                manager.remove(id);
                return "无法保存下载任务";
            }
            schedule(context);
            return "已加入下载";
        } catch (Exception e) { return "无法启动下载"; }
    }

    private static boolean missing(Context context, Item item) throws IOException {
        if (item.tree.isEmpty()) return !item.file(context).exists();
        try (Cursor cursor = context.getContentResolver().query(Uri.parse(item.uri),
                new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            return cursor != null && !cursor.moveToFirst();
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
        long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-1);
        for (Item item : items(prefs(context))) {
            if (item.id == id && WAITING.equals(item.state)) {
                schedule(context);
                return;
            }
        }
    }

    static void schedule(Context context) {
        WorkManager.getInstance(context).enqueueUniqueWork("save_audio",ExistingWorkPolicy.APPEND_OR_REPLACE,
                new OneTimeWorkRequest.Builder(Finish.class).build());
    }

    public static final class Finish extends Worker {
        public Finish(Context context, WorkerParameters parameters) { super(context,parameters); }
        @Override public Result doWork() {
            Context context = getApplicationContext();
            SharedPreferences storage = prefs(context);
            for (Item item : items(storage)) {
                if (isStopped()) return Result.retry();
                if (!WAITING.equals(item.state) && !BLOCKED.equals(item.state)) continue;
                try {
                    finish(context,storage,item);
                } catch (Exception error) {
                    item.state = BLOCKED;
                    item.save(storage);
                }
            }
            return Result.success();
        }
    }

    private static void finish(Context context, SharedPreferences storage, Item item) throws Exception {
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        File file = item.file(context);
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(item.id))) {
            if (cursor == null) throw new IOException();
            int status = cursor.moveToFirst() ?
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) : DownloadManager.STATUS_FAILED;
            if (status == DownloadManager.STATUS_FAILED) {
                item.state = FAILED;
                item.save(storage);
                return;
            }
            if (status != DownloadManager.STATUS_SUCCESSFUL) return;
        }
        if (!file.isFile() || file.length() == 0) throw new IOException();
        item.bytes = file.length();
        if (item.tree.isEmpty()) {
            item.uri = Uri.fromFile(file).toString();
        } else {
            ContentResolver resolver = context.getContentResolver();
            if (!item.partial.isEmpty()) {
                if (!DocumentsContract.deleteDocument(resolver,Uri.parse(item.partial))) throw new IOException();
                item.partial = "";
                item.save(storage);
            }
            String name = item.title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_");
            name = name.substring(0,name.offsetByCodePoints(0,Math.min(55,name.codePointCount(0,name.length()))));
            Uri output = DocumentsContract.createDocument(resolver,folder(Uri.parse(item.tree)),
                    item.ext.equals("m4a")?"audio/mp4":item.ext.equals("aac")?"audio/aac":"audio/mpeg",name + " - " + file.getName());
            if (output == null) throw new IOException();
            item.partial = output.toString();
            if (!item.save(storage)) throw new IOException();
            try (InputStream in = new FileInputStream(file);
                 OutputStream out = resolver.openOutputStream(output,"w")) {
                if (out == null) throw new IOException();
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    out.write(buffer,0,n);
                }
            }
            long size = size(context,output);
            if (size >= 0 && size != item.bytes) throw new IOException();
            item.uri = output.toString();
            item.partial = "";
        }
        item.state = READY;
        if (item.save(storage) && !item.tree.isEmpty()) {
            try { manager.remove(item.id); } catch (RuntimeException ignored) { }
            if (file.exists()) file.delete();
        }
    }

    static long size(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri,new String[]{OpenableColumns.SIZE},null,null,null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0);
        } catch (RuntimeException ignored) { }
        return -1;
    }

    static boolean delete(Context context, Item item) {
        SharedPreferences storage = prefs(context);
        try {
            Item current = new Item(item.key,new JSONObject(storage.getString(item.key,"{}")));
            if (!READY.equals(current.state) || current.id != item.id || !item.uri.equals(current.uri)) return false;
            if (item.tree.isEmpty()) {
                File file = item.file(context);
                if (!Uri.fromFile(file).toString().equals(item.uri)) return false;
                if (file.exists() && !file.delete()) return false;
                try { context.getSystemService(DownloadManager.class).remove(item.id); }
                catch (RuntimeException ignored) { }
            } else {
                Uri uri = Uri.parse(item.uri);
                if (!DocumentsContract.isDocumentUri(context,uri)) return false;
                if (!missing(context,item) && !DocumentsContract.deleteDocument(context.getContentResolver(),uri)) return false;
            }
            storage.edit().remove(item.key).apply();
            return true;
        } catch (Exception error) { return false; }
    }
}
