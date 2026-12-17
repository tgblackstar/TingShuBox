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
    private volatile String audio="";
    private volatile boolean cancelled;
    private PageAudio(String url){page=url;site=BookSource.fromUrl(page);}
    static String read(String page)throws IOException{
        if(app==null||Looper.myLooper()==Looper.getMainLooper()||BookSource.fromUrl(page)==null)return "";
        PageAudio task=new PageAudio(page);
        task.main.post(task::begin);
        try{task.done.await(10,TimeUnit.SECONDS);return task.audio;}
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
            view.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                    return r.isForMainFrame()||!site.accepts(r.getUrl().toString());
                }
                @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                    String url=r.getUrl().toString();
                    if(!cancelled){
                        String dest=r.getRequestHeaders().get("Sec-Fetch-Dest");
                        if("audio".equals(dest)||"video".equals(dest)){
                            String src=SiteTracks.safeMedia(page,url);
                            if(!src.isEmpty()){audio=src;done.countDown();}
                        }
                        if(site.accepts(url)||dependency(site,url))return null;
                    }
                    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                    if(r.isForMainFrame())done.countDown();
                }
                @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){
                    view=null;v.destroy();done.countDown();return true;
                }
            });
            SiteBrowser.load(view,site,page);
            main.postDelayed(poll,350);
        }catch(RuntimeException e){done.countDown();}
    }
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(cancelled||view==null)return;
            try{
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
