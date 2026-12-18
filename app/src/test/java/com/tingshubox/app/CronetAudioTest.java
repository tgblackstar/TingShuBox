package com.tingshubox.app;

import android.net.Uri;
import androidx.media3.datasource.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import okhttp3.*;
import org.chromium.net.UrlRequest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=31)
public class CronetAudioTest {
    private final String chapter="https://m.ting55.com/book/701-1";
    private final String cdn="https://stream.example.org/";
    static final class Fake extends UrlRequest {
        final CronetAudio.Body body;
        int reads;
        boolean stopped;
        Fake(CronetAudio.Body body){this.body=body;body.call=this;}
        public void start(){}
        public void followRedirect(){fail("must revalidate each hop");}
        public void cancel(){stopped=true;}
        public void getStatus(StatusListener listener){}
        public boolean isDone(){return stopped;}
        public void read(ByteBuffer b){
            assertTrue(b.isDirect());
            if(reads++==0){
                b.put(new byte[]{1,2,3,4});
                try{body.events.onReadCompleted(this,null,b);}
                catch(Exception e){throw new AssertionError(e);}
            }else body.events.onSucceeded(this,null);
        }
    }
    @Test public void bufferIsReadOnDemandAndEndsOnce()throws Exception{
        CronetAudio.Body b=new CronetAudio.Body();
        Fake call=new Fake(b);
        assertEquals(1,b.read());byte[] target=new byte[5];
        assertEquals(3,b.read(target,1,4));
        assertArrayEquals(new byte[]{0,2,3,4,0},target);
        assertEquals(1,call.reads);
        assertEquals(-1,b.read());assertEquals(-1,b.read());assertEquals(2,call.reads);
        b.close();assertTrue(call.stopped);
    }
    @Test public void timeoutCancelsCall(){
        CronetAudio.Body b=new CronetAudio.Body();
        Fake call=new Fake(b);
        assertThrows(java.net.SocketTimeoutException.class,()->b.next(0));
        assertTrue(call.stopped);
    }
    @Test public void segmentsAndSeeksKeepSelectedTransport()throws Exception{
        List<Request> calls=new ArrayList<>();
        ChapterData data=new ChapterData(chapter,request->{
            calls.add(request);
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .message("OK").code(206).header("Content-Type","audio/mpeg")
                .body(ResponseBody.create(null,new byte[]{8,9})).build();
        });
        ChapterSource.FirstOpen plan=new ChapterSource.FirstOpen(new SiteTracks.Stream(cdn+"a.m3u8",chapter),data);
        for(int i=0;i<2;i++){
            DataSource part=plan.createDataSource();
            try{
                part.open(new DataSpec.Builder().setUri(Uri.parse(cdn+i+".ts")).setPosition(7).setLength(2).build());
                assertEquals(2,part.read(new byte[2],0,2));
            }finally{part.close();}
        }
        assertEquals(2,calls.size());
        for(Request req:calls){
            assertEquals("bytes=7-8",req.header("Range"));assertNull(req.header("Cookie"));
            assertEquals("https://m.ting55.com/",req.header("Referer"));
        }
    }
    @Test public void unsafeRedirectStopsBeforeSecondRequest()throws Exception{
        List<Request> calls=new ArrayList<>();
        ChapterData data=new ChapterData(chapter,request->{
            calls.add(request);
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(302).message("Found").header("Location","http://127.0.0.1/private")
                .body(ResponseBody.create(null,new byte[0])).build();
        });
        assertThrows(IOException.class,()->data.open(new DataSpec(Uri.parse(cdn+"a.mp3"))));
        assertEquals(1,calls.size());
    }
    @Test public void diagnosticClassifiesWithoutIncludingUrl(){
        assertTrue(CronetAudio.reason(-202).contains("证书"));
        assertTrue(CronetAudio.reason(-107).contains("安全连接"));
        assertTrue(CronetAudio.reason(-105).contains("域名"));
    }
}
