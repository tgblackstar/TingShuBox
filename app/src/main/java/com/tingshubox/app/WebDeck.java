package com.tingshubox.app;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

/** One hidden browser per selected track. Only fixed media commands, no Java bridge. */
final class WebDeck {
    final Handler main=new Handler(Looper.getMainLooper());
    final Runnable changed,complete;
    private WebView view;
    private String resourceError="";
    private Future<?> task;
    private boolean closed,paused;
    boolean playing,ended;
    String error="";
    long position,duration;
    float speed,volume;
    private long seek,deadline;
    private int revision;
    WebDeck(Runnable changed,Runnable complete){this.changed=changed;this.complete=complete;}
    static String key(Book b){return "web_play_"+b.id;}
    static String page(Book b,Track t,OnlineCatalog.Fetch fetch)throws IOException{
        BookSource site=BookSource.of(b);
        if(site==null||t.number<=0)throw new IOException();
        if(site==BookSource.BASE&&b.available())return Catalog275.albumUrl(b,t.number);
        String ref=t.sourceUri;
        if(OnlineCatalog.SOUND.matcher(ref).matches()&&site==BookSource.YT)return ref;
        if(!WebBooks.episode(ref)||!site.allowsPage(ref))throw new IOException();
        if(ref.contains("#tsb-file=")){
            String url=SiteTracks.original(ref);
            return SiteTracks.direct(url,fetch,Integer.parseInt(ref.split("#tsb-file=")[1]));
        }
        String url=SiteTracks.isTrack(ref)?SiteTracks.chapter(ref,fetch):ref;
        if(!site.allowsPage(url))throw new IOException();
        return SiteBrowser.mobile(site,url);
    }
    void start(Context context,ExecutorService pool,Book b,Track t,long offset){
        seek=position=Math.max(0,offset);
        duration=t.seconds*1000L;
        BookSource site=BookSource.of(b);
        main.postDelayed(()->fail("网页加载超时"),60000);
        task=pool.submit(()->{
            try{
                String url=page(b,t,u->OnlineCatalog.read(site,u,null));
                boolean direct=t.sourceUri.contains("#tsb-file=")||OnlineCatalog.SOUND.matcher(url).matches();
                main.post(()->open(context,site,b,t,url,direct));
            }catch(Exception e){main.post(()->fail("未找到本集网页"));}
        });
    }
    private void open(Context c,BookSource site,Book b,Track t,String url,boolean direct){
        if(closed)return;
        try{
            view=new WebView(c.getApplicationContext());
            SiteBrowser.configure(view,site,true);
            view.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                    String target=r.getUrl().toString();
                    if(!site.allowsPage(target))return true;
                    if(!r.isForMainFrame())return false;
                    return site!=BookSource.LIAN||!url.equals(SiteBrowser.mobile(site,target));
                }
                @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                    problem(r,SiteBrowser.network(e.getErrorCode()));
                }
                @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse e){
                    problem(r,"返回 "+e.getStatusCode());
                }
                private void problem(WebResourceRequest r,String why){
                    String msg=SiteBrowser.failure(site,r,why);
                    if(r.isForMainFrame())fail(msg);
                    else if(!msg.isEmpty())resourceError=msg;
                }
                @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail d){
                    fail("网页播放器已退出");return true;
                }
            });
            if(direct){
                if(!url.startsWith("https://"))throw new IOException();
                view.loadDataWithBaseURL(b.id.substring(4),"<audio autoplay src=\""+android.text.TextUtils.htmlEncode(url)+"\"></audio>","text/html","UTF-8",null);
            }else SiteBrowser.load(view,site,url);
            deadline=SystemClock.elapsedRealtime()+45000;
            main.postDelayed(this::poll,300);
        }catch(Exception e){fail("网页播放器不可用");}
    }
    static final String SCRIPT="""
        (()=>{
          const sy=location.hostname==='m.shuyinfm.com';
          if(sy&&!window.__tsbListen){
            window.__tsbListen=true;
            const original=HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play=function(...args){
              if(this.tagName==='AUDIO')window.__tsbAudio=this;
              return original.apply(this,args);
            };
          }
          let a=window.__tsbAudio||document.querySelector('audio#player,audio#audio')||document.querySelector('audio');
          if(sy&&(!a||!a.src)&&!window.__tsbClicked){
            const play=document.querySelector('button.w-14.h-14:not(:disabled)');
            if(play&&document.readyState==='complete'&&document.body.innerText.includes('点击播放按钮开始收听')){
              window.__tsbClicked=true;play.click();
            }
          }
          if(!a)for(const f of document.querySelectorAll('iframe#cciframe,iframe#play,iframe#player,iframe[src*=player]')){
            try{a=f.contentDocument.querySelector('audio,video');if(a)break}catch(e){}
          }
          if(!a)a=document.querySelector('video');
          if(!a)return [];
          window.__tsbCurrent=a;
          if(!a.__tsb){
            a.__tsb=true;
            a.addEventListener('ended',e=>{e.stopImmediatePropagation();a.__finished=true},true);
          }
          if(a.__finished||a.ended)return [2];
          if(a.error)return [-1,a.error.code];
          a.playbackRate=rate;a.volume=vol;
          if(a.readyState>=1&&seek>=0)a.currentTime=seek/1000;
          if(!a.paused)a.__started=true;
          if(a.paused&&a.__started)return [3];
          if(a.paused&&(a.src||a.currentSrc)&&!a.__starting){
            a.__starting=true;
            a.play().catch(()=>{}).finally(()=>{a.__starting=false});
          }
          return [!a.paused&&a.readyState>=2?1:0,Math.round(a.currentTime*1000),
              Math.round(a.duration*1000),a.readyState];
        })()
        """;
    void pause(){
        if(!playing||view==null){close();return;}
        paused=true;playing=false;revision++;
        main.removeCallbacksAndMessages(null);
        view.evaluateJavascript("(()=>{const a=window.__tsbCurrent;if(a)a.pause()})()",null);
    }
    boolean resume(){
        if(!paused||closed||view==null)return false;
        paused=false;deadline=SystemClock.elapsedRealtime()+25000;
        view.evaluateJavascript("(()=>{const a=window.__tsbCurrent;if(a)a.__started=false})()",null);
        poll();return true;
    }
    private void poll(){
        if(!active())return;
        if(SystemClock.elapsedRealtime()>deadline){fail(resourceError.isEmpty()?"网页未能播放本集":resourceError);return;}
        int token=revision;
        String script="const rate="+speed+",vol="+volume+",seek="+seek+";";
        view.evaluateJavascript("(()=>{"+script+"return "+SCRIPT+"})()",raw->{
            if(!active())return;
            if(token!=revision)return;
            try{
                JSONArray state=new JSONArray(raw);
                int code=state.optInt(0,0);
                if(code==-1&&resourceError.isEmpty())resourceError=SiteBrowser.media(state.optInt(1,0));
                if(!resourceError.isEmpty()&&!playing)deadline=Math.min(deadline,SystemClock.elapsedRealtime()+5000);
                if(code==3){pause();changed.run();return;}
                if(code==2){ended=true;playing=false;position=0;close();complete.run();return;}
                if(code==1){
                    resourceError="";
                    if(!playing){main.removeCallbacksAndMessages(null);playing=true;changed.run();}
                    deadline=SystemClock.elapsedRealtime()+25000;
                }else if(playing){playing=false;changed.run();}
                if(token==revision&&state.optInt(3,0)>0){
                    seek=-1;position=Math.max(0,state.optLong(1,position));
                    if(state.optLong(2,0)>0)duration=state.optLong(2);
                }
            }catch(Exception ignored){}
            if(!closed)main.postDelayed(this::poll,playing?600:350);
        });
    }
    void seek(long ms){
        revision++;seek=position=Math.max(0,ms);
        if(active()&&view!=null){main.removeCallbacksAndMessages(null);poll();}
    }
    boolean active(){return !closed&&!paused;}
    void fail(String message){
        if(closed)return;
        error=message;close();changed.run();
    }
    void close(){
        if(closed)return;
        closed=true;playing=false;main.removeCallbacksAndMessages(null);
        if(task!=null)task.cancel(true);
        if(view!=null){
            WebView old=view;view=null;
            try{old.stopLoading();old.onPause();}catch(RuntimeException ignored){}
            old.destroy();
        }
    }
}
