package com.tingshubox.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.browser.customtabs.CustomTabsIntent;
import java.io.IOException;
import java.net.URI;
import org.json.JSONArray;
import org.json.JSONObject;

/** Interpret the site's own player. Never expose a JS bridge, cookies or a signed URL in the UI. */
final class LianPage {
    static final int VISIBLE=0, HIDDEN=1, PROBE=2, CRONET=3;
    static final class Failure extends IOException {
        Failure(String message){super(message);}
    }
    static boolean chapter(String url){return SiteBrowser.chapter(BookSource.LIAN,url);}
    static String mobile(String url){return SiteBrowser.mobile(BookSource.LIAN,url);}
    static boolean same(String expected,String actual){
        return chapter(expected)&&chapter(actual)&&path(expected).equals(path(actual));
    }
    private static String path(String url){return URI.create(url).getPath().replaceFirst("/$","");}
    static String version(){
        try{
            android.content.pm.PackageInfo p=WebView.getCurrentWebViewPackage();
            if(p!=null)return "WebView "+p.versionName;
        }catch(RuntimeException ignored){}
        return "系统 WebView";
    }
    // Explicit, visible comparison only. Hand Chrome a public chapter path, never a media token.
    static void compare(Activity activity,String url){
        if(!chapter(url))return;
        CustomTabsIntent tab=new CustomTabsIntent.Builder().setShowTitle(true).build();
        tab.intent.setPackage("com.android.chrome");
        try{tab.launchUrl(activity,Uri.parse("https://m.ting55.com"+path(url)));}
        catch(ActivityNotFoundException|SecurityException e){
            Toast.makeText(activity,"Chrome 不可用，请检查浏览器设置",Toast.LENGTH_SHORT).show();
        }
    }
    static String script(String chapter,int mode,float rate,float volume,long seek,boolean retry){
        String expected=JSONObject.quote(path(chapter));
        return "(()=>{const expected="+expected+",mode="+mode+",rate="+rate+",vol="+volume+
                ",seek="+seek+",retry="+retry+";"+BODY+"})()";
    }
    // Arrays contain only numeric diagnostics except [8], an ephemeral media URL for local playback.
    static final String BODY="""
        if(location.protocol!=='https:'||!['ting55.com','m.ting55.com','www.ting55.com'].includes(location.hostname)
            ||location.pathname.replace(/[/]$/,'')!==expected)return [-6];
        if(document.querySelector('#challenge-form,iframe[src*=captcha]') ||
           /人机验证|安全验证|请完成验证|verify you are human|Just a moment/i.test(document.title))return [-5];
        const a=document.querySelector('audio#player') ||
          (document.querySelectorAll('audio').length===1?document.querySelector('audio'):null);
        let api=0;
        if(!a||a.readyState===0||a.error){
          const entries=performance.getEntriesByType('resource');
          for(let i=entries.length-1;i>=0;i--){
            if(/[/]glink(?:[/?#]|$)/i.test(entries[i].name)){api=entries[i].responseStatus||-1;break}
          }
        }
        if(!a)return [-2,0,0,0,0,0,api];
        const source=a.querySelector('source[src]');
        let raw=(a.getAttribute('src')||'').trim()||a.currentSrc||(source&&source.getAttribute('src'))||'';
        let u=null;
        if(raw&&raw[0]!=='#')try{u=new URL(raw,document.baseURI)}catch(e){}
        if(u&&u.origin===location.origin&&u.pathname===location.pathname)u=null;
        const err=()=>a.error?a.error.code:0;
        const sample=(state,media='')=>[state,Math.round(a.currentTime*1000)||0,
          Number.isFinite(a.duration)?Math.round(a.duration*1000):0,a.readyState,a.networkState,err(),
          api,u?(u.protocol==='https:'?1:u.protocol==='http:'?2:3):0,media,!!a.__tsbUpgrade];
        if(api>=400&&a.readyState===0)return sample(-7);
        if(!u)return sample(-3);
        if(u.username||u.password)return sample(-8);
        if(u.protocol==='http:'){
          if(!retry||u.port||!/^([a-z0-9-]+[.])+[a-z]{2,24}$/i.test(u.hostname)||
              /[.](local|internal|localhost|lan|home|test|invalid|onion)$/i.test(u.hostname))return sample(-8);
          u.protocol='https:';
          if(mode===3)a.__tsbUpgrade=true;
          if(mode!==2&&!a.__tsbUpgrade){a.__tsbUpgrade=true;a.src=u.href;a.load();return sample(0)}
        }
        const media=u.protocol==='https:'?u.href:'';
        if(mode===3){
          if(media){a.pause();return sample(4,media)}
        }
        if(mode===2)return sample(media?1:-8,media);
        if(mode===1||mode===3){
          window.__tsbCurrent=a;
          if(!a.__tsb){
            a.__tsb=true;
            a.addEventListener('ended',e=>{e.stopImmediatePropagation();a.__finished=true},true);
          }
          if(a.__finished||a.ended)return sample(2);
        }
        if(a.error){
          if(retry&&err()===4&&media&&!a.__tsbReload&&!a.__tsbUpgrade&&document.readyState==='complete'){
            a.__tsbReload=true;a.load();return sample(0)
          }
          return sample(-1,mode===1?media:'');
        }
        if(mode===0)return sample(a.readyState>0?1:0);
        a.playbackRate=rate;a.volume=Math.max(0,Math.min(vol,1));
        if(a.readyState>=1&&seek>=0)try{a.currentTime=seek/1000}catch(e){}
        if(!a.paused&&a.readyState>=2)a.__started=true;
        if(a.paused&&a.__started)return sample(3);
        if(a.__tsbDenied)return sample(-4);
        if(a.paused&&!a.__starting){
          a.__starting=true;
          Promise.resolve(a.play()).catch(e=>{if(e.name==='NotAllowedError')a.__tsbDenied=true})
            .then(()=>{a.__starting=false});
        }
        return sample(!a.paused&&a.readyState>=2?1:0);
        """;
    static String media(String chapter,JSONArray a){
        if(!chapter(chapter)||a.optInt(6)>=400)return "";
        String url=a.optString(8,"");
        if(!url.startsWith("https://")||BookSource.LIAN.accepts(url)&&
                (chapter(url)||"/glink".equals(URI.create(url).getPath())))return "";
        return SiteTracks.safeMedia(chapter,url);
    }
    static String reason(JSONArray a){
        int status=a.optInt(6);
        if(status>=400)return "音频接口返回 "+status;
        switch(a.optInt(0)){
            case -6:return "网页跳转未到所选章节";
            case -5:return "请在原站完成验证";
            case -4:return "网页要求手动播放";
            case -3:return status==0?"播放器未取得音频地址":"音频接口未提供可用地址";
            case -2:return "未找到章节播放器";
            case -8:return "无可用的安全音频地址";
            case -1:return SiteBrowser.media(a.optInt(5))+" ("+a.optInt(5)+")";
            default:return "音频加载停滞";
        }
    }
    static String detail(JSONArray a){
        int status=a.optInt(6);
        return "音频接口 "+(status>0?String.valueOf(status):status<0?"已请求":"未观察到")+
            " · 地址 "+new String[]{"无","HTTPS","HTTP","其他"}[Math.max(0,Math.min(a.optInt(7),3))]+
            (a.optBoolean(9)?"（已尝试 HTTPS）":"")+"\n就绪 "+a.optInt(3)+" · 网络 "+a.optInt(4)+
            " · 媒体错误 "+a.optInt(5)+" · 时长 "+a.optLong(2)/1000+" 秒";
    }
}
