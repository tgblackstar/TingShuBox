package com.tingshubox.app;

import org.json.*;
import java.util.*;
import java.nio.file.*;
import java.time.*;

public final class StatsCheck {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        JSONObject src=new JSONObject(Files.readString(Path.of(args[0])));
        List<Book> books=Catalog275.parseBooks(new JSONObject(Files.readString(Path.of(args[1]))),true).books;
        Map<String,BookStats> data=new HashMap<>();
        for(Book b:books)data.put(b.id,new BookStats(src.optJSONObject(b.id)));
        List<Book> sorted=BookStats.filter(books,data,1,0);
        check(data.get(sorted.get(0).id).plays>0);
        for(int i=1;i<sorted.size();i++)check(data.get(sorted.get(i-1).id).plays>=data.get(sorted.get(i).id).plays);
        check(BookStats.filter(books,data,1,1).size()>0);
        check(BookStats.filter(books,data,0,0).equals(books));
        List<Track> example=List.of(
            Track.remote(new JSONObject("{\"id\":1,\"title\":\"开篇\",\"created_at\":\"2026-03-01\",\"play_count\":0}"),1),
            Track.remote(new JSONObject("{\"id\":2,\"title\":\"大结局\",\"created_at\":\"2026-03-21\",\"play_count\":16}"),2));
        BookStats x=new BookStats();
        x.collect(example);
        Book b=new Book("album:1","测试书","","","",2);
        check(x.plays==16 && x.state(b)==1&&x.first.equals("2026-03-01")&&x.last.equals("2026-03-21"));
        check(new BookStats(x.json()).state(b)==1);
        x.end="第二集";
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        x.first=today.minusDays(30).toString();x.last=today.minusDays(1).toString();
        check(x.state(b)==2 && x.matches(b,2) && !x.matches(b,1));
        x.last=today.minusDays(15).toString();
        check(x.state(b)==1 && x.matches(b,1) && !x.matches(b,2));
        BookStats fallback=new BookStats();
        check(fallback.state(b)==2 && fallback.matches(b,2));
        x.end="未完结";check(x.state(b)==2);
        Catalog275 demo=new Catalog275((path,ref)->{
            if(path.endsWith("page=1&page_size=1"))return new JSONObject("{\"total\":2,\"data\":[{\"created_at\":\"2026-01-01\"}]}");
            check(path.endsWith("page=2&page_size=1"));
            return new JSONObject("{\"total\":2,\"data\":[{\"title\":\"完结\",\"created_at\":\"2026-02-04\"}]}");
        });
        x=demo.details(b,new BookStats(),false);
        check(x.state(b)==1 && x.first.equals("2026-01-01")&&x.last.equals("2026-02-04")&&x.plays==-1);
        System.out.println("StatsCheck OK "+books.size()+" books, "+src.length()+" stored metrics");
    }
}
