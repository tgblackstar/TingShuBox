package com.tingshubox.app;

import android.app.Instrumentation;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ChromeDeviceTest {
    private final Instrumentation test=InstrumentationRegistry.getInstrumentation();
    private final WebDeck d=new WebDeck(()->{},()->{});
    private void waitFor(BooleanSupplier ready,int seconds)throws Exception{
        boolean[] done={false};
        for(int i=0;i<seconds*5;i++){
            test.runOnMainSync(()->done[0]=ready.getAsBoolean());
            if(done[0]||i%25==0)android.util.Log.i("ReaderEngine","audio="+d.position+"/"+d.duration+" active="+d.playing+" "+d.diagnostics);
            if(done[0])return;
            if(!d.error.isEmpty())break;
            Thread.sleep(200);
        }
        fail(d.error+" "+d.diagnostics+" pos="+d.position+" playing="+d.playing);
    }
    @Test public void hiddenPagePlaysPausesSeeksAndEnds()throws Exception{
        int n=8000*16;
        ByteBuffer b=ByteBuffer.allocate(44+n).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36+n).put("WAVEfmt ".getBytes()).putInt(16)
            .putShort((short)1).putShort((short)1).putInt(8000).putInt(8000)
            .putShort((short)1).putShort((short)8).put("data".getBytes()).putInt(n);
        for(int i=0;i<n;i++)b.put((byte)(128+24*Math.sin(i*Math.PI/10)));
        byte[] page=("<!doctype html><audio id=player src='data:audio/wav;base64,"+
            Base64.encodeToString(b.array(),Base64.NO_WRAP)+"'></audio>").getBytes();
        android.content.Intent service=new android.content.Intent(test.getTargetContext(),PlaybackService.class);
        try(ActivityScenario<AudioFixtureActivity> foreground=ActivityScenario.launch(AudioFixtureActivity.class)){
            foreground.onActivity(a->a.startForegroundService(service));
            test.waitForIdleSync();
        }
        try(ServerSocket server=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))){
            String url="http://127.0.0.1:"+server.getLocalPort()+"/book/701-1";
            new Thread(()->{
                while(!server.isClosed())try(Socket s=server.accept()){
                    s.setSoTimeout(3000);
                    BufferedReader input=new BufferedReader(new InputStreamReader(s.getInputStream()));
                    String line;
                    while((line=input.readLine())!=null&&!line.isEmpty()){}
                    OutputStream out=s.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: "+page.length+
                        "\r\nConnection: close\r\n\r\n").getBytes());
                    out.write(page);
                }catch(IOException ignored){}
            }).start();
            test.runOnMainSync(()->{
                if(android.os.Build.SUPPORTED_ABIS[0].startsWith("x86")){
                    ChromiumRuntime.localFixture(url);
                    android.util.Log.i("ReaderEngine","ARM translation: local audio fixture in single-process Chromium");
                }
                d.settings(1f,0.6f);d.startBrowser(test.getTargetContext(),url);
            });
            waitFor(()->d.playing&&d.position>300&&d.duration==16000,55);
            assertTrue(d.diagnostics,d.diagnostics.contains("Chromium 157"));
            try(BufferedReader maps=new BufferedReader(new FileReader("/proc/self/maps"))){
                assertTrue("Bundled Chromium must be mapped",maps.lines().anyMatch(l->l.contains("libwebviewchromium.so")));
            }
            test.runOnMainSync(d::pause);
            long pos=d.position;Thread.sleep(850);
            assertFalse(d.playing);assertEquals(pos,d.position);
            test.runOnMainSync(()->{d.seek(5000);d.settings(1.5f,0.7f);d.resume();});
            waitFor(()->d.playing&&d.position>5500,10);
            test.runOnMainSync(()->d.seek(15000));
            waitFor(()->d.ended&&!d.active()&&!d.embedded(),8);
        }finally{test.runOnMainSync(d::close);test.getTargetContext().stopService(service);}
    }
}
