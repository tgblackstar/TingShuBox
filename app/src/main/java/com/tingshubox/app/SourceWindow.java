package com.tingshubox.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.net.URI;
import java.util.function.Consumer;
import org.mozilla.geckoview.*;

/** Visible on explicit request only. No external browser intents. */
final class SourceWindow extends Dialog {
    final BookSource site;
    final String start;
    private final Consumer<String> sync;
    private final LinearLayout root;
    private final TextView notice;
    private GeckoSession tab;
    private GeckoView surface;
    private WebView web;
    private boolean canBack,closed;
    private String current;
    static String target(BookSource site,String raw){
        if(site==null||raw==null||raw.length()>8192)return "";
        String url=raw.split("#",2)[0];
        try{
            URI u=URI.create(url);
            String host=u.getHost();
            if(host==null||!host.equals(u.getRawAuthority())||u.getPath()==null)return "";
            if(site==BookSource.BASE){
                if(!url.equals(site.home())&&!url.startsWith(Catalog275.HOST+"/book.html?"))return "";
            }else if(site==BookSource.STORY){
                if(!url.equals(site.home())&&!site.allowsPage(url))return "";
            }else if(!site.allowsPage(url))return "";
            if(u.getPath().matches("(?i).*[.](mp3|m3u8|m4a|aac|ogg|opus|flac|wav|webm|mp4|ts)$"))return "";
            if(site==BookSource.LIAN){
                if("/glink".equals(u.getPath()))return "";
                if(LianPage.chapter(url))return "https://m.ting55.com"+u.getRawPath();
            }
            return SiteBrowser.mobile(site,url);
        }catch(IllegalArgumentException e){return "";}
    }
    SourceWindow(Activity host,BookSource site,String url,Consumer<String> sync){
        super(host,android.R.style.Theme_Material_Light_NoActionBar);
        this.site=site;this.sync=sync;current=start=target(site,url);
        if(start.isEmpty())throw new IllegalArgumentException();
        root=new LinearLayout(getContext());root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);root.setFitsSystemWindows(true);
        LinearLayout bar=new LinearLayout(getContext());bar.setBackgroundColor(0xffe45127);
        root.addView(bar,-1,dp(50));
        button(bar,"返回",this::onBackPressed);
        button(bar,site.label,()->load(start));
        button(bar,"首页",()->load(site.home()));
        if(site==BookSource.TY)button(bar,"换线",()->load(current.contains("tingyoufm.com")?site.home():"https://tingyoufm.com/listening"));
        if(sync!=null)button(bar,"同步",()->{
            String u=target(site,current);
            if(!u.isEmpty()){dismiss();sync.accept(u);}
        });
        button(bar,"刷新",()->{if(tab!=null)tab.reload();else if(web!=null)web.reload();});
        button(bar,"关闭",this::dismiss);
        notice=new TextView(getContext());notice.setPadding(dp(10),dp(6),dp(10),dp(6));
        notice.setTextColor(0xff5c443c);root.addView(notice,-1,-2);
        setContentView(root);
        setOnDismissListener(d->release());
    }
    private int dp(int n){return Math.round(n*getContext().getResources().getDisplayMetrics().density);}
    private void button(LinearLayout bar,String label,Runnable click){
        TextView v=new TextView(getContext());v.setText(label);v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);v.setTextColor(Color.WHITE);v.setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        v.setOnClickListener(w->click.run());bar.addView(v,new LinearLayout.LayoutParams(0,-1,label.equals(site.label)?1.65f:1f));
    }
    private void note(String s){
        notice.setText(s);notice.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);
    }
    void launch(){
        show();getWindow().setLayout(-1,-1);note("正在打开 "+site.label+"…");
        root.post(()->{
            if(!isShowing()||closed)return;
            try{
                if(site==BookSource.LIAN)openGecko();else openSystem();
                load(start);
            }catch(RuntimeException|LinkageError e){note("内置浏览器启动失败，请关闭后重试");}
        });
    }
    private void openGecko(){
        GeckoRuntime runtime=EmbeddedBrowser.runtime(getContext());
        surface=new GeckoView(getContext());tab=EmbeddedBrowser.session();
        tab.setNavigationDelegate(new GeckoSession.NavigationDelegate(){
            @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,LoadRequest r){
                if(!target(site,r.uri).isEmpty())return GeckoResult.allow();
                note("已阻止站外跳转");return GeckoResult.deny();
            }
            @Override public void onLocationChange(GeckoSession s,String url,
                    java.util.List<GeckoSession.PermissionDelegate.ContentPermission> perms,Boolean gesture){
                if(!target(site,url).isEmpty()){current=url;note("");}
            }
            @Override public void onCanGoBack(GeckoSession s,boolean value){canBack=value;}
            @Override public GeckoResult<String> onLoadError(GeckoSession s,String uri,WebRequestError e){
                note("原站加载失败 ("+e.code+")，请点刷新");return null;
            }
        });
        tab.open(runtime);surface.setSession(tab);root.addView(surface,-1,0);
        ((LinearLayout.LayoutParams)surface.getLayoutParams()).weight=1;
    }
    private void openSystem(){
        web=new WebView(getContext());SiteBrowser.configure(web,site,false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                return r.isForMainFrame()&&target(site,r.getUrl().toString()).isEmpty();
            }
            @Override public void onPageFinished(WebView v,String url){
                if(!target(site,url).isEmpty()){current=url;note("");CookieManager.getInstance().flush();}
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame())note("原站"+SiteBrowser.network(e.getErrorCode()));
            }
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void load(String url){
        String dest=target(site,url);if(dest.isEmpty())return;
        if(tab!=null)EmbeddedBrowser.load(tab,dest);else if(web!=null)SiteBrowser.load(web,site,dest);
    }
    private void release(){
        if(closed)return;closed=true;
        if(surface!=null)surface.releaseSession();
        if(tab!=null&&tab.isOpen())tab.close();
        if(web!=null){root.removeView(web);web.stopLoading();web.destroy();}
    }
    @Override public void onBackPressed(){
        if(tab!=null&&canBack)tab.goBack();else if(web!=null&&web.canGoBack())web.goBack();else dismiss();
    }
}
