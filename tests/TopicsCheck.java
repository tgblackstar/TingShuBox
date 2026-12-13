package com.tingshubox.app;
import java.util.*;
import java.nio.file.*;
import org.json.JSONObject;

public class TopicsCheck {
    static void check(boolean ok) { if(!ok)throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        List<Book> pool=Catalog275.parseBooks(new JSONObject(Files.readString(Path.of(args[0]))),true).books;
        Map<String,Topics.Topic> map=new LinkedHashMap<>();
        int parts=0,seeded=0;
        for(Topics.Topic t:Topics.ALL){
            check(map.put(t.label,t)==null);
            if(!t.local(pool,0).isEmpty())seeded++;
            if(t.unclassified())check(t.label.equals("未分类"));
            else for(int i=0;i<t.terms.length;i++){
                final String term=t.terms[i];
                Catalog275 api=new Catalog275((path,ref)->{
                    check(path.equals("/tingyou-app/search?keyword="+java.net.URLEncoder.encode(term,"UTF-8")+"&page=2&client=h5"));
                    return new JSONObject("{\"data\":{\"items\":[{\"title\":\""+term+"\",\"album_id\":909,\"extracted\":true},{\"title\":\""+term+"\",\"album_id\":0},{\"title\":\""+term+"\",\"album_id\":909,\"extracted\":true}]}}");
                });
                check(t.filter(api.search(term,2).books).size()==1);
                parts++;
            }
        }
        check(map.size()==53);
        check(map.get("玄幻奇幻").local(pool,0).size()>0);
        check(map.get("单田芳").local(pool,0).size()>0);
        check(map.get("未分类").local(pool,0).size()>0);
        check(!map.get("其他评书").accepts(new Book("album:1","单田芳经典评书","","","",55)));
        check(!map.get("单田芳").accepts(new Book("album:2","评书","刘兰芳","","",55)));
        System.out.println("TopicsCheck OK, topics="+map.size()+" terms="+parts+" pool="+pool.size()+" seeded="+seeded);
    }
}
