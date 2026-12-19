package com.tingshubox.app;

import android.content.Context;
import android.os.SystemClock;
import org.json.*;
import org.mozilla.geckoview.*;
import java.net.URI;

/** A viewless browser tab. It reports the site's own HTML audio clock to the service. */
final class BrowserPlayer implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private final WebDeck deck;
    private final String url,path;
    private GeckoSession session;
    private WebExtension.Port port;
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
        deck.diagnostics="内置 GeckoView · 正在打开章节";
        deck.main.postDelayed(check,1000);
        try{
            EmbeddedBrowser.reader(c).accept(addon->{
                if(closed)return;
                try{
                    session=EmbeddedBrowser.session();
                    session.setNavigationDelegate(new GeckoSession.NavigationDelegate(){
                        @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,LoadRequest request){
                            return same(request.uri)?GeckoResult.allow():GeckoResult.deny();
                        }
                        @Override public GeckoResult<String> onLoadError(GeckoSession s,String uri,WebRequestError e){
                            problem("章节网页加载失败 ("+e.code+")");return null;
                        }
                    });
                    session.setContentDelegate(new GeckoSession.ContentDelegate(){
                        @Override public void onCrash(GeckoSession s){problem("内置网页异常退出");}
                        @Override public void onKill(GeckoSession s){problem("内置网页已被系统关闭");}
                    });
                    session.getWebExtensionController().setMessageDelegate(addon,this,"reader");
                    session.open(EmbeddedBrowser.runtime(c));
                    session.setActive(true);
                    EmbeddedBrowser.load(session,url);
                }catch(RuntimeException|LinkageError e){problem("内置网页启动失败");}
            },e->problem("网页控制组件加载失败"));
        }catch(RuntimeException|LinkageError e){problem("内置浏览器初始化失败");}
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
    @Override public void onConnect(WebExtension.Port p){
        if(closed||p.sender.session!=session||!p.sender.isTopLevel()||!same(p.sender.url)){
            p.disconnect();return;
        }
        if(port!=null&&port!=p)port.disconnect();
        port=p;p.setDelegate(this);send();
    }
    @Override public void onDisconnect(WebExtension.Port p){
        if(port==p){port=null;waiting="网页控制连接";setPlaying(false);}
    }
    private void setPlaying(boolean value){
        if(!closed&&deck.playing!=value){deck.playing=value;deck.changed.run();}
    }
    private void send(){
        if(closed||port==null)return;
        try{
            port.postMessage(new JSONObject().put("path",path).put("seq",++seq)
                .put("paused",paused).put("rate",deck.speed).put("volume",deck.volume)
                .put("seekId",seekId).put("seek",seek));
        }catch(JSONException|RuntimeException e){problem("网页控制命令失败");}
    }
    void settings(){send();}
    void seek(long ms){
        seekId++;seek=ms;last=-1;deadline=SystemClock.elapsedRealtime()+30000;send();
    }
    void pause(){paused=true;last=-1;setPlaying(false);send();}
    void resume(){paused=false;last=-1;deadline=SystemClock.elapsedRealtime()+30000;send();}
    @Override public void onPortMessage(Object value,WebExtension.Port p){
        if(closed||p!=port||!(value instanceof JSONObject))return;
        JSONObject info=(JSONObject)value;
        if(info.optLong("seq",-1)!=seq)return;
        String state=info.optString("state");
        int error=info.optInt("error");
        long pos=info.optLong("pos",-1),len=info.optLong("duration");
        deck.diagnostics="内置 GeckoView · 原站播放器\n就绪 "+info.optInt("ready")+" · 网络 "+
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
        if(port!=null){port.disconnect();port=null;}
        if(session!=null&&session.isOpen()){session.setActive(false);session.close();}
        session=null;
    }
}
