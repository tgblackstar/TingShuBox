package com.tingshubox.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(246, 249, 250);
    private static final int WHITE = Color.WHITE;
    private static final int INK = Color.rgb(26, 48, 57);
    private static final int SUB = Color.rgb(109, 127, 134);
    private static final int GREEN = Color.rgb(0, 171, 140);
    private static final int MINT = Color.rgb(225, 250, 244);
    private static final int BORDER = Color.rgb(221, 230, 232);
    private static final int PICK_AUDIO = 7203;
    private enum Page { SEARCH, ALBUM, SHELF, LOCAL }

    private Page page = Page.SEARCH;
    private final ArrayList<Book> searchResults = new ArrayList<>();
    private final ArrayList<Book> shelf = new ArrayList<>();
    private final ArrayList<Track> chapters = new ArrayList<>();
    private final ArrayList<Track> localTracks = new ArrayList<>();
    private Book selectedBook;
    private String loadingBookId = "";
    private SharedPreferences prefs;
    private Api275 api;
    private PlaybackService playback;
    private boolean bound = false;
    private boolean seeking = false;
    private long lastSaved = 0;

    private EditText searchInput;
    private LinearLayout searchRow;
    private LinearLayout albumActions;
    private LinearLayout localActions;
    private TextView headline;
    private TextView subtitle;
    private TextView hint;
    private TextView nowTitle;
    private TextView timeLabel;
    private Button btnToggle;
    private Button btnSpeed;
    private Button btnShelf;
    private ListView list;
    private ProgressBar busy;
    private SeekBar seekbar;
    private RowAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updatePlayer();
            handler.postDelayed(this, 1000);
        }
    };
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            playback = ((PlaybackService.LocalBinder) binder).service();
            bound = true;
            updatePlayer();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            playback = null;
            bound = false;
        }
    };

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    private Button button(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(primary ? WHITE : GREEN);
        b.setBackground(rounded(primary ? GREEN : MINT, 13));
        b.setPadding(dp(11), 0, dp(11), 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        return b;
    }
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams size(int w, int h) {
        return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("tingbox_library", MODE_PRIVATE);
        api = new Api275(this);
        restoreShelf();
        restoreLocalFiles();
        buildUi();
        Intent bind = new Intent(this, PlaybackService.class);
        bindService(bind, connection, Context.BIND_AUTO_CREATE);
        handler.post(ticker);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2701);
        }
        searchInput.setText("捞尸人");
        doSearch();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(20), dp(14), dp(20), dp(12));
        hero.setBackground(rounded(GREEN, 0));
        TextView brand = label("♫  听书盒子", 23, WHITE, true);
        TextView tagline = label("v" + BuildConfig.VERSION_NAME + "  ·  275书源 · 原生播放器", 12, Color.rgb(224, 255, 248), false);
        hero.addView(brand, size(-1, 34));
        hero.addView(tagline, size(-1, 22));
        root.addView(hero, size(-1, 84));

        searchRow = row();
        searchRow.setPadding(dp(14), dp(10), dp(14), dp(4));
        searchInput = new EditText(this);
        searchInput.setTextColor(INK);
        searchInput.setTextSize(16);
        searchInput.setSingleLine(true);
        searchInput.setHint("按书名、作者或演播者搜索");
        searchInput.setHintTextColor(SUB);
        searchInput.setPadding(dp(14), 0, dp(12), 0);
        searchInput.setBackground(rounded(WHITE, 12));
        LinearLayout.LayoutParams input = size(0, 44);
        input.weight = 1;
        searchRow.addView(searchInput, input);
        Button searchBtn = button("搜索", true);
        LinearLayout.LayoutParams searchLp = size(74, 44);
        searchLp.leftMargin = dp(8);
        searchRow.addView(searchBtn, searchLp);
        searchBtn.setOnClickListener(v -> doSearch());
        root.addView(searchRow, size(-1, 58));

        albumActions = row();
        albumActions.setPadding(dp(12), dp(8), dp(12), dp(2));
        Button backBtn = button("← 返回", false);
        albumActions.addView(backBtn, size(83, 42));
        backBtn.setOnClickListener(v -> showSearch());
        btnShelf = button("＋ 加入书架", true);
        LinearLayout.LayoutParams shelfLp = size(0, 42);
        shelfLp.weight = 1;
        shelfLp.leftMargin = dp(8);
        albumActions.addView(btnShelf, shelfLp);
        btnShelf.setOnClickListener(v -> toggleFavorite());
        Button refreshBtn = button("刷新章节", false);
        LinearLayout.LayoutParams reloadLp = size(85, 42);
        reloadLp.leftMargin = dp(8);
        albumActions.addView(refreshBtn, reloadLp);
        refreshBtn.setOnClickListener(v -> {
            if (selectedBook != null) {
                prefs.edit().remove("album_" + selectedBook.id).apply();
                loadAlbum(selectedBook);
            }
        });
        root.addView(albumActions, size(-1, 56));

        localActions = row();
        localActions.setPadding(dp(14), dp(10), dp(14), dp(2));
        Button importBtn = button("＋ 导入手机上的音频", true);
        localActions.addView(importBtn, size(-1, 44));
        importBtn.setOnClickListener(v -> pickAudio());
        root.addView(localActions, size(-1, 58));

        headline = label("", 18, INK, true);
        subtitle = label("", 12, SUB, false);
        headline.setPadding(dp(17), dp(4), dp(17), 0);
        subtitle.setPadding(dp(17), 0, dp(17), dp(4));
        root.addView(headline, size(-1, 34));
        root.addView(subtitle, size(-1, 29));

        LinearLayout status = row();
        status.setPadding(dp(16), 0, dp(16), 0);
        busy = new ProgressBar(this);
        busy.setIndeterminate(true);
        busy.setVisibility(View.GONE);
        status.addView(busy, size(24, 24));
        hint = label("", 12, SUB, false);
        LinearLayout.LayoutParams hintLp = size(-1, 32);
        hintLp.leftMargin = dp(6);
        status.addView(hint, hintLp);
        root.addView(status, size(-1, 36));

        list = new ListView(this);
        list.setBackgroundColor(BG);
        list.setDividerHeight(dp(1));
        list.setDivider(new android.graphics.drawable.ColorDrawable(BORDER));
        list.setCacheColorHint(Color.TRANSPARENT);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setOnItemClickListener((parent, view, position, id) -> onItemTap(position));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            if (page != Page.LOCAL || position >= localTracks.size()) return false;
            new AlertDialog.Builder(this)
                    .setTitle("从列表移除？")
                    .setMessage(localTracks.get(position).title + "\n（不会删除手机原文件）")
                    .setPositiveButton("移除", (dialog, which) -> {
                        localTracks.remove(position); saveLocalFiles(); adapter.notifyDataSetChanged();
                    })
                    .setNegativeButton("取消", null).show();
            return true;
        });

        LinearLayout playerCard = new LinearLayout(this);
        playerCard.setOrientation(LinearLayout.VERTICAL);
        playerCard.setPadding(dp(14), dp(8), dp(14), dp(7));
        playerCard.setBackground(rounded(WHITE, 0));
        nowTitle = label("尚未播放 · 先搜索并选择章节", 13, INK, true);
        nowTitle.setSingleLine(true);
        nowTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerCard.addView(nowTitle, size(-1, 24));
        LinearLayout controls = row();
        Button prev = button("⏮", false);
        btnToggle = button("▶", true);
        Button next = button("⏭", false);
        btnSpeed = button("1.0×", false);
        controls.addView(prev, size(70, 42));
        LinearLayout.LayoutParams playLp = size(0, 42); playLp.weight = 1;
        playLp.leftMargin = dp(8); playLp.rightMargin = dp(8);
        controls.addView(btnToggle, playLp);
        controls.addView(next, size(70, 42));
        LinearLayout.LayoutParams speedLp = size(67, 42); speedLp.leftMargin = dp(8);
        controls.addView(btnSpeed, speedLp);
        prev.setOnClickListener(v -> { if (playback != null) playback.previous(); });
        next.setOnClickListener(v -> { if (playback != null) playback.next(); });
        btnToggle.setOnClickListener(v -> {
            if (playback != null && playback.total() > 0) playback.toggle();
            else if (page == Page.ALBUM && !chapters.isEmpty()) startAlbumAt(0);
            else if (page == Page.LOCAL && !localTracks.isEmpty()) startLocalAt(0);
            else message("先选择一本书里的章节");
        });
        btnSpeed.setOnClickListener(v -> {
            if (playback != null) btnSpeed.setText(playback.cycleSpeed() + "×");
        });
        playerCard.addView(controls, size(-1, 47));
        LinearLayout timeRow = row();
        seekbar = new SeekBar(this);
        seekbar.setMax(1000);
        LinearLayout.LayoutParams seekLp = size(0, 32); seekLp.weight = 1;
        timeRow.addView(seekbar, seekLp);
        timeLabel = label("00:00 / 00:00", 11, SUB, false);
        timeLabel.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        timeRow.addView(timeLabel, size(114, 32));
        playerCard.addView(timeRow, size(-1, 36));
        seekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (playback == null || playback.total() == 0) return;
                long d = playback.player().getDuration();
                if (d > 0 && d != C.TIME_UNSET) playback.player().seekTo(d * sb.getProgress() / 1000L);
            }
        });
        root.addView(playerCard, size(-1, 120));

        LinearLayout nav = row();
        nav.setPadding(dp(10), dp(5), dp(10), dp(5));
        nav.setBackgroundColor(BG);
        Button navSearch = button("⌕  找书", false);
        Button navShelf = button("☆  书架", false);
        Button navLocal = button("♫  本地", false);
        for (Button b : new Button[]{navSearch, navShelf, navLocal}) {
            LinearLayout.LayoutParams n = size(0, 43); n.weight = 1; n.leftMargin = dp(4); n.rightMargin = dp(4);
            nav.addView(b, n);
        }
        navSearch.setOnClickListener(v -> showSearch());
        navShelf.setOnClickListener(v -> showShelf());
        navLocal.setOnClickListener(v -> showLocal());
        root.addView(nav, size(-1, 54));
        showSearch();
    }

    private void showSearch() {
        page = Page.SEARCH;
        searchRow.setVisibility(View.VISIBLE);
        albumActions.setVisibility(View.GONE);
        localActions.setVisibility(View.GONE);
        headline.setText("搜索结果");
        subtitle.setText("按书名搜索，选择正确的作者和演播版本");
        hint.setText("搜索结果在本应用内显示；点击作品查看章节。");
        adapter.notifyDataSetChanged();
    }

    private void showShelf() {
        page = Page.SHELF;
        searchRow.setVisibility(View.GONE);
        albumActions.setVisibility(View.GONE);
        localActions.setVisibility(View.GONE);
        headline.setText("我的书架");
        subtitle.setText("已收藏 " + shelf.size() + " 本 · 支持续听");
        hint.setText(shelf.isEmpty() ? "先在专辑页点「加入书架」" : "");
        adapter.notifyDataSetChanged();
    }

    private void showLocal() {
        page = Page.LOCAL;
        searchRow.setVisibility(View.GONE);
        albumActions.setVisibility(View.GONE);
        localActions.setVisibility(View.VISIBLE);
        headline.setText("本地音频");
        subtitle.setText("从手机导入 MP3、M4A 等音频文件");
        hint.setText(localTracks.isEmpty() ? "点上方按钮选择手机音频文件" : "长按某项可从列表移除");
        adapter.notifyDataSetChanged();
    }

    private void showAlbum(Book book) {
        selectedBook = book;
        page = Page.ALBUM;
        searchRow.setVisibility(View.GONE);
        albumActions.setVisibility(View.VISIBLE);
        localActions.setVisibility(View.GONE);
        headline.setText(book.title);
        subtitle.setText(book.subtitle());
        btnShelf.setText(isFavorited(book.id) ? "★ 已收藏" : "＋ 加入书架");
        adapter.notifyDataSetChanged();
        list.setSelection(0);
    }

    private void doSearch() {
        String keyword = searchInput.getText().toString().trim();
        if (keyword.isEmpty()) { message("请输入书名或演播者"); return; }
        hideKeyboard();
        searchResults.clear();
        adapter.notifyDataSetChanged();
        setBusy(true, "正在搜索275书目…");
        api.search(keyword, new Api275.Callback<List<Book>>() {
            @Override public void onSuccess(List<Book> result) {
                searchResults.clear();
                searchResults.addAll(result);
                adapter.notifyDataSetChanged();
                setBusy(false, result.size() > 0 ? "找到 " + result.size() + " 个版本，选择演播版本查看章节" : "没有找到匹配作品");
            }
            @Override public void onError(String error) {
                setBusy(false, "搜索失败：" + error);
            }
        });
    }

    private void loadAlbum(Book book) {
        loadingBookId = book.id;
        chapters.clear();
        showAlbum(book);
        setBusy(true, "正在打开专辑…");
        api.loadTracks(book,
                text -> { if (loadingBookId.equals(book.id) && page == Page.ALBUM) setBusy(true, text); },
                new Api275.Callback<List<Track>>() {
                    @Override public void onSuccess(List<Track> result) {
                        if (!loadingBookId.equals(book.id)) return;
                        chapters.clear(); chapters.addAll(result);
                        adapter.notifyDataSetChanged();
                        setBusy(false, "章节已载入：" + result.size() + "集。点击任意一集开始收听");
                        int saved = prefs.getInt("index_" + book.id, 0);
                        list.setSelection(Math.max(0, Math.min(saved, chapters.size() - 1)));
                    }
                    @Override public void onError(String error) {
                        if (loadingBookId.equals(book.id)) setBusy(false, "载入失败：" + error + "。可点击「刷新章节」重试");
                    }
                });
    }

    private void onItemTap(int i) {
        switch (page) {
            case SEARCH: if (i < searchResults.size()) loadAlbum(searchResults.get(i)); break;
            case SHELF: if (i < shelf.size()) loadAlbum(shelf.get(i)); break;
            case ALBUM: if (i < chapters.size()) startAlbumAt(i); break;
            case LOCAL: if (i < localTracks.size()) startLocalAt(i); break;
        }
    }

    private void startAlbumAt(int position) {
        if (selectedBook == null || chapters.isEmpty()) return;
        int savedIndex = prefs.getInt("index_" + selectedBook.id, 0);
        long savedPos = prefs.getLong("position_" + selectedBook.id, 0);
        long pos = savedIndex == position ? savedPos : 0;
        startPlaylist(selectedBook.id, selectedBook.title, chapters, position, pos);
        hint.setText("正在播放：" + chapters.get(position).title);
    }

    private void startLocalAt(int position) {
        if (localTracks.isEmpty()) return;
        startPlaylist("LOCAL_MEDIA", "手机本地音频", localTracks, position, 0);
    }

    private void startPlaylist(String id, String title, List<Track> tracks, int index, long pos) {
        if (playback == null) { message("播放服务尚未就绪，请再点一次"); return; }
        try {
            Intent i = new Intent(this, PlaybackService.class);
            i.setAction(PlaybackService.ACTION_START);
            startForegroundService(i);
            playback.playList(id, title, tracks, index, pos);
        } catch (Exception e) {
            message("播放启动失败：" + e.getMessage());
        }
    }

    private String asTime(long millis) {
        if (millis < 0 || millis == C.TIME_UNSET) millis = 0;
        long s = millis / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private void updatePlayer() {
        if (playback == null || playback.total() == 0) return;
        Player p = playback.player();
        MediaItem current = p.getCurrentMediaItem();
        int index = p.getCurrentMediaItemIndex();
        String title = current == null || current.mediaMetadata.title == null ? playback.albumTitle() : current.mediaMetadata.title.toString();
        nowTitle.setText(playback.albumTitle() + " · " + title);
        btnToggle.setText(p.isPlaying() ? "❚❚ 暂停" : "▶ 播放");
        btnSpeed.setText(String.format(Locale.US, "%s×", playback.speed()));
        long pos = Math.max(0, p.getCurrentPosition());
        long d = p.getDuration();
        if (d == C.TIME_UNSET || d < 0) d = 0;
        if (p.getPlayerError() != null) hint.setText("播放失败：" + p.getPlayerError().getMessage());
        timeLabel.setText(asTime(pos) + " / " + asTime(d));
        if (!seeking) seekbar.setProgress(d > 0 ? (int) Math.min(1000, 1000 * pos / d) : 0);
        if (!playback.albumId().equals("LOCAL_MEDIA") && index >= 0 && android.os.SystemClock.elapsedRealtime() - lastSaved > 3500) {
            prefs.edit().putInt("index_" + playback.albumId(), index)
                    .putLong("position_" + playback.albumId(), pos).apply();
            lastSaved = android.os.SystemClock.elapsedRealtime();
        }
    }

    private void setBusy(boolean loading, String message) {
        busy.setVisibility(loading ? View.VISIBLE : View.GONE);
        hint.setText(message);
    }

    private void hideKeyboard() {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        searchInput.clearFocus();
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void restoreShelf() {
        shelf.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("shelf", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) shelf.add(Book.fromJson(o));
            }
        } catch (JSONException ignored) { }
    }
    private void persistShelf() {
        JSONArray arr = new JSONArray();
        for (Book b : shelf) arr.put(b.toJson());
        prefs.edit().putString("shelf", arr.toString()).apply();
    }
    private boolean isFavorited(String id) {
        for (Book b : shelf) if (b.id.equals(id)) return true;
        return false;
    }
    private void toggleFavorite() {
        if (selectedBook == null) return;
        if (isFavorited(selectedBook.id)) {
            for (int i = shelf.size() - 1; i >= 0; i--) if (shelf.get(i).id.equals(selectedBook.id)) shelf.remove(i);
            message("已从书架移除");
        } else {
            shelf.add(selectedBook); message("已添加到书架");
        }
        persistShelf();
        btnShelf.setText(isFavorited(selectedBook.id) ? "★ 已收藏" : "＋ 加入书架");
    }

    private void restoreLocalFiles() {
        localTracks.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString("local_audio", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                localTracks.add(new Track(i + 1, item.optString("name"), item.optString("uri")));
            }
        } catch (JSONException ignored) { }
    }
    private void saveLocalFiles() {
        JSONArray arr = new JSONArray();
        for (Track t : localTracks) {
            JSONObject v = new JSONObject();
            try { v.put("uri", t.sourceUri); v.put("name", t.title); }
            catch (JSONException ignored) { }
            arr.put(v);
        }
        prefs.edit().putString("local_audio", arr.toString()).apply();
    }
    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("audio/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_AUDIO);
    }
    private void addAudio(Uri uri, int flags) {
        for (Track t : localTracks) if (t.sourceUri.equals(uri.toString())) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, flags & Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) { message("文件权限保存失败，文件下次可能无法访问"); }
        String name = uri.getLastPathSegment();
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        localTracks.add(new Track(localTracks.size() + 1, name == null ? "本地音频" : name, uri.toString()));
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_AUDIO || resultCode != Activity.RESULT_OK || data == null) return;
        int flags = data.getFlags();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) addAudio(clip.getItemAt(i).getUri(), flags);
        } else if (data.getData() != null) addAudio(data.getData(), flags);
        saveLocalFiles();
        showLocal();
        setBusy(false, "已导入 " + localTracks.size() + " 个本地音频文件");
    }

    @Override public void onBackPressed() {
        if (page == Page.ALBUM) showSearch();
        else if (page != Page.SEARCH) showSearch();
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        if (bound) unbindService(connection);
        api.shutdown();
        super.onDestroy();
    }

    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() {
            switch (page) {
                case SEARCH: return searchResults.size();
                case ALBUM: return chapters.size();
                case SHELF: return shelf.size();
                case LOCAL: return localTracks.size();
            }
            return 0;
        }
        @Override public Object getItem(int position) {
            switch (page) {
                case SEARCH: return searchResults.get(position);
                case ALBUM: return chapters.get(position);
                case SHELF: return shelf.get(position);
                case LOCAL: return localTracks.get(position);
            }
            return null;
        }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout item;
            TextView main;
            TextView small;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                item = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) item.getTag();
                main = holder[0]; small = holder[1];
            } else {
                item = new LinearLayout(MainActivity.this);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(17), dp(10), dp(13), dp(10));
                main = label("", 15, INK, true);
                small = label("", 12, SUB, false);
                item.addView(main, size(-1, -2));
                LinearLayout.LayoutParams subLp = size(-1, 26);
                subLp.topMargin = dp(3);
                item.addView(small, subLp);
                item.setTag(new TextView[]{main, small});
                item.setMinimumHeight(dp(75));
            }
            item.setBackgroundColor(WHITE);
            if (page == Page.ALBUM || page == Page.LOCAL) {
                Track t = (Track) getItem(position);
                main.setText(t.title);
                small.setText(page == Page.LOCAL ? "本地文件 · 点击播放" : "第" + t.number + "集  ·  点击在线播放");
                if (playback != null && playback.albumId().equals(page == Page.LOCAL ? "LOCAL_MEDIA" : (selectedBook == null ? "" : selectedBook.id))
                        && playback.player().getCurrentMediaItemIndex() == position) {
                    item.setBackgroundColor(MINT);
                    main.setTextColor(GREEN);
                } else main.setTextColor(INK);
            } else {
                Book b = (Book) getItem(position);
                main.setText(b.title);
                small.setText(b.subtitle());
                main.setTextColor(INK);
            }
            return item;
        }
    }
}
