package com.tingshubox.app;

import android.content.Context;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.util.Scanner;
import java.net.URI;

/** A viewless browser tab. It reports the site's own HTML audio clock to the service. */
final class BrowserPlayer {
    private final WebDeck deck;
    private final String url,path;
    private EmbeddedBrowser session;
    private String script;
    private final Runnable poll=this::send;
    private boolean closed,paused;
    private long seek,seekId,seq,last=-1,deadline;
    private String waiting="等待原站播放器";
    BrowserPlayer(WebDeck deck,String url){
        this.deck=deck;this.url=url;
        path=URI.create(url).getPath().replaceFirst("/$","");
        seek=deck.position;
    }
    private boolean same(String value){
        return LianPage.same(url,value)||BuildConfig.DEBUG&&url.startsWith("http://127.0.0.1:")&&url.equals(value);
    }
    void start(Context c){
        deadline=SystemClock.elapsedRealtime()+45000;
        deck.diagnostics="内置 "+EmbeddedBrowser.ENGINE+" · 正在打开章节";
        deck.main.postDelayed(check,1000);
        try(InputStream in=c.getAssets().open("reader/player.js");
            Scanner scanner=new Scanner(in,"UTF-8")){
            script=scanner.useDelimiter("\\A").next();
        }catch(IOException|RuntimeException e){problem("网页控制脚本加载失败");return;}
        EmbeddedBrowser.initialize(c,error->{
            if(closed)return;
            if(error!=null){problem("Chromium 启动失败");return;}
            try{
                session=new EmbeddedBrowser(c,new ChromiumClient(this::same,u->send(),this::problem),true);
                session.mute(paused);
                session.load(url);
                send();
            }catch(RuntimeException|LinkageError e){
                if(BuildConfig.DEBUG)android.util.Log.e("ReaderEngine","Page creation failed",e);
                problem("Chromium 页面创建失败");
            }
        });
    }
    private void problem(String msg){
        if(!closed)deck.main.post(()->{if(!closed)deck.fail(msg);});
    }
    private final Runnable check=new Runnable(){
        @Override public void run(){
            if(closed)return;
            if(!paused&&SystemClock.elapsedRealtime()>deadline){deck.fail(waiting+"超时");return;}
            deck.main.postDelayed(this,1000);
        }
    };
    private void setPlaying(boolean value){
        if(!closed&&deck.playing!=value){deck.playing=value;deck.changed.run();}
    }
    private void send(){
        if(closed||session==null)return;
        deck.main.removeCallbacks(poll);
        final long ticket=++seq;
        try{
            JSONObject command=new JSONObject().put("path",path).put("seq",ticket)
                .put("test",BuildConfig.DEBUG&&url.startsWith("http://127.0.0.1:")?url:"")
                .put("paused",paused).put("rate",deck.speed).put("volume",deck.volume)
                .put("seekId",seekId).put("seek",seek);
            session.evaluate("("+script+")("+command+")",value->{
                if(closed||ticket!=seq)return;
                if(value!=null&&value.startsWith("{")&&value.length()<2048){
                    try{receive(new JSONObject(value));}catch(JSONException ignored){}
                }
                if(!closed&&ticket==seq)deck.main.postDelayed(poll,paused?1200:350);
            });
        }catch(JSONException|RuntimeException e){problem("网页控制命令失败");}
    }
    void settings(){send();}
    void seek(long ms){
        seekId++;seek=ms;last=-1;deadline=SystemClock.elapsedRealtime()+30000;send();
    }
    void pause(){paused=true;if(session!=null)session.mute(true);last=-1;setPlaying(false);send();}
    void resume(){paused=false;if(session!=null)session.mute(false);last=-1;deadline=SystemClock.elapsedRealtime()+30000;send();}
    private void receive(JSONObject info){
        if(info.optLong("seq",-1)!=seq)return;
        String state=info.optString("state");
        int error=info.optInt("error");
        long pos=info.optLong("pos",-1),len=info.optLong("duration");
        deck.diagnostics="内置 "+EmbeddedBrowser.ENGINE+" · 原站播放器\n就绪 "+info.optInt("ready")+" · 网络 "+
            info.optInt("network")+" · 媒体错误 "+error+" · 时长 "+len/1000+" 秒";
        if(paused)return;
        switch(state){
            case "challenge":problem("请在应用内原站完成验证");return;
            case "moved":problem("网页已离开所选集");return;
            case "denied":problem("原站要求手动播放");return;
            case "error":problem(SiteBrowser.media(error));return;
            case "interrupted":deck.pause();return;
            case "end":
                deck.ended=true;deck.position=0;deck.close();deck.complete.run();return;
        }
        if(len>0)deck.duration=len;
        if(info.optBoolean("waiting")||info.optLong("seek",-1)!=seekId)return;
        if(pos>=0)deck.position=pos;
        waiting="loading".equals(state)?"等待原站播放器":"网页音频缓冲";
        if("playing".equals(state)&&last>=0&&pos>last){
            deadline=SystemClock.elapsedRealtime()+25000;setPlaying(true);
        }else if(!"playing".equals(state))setPlaying(false);
        last=pos;
    }
    void close(){
        if(closed)return;
        closed=true;deck.main.removeCallbacks(check);
        deck.main.removeCallbacks(poll);
        if(session!=null)session.close();
        session=null;
    }
}
