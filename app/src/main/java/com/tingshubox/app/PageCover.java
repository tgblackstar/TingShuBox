package com.tingshubox.app;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import android.view.View;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

/** Last resort for a visible album with no usable image. One render at a time.
 * No navigation, JS bridge, user interaction or media playback. */
final class PageCover {
    static boolean supports(Book b){
        if(b==null||!b.web)return false;
        BookSource s=BookSource.of(b);
        return s==BookSource.LE||s==BookSource.JZ||s==BookSource.SY;
    }
    static boolean allowed(BookSource s,String url){
        return s.accepts(url);
    }
    final Context context;
    final Book b;
    final BookSource site;
    final Handler main=new Handler(Looper.getMainLooper());
    final CountDownLatch done=new CountDownLatch(1);
    private WebView web;
    private volatile boolean closed;
    private volatile String result="";
    PageCover(Context c,Book book){context=c.getApplicationContext();b=book;site=BookSource.of(b);}
    String resolve()throws InterruptedException{
        if(Looper.myLooper()==Looper.getMainLooper())return "";
        main.post(this::start);
        try{done.await(7,TimeUnit.SECONDS);return result;}
        finally{closed=true;main.post(this::close);}
    }
    private void start(){
        if(closed)return;
        try{
            web=new WebView(context);
            WebSettings s=web.getSettings();
            s.setAllowFileAccess(false);s.setAllowContentAccess(false);
            s.setMediaPlaybackRequiresUserGesture(true);
            s.setJavaScriptCanOpenWindowsAutomatically(false);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}
                @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                    String u=r.getUrl().toString();
                    if(!closed&&r.getMethod().equals("GET")&&(allowed(site,u)||!r.isForMainFrame()&&
                            (WebBooks.allowedCover(u)||PageAudio.dependency(site,u))))return null;
                    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                    if(r.isForMainFrame())done.countDown();
                }
                @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                    web=null;v.destroy();done.countDown();return true;
                }
            });
            int w=Math.round(380*context.getResources().getDisplayMetrics().density);
            web.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(w*2,View.MeasureSpec.EXACTLY));
            web.layout(0,0,w,w*2);
            web.loadUrl(b.id.substring(4));
            main.postDelayed(poll,600);
        }catch(RuntimeException ignored){done.countDown();}
    }
    static String script(String title){
        return "(function(title){"+
            "if(document.querySelector('#challenge-form,.cf-turnstile,iframe[src*=captcha]'))return [];"+
            "let best=null,score=0;for(let i of document.images){"+
            "if(i.closest('nav,footer,aside,.recommend,.related,.ad,.logo'))continue;"+
            "let t=(i.alt||i.title||'').trim(), n=(t&&title&&t.includes(title))?5:0;"+
            "if(i.closest('.book-img,.book-cover,.bookpic,.book-info,.book-detail,.cover,.row-a,.album-cover,.book-pic,.poster')||i.matches('img.img,img[itemprop=image]'))n+=3;"+
            "if(n<=score)continue;best=i;score=n;}"+
            "if(!best)return [];best.loading='eager';let u=best.currentSrc||best.src;"+
            "if(!best.complete||Math.min(best.naturalWidth,best.naturalHeight)<48)return [];"+
            "try{let c=document.createElement('canvas'),k=Math.min(1,320/Math.max(best.naturalWidth,best.naturalHeight));"+
            "c.width=best.naturalWidth*k;c.height=best.naturalHeight*k;c.getContext('2d').drawImage(best,0,0,c.width,c.height);"+
            "return [c.toDataURL('image/jpeg',0.86)];}catch(e){return [u]}})("+JSONObject.quote(title)+")";
    }
    final Runnable poll=new Runnable(){
        @Override public void run(){
            if(web==null||closed)return;
            try{
                String url=web.getUrl();
                if(url!=null&&allowed(site,url)&&!OnlineCatalog.challenge(String.valueOf(web.getTitle()))){
                    web.evaluateJavascript(script(b.shortTitle()),json->{
                        if(closed||web==null)return;
                        try{
                            String raw=new JSONArray(json).optString(0);
                            if(!raw.isEmpty()&&raw.length()<350000)
                                result=raw.startsWith("data:image/jpeg;base64,")?raw:CoverLinks.resolve(url,raw);
                        }catch(Exception ignored){}
                        if(!result.isEmpty())done.countDown();else main.postDelayed(this,550);
                    });
                }else main.postDelayed(this,450);
            }catch(RuntimeException ignored){done.countDown();}
        }
    };
    void close(){
        closed=true;done.countDown();main.removeCallbacks(poll);
        if(web!=null){web.stopLoading();web.destroy();web=null;}
    }
}
