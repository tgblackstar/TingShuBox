package com.tingshubox.app;

import android.content.Context;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.*;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Okio;
import org.chromium.net.*;

/** A single HTTP hop. ChapterData rechecks destinations and rebuilds headers on every redirect. */
final class CronetAudio implements ChapterData.Transport {
    private static final Executor CALLBACKS=Executors.newSingleThreadExecutor();
    private static CronetEngine engine;
    private final Context app;
    private final String agent;
    private final String chapter;
    CronetAudio(Context context,String chapter,String agent){
        this.app=context.getApplicationContext();
        this.chapter=chapter;
        this.agent=agent;
    }
    private static synchronized CronetEngine engine(Context app)throws IOException{
        if(engine!=null)return engine;
        try{
            for(CronetProvider p:CronetProvider.getAllProviders(app)){
                if(CronetProvider.PROVIDER_NAME_APP_PACKAGED.equals(p.getName())&&p.isEnabled()){
                    engine=p.createBuilder().enableHttp2(true).enableQuic(true).build();
                    return engine;
                }
            }
        }catch(RuntimeException|LinkageError e){
            throw new LianPage.Failure("Cronet 组件初始化失败");
        }
        throw new LianPage.Failure("Cronet 组件不可用");
    }
    static String reason(int code){
        String why=code<=-200&&code>=-299?"证书校验失败":
            code==-107||code==-113?"安全连接失败":
            code==-105?"域名解析失败":code==-118||code==-7?"连接超时":"网络请求失败";
        return "Cronet "+why+" ("+code+")";
    }
    @Override public Response execute(Request request)throws IOException{
        if(!LianPage.chapter(chapter)||!request.isHttps()||
            SiteTracks.safeMedia(chapter,request.url().toString()).isEmpty())throw new IOException("无效媒体地址");
        ChapterData.publicAddresses(request.url().host());
        Body body=new Body();
        try{
            UrlRequest.Builder b=engine(app).newUrlRequestBuilder(request.url().toString(),body.events,CALLBACKS)
                    .disableCache().setHttpMethod("GET");
            for(String name:request.headers().names()){
                if(name.equalsIgnoreCase("User-Agent")||name.equalsIgnoreCase("Accept-Encoding"))continue;
                b.addHeader(name,request.header(name));
            }
            b.addHeader("User-Agent",agent);
            body.call=b.build();
            body.call.start();
            UrlResponseInfo info=(UrlResponseInfo)body.next(12);
            return response(request,info,body);
        }catch(IOException e){body.close();throw e;}
        catch(RuntimeException|LinkageError e){
            body.close();throw new LianPage.Failure("Cronet 启动请求失败");
        }
    }
    static Response response(Request request,UrlResponseInfo info,Body body){
        Response.Builder r=new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(info.getHttpStatusCode()).message("");
        long length=-1;
        boolean encoded=false;
        for(Map.Entry<String,String> h:info.getAllHeadersAsList()){
            String key=h.getKey(),value=h.getValue();
            if(key.isEmpty()||key.startsWith(":"))continue;
            r.addHeader(key,value);
            if(key.equalsIgnoreCase("Content-Length")){
                try{length=Long.parseLong(value);}catch(NumberFormatException ignored){}
            }
            if(key.equalsIgnoreCase("Content-Encoding")&&!value.equalsIgnoreCase("identity"))encoded=true;
        }
        if(body.redirect!=null)r.header("Location",body.redirect);
        return r.body(ResponseBody.create(null,encoded?-1:length,Okio.buffer(Okio.source(body)))).build();
    }
    // Only one outstanding read. Cronet owns the direct buffer until onReadCompleted.
    static final class Body extends InputStream {
        private final BlockingQueue<Object> results=new LinkedBlockingQueue<>();
        private final ByteBuffer data=ByteBuffer.allocateDirect(32768);
        private static final Object END=new Object();
        private boolean eof;
        private volatile boolean closed;
        UrlRequest call;
        String redirect;
        Body(){data.limit(0);}
        final UrlRequest.Callback events=new UrlRequest.Callback(){
            @Override public void onRedirectReceived(UrlRequest r,UrlResponseInfo i,String target){
                redirect=target;
                results.offer(i);
                // Never follow automatically. The caller closes this response before opening the next.
                r.cancel();
            }
            @Override public void onResponseStarted(UrlRequest r,UrlResponseInfo i){results.offer(i);}
            @Override public void onReadCompleted(UrlRequest r,UrlResponseInfo i,ByteBuffer buf){results.offer(buf);}
            @Override public void onSucceeded(UrlRequest r,UrlResponseInfo i){results.offer(END);}
            @Override public void onFailed(UrlRequest r,UrlResponseInfo i,CronetException e){
                String msg=e instanceof NetworkException?reason(((NetworkException)e).getCronetInternalErrorCode()):"Cronet 连接失败";
                results.offer(new LianPage.Failure(msg));
            }
            @Override public void onCanceled(UrlRequest r,UrlResponseInfo i){results.offer(new InterruptedIOException());}
        };
        Object next(int seconds)throws IOException{
            try{
                Object result=results.poll(seconds,TimeUnit.SECONDS);
                if(result==null){close();throw new SocketTimeoutException();}
                if(result instanceof IOException)throw (IOException)result;
                return result;
            }catch(InterruptedException e){
                close();Thread.currentThread().interrupt();throw new InterruptedIOException();
            }
        }
        @Override public int read(byte[] out,int off,int len)throws IOException{
            if(len==0)return 0;
            if(closed)throw new IOException("请求已关闭");
            while(!data.hasRemaining()){
                if(eof)return -1;
                data.clear();
                try{call.read(data);}
                catch(RuntimeException e){close();throw new IOException("Cronet 读取失败",e);}
                try{
                    if(next(16)==END){data.limit(0);eof=true;return -1;}
                }catch(IOException e){close();throw e;}
                data.flip();
            }
            int n=Math.min(len,data.remaining());
            data.get(out,off,n);return n;
        }
        @Override public int read()throws IOException{
            byte[] one=new byte[1];return read(one,0,1)<0?-1:one[0]&255;
        }
        @Override public void close(){
            if(closed)return;
            closed=true;
            if(call!=null)call.cancel();
            results.offer(new InterruptedIOException());
        }
    }
}
