package com.tingshubox.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Binder;
import android.os.IBinder;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.ArrayList;
import java.util.List;

/** Runs playback as an Android foreground media service; no WebView or browser shell. */
public final class PlaybackService extends Service {
    private static final String CHANNEL = "audiobooks_playback";
    private static final int NOTIFICATION_ID = 2750;
    public static final String ACTION_TOGGLE = "com.tingshubox.app.action.TOGGLE";
    public static final String ACTION_START = "com.tingshubox.app.action.START";
    private final IBinder binder = new LocalBinder();
    private ExoPlayer player;
    private String albumId = "";
    private String albumTitle = "";
    private int count = 0;
    private float speed = 1.0f;
    private boolean foreground = false;
    private final android.os.Handler clock = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.content.SharedPreferences prefs;
    private Book book;
    private List<Track> queue = new ArrayList<>();
    private int heard = -1;
    private boolean switching;

    private final Runnable checkpoint = new Runnable() {
        public void run() {
            if (player == null || !player.isPlaying()) return;
            save(false);
            clock.postDelayed(this, 4000);
        }
    };
    public Book currentBook() {
        int i = player.getCurrentMediaItemIndex();
        if (Listening.LOCAL.equals(albumId) && i>=0 && i<queue.size()) return Listening.local(queue.get(i));
        return book;
    }
    public void save(boolean promote) {
        if (switching || player == null) return;
        int i = player.getCurrentMediaItemIndex();
        if (i<0 || i>=queue.size() || (i!=heard && !player.isPlaying())) return;
        Book b = currentBook();
        if (b==null) return;
        boolean newTrack = i!=heard;
        heard=i;
        Listening.save(prefs,b,queue.get(i),i,player.getCurrentPosition(),player.getDuration(),promote || newTrack);
    }
    public void removeLocal(java.util.Set<String> uris) {
        if (!Listening.LOCAL.equals(albumId) || uris.isEmpty()) return;
        int index = player.getCurrentMediaItemIndex();
        boolean currentRemoved = index >= 0 && index < queue.size() && uris.contains(queue.get(index).sourceUri);
        switching = true;
        try {
            if (currentRemoved) {
                player.pause();
                clock.removeCallbacks(checkpoint);
                heard = -1;
            }
            for (int i = queue.size()-1; i >= 0; i--) {
                if (!uris.contains(queue.get(i).sourceUri)) continue;
                queue.remove(i);
                if (heard > i) heard--;
                player.removeMediaItem(i);
            }
            count = queue.size();
            if (count == 0) {
                player.stop();
                stopForeground(STOP_FOREGROUND_REMOVE);
                foreground = false;
                stopSelf();
            }
        } finally { switching = false; }
        updateNotification();
    }

    public void forget(String id) {
        Book active = currentBook();
        if (active!=null && (id==null || id.equals(active.id))) {
            heard=-1;
            clock.removeCallbacks(checkpoint);
        }
        Listening.forget(prefs,id);
    }

