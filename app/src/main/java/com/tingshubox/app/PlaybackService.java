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

/** Runs playback as an Android foreground media service. */
public final class PlaybackService extends Service {
    private static final String CHANNEL = "audiobooks_playback";
    private static final int NOTIFICATION_ID = 2750;
    public static final String ACTION_TOGGLE = "com.tingshubox.app.action.TOGGLE";
    public static final String ACTION_START = "com.tingshubox.app.action.START";
    private final IBinder binder = new LocalBinder();
    private ExoPlayer player;
    private WebDeck web;
    boolean webFailed(){return web!=null&&!web.error.isEmpty();}
    String webDetails(){return web==null?"":web.diagnostics;}
    boolean webMode(){return web!=null;}
    boolean running(){return web!=null?web.active():showsPause(player);}
    boolean audible(){return web!=null?web.playing:player.isPlaying();}
    long position(){return web!=null?web.position:player.getCurrentPosition();}
    long duration(){return web!=null?web.duration:player.getDuration();}
    void seek(long ms){if(web!=null)web.seek(ms);else player.seekTo(ms);}
    String webStatus(){
        if(web==null)return "";
        if(!web.error.isEmpty())return web.error;
        if(web.embedded())return web.playing?"网页·Chromium 157":web.active()?"Chromium 157 加载中":"已暂停";
        return web.ended?"已播完":web.playing?(web.recovering()?"网页·Media3":"网页播放"):web.active()?(web.recovering()?"网页·Media3 加载中":"网页加载中"):"已暂停";
    }
    void changeMode(Book target){
        if(count==0||book==null||!book.id.equals(target.id))return;
        boolean play=running()||player.getPlayerError()!=null||web!=null&&!web.error.isEmpty();
        startQueue(book,queue,player.getCurrentMediaItemIndex(),position(),play);
    }
    private void webChanged(){
        clock.removeCallbacks(checkpoint);
        if(web!=null&&web.playing){save(false);clock.postDelayed(checkpoint,4000);}
        updateNotification();
    }
    private void webEnded(){
        save(false);
        if(prefs.getBoolean("next"+albumId,true)&&player.getCurrentMediaItemIndex()+1<count)next();
        else webChanged();
    }
    void retryCompatibility(){
        if(web!=null&&webFailed()&&book!=null&&BookSource.of(book)==BookSource.LIAN)launchWeb(true);
    }
    private void launchWeb(){launchWeb(false);}
    private void launchWeb(boolean compatibility){
        Track track=currentTrack();
        if(track==null)return;
        long start=web.position;
        web.close();web=new WebDeck(this::webChanged,this::webEnded);web.compatibility=compatibility;
        configure();
        web.start(this,resolver,book,track,start);
        updateNotification();
    }
    private void moveWeb(int index){
        save(false);switching=true;web.close();clock.removeCallbacks(checkpoint);heard=-1;
        try{player.seekTo(index,0);}finally{switching=false;}
        web.seek(prefs.getInt("skip"+albumId,0)*1000L);launchWeb();
    }
    private final java.util.concurrent.ExecutorService resolver=java.util.concurrent.Executors.newFixedThreadPool(2);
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
            if (player == null || !audible()) return;
            save(false);
            clock.postDelayed(this, 4000);
        }
    };
    private volatile String albumRef=Catalog275.HOST+"/book.html";
    private volatile java.util.Map<String,Track> routes=java.util.Collections.emptyMap();
    Track currentTrack(){
        int i=player==null?-1:player.getCurrentMediaItemIndex();
        return i>=0&&i<queue.size()?queue.get(i):null;
    }
    public Book currentBook() {
        int i = player.getCurrentMediaItemIndex();
        if (Listening.LOCAL.equals(albumId) && i>=0 && i<queue.size()) return Listening.local(queue.get(i));
        return book;
    }
    public void save(boolean promote) {
        if (switching || player == null) return;
        int i = player.getCurrentMediaItemIndex();
        if (i<0 || i>=queue.size() || (i!=heard && !audible())) return;
        Book b = currentBook();
        if (b==null) return;
        boolean newTrack = i!=heard;
        heard=i;
        Listening.save(prefs,b,queue.get(i),i,position(),duration(),promote || newTrack);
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
        PageAudio.init(this);
        prefs=getSharedPreferences("tingbox_library", MODE_PRIVATE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "有声书播放", NotificationManager.IMPORTANCE_LOW));
        DataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
                .setDefaultRequestProperties(java.util.Collections.singletonMap("Referer", Catalog275.HOST + "/book.html"));
        DataSource.Factory baseFactory = new androidx.media3.datasource.ResolvingDataSource.Factory(
                new DefaultDataSource.Factory(this,()->new AlbumData(httpFactory.createDataSource(),uri->routes.get(uri))), spec -> {
                    String page=spec.uri.toString();
                    if(page.startsWith(Catalog275.HOST+"/api/audio/"))
                        return spec.withAdditionalHeaders(java.util.Collections.singletonMap("Referer",albumRef));
                    if(!WebBooks.episode(page))return spec;
                    String media;
                    try{media=WebBooks.resolve(page);}
                    catch(OnlineCatalog.Verify e){throw new java.io.FileNotFoundException(e.getMessage());}
                    return spec.withUri(android.net.Uri.parse(media))
                            .withAdditionalHeaders(java.util.Collections.singletonMap("Referer",WebBooks.referer(page)));
                });
        player = new ExoPlayer.Builder(this)
                .setUseLazyPreparation(true)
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
            @Override public void onPlayWhenReadyChanged(boolean ready,int reason) {
                if(!switching)updateNotification();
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
            toggle();
        }
        if (!foreground) {
            startForeground(NOTIFICATION_ID, notification());
            foreground = true;
        } else updateNotification();
        return START_STICKY;
    }

    public void playList(Book selected, List<Track> tracks, int index, long startPosition) {
        startQueue(selected,tracks,index,startPosition,true);
    }
    private void startQueue(Book selected,List<Track> tracks,int index,long startPosition,boolean play){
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
        clock.removeCallbacks(checkpoint);
        if(web!=null){web.close();web=null;}
        player.pause();player.stop();
        boolean useWeb=selected!=null&&BookSource.of(selected)!=null&&prefs.getBoolean(WebDeck.key(selected),false);
        heard=-1;
        java.util.Map<String,Track> nextRoutes=new java.util.HashMap<>();
        for(Track t:tracks)if(t.streams.length>0)nextRoutes.put(t.sourceUri,t);
        albumRef=Catalog275.albumUrl(selected,0);
        routes=nextRoutes;
        queue=new ArrayList<>(tracks);
        book=selected;
        albumId = id;
        albumTitle = title;
        count = tracks.size();
        int safeIndex = Math.max(0, Math.min(index, items.size() - 1));
        try {
            long resume=startPosition>0?startPosition:prefs.getInt("skip"+id,0)*1000L;
            if(useWeb){
                // ExoPlayer keeps the queue/index for the UI but is never prepared.
                player.setMediaItems(items,safeIndex,resume);
                web=new WebDeck(this::webChanged,this::webEnded);web.seek(resume);web.close();
            }else if(WebBooks.episode(tracks.get(safeIndex).sourceUri)){
                ArrayList<androidx.media3.exoplayer.source.MediaSource> sources=new ArrayList<>(items.size());
                for(MediaItem item:items)sources.add(new ChapterSource(item,resolver,WebBooks::playbackStream));
                player.setMediaSources(sources,safeIndex,resume);
            }else player.setMediaItems(items,safeIndex,resume);
        }
        finally { switching=false; }
        configure();
        if(play){
            if(web!=null)launchWeb();
            else{player.prepare();player.play();}
        }
        updateNotification();
    }

    public Player player() { return player; }
    public String albumId() { return albumId; }
    public String albumTitle() { return albumTitle; }
    public int total() { return count; }
    public void configure(){
        speed=prefs.getFloat("speed"+albumId,prefs.getFloat("speed",1f));
        if(web!=null){web.settings(speed,prefs.getFloat("vol"+albumId,1f));}
        player.setPlaybackParameters(new PlaybackParameters(speed));
        player.setVolume(prefs.getFloat("vol"+albumId,1f));
        player.setPauseAtEndOfMediaItems(!prefs.getBoolean("next"+albumId,true));
    }
    public float speed() { return speed; }
    static boolean showsPause(Player p){
        return p!=null && p.getPlayerError()==null && p.getPlayWhenReady()
                && (p.getPlaybackState()==Player.STATE_READY || p.getPlaybackState()==Player.STATE_BUFFERING);
    }
    public void toggle() {
        if(player==null||count==0)return;
        if(web!=null){
            if(web.active()){save(false);web.pause();webChanged();}
            else if(web.resume())webChanged();else launchWeb();
            return;
        }
        if(showsPause(player)){player.pause();return;}
        if(player.getPlaybackState()==Player.STATE_ENDED)player.seekTo(0L);
        if(player.getPlaybackState()==Player.STATE_IDLE||player.getPlayerError()!=null)player.prepare();
        player.play();
    }
    public void previous() {
        if (count == 0) return;
        int index = Math.max(0, player.getCurrentMediaItemIndex() - 1);
        if(web!=null){moveWeb(index);return;}
        player.seekTo(index, 0);
        if(player.getPlaybackState()==Player.STATE_IDLE)player.prepare();
        player.play();
    }
    public void next() {
        if (count == 0) return;
        int index = Math.min(count - 1, player.getCurrentMediaItemIndex() + 1);
        if(web!=null){moveWeb(index);return;}
        player.seekTo(index, 0);
        if(player.getPlaybackState()==Player.STATE_IDLE)player.prepare();
        player.play();
    }
    public float cycleSpeed() {
        float[] speeds = {1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        int found = -1;
        for (int i = 0; i < speeds.length; i++) if (Math.abs(speeds[i] - speed) < .01f) found = i;
        speed = speeds[(found + 1) % speeds.length];
        if(web!=null){web.settings(speed,prefs.getFloat("vol"+albumId,1f));}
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
        String actionTitle = running() ? "暂停" : "播放";
        int icon = running() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title == null ? "听书盒子" : title)
                .setContentText(albumTitle.isEmpty() ? "准备播放" : albumTitle)
                .setContentIntent(launch)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setOngoing(player != null && running())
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
        if(web!=null)web.close();
        resolver.shutdownNow();
        super.onDestroy();
    }
}

