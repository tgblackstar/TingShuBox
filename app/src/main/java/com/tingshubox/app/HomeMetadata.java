package com.tingshubox.app;

import java.io.IOException;
import java.util.regex.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

/** Homepage only. Never follow chapter, playlist or audio URLs. */
final class HomeMetadata {
    private static final Pattern RANGE=Pattern.compile("([0-9]{1,5})\\s*[-~至–—]\\s*([0-9]{1,5})\\s*[集章回]");
    static int rangeEnd(Document d){
        int end=0;
        for(Element e:d.select("h2,h3,h4,h5,h6")){
            Matcher m=RANGE.matcher(e.text());
            if(m.find()){
                int start=Integer.parseInt(m.group(1)),last=Integer.parseInt(m.group(2));
                if(start==end+1&&last>=start)end=last;
            }
        }
        return end;
    }
    static Book read(Book b,OnlineCatalog.Fetch fetch)throws IOException{
        BookSource s=BookSource.of(b);
        String url=b.id.substring(4);
        if(b.count>0 && !NovelFilter.unlabelled(b) && (!b.genre.equals("有声小说") || s==BookSource.YT)
                && !CoverLinks.resolve(url,b.cover).isEmpty())return b;
        try{
            Document d=Jsoup.parse(fetch.get(url),url);
            if(OnlineCatalog.challenge(d.title()))throw new OnlineCatalog.Verify();
            Book extra=CardDetails.parse(url,d);
            int count=extra.count;
            if(s==BookSource.YT)count=Math.max(count,rangeEnd(d));
            if(s==BookSource.STORY&&count==0)
                count=new java.util.HashSet<>(d.select("li[id] a[href^=/play/]").eachAttr("href")).size();
            return CardDetails.merge(b,extra.withCount(count));
        }catch(IOException e){
            if(b.count>0&&!b.cover.isEmpty()&&Discovery.homeCandidate(b,2))return b;
            throw e;
        }
    }
}
