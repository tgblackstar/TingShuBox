package com.tingshubox.app;

import android.graphics.*;
import android.net.http.SslError;
import android.os.Message;
import android.view.*;
import java.security.Principal;
import java.util.function.*;
import org.chromium.android_webview.*;
import org.chromium.android_webview.permission.AwPermissionRequest;
import org.chromium.android_webview.safe_browsing.AwSafeBrowsingResponse;
import org.chromium.components.embedder_support.util.WebResourceResponseInfo;
import org.chromium.base.Callback;
import com.alohamobile.bromium.SubtitleTrack;

/** Keep top-level navigation inside the selected source, without an external intent handler. */
final class ChromiumClient extends AwContentsClient {
    private final Predicate<String> accepts;
    private final Consumer<String> location,fail;
    ChromiumClient(Predicate<String> accepts,Consumer<String> location,Consumer<String> fail){
        this.accepts=accepts;this.location=location;this.fail=fail;
    }
    @Override public boolean hasWebViewClient(){return true;}
    @Override public boolean shouldOverrideUrlLoading(AwWebResourceRequest r){
        return r.isOutermostMainFrame()&&!accepts.test(r.getUrl());
    }
    @Override public void onPageStarted(String url){}
    @Override public void onPageFinished(String url){if(accepts.test(url))location.accept(url);}
    @Override public void onPageCommitVisible(String url){if(accepts.test(url))location.accept(url);}
    @Override public void doUpdateVisitedHistory(String url,boolean reload){if(accepts.test(url))location.accept(url);}
    @Override public void onReceivedError(AwWebResourceRequest r,AwWebResourceError e){
        if(r.isOutermostMainFrame()&&e.getNetError()!=-3)fail.accept("网页加载失败 ("+e.getNetError()+")");
    }
    @Override public void onReceivedHttpError(AwWebResourceRequest r,WebResourceResponseInfo info){
        if(r.isOutermostMainFrame())fail.accept("原站返回 HTTP "+info.getStatusCode());
    }
    @Override public void onReceivedSslError(Callback<Boolean> cb,SslError error){cb.onResult(false);}
    @Override public void onReceivedHttpAuthRequest(AwHttpAuthHandler handler,String host,String realm){handler.cancel();}
    @Override public void onReceivedClientCertRequest(AwContentsClientBridge.ClientCertificateRequestCallback cb,
        String[] types,Principal[] issuers,String host,int port){cb.cancel();}
    @Override public void onPermissionRequest(AwPermissionRequest request){request.deny();}
    @Override public void onPermissionRequestCanceled(AwPermissionRequest request){}
    @Override public void onGeolocationPermissionsShowPrompt(String origin,AwGeolocationPermissions.Callback cb){cb.invoke(origin,false,false);}
    @Override public void onGeolocationPermissionsHidePrompt(){}
    @Override public void onSafeBrowsingHit(AwWebResourceRequest r,int threat,Callback<AwSafeBrowsingResponse> cb){
        cb.onResult(new AwSafeBrowsingResponse(0,false));
    }
    @Override public boolean onRenderProcessGone(AwRenderProcessGoneDetail detail){fail.accept("网页进程已退出");return true;}
    @Override public void onRendererUnresponsive(AwRenderProcess renderer){}
    @Override public void onRendererResponsive(AwRenderProcess renderer){}
    @Override public void onFormResubmission(Message cancel,Message resend){cancel.sendToTarget();}
    @Override public void showFileChooser(Callback<String[]> cb,FileChooserParamsImpl params){cb.onResult(null);}
    @Override public void handleJsAlert(String url,String prompt,JsResultReceiver result){result.cancel();}
    @Override public void handleJsConfirm(String url,String prompt,JsResultReceiver result){result.cancel();}
    @Override public void handleJsBeforeUnload(String url,String prompt,JsResultReceiver result){result.confirm();}
    @Override public void handleJsPrompt(String url,String prompt,String value,JsPromptResultReceiver result){result.cancel();}
    @Override public boolean onCreateWindow(boolean dialog,boolean gesture,String url,boolean flag){return false;}
    @Override public void onCloseWindow(){}
    @Override public void onRequestFocus(){}
    @Override public String getUserAgent(){return AwSettings.getDefaultUserAgent();}
    @Override public void getVisitedHistory(Callback<String[]> cb){cb.onResult(new String[0]);}
    @Override public WebResourceResponseInfo shouldInterceptRequest(AwWebResourceRequest request){return null;}
    @Override public void onProgressChanged(int progress){}
    @Override public boolean shouldOverrideKeyEvent(KeyEvent event){return false;}
    @Override public void onLoadResource(String url){}
    @Override public void onUnhandledKeyEvent(KeyEvent event){}
    @Override public boolean onConsoleMessage(AwConsoleMessage msg){return true;}
    @Override public void onReceivedLoginRequest(String realm,String account,String args){}
    @Override public void onDownloadStart(String url,String agent,String disposition,String type,long length){}
    @Override public void onScaleChangedScaled(float oldScale,float newScale){}
    @Override public void onReceivedTouchIconUrl(String url,boolean precomposed){}
    @Override public void onReceivedIcon(Bitmap image){}
    @Override public void onReceivedTitle(String title){}
    @Override public void onShowCustomView(View view,CustomViewCallback cb){cb.onCustomViewHidden();}
    @Override public void onHideCustomView(){}
    @Override public Bitmap getDefaultVideoPoster(){return null;}
    @Override public View getVideoLoadingProgressView(){return null;}
    @Override public void onFindResultReceived(int active,int count,boolean done){}
    @Override public void onNewPicture(Picture picture){}
    @Override public void onReceivedThemeColor(Color color){}
    @Override public void onMediaPlay(MediaPlayerId id,String a,String b,double time,boolean video){}
    @Override public void onMediaPause(MediaPlayerId id,String a,String b,double time,boolean video){}
    @Override public void onMediaDestroy(MediaPlayerId id,String a,String b){}
    @Override public void onMediaError(MediaPlayerId id,String a,String b,String error,double time,double duration){}
    @Override public void onTextTracksChanged(MediaPlayerId id,SubtitleTrack[] tracks){}
    @Override public boolean shouldHideControlsInFullscreen(MediaPlayerId id,String a,double time,String b){return false;}
    @Override public void onVideoEnterFullscreen(MediaPlayerId id,String a,boolean landscape){}
    @Override public void onVideoExitFullscreen(MediaPlayerId id,String a){}
    @Override public void onEnterFullscreen(){}
    @Override public void onExitFullscreen(){}
    @Override public void onPageLoaded(String url,boolean success){}
    @Override public void onInternalDownloadStarted(String url,int id){}
    @Override public void onDownloadToCacheFinished(String a,String b,String c,String d,String e,String f,String g){}
    @Override public void onRequestedDownloadUrl(String url){}
    @Override public boolean shouldPlayBackgroundVideo(){return true;}
    @Override public void onHlsDetected(String a,String b){}
    @Override public void onReinitializeMainRenderFrame(boolean value){}
}
