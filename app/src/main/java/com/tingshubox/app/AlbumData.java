package com.tingshubox.app;

import android.net.Uri;
import androidx.media3.datasource.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.function.Function;

/** Public alternate streams supplied by the mobile site's own playlist.
 * Keep the stable episode ID as the media item, including after a seek. */
final class AlbumData implements DataSource {
    private final DataSource delegate;
    private final Function<String,Track> lookup;
    AlbumData(DataSource delegate,Function<String,Track> lookup){
        this.delegate=delegate;this.lookup=lookup;
    }
    static String alternate(String raw){
        if(raw.isEmpty()||raw.length()>4096)return "";
        try{
            URI url=URI.create(raw);
            String host=url.getRawAuthority(),path=url.getRawPath();
            if(!"https".equals(url.getScheme())||!("play.365ting.com".equals(host)||"api.365ting.com".equals(host)
                    ||"m.i275.com".equals(host)))return "";
            if(!"/115/stream".equals(path)&&!"/tingyou/stream".equals(path))return "";
            if(url.getRawQuery()==null||url.getFragment()!=null)return "";
            return Catalog275.HOST+path+"?"+url.getRawQuery();
        }catch(IllegalArgumentException ignored){return "";}
    }
    @Override public long open(DataSpec spec)throws IOException{
        String id=spec.uri.toString();
        Track track=lookup.apply(id);
        if(track==null||!id.startsWith(Catalog275.HOST+"/api/audio/"))return delegate.open(spec);
        Set<String> urls=new LinkedHashSet<>();
        for(String alt:track.streams)if(!alt.isEmpty())urls.add(alt);
        urls.add(id);
        IOException first=null;
        for(String url:urls){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            try{
                long len=delegate.open(spec.withUri(Uri.parse(url)));
                for(Map.Entry<String,List<String>> header:delegate.getResponseHeaders().entrySet())
                    if("Content-Type".equalsIgnoreCase(header.getKey())){
                        String mime=header.getValue().toString().toLowerCase(Locale.ROOT);
                        if(mime.contains("text/html")||mime.contains("json"))throw new IOException("未返回音频");
                    }
                if(len==0)throw new EOFException();
                return len;
            }catch(IOException e){
                delegate.close();
                if(e instanceof HttpDataSource.InvalidResponseCodeException&&
                        ((HttpDataSource.InvalidResponseCodeException)e).responseCode==429)throw e;
                if(first==null)first=e;
            }
        }
        throw first;
    }
    @Override public int read(byte[] dst,int off,int n)throws IOException{return delegate.read(dst,off,n);}
    @Override public Uri getUri(){return delegate.getUri();}
    @Override public void addTransferListener(TransferListener listener){delegate.addTransferListener(listener);}
    @Override public Map<String,List<String>> getResponseHeaders(){return delegate.getResponseHeaders();}
    @Override public void close()throws IOException{delegate.close();}
}
