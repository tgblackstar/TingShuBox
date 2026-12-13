package com.tingshubox.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Plays through 275's user-facing "打开听" page rather than the unrelated
 * 搜索码 API. This is an in-app website experience; the native Media3 player
 * remains available for local files and future authorized direct sources.
 */
public final class WebsiteActivity extends Activity {
    private static final String HOME = "https://m.i275.com/";
    private static final String EXTRA_KEYWORD = "keyword";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView browser;
    private TextView note;
    private ProgressBar progress;
    private String pendingKeyword = "";
    private boolean searchSubmitted;
    private boolean destroyed;

    public static void open(Context context, String keyword) {
        Intent intent = new Intent(context, WebsiteActivity.class);
        intent.putExtra(EXTRA_KEYWORD, keyword == null ? "" : keyword.trim());
        context.startActivity(intent);
    }

    private int dp(int n) {
        return Math.round(getResources().getDisplayMetrics().density * n);
    }

    private TextView text(String value, int sp) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(Color.WHITE);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private Button action(String label) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(13);
        button.setTextColor(Color.WHITE);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(0, 145, 121)));
        return button;
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pendingKeyword = getIntent().getStringExtra(EXTRA_KEYWORD);
        if (pendingKeyword == null) pendingKeyword = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        setContentView(root);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.rgb(0, 171, 140));
        bar.setPadding(dp(6), dp(3), dp(6), dp(3));
        Button back = action("←");
        bar.addView(back, new LinearLayout.LayoutParams(dp(54), dp(46)));
        back.setOnClickListener(v -> goBackOrClose());
        TextView title = text("275 听书 · 打开听", 17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));
        Button reload = action("刷新");
        bar.addView(reload, new LinearLayout.LayoutParams(dp(61), dp(46)));
        reload.setOnClickListener(v -> browser.reload());
        Button close = action("关闭");
        bar.addView(close, new LinearLayout.LayoutParams(dp(61), dp(46)));
        close.setOnClickListener(v -> finish());
        root.addView(bar);

        note = text("在275搜索书名，选择演播版本后点「打开听」；不要点「搜索码」", 12);
        note.setTextColor(Color.rgb(42, 64, 64));
        note.setPadding(dp(10), dp(4), dp(10), dp(4));
        root.addView(note, new LinearLayout.LayoutParams(-1, dp(38)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        browser = new WebView(this);
        browser.setBackgroundColor(Color.WHITE);
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptCookie(true);
        browser.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                if (progress != null) {
                    progress.setProgress(value);
                    progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
                }
            }
        });
        browser.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if (!searchSubmitted && (url.startsWith("https://m.i275.com/") || url.startsWith("https://i275.com/"))) {
                    scheduleSearch(0);
                }
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    note.setText("275网页暂时无法打开。检查网络后点击右上角「刷新」。");
                }
            }
        });
        root.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        browser.loadUrl(HOME);
    }

    private void scheduleSearch(int attempt) {
        if (destroyed || browser == null || searchSubmitted || pendingKeyword.isEmpty()) return;
        if (attempt > 14) {
            note.setText("页面已打开。请在网页搜索框手动搜索「" + pendingKeyword + "」，然后点「打开听」。");
            return;
        }
        // The site's search box is rendered by its own JS. Wait until it is present,
        // then fire the same input/change and button click events as a user would.
        handler.postDelayed(() -> {
            if (destroyed || browser == null || searchSubmitted) return;
            String js = "(function(){" +
                    "var field=document.querySelector('input[placeholder*=\"书名\"]')||document.querySelector('input[type=search]');" +
                    "if(!field)return 'WAIT';" +
                    "var value=" + JSONObject.quote(pendingKeyword) + ";" +
                    "var set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;" +
                    "set.call(field,value);" +
                    "field.dispatchEvent(new Event('input',{bubbles:true}));" +
                    "field.dispatchEvent(new Event('change',{bubbles:true}));" +
                    "var buttons=Array.prototype.slice.call(document.querySelectorAll('button,input[type=submit],[role=button],a,div,span'));" +
                    "var matches=buttons.filter(function(b){return ((b.innerText||b.value||b.textContent||'').replace(/\\s/g,'')==='搜索')&&b.getClientRects().length>0;});" +
                    "var btn=matches.length?matches[matches.length-1]:null;" +
                    "if(btn){btn.click();return 'OK';}" +
                    "var form=field.closest('form');" +
                    "if(form){if(form.requestSubmit){form.requestSubmit();}else{form.submit();}return 'OK';}" +
                    "return 'WAIT';" +
                    "})()";
            browser.evaluateJavascript(js, result -> {
                if (destroyed) return;
                if ("\"OK\"".equals(result)) {
                    searchSubmitted = true;
                    note.setText("已在275网页搜索「" + pendingKeyword + "」。找到演播版本后点「打开听」。");
                } else {
                    scheduleSearch(attempt + 1);
                }
            });
        }, attempt == 0 ? 400 : 650);
    }

    private void goBackOrClose() {
        if (browser != null && browser.canGoBack()) browser.goBack();
        else finish();
    }

    @Override public void onBackPressed() { goBackOrClose(); }

    @Override protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (browser != null) {
            browser.stopLoading();
            browser.loadUrl("about:blank");
            browser.destroy();
            browser = null;
        }
        super.onDestroy();
    }
}
