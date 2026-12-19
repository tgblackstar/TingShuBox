package com.tingshubox.app;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;

/** One hidden browser per selected track. Only fixed media commands, no Java bridge. */
final class WebDeck {
    final Handler main=new Handler(Looper.getMainLooper());
    final Runnable changed,complete;
    private WebView view;
    private BrowserPlayer browser;
    boolean compatibility;
    boolean embedded(){return browser!=null;}
    void startBrowser(Context c,String url){
        main.removeCallbacksAndMessages(null);
        browser=new BrowserPlayer(this,url);
        browser.start(c.getApplicationContext());
    }
    String diagnostics="";
    private String chapter="",waitReason="网页未能播放本集";
    private ExoPlayer decoder;
    private Context context;
    private ExecutorService worker;
    private long badSince,progressAt,lastTime=-1;
    private String cronetError="";
    private boolean decoded;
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
        this.context=context.getApplicationContext();
        this.worker=pool;
        seek=position=Math.max(0,offset);
        duration=t.seconds*1000L;
        BookSource site=BookSource.of(b);
        main.postDelayed(()->fail("网页加载超时"),60000);
        task=pool.submit(()->{
            try{
                String url=page(b,t,u->OnlineCatalog.read(site,u,null));
                boolean direct=t.sourceUri.contains("#tsb-file=")||OnlineCatalog.SOUND.matcher(url).matches();
                main.post(()->open(context,site,b.id,url,direct));
            }catch(Exception e){main.post(()->fail("未找到本集网页"));}
        });
    }
    private void open(Context c,BookSource site,String bookId,String url,boolean direct){
        if(closed)return;
        try{
            if(site==BookSource.LIAN){
                if(!LianPage.chapter(url)){fail("章节地址无效");return;}
                chapter=url;
                if(!compatibility){startBrowser(c,url);return;}
            }
            view=new WebView(c.getApplicationContext());
            final WebView current=view;
            SiteBrowser.configure(view,site,true);
            view.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                    String target=r.getUrl().toString();
                    if(site==BookSource.LIAN&&r.isForMainFrame())return !LianPage.same(url,target);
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
                    if(closed||view!=current)return;
                    String msg=SiteBrowser.failure(site,r,why);
                    if(r.isForMainFrame())fail(msg);
                    else if(!msg.isEmpty())resourceError=msg;
                }
                @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail d){
                    if(w==view){view=null;w.destroy();fail("网页播放器已退出");}return true;
                }
            });
            if(direct){
                if(!url.startsWith("https://"))throw new IOException();
                view.loadDataWithBaseURL(bookId.substring(4),"<audio autoplay src=\""+android.text.TextUtils.htmlEncode(url)+"\"></audio>","text/html","UTF-8",null);
            }else{
                SiteBrowser.load(view,site,url,site==BookSource.LIAN&&cronetError.isEmpty());
            }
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
    boolean recovering(){return decoder!=null;}
    void settings(float rate,float vol){
        speed=rate;volume=vol;
        if(browser!=null)browser.settings();
        if(decoder!=null){decoder.setPlaybackSpeed(rate);decoder.setVolume(vol);}
    }
    // Use the exact URL from the selected hidden chapter.
    // Release that WebView first. This single-track decoder never replaces the user's queue.
    private void stream(String url){
        String agent=view.getSettings().getUserAgentString();
        revision++;main.removeCallbacksAndMessages(null);
        destroyView();
        playing=false;
        diagnostics+="\n音频请求 · Cronet";
        try{
            decoder=new ExoPlayer.Builder(context).build();
            final ExoPlayer selected=decoder;
            decoder.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),true);
            settings(speed,volume);
            decoder.addListener(new Player.Listener(){
                @Override public void onPlayerError(PlaybackException e){
                    main.post(()->{if(selected==decoder)decoderFailure(PlaybackIssue.describe(e));});
                }
                @Override public void onPlaybackStateChanged(int state){
                    if(state==Player.STATE_ENDED)main.post(()->{
                        if(closed||selected!=decoder)return;
                        ended=true;position=0;close();complete.run();
                    });
                }
                @Override public void onIsPlayingChanged(boolean now){
                    if(closed||selected!=decoder)return;
                    if(now)decoded=true;
                    playing=now;changed.run();
                }
                @Override public void onPlayWhenReadyChanged(boolean ready,int reason){
                    if(selected==decoder&&!ready&&!closed&&!paused&&reason==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS){
                        paused=true;playing=false;changed.run();
                    }
                }
            });
            MediaItem item=MediaItem.fromUri(chapter);
            decoder.setMediaSource(new ChapterSource(item,worker,ignored->new SiteTracks.Stream(url,chapter),
                    new CronetAudio(context,chapter,agent)),position);
            decoder.prepare();decoder.play();changed.run();
            progressAt=SystemClock.elapsedRealtime();
            main.post(sampleDecoder);
        }catch(RuntimeException e){decoderFailure("解码器启动失败");}
    }
    // A chapter that played in the old WebView can still use it if Cronet cannot start.
    private void decoderFailure(String reason){
        if(closed)return;
        if(decoded||paused||!cronetError.isEmpty()||reason.contains("受限")||reason.contains("验证")
                ||reason.contains("请求过多")||reason.contains("音频失效")){
            fail("网页音频 · "+reason);return;
        }
        cronetError=reason;
        revision++;main.removeCallbacksAndMessages(null);
        ExoPlayer old=decoder;decoder=null;
        if(old!=null)old.release();
        resourceError="";playing=false;lastTime=-1;seek=position;
        waitReason="网页未能播放本集";
        diagnostics="Cronet · "+reason+"\n已尝试隐藏网页";
        open(context,BookSource.LIAN,"",chapter,false);
        changed.run();
    }
    private final Runnable sampleDecoder=new Runnable(){
        public void run(){
            if(decoder==null||closed||paused)return;
            long now=SystemClock.elapsedRealtime(),ms=decoder.getCurrentPosition();
            if(ms!=position)progressAt=now;
            if(now-progressAt>30000){decoderFailure("音频缓冲超时");return;}
            position=Math.max(0,ms);
            if(decoder.getDuration()>0)duration=decoder.getDuration();
            main.postDelayed(this,500);
        }
    };
    private void pollLian(int token){
        if(!LianPage.same(chapter,view.getUrl())){
            waitReason="未到达所选章节";
            main.postDelayed(this::poll,350);return;
        }
        int mode=cronetError.isEmpty()?LianPage.CRONET:LianPage.HIDDEN;
        view.evaluateJavascript(LianPage.script(chapter,mode,speed,volume,seek,resourceError.isEmpty()),raw->{
            if(!active()||token!=revision||view==null)return;
            if(!LianPage.same(chapter,view.getUrl())){fail("页面已离开所选章节");return;}
            long now=SystemClock.elapsedRealtime();
            try{
                JSONArray s=new JSONArray(raw);
                int code=s.optInt(0);
                diagnostics=(cronetError.isEmpty()?"":"Cronet · "+cronetError+"\n隐藏网页重试\n")+LianPage.detail(s);
                waitReason=LianPage.reason(s);
                if(code==4&&mode==LianPage.CRONET){
                    String src=LianPage.media(chapter,s);
                    if(!src.isEmpty()&&!resourceError.contains("返回 ")){stream(src);return;}
                    if(resourceError.contains("返回 ")){fail(resourceError);return;}
                    waitReason="等待有效音频地址";
                }
                if(code==2){ended=true;position=0;close();complete.run();return;}
                if(code==3){pause();changed.run();return;}
                if(code==-4&&mode==LianPage.CRONET){
                    decoderFailure("网页音频需要原播放器");return;
                }
                if(code==-5||code==-7||code==-4){fail(LianPage.reason(s));return;}
                if(code==-1){
                    if(badSince==0)badSince=now;
                    if(now-badSince>=3500){
                        fail(resourceError.isEmpty()?LianPage.reason(s):resourceError);return;
                    }
                }else badSince=0;
                if((code==0||code==1)&&s.optInt(3)>0){
                    seek=-1;position=Math.max(0,s.optLong(1,position));
                    if(s.optLong(2)>0)duration=s.optLong(2);
                }
                if(code==1&&lastTime>=0&&position>lastTime){
                    resourceError="";deadline=now+25000;
                    if(!playing){main.removeCallbacksAndMessages(null);playing=true;changed.run();}
                }else if(code!=1&&playing){playing=false;changed.run();}
                lastTime=code==1?position:-1;
                if(now>=deadline-500&&code!=1){
                    fail(resourceError.isEmpty()?LianPage.reason(s):resourceError);return;
                }
                if(!resourceError.isEmpty()&&!playing)deadline=Math.min(deadline,now+12000);
            }catch(JSONException ignored){diagnostics="等待网页播放器响应";}
            if(active()&&token==revision)main.postDelayed(this::poll,playing?600:350);
        });
    }
    void pause(){
        if(browser!=null&&!closed){paused=true;browser.pause();return;}
        if(decoder!=null){
            paused=true;playing=false;main.removeCallbacks(sampleDecoder);
            position=decoder.getCurrentPosition();decoder.pause();return;
        }
        if(!playing||view==null){close();return;}
        paused=true;playing=false;revision++;
        main.removeCallbacksAndMessages(null);
        view.evaluateJavascript("(()=>{const a=window.__tsbCurrent;if(a)a.pause()})()",null);
    }
    boolean resume(){
        if(paused&&!closed&&browser!=null){paused=false;browser.resume();return true;}
        if(paused&&!closed&&decoder!=null){
            paused=false;progressAt=SystemClock.elapsedRealtime();decoder.play();
            main.removeCallbacks(sampleDecoder);main.post(sampleDecoder);return true;
        }
        if(!paused||closed||view==null)return false;
        paused=false;deadline=SystemClock.elapsedRealtime()+25000;
        view.evaluateJavascript("(()=>{const a=window.__tsbCurrent;if(a)a.__started=false})()",null);
        poll();return true;
    }
    private void poll(){
        if(!active()||view==null)return;
        if(SystemClock.elapsedRealtime()>deadline){fail(resourceError.isEmpty()?waitReason:resourceError);return;}
        int token=revision;
        if(!chapter.isEmpty()){pollLian(token);return;}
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
        if(browser!=null){browser.seek(position);return;}
        lastTime=-1;
        if(decoder!=null){decoder.seekTo(position);progressAt=SystemClock.elapsedRealtime();return;}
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
        if(browser!=null){browser.close();browser=null;}
        if(decoder!=null){decoder.release();decoder=null;}
        destroyView();
    }
    private void destroyView(){
        if(view!=null){
            WebView old=view;view=null;
            try{old.stopLoading();old.onPause();}catch(RuntimeException ignored){}
            old.destroy();
        }
    }
}
