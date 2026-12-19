package com.tingshubox.app;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.FrameLayout;
import com.alohamobile.bromium.BromiumInitializer;
import org.chromium.android_webview.*;
import org.chromium.base.Callback;
import java.util.*;
import java.util.function.Consumer;

/** The APK's own Chromium instance. This surface never creates android.webkit.WebView. */
final class EmbeddedBrowser extends FrameLayout {
    static final String ENGINE="Chromium 157";
    private static final List<Consumer<Throwable>> queue=new ArrayList<>();
    private static boolean starting,ready;
    private static Throwable failure;
    private AwContents page;
    private AwViewMethods events;
    private boolean closed;

    static void initialize(Context context, Consumer<Throwable> result){
        if(ready||failure!=null){result.accept(failure);return;}
        queue.add(result);
        if(starting)return;
        starting=true;
        try{
            BromiumInitializer.initializeAllAsync(context.getApplicationContext(),
                R.array.chromium_key_systems,new BromiumInitializer.Listener(){
                    @Override public void onReady(){finish(null);}
                    @Override public void onFailure(Throwable e){finish(e);}
                });
        }catch(RuntimeException|LinkageError e){finish(e);}
    }
    private static void finish(Throwable error){
        if(ready||failure!=null)return;
        failure=error;ready=error==null;
        if(BuildConfig.DEBUG&&error!=null)android.util.Log.e("ReaderEngine","Startup failed",error);
        List<Consumer<Throwable>> listeners=new ArrayList<>(queue);
        queue.clear();
        for(Consumer<Throwable> listener:listeners)listener.accept(error);
    }
    EmbeddedBrowser(Context context,ChromiumClient client,boolean hidden){
        super(context);
        setFocusable(true);setFocusableInTouchMode(true);
        // Use Android's public software canvas, including when hosted by a hardware window.
        setLayerType(LAYER_TYPE_SOFTWARE,null);
        page=new AwContents(AwBrowserContext.getDefault(),this,context,new Access(),
            (canvas,handle)->{},ignored->client);
        events=page.getViewMethods();
        events.setLayerType(LAYER_TYPE_SOFTWARE,null);
        AwSettings s=page.getSettings();
        s.setAllowContentAccess(false);s.setAllowFileAccess(false);s.setGeolocationEnabled(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(true);
        s.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(!hidden);
        if(hidden){
            int w=Math.max(320,getResources().getDisplayMetrics().widthPixels);
            int h=Math.max(480,getResources().getDisplayMetrics().heightPixels);
            measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
            layout(0,0,w,h);
        }
    }
    void load(String url){
        if(closed)return;
        if(LianPage.chapter(url)){
            String ref=url.split("[?#]",2)[0].replaceFirst("-[0-9]+/?$","");
            page.loadUrl(url,Collections.singletonMap("Referer",ref));
        }else page.loadUrl(url);
    }
    void evaluate(String script,Callback<String> result){if(!closed)page.evaluateJavaScript(script,result);}
    void mute(boolean value){if(!closed)page.setAudioMuted(value);}
    void reload(){if(!closed)page.reload();}
    boolean back(){if(closed||!page.canGoBack())return false;page.goBack();return true;}
    void close(){
        if(closed)return;
        closed=true;
        if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);
        events=null;
        page.setAudioMuted(true);page.stopLoading();page.destroy();
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(events!=null)events.onAttachedToWindow();}
    @Override protected void onDetachedFromWindow(){if(events!=null)events.onDetachedFromWindow();super.onDetachedFromWindow();}
    @Override protected void onMeasure(int w,int h){if(events!=null)events.onMeasure(w,h);else super.onMeasure(w,h);}
    @Override protected void onDraw(Canvas canvas){if(events!=null)events.onDraw(canvas);}
    @Override public boolean onTouchEvent(MotionEvent e){return events!=null&&events.onTouchEvent(e);}
    @Override public boolean onGenericMotionEvent(MotionEvent e){return events!=null&&events.onGenericMotionEvent(e);}
    @Override public boolean dispatchKeyEvent(KeyEvent e){return events!=null?events.dispatchKeyEvent(e):super.dispatchKeyEvent(e);}
    @Override public InputConnection onCreateInputConnection(EditorInfo info){return events!=null?events.onCreateInputConnection(info):null;}
    @Override public boolean onCheckIsTextEditor(){return events!=null&&events.onCheckIsTextEditor();}
    @Override public void computeScroll(){if(events!=null)events.computeScroll();}
    @Override protected void onScrollChanged(int x,int y,int a,int b){
        super.onScrollChanged(x,y,a,b);if(events!=null)events.onContainerViewScrollChanged(x,y,a,b);
    }
    @Override protected void onOverScrolled(int x,int y,boolean a,boolean b){
        if(events!=null)events.onContainerViewOverScrolled(x,y,a,b);else super.onOverScrolled(x,y,a,b);
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);if(events!=null)events.onSizeChanged(w,h,ow,oh);
    }
    @Override protected void onVisibilityChanged(View v,int value){
        super.onVisibilityChanged(v,value);if(events!=null)events.onVisibilityChanged(v,value);
    }
    @Override protected void onWindowVisibilityChanged(int value){
        super.onWindowVisibilityChanged(value);if(events!=null)events.onWindowVisibilityChanged(value);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);if(events!=null)events.onWindowFocusChanged(focus);
    }
    @Override protected void onFocusChanged(boolean focus,int dir,Rect rect){
        super.onFocusChanged(focus,dir,rect);if(events!=null)events.onFocusChanged(focus,dir,rect);
    }
    @Override protected void onConfigurationChanged(Configuration conf){
        if(events!=null)events.onConfigurationChanged(conf);else super.onConfigurationChanged(conf);
    }
    private final class Access implements AwContents.InternalAccessDelegate {
        public boolean super_onKeyUp(int code,KeyEvent e){return EmbeddedBrowser.super.onKeyUp(code,e);}
        public boolean super_dispatchKeyEvent(KeyEvent e){return EmbeddedBrowser.super.dispatchKeyEvent(e);}
        public boolean super_onGenericMotionEvent(MotionEvent e){return EmbeddedBrowser.super.onGenericMotionEvent(e);}
        public void onScrollChanged(int x,int y,int a,int b){EmbeddedBrowser.super.onScrollChanged(x,y,a,b);}
        public void overScrollBy(int x,int y,int sx,int sy,int rx,int ry,int mx,int my,boolean touch){
            EmbeddedBrowser.super.overScrollBy(x,y,sx,sy,rx,ry,mx,my,touch);
        }
        public void super_scrollTo(int x,int y){EmbeddedBrowser.super.scrollTo(x,y);}
        public void setMeasuredDimension(int w,int h){EmbeddedBrowser.this.setMeasuredDimension(w,h);}
        public int super_getScrollBarStyle(){return getScrollBarStyle();}
        public void super_startActivityForResult(Intent intent,int request){}
        public void super_onConfigurationChanged(Configuration conf){EmbeddedBrowser.super.onConfigurationChanged(conf);}
    }
}