    public final class LocalBinder extends Binder {
        public PlaybackService service() { return PlaybackService.this; }
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs=getSharedPreferences("tingbox_library", MODE_PRIVATE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "有声书播放", NotificationManager.IMPORTANCE_LOW));
        DataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                .setDefaultRequestProperties(java.util.Collections.singletonMap("Referer", Catalog275.HOST + "/book.html"));
        DataSource.Factory baseFactory = new DefaultDataSource.Factory(this, httpFactory);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(baseFactory))
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true);
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                if(!switching&&reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO&&book!=null){
                    int skip=prefs.getInt("skip"+book.id,0);if(skip>0)player.seekTo(skip*1000L);
                }
                if (!switching && player.isPlaying()) save(true);
                updateNotification();
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                clock.removeCallbacks(checkpoint);
                if (isPlaying) {
                    save(true);
                    clock.postDelayed(checkpoint,4000);
                } else if (heard>=0) save(false);
                updateNotification();
            }
            @Override public void onPositionDiscontinuity(Player.PositionInfo old, Player.PositionInfo now, int reason) {
                if (!switching && heard>=0 && old.mediaItemIndex==now.mediaItemIndex) save(false);
            }
        });
    }

    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_TOGGLE.equals(action) && player != null && count > 0) {
            if (player.isPlaying()) player.pause(); else { if (player.getPlayerError() != null) player.prepare(); player.play(); }
        }
        if (!foreground) {
            startForeground(NOTIFICATION_ID, notification());
            foreground = true;
        } else updateNotification();
        return START_STICKY;
    }

    public void playList(Book selected, List<Track> tracks, int index, long startPosition) {
        String id = selected == null ? Listening.LOCAL : selected.id;
        String title = selected == null ? "本地音频" : selected.title;
        if (tracks.isEmpty()) return;
        ArrayList<MediaItem> items = new ArrayList<>(tracks.size());
        for (Track t : tracks) {
            items.add(new MediaItem.Builder()
                    .setUri(t.sourceUri)
                    .setMediaId(id + ":" + t.number)
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(t.title)
                            .setArtist(title).build())
                    .build());
        }
        if (heard>=0) save(false);
        switching=true;
        heard=-1;
        queue=new ArrayList<>(tracks);
        book=selected;
        albumId = id;
        albumTitle = title;
        count = tracks.size();
        int safeIndex = Math.max(0, Math.min(index, items.size() - 1));
        try { player.setMediaItems(items, safeIndex, startPosition>0?startPosition:prefs.getInt("skip"+id,0)*1000L); }
        finally { switching=false; }
        configure();
        player.prepare();
        player.play();
        updateNotification();
    }

    public Player player() { return player; }
    public String albumId() { return albumId; }
    public String albumTitle() { return albumTitle; }
    public int total() { return count; }
    public void configure(){
        speed=prefs.getFloat("speed"+albumId,prefs.getFloat("speed",1f));
        player.setPlaybackParameters(new PlaybackParameters(speed));
        player.setVolume(prefs.getFloat("vol"+albumId,1f));
        player.setPauseAtEndOfMediaItems(!prefs.getBoolean("next"+albumId,true));
    }
    public float speed() { return speed; }
    public void toggle() { if (player.isPlaying()) player.pause(); else { if (player.getPlayerError() != null) player.prepare(); player.play(); } }
    public void previous() {
        if (count == 0) return;
        int index = Math.max(0, player.getCurrentMediaItemIndex() - 1);
        player.seekTo(index, 0);
        player.play();
    }
    public void next() {
        if (count == 0) return;
        int index = Math.min(count - 1, player.getCurrentMediaItemIndex() + 1);
        player.seekTo(index, 0);
        player.play();
    }
    public float cycleSpeed() {
        float[] speeds = {1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        int found = -1;
        for (int i = 0; i < speeds.length; i++) if (Math.abs(speeds[i] - speed) < .01f) found = i;
        speed = speeds[(found + 1) % speeds.length];
        player.setPlaybackParameters(new PlaybackParameters(speed));
        prefs.edit().putFloat("speed"+albumId,speed).apply();return speed;
    }

    private Notification notification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent launch = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent toggle = new Intent(this, PlaybackService.class).setAction(ACTION_TOGGLE);
        PendingIntent toggleAction = PendingIntent.getService(this, 1, toggle,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        MediaItem item = player == null ? null : player.getCurrentMediaItem();
        CharSequence title = item == null ? "听书盒子" : item.mediaMetadata.title;
        String actionTitle = player != null && player.isPlaying() ? "暂停" : "播放";
        int icon = player != null && player.isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title == null ? "听书盒子" : title)
                .setContentText(albumTitle.isEmpty() ? "准备播放" : albumTitle)
                .setContentIntent(launch)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(player != null && player.isPlaying())
                .addAction(new Notification.Action.Builder(icon, actionTitle, toggleAction).build())
                .build();
    }

    private void updateNotification() {
        if (!foreground || player == null) return;
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .notify(NOTIFICATION_ID, notification());
    }

    @Override public void onDestroy() {
        if (heard>=0) save(false);
        switching=true;
        clock.removeCallbacksAndMessages(null);
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }
}

