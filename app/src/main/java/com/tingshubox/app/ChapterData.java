package com.tingshubox.app;

import android.net.Uri;
import android.webkit.CookieManager;
import androidx.media3.common.C;
import androidx.media3.datasource.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.JSONObject;

/** Public streams and HLS segments. Apply session information again at each redirect boundary. */
final class ChapterData extends BaseDataSource {
    private final String referer;
    private final BookSource site;
    private static final OkHttpClient CLIENT=new OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(8,TimeUnit.SECONDS).readTimeout(16,TimeUnit.SECONDS)
        .dns(ChapterData::publicAddresses).build();
    static List<InetAddress> publicAddresses(String host)throws UnknownHostException{
        List<InetAddress> addresses=Dns.SYSTEM.lookup(host);
        for(InetAddress a:addresses)if(a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isLinkLocalAddress()
            ||a.isSiteLocalAddress()||a.isMulticastAddress()||a instanceof Inet6Address&&(a.getAddress()[0]&254)==252)
                throw new UnknownHostException("非公网音频地址");
        return addresses;
    }
    interface Transport { Response execute(Request request) throws IOException; }
    private final Transport transport;
    private Response response;
    private InputStream input;
    private long left;
    private boolean opened;
    ChapterData(String referer){this(referer,CLIENT);}
    ChapterData(String referer,OkHttpClient client){
        this(referer,request->client.newCall(request).execute());
    }
    ChapterData(String referer,Transport transport){
        super(true);this.referer=referer;site=BookSource.chapterSite(referer);this.transport=transport;
    }
    ChapterData fresh(){return new ChapterData(referer,transport);}
    static String jsonMedia(String text){
        try{
            JSONObject json=new JSONObject(text);
            for(JSONObject o:new JSONObject[]{json,json.optJSONObject("data")}){
                if(o==null)continue;
                for(String key:new String[]{"audioUrl","audio_url","play_url","playUrl","url","src","audio","data"}){
                    Object value=o.opt(key);
                    if(value instanceof String&&((String)value).startsWith("https://"))return (String)value;
                }
            }
        }catch(Exception ignored){}
        return "";
    }
    // An endpoint such as play.php may return a redirect, JSON, a file or an HLS list.
    // Hand the first open response to Media3, including its unread prefix.
    private volatile String primed;
    boolean prime(String url)throws IOException{
        open(new DataSpec(Uri.parse(url)));
        try{
            String mime=response.header("Content-Type","").toLowerCase(Locale.ROOT);
            String path=response.request().url().encodedPath().toLowerCase(Locale.ROOT);
            boolean playlist=path.endsWith(".m3u8")||mime.contains("mpegurl")
                    ||response.peekBody(16).string().replace("\uFEFF","").trim().startsWith("#EXTM3U");
            primed=url;
            return playlist;
        }catch(IOException|RuntimeException e){close();throw e;}
    }
    @Override public long open(DataSpec spec)throws IOException{
        if(primed!=null){
            String ready=primed;primed=null;
            if(spec.position==0&&spec.length==C.LENGTH_UNSET&&ready.equals(spec.uri.toString()))return left;
            close();
        }
        transferInitializing(spec);
        String url=spec.uri.toString();
        String range=HttpUtil.buildRangeRequestHeader(spec.position,spec.length);
        try{
            for(int n=0;n<7;n++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(site==null||SiteTracks.safeMedia(referer,url).isEmpty())throw new IOException("无效媒体地址");
                boolean same=site.allowsPage(url);
                String root=URI.create(referer).resolve("/").toString();
                Request.Builder req=new Request.Builder().url(url).header("User-Agent",SiteBrowser.agent(site,OnlineCatalog.ua))
                    .header("Referer",same?referer:root).header("Accept","*/*").header("Accept-Encoding","identity");
                if(range!=null)req.header("Range",range);
                if(same){
                    String cookie=CookieManager.getInstance().getCookie(url);
                    if(cookie!=null&&!cookie.isEmpty())req.header("Cookie",cookie);
                }
                response=transport.execute(req.build());
                if(same)for(String value:response.headers("Set-Cookie"))CookieManager.getInstance().setCookie(url,value);
                if(response.isRedirect()){
                    HttpUrl next=response.request().url().resolve(response.header("Location",""));
                    if(next==null)throw new IOException("无效媒体跳转");
                    url=next.toString();response.close();response=null;continue;
                }
                if(response.code()==403||response.code()==401||response.code()==404)throw new FileNotFoundException("音频返回 "+response.code());
                if(!response.isSuccessful()||response.body()==null)throw new IOException("音频返回 "+response.code());
                String type=response.header("Content-Type","").toLowerCase(Locale.ROOT);
                if(type.contains("json")||(!type.startsWith("audio/")&&!type.startsWith("video/")&&response.peekBody(8).string().trim().startsWith("{"))){
                    String next=jsonMedia(response.peekBody(65536).string());
                    if(next.isEmpty()||url.equals(next))throw new FileNotFoundException("未返回可用音频");
                    response.close();response=null;url=next;continue;
                }
                if(type.contains("text/html")){
                    if(OnlineCatalog.challenge(response.peekBody(16384).string()))throw new OnlineCatalog.Verify();
                    throw new FileNotFoundException("网站返回了网页");
                }
                input=response.body().byteStream();
                long skip=response.code()==200?spec.position:0;
                left=spec.length;
                if(left==C.LENGTH_UNSET&&response.body().contentLength()>=0)
                    left=Math.max(0,response.body().contentLength()-skip);
                while(skip>0){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    long count=input.skip(skip);
                    if(count==0){if(input.read()<0)throw new EOFException();count=1;}
                    skip-=count;
                }
                opened=true;transferStarted(spec);return left;
            }
            throw new IOException("音频跳转过多");
        }catch(IOException e){close();throw e;}
        catch(RuntimeException e){close();throw new IOException(e);}
    }
    @Override public int read(byte[] buffer,int offset,int length)throws IOException{
        if(length==0)return 0;
        if(left==0)return C.RESULT_END_OF_INPUT;
        int n=input.read(buffer,offset,left==C.LENGTH_UNSET?length:(int)Math.min(left,length));
        if(n<0)return C.RESULT_END_OF_INPUT;
        if(left!=C.LENGTH_UNSET)left-=n;
        bytesTransferred(n);return n;
    }
    @Override public Uri getUri(){return response==null?null:Uri.parse(response.request().url().toString());}
    @Override public Map<String,List<String>> getResponseHeaders(){
        return response==null?Collections.emptyMap():response.headers().toMultimap();
    }
    @Override public void close(){
        primed=null;input=null;
        if(response!=null){response.close();response=null;}
        if(opened){opened=false;transferEnded();}
    }
}
