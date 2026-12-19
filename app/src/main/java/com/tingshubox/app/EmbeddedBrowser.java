package com.tingshubox.app;

import android.content.Context;
import org.mozilla.geckoview.*;

/** One process-wide browser profile, separate tabs for manual browsing and service playback. */
final class EmbeddedBrowser {
    private static GeckoRuntime runtime;
    private static GeckoResult<WebExtension> reader;
    private EmbeddedBrowser(){}
    static GeckoRuntime runtime(Context c){
        if(runtime==null)runtime=GeckoRuntime.create(c.getApplicationContext(),
            new GeckoRuntimeSettings.Builder().remoteDebuggingEnabled(false).consoleOutput(false).build());
        return runtime;
    }
    static GeckoResult<WebExtension> reader(Context c){
        if(reader==null){
            reader=runtime(c).getWebExtensionController().ensureBuiltIn(
                    "resource://android/assets/reader/","reader@tingshubox.app");
            reader.accept(null,e->reader=null);
        }
        return reader;
    }
    static GeckoSession session(){
        GeckoSession s=new GeckoSession(new GeckoSessionSettings.Builder()
            .suspendMediaWhenInactive(false).build());
        s.setPermissionDelegate(new GeckoSession.PermissionDelegate(){
            @Override public GeckoResult<Integer> onContentPermissionRequest(GeckoSession session,ContentPermission p){
                boolean media=p.permission==PERMISSION_AUTOPLAY_AUDIBLE||p.permission==PERMISSION_AUTOPLAY_INAUDIBLE;
                boolean allowed=BookSource.LIAN.accepts(p.uri)||
                    BuildConfig.DEBUG&&p.uri.startsWith("http://127.0.0.1:");
                return GeckoResult.fromValue(media&&allowed?ContentPermission.VALUE_ALLOW:ContentPermission.VALUE_DENY);
            }
        });
        return s;
    }
    static void load(GeckoSession s,String url){
        if(LianPage.chapter(url)){
            String ref=url.split("[?#]",2)[0].replaceFirst("-[0-9]+/?$","");
            s.load(new GeckoSession.Loader().uri(url).referrer(ref));
        }else s.loadUri(url);
    }
}
