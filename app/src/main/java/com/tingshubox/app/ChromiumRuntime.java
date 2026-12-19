package com.tingshubox.app;

import android.content.Context;
import android.os.*;
import java.util.function.Consumer;
import com.alohamobile.bromium.BromiumResources;
import com.alohamobile.bromium.BromiumStartupState;
import com.android.webview.chromium.GraphicsUtils;
import org.chromium.android_webview.*;
import org.chromium.android_webview.common.*;
import org.chromium.base.CommandLine;
import org.chromium.base.ContextUtils;
import org.chromium.base.library_loader.LibraryLoader;
import org.chromium.base.task.PostTask;
import org.chromium.content_public.browser.*;
import org.chromium.ui.base.ResourceBundle;

/** Initialize an audio-only Chromium session without any Android canvas dependency. */
final class ChromiumRuntime {
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static boolean graphics;
    // Only instrumentation may select a loopback-only runtime, before startup. No network
    // page may ever reuse it. Production always uses a separate, isolated renderer.
    private static String fixture;
    static void localFixture(String url){
        if(!BuildConfig.DEBUG||!url.matches("http://127[.]0[.]0[.]1:[0-9]+/book/701-1"))
            throw new IllegalArgumentException();
        fixture=url;
    }
    static void checkTarget(String url){
        if(BuildConfig.DEBUG&&fixture!=null&&!fixture.equals(url))throw new IllegalStateException();
    }
    private ChromiumRuntime(){}
    static void start(Context app,Consumer<Throwable> callback){
        ContextUtils.initApplicationContext(app);
        PostTask.disablePreNativeUiTasks(true);
        new Thread(()->{
            try{
                AwResource.setResources(app.getResources());
                AwResource.setConfigKeySystemUuidMapping(R.array.chromium_key_systems);
                BromiumResources.init(app);
                AwBrowserProcess.loadLibrary(null);
                LibraryLoader.getInstance().ensureInitialized();
                ResourceBundle.setAvailablePakLocales(new String[]{"zh-CN","zh-TW","en-US"});
                WebViewCachedFlags.init(app.getSharedPreferences("WebViewChromiumPrefs",0));
                ui.post(()->startRenderer(app.getPackageName(),callback));
            }catch(RuntimeException|LinkageError e){ui.post(()->callback.accept(e));}
        },"ReaderPreload").start();
    }
    private static void startRenderer(String pkg,Consumer<Throwable> callback){
        try{
            AwBrowserProcess.setWebViewPackageName(pkg);
            ChildProcessCreationParams.set(pkg,pkg,false,4,true,true,false);
            ChildProcessLauncherHelper.initialize();
            boolean localTest=BuildConfig.DEBUG&&fixture!=null;
            if(!localTest)CommandLine.getInstance().appendSwitch("webview-sandboxed-renderer");
            StartupTasks.preBrowserProcessStartStepTwo();
            BrowserStartupController.getInstance().startBrowserProcessesAsync(3,false,false,localTest,
                new BrowserStartupController.StartupCallback(){
                    public void onFailure(){callback.accept(new IllegalStateException("Chromium renderer failed"));}
                    public void onSuccess(BrowserStartupController.StartupMetrics metrics){
                        try{
                            StartupTasks.finishBrowserProcessStart();
                            PostTask.disablePreNativeUiTasks(false);
                            AwBrowserProcess.onStartupComplete();
                            BromiumStartupState.markReady();
                        }catch(RuntimeException|LinkageError e){callback.accept(e);return;}
                        callback.accept(null);
                    }
                });
        }catch(RuntimeException|LinkageError e){callback.accept(e);}
    }
    // Android's software canvas adapter is needed only for a visible page, on native ARM64.
    static void prepareCanvas(){
        if(graphics)return;
        if(!Build.SUPPORTED_ABIS[0].equals("arm64-v8a"))
            throw new UnsupportedOperationException("Native ARM64 canvas required");
        System.loadLibrary("webviewchromium_plat_support");
        AwContents.setAwDrawSWFunctionTable(GraphicsUtils.getDrawSWFunctionTable());
        graphics=true;
    }
}
