package com.tingshubox.app;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.JSONArray;

/** Read a public media element populated by the site's own JS on demand.
 * Never attached to a window, no bridge, simulated interaction or external navigation. */
final class PageAudio {
    private static Context app;
    static void init(Context context){app=context.getApplicationContext();}
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CountDownLatch done=new CountDownLatch(1);
    private final String page;
    private final BookSource site;
    private WebView view;
    private volatile String audio="",failure="",pendingReason="网页未取得音频地址";
    private volatile boolean cancelled;
    private PageAudio(String url){page=url;site=BookSource.fromUrl(page);}
    static String read(String page)throws IOException{
        if(app==null||Looper.myLooper()==Looper.getMainLooper()||BookSource.fromUrl(page)==null)return "";
        PageAudio task=new PageAudio(page);
        task.main.post(task::begin);
        try{
            task.done.await(task.site==BookSource.LIAN?22:10,TimeUnit.SECONDS);
            if(task.site==BookSource.LIAN&&task.audio.isEmpty())
                throw new LianPage.Failure(task.failure.isEmpty()?task.pendingReason:task.failure);
            return task.audio;
        }
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        finally{task.cancelled=true;task.main.post(task::close);}
    }
    static boolean dependency(BookSource s,String url){
        try{
            java.net.URI u=java.net.URI.create(url);
            String host=u.getHost();
            if(host==null||!host.equals(u.getRawAuthority())||!"https".equals(u.getScheme()))return false;
            return host.endsWith("."+s.root)||(s==BookSource.SY&&host.equals("api.aikeu.com"))
                ||(s==BookSource.T29&&host.equals("audio.leting.vip"));
        }catch(IllegalArgumentException e){return false;}
    }
    private void begin(){
        if(cancelled)return;
        try{
            view=new WebView(app);
            SiteBrowser.configure(view,site,false);
            view.getSettings().setBlockNetworkImage(site!=BookSource.LIAN);
            if(site==BookSource.LIAN)view.getSettings().setMediaPlaybackRequiresUserGesture(true);
            view.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                    if(site==BookSource.LIAN&&r.isForMainFrame())return !LianPage.same(page,r.getUrl().toString());
                    return r.isForMainFrame()||!site.accepts(r.getUrl().toString());
                }
                @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                    String url=r.getUrl().toString();
                    if(!cancelled){
                        String dest=r.getRequestHeaders().get("Sec-Fetch-Dest");
                        if(site!=BookSource.LIAN&&("audio".equals(dest)||"video".equals(dest))){
                            String src=SiteTracks.safeMedia(page,url);
                            if(!src.isEmpty()){audio=src;done.countDown();}
                        }
                        if(site.accepts(url)||dependency(site,url))return null;
                    }
                    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                    report(r,SiteBrowser.network(e.getErrorCode()));
                }
                @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){
                    if(site==BookSource.LIAN)report(r,"返回 "+e.getStatusCode());
                }
                private void report(WebResourceRequest r,String reason){
                    String msg=SiteBrowser.failure(site,r,reason);
                    if(r.isForMainFrame()||site==BookSource.LIAN&&(msg.startsWith("音频接口")||msg.startsWith("播放脚本"))){
                        failure=msg;done.countDown();
                    }
                }
                @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){
                    view=null;v.destroy();done.countDown();return true;
                }
            });
            if(site==BookSource.LIAN){
                String album=page.split("[?#]",2)[0].replaceFirst("-[0-9]+/?$","");
                view.loadUrl(page,java.util.Collections.singletonMap("Referer",album));
            }else SiteBrowser.load(view,site,page);
            main.postDelayed(poll,350);
        }catch(RuntimeException e){done.countDown();}
    }
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(cancelled||view==null)return;
            try{
                if(site==BookSource.LIAN){
                    if(!LianPage.same(page,view.getUrl())){main.postDelayed(this,350);return;}
                    view.evaluateJavascript(LianPage.script(page,LianPage.PROBE,1,0,-1,true),raw->{
                        if(cancelled||view==null||!failure.isEmpty())return;
                        try{
                            JSONArray state=new JSONArray(raw);
                            int code=state.optInt(0);
                            pendingReason=LianPage.reason(state);
                            if(code==-5||code==-7||code==-8){failure=pendingReason;done.countDown();return;}
                            if(code==1)audio=LianPage.media(page,state);
                        }catch(Exception ignored){}
                        if(!audio.isEmpty())done.countDown();else main.postDelayed(this,350);
                    });
                    return;
                }
                view.evaluateJavascript("(function(){function src(d){var a=d.querySelectorAll('audio,video,audio source,video source');for(var i=0;i<a.length;i++){var u=a[i].currentSrc||a[i].src||'';if(/^https?:/.test(u))return u}return ''}var u=src(document);if(!u){var f=document.querySelector('iframe#play,iframe#player,iframe[src*=player]');if(f&&f.contentDocument)u=src(f.contentDocument)}return [u]})()",json->{
                    if(cancelled)return;
                    try{
                        String u=new JSONArray(json).optString(0);
                        if(!u.isEmpty())audio=SiteTracks.safeMedia(page,u);
                    }catch(Exception ignored){}
                    if(!audio.isEmpty())done.countDown();else main.postDelayed(this,400);
                });
            }catch(RuntimeException e){done.countDown();}
        }
    };
    private void close(){
        main.removeCallbacks(poll);
        if(view!=null){view.stopLoading();view.destroy();view=null;}
    }
}
