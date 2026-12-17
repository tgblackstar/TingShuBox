package com.tingshubox.app;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Visible original page with per-site cookies. No native JavaScript bridge. */
final class SourceWindow extends Dialog {
    private final Activity host;
    private final BookSource site;
    private final WebView web;
    private final TextView tips;
    private final Executor worker;
    private final Consumer<OnlineCatalog.Page> onSync;
    private final String start;
    private boolean challenge,closed,failed;
    private int serial;
    private String issue="",details="";
    private int dp(int n){return Math.round(n*getContext().getResources().getDisplayMetrics().density);}
    private TextView item(String title,Runnable action){
        TextView v=new TextView(getContext());
        v.setText(title);v.setTextSize(14);v.setSingleLine(true);v.setGravity(Gravity.CENTER);
        v.setPadding(dp(10),0,dp(10),0);v.setTextColor(Color.WHITE);v.setMinWidth(dp(44));
        if(action!=null)v.setOnClickListener(w->action.run());
        return v;
    }
    SourceWindow(Activity host,BookSource site,String url,Executor worker,
                 Consumer<OnlineCatalog.Page> sync){
        super(host,android.R.style.Theme_Material_Light_NoActionBar);
        this.host=host;this.site=site;this.start=url;this.worker=worker;this.onSync=sync;
        if(!site.allowsPage(start))throw new IllegalArgumentException();
        LinearLayout root=new LinearLayout(getContext());root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);root.setFitsSystemWindows(true);
        LinearLayout bar=new LinearLayout(getContext());bar.setGravity(Gravity.CENTER_VERTICAL);bar.setBackgroundColor(0xffe45127);
        root.addView(bar,-1,dp(50));
        web=new WebView(getContext());
        bar.addView(item("返回",this::onBackPressed),-2,-1);
        TextView label=item("书源："+site.label,null);
        label.setPadding(0,0,0,0);
        label.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(label,new LinearLayout.LayoutParams(0,-1,1));
        bar.addView(item("首页",()->web.loadUrl(SiteBrowser.mobile(site,site==BookSource.STORY?WebBooks.J+"/":site.home()))),-2,-1);
        if(site==BookSource.TY)bar.addView(item("换线",()->{
            String current=web.getUrl();
            web.loadUrl(current!=null&&current.contains("tingyoufm.com")?site.home():"https://tingyoufm.com/listening");
        }),-2,-1);
        if(sync==null)bar.addView(item("刷新",web::reload),-2,-1);
        else bar.addView(item("同步",()->inspect(true)),-2,-1);
        bar.addView(item("关闭",this::dismiss),-2,-1);
        tips=new TextView(getContext());tips.setTextColor(0xff5c443c);tips.setTextSize(13);
        tips.setBackgroundColor(0xfffff3ed);tips.setPadding(dp(12),dp(7),dp(12),dp(7));
        tips.setText("正在打开 "+site.domain+" …");
        root.addView(tips,-1,-2);
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        SiteBrowser.configure(web,site,false);
        web.getSettings().setBuiltInZoomControls(true);web.getSettings().setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                if(!req.isForMainFrame())return false;
                String target=req.getUrl().toString();
                if(site.allowsPage(target)){
                    if(req.hasGesture()&&SiteBrowser.chapter(site,target)&&!target.equals(SiteBrowser.mobile(site,target))){
                        SiteBrowser.load(view,site,target);return true;
                    }
                    return false;
                }
                note("已阻止跳往站外。点此返回书源首页",()->web.loadUrl(SiteBrowser.mobile(site,site==BookSource.STORY?WebBooks.J+"/":site.home())));
                return true;
            }
            @Override public void onPageStarted(WebView view,String url,Bitmap icon){
                serial++;failed=false;issue="";details="";
                if(!site.allowsPage(url)){view.stopLoading();return;}
                if(site==BookSource.LIAN)view.getSettings().setMediaPlaybackRequiresUserGesture(!SiteBrowser.chapter(site,url));
                note("正在打开 "+android.net.Uri.parse(url).getHost()+" …",null);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){
                problem(r,SiteBrowser.network(e.getErrorCode()));
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse e){
                problem(r,"返回 "+e.getStatusCode());
            }
            @Override public void onPageFinished(WebView view,String url){
                if(closed||failed||!site.allowsPage(url))return;
                CookieManager.getInstance().flush();
                if(issue.isEmpty())note(null,null);
                if(sync!=null)inspect(false);
                if(SiteBrowser.chapter(site,url))
                    watch(serial,url,0);
            }
        });
        setOnDismissListener(d->{
            closed=true;serial++;CookieManager.getInstance().flush();
            web.stopLoading();web.onPause();root.removeView(web);web.destroy();
        });
    }
    private void problem(WebResourceRequest r,String reason){
        if(closed)return;
        String msg=SiteBrowser.failure(site,r,reason);
        if(msg.isEmpty())return;
        if(r.isForMainFrame())failed=true;
        issue=msg;
        String page=web.getUrl();
        if(site==BookSource.LIAN&&LianPage.chapter(page))diagnostic(page,msg);
        else note(msg+"，点此重试",web::reload);
    }
    private void diagnostic(String url,String reason){
        note(reason+" · 点此查看诊断或重试",()->{
            if(closed||!url.equals(web.getUrl()))return;
            new AlertDialog.Builder(host).setTitle("恋听网 · 原站播放器")
                .setMessage(reason+"\n"+details+"\n"+LianPage.version())
                .setPositiveButton("重试",(d,i)->{if(!closed)SiteBrowser.load(web,site,url);})
                .setNeutralButton("Chrome 对照",(d,i)->{dismiss();LianPage.compare(host,url);})
                .setNegativeButton("关闭",null).show();
        });
    }
    private void watch(int token,String url,int round){
        web.postDelayed(()->{
            if(stale(token,url))return;
            web.evaluateJavascript(LianPage.script(url,LianPage.VISIBLE,1,1,-1,issue.isEmpty()),value->{
                if(stale(token,url))return;
                try{
                    JSONArray state=new JSONArray(value);
                    details=LianPage.detail(state);
                    int code=state.optInt(0);
                    if(code==1){
                        if(!issue.isEmpty()||round>=6){issue="";note(null,null);}
                        if(round<20)watch(token,url,round+1);
                        return;
                    }
                    if(code==-5)note("请在原站完成验证后重试",null);
                    else if(!challenge&&(round>=6||code==-7)&&issue.isEmpty())
                        diagnostic(url,LianPage.reason(state));
                }catch(JSONException ignored){}
                if(round<22)watch(token,url,round+1);
            });
        },round==0?350:1500);
    }
    private void note(String text,Runnable click){
        tips.setVisibility(text==null?View.GONE:View.VISIBLE);tips.setText(text);
        tips.setOnClickListener(click==null?null:v->click.run());
    }
    void launch(){
        show();getWindow().setLayout(-1,-1);
        SiteBrowser.load(web,site,start);
    }
    private boolean stale(int token,String url){return closed||failed||!isShowing()||token!=serial||!url.equals(web.getUrl());}
    private void inspect(boolean explicit){
        if(closed)return;
        String url=web.getUrl();if(!site.allowsPage(url))return;
        int token=serial;
        web.evaluateJavascript("(function(){var d=document.body.cloneNode(true);d.querySelectorAll('script,style,input,textarea,iframe,noscript').forEach(function(x){x.remove()});return [document.title,d.innerHTML.slice(0,1500000)]})()",json->{
            if(stale(token,url))return;
            worker.execute(()->{
                OnlineCatalog.Page parsed=new OnlineCatalog.Page();
                try{
                    JSONArray data=new JSONArray(json);
                    parsed=OnlineCatalog.parse(site,url,"<title>"+org.jsoup.nodes.Entities.escape(data.getString(0))+"</title>"+data.getString(1));
                }catch(Exception ignored){}
                OnlineCatalog.Page page=parsed;
                web.post(()->{
                    if(stale(token,url))return;
                    if(page.verify){
                        challenge=true;
                        note("请在下方完成原站验证，完成后可点同步",null);
                        return;
                    }
                    if(explicit||challenge&&!page.books.isEmpty()){
                        CookieManager.getInstance().flush();
                        dismiss();onSync.accept(page);return;
                    }
                    if(SiteBrowser.chapter(site,url))return;
                    if(!page.books.isEmpty())note("同步 "+page.books.size()+" 本到搜索结果",()->inspect(true));
                    else if(issue.isEmpty())note(null,null);
                });
            });
        });
    }
    @Override public void onBackPressed(){if(web.canGoBack())web.goBack();else dismiss();}
}
