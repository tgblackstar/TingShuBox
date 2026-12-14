package com.tingshubox.app;

import java.util.*;

/** Discovery progress is independent of list position and survives switching tabs. */
final class StoryPager {
    private static final class Cursor {
        final String keyword;
        int page=1, misses;
        List<String> previous;
        Cursor(String keyword){this.keyword=keyword;}
    }
    private final Deque<Cursor> sources=new ArrayDeque<>();
    private static Set<String> terms(){
        Set<String> terms=new LinkedHashSet<>(Arrays.asList("评书","刘兰芳","龙虎风云会","三侠剑",
                "大隋唐","薛家将","童林后传","王玥波","说岳全传","彭公案","济公传","张作霖",
                "薛仁贵","大宋八贤王","隋唐后传","水浒外传","天桥","侠义英雄传","明英烈",
                "七杰小五义","隋唐群英会","说书人","评话","讲古"));
        for(Topics.Topic t:Topics.ALL)if(t.storytelling)terms.add(t.terms[0]);
        return terms;
    }
    void reset(){restore(null);}
    void restore(String state){
        sources.clear();
        Set<String> valid=terms();
        if(state!=null){
            if(state.isEmpty())return;
            for(String row:state.split("\n")){
                String[] fields=row.split("\\|");
                if(fields.length!=3||!valid.remove(fields[0])){reset();return;}
                Cursor cursor=new Cursor(fields[0]);
                try {
                    cursor.page=Integer.parseInt(fields[1]);
                    cursor.misses=Integer.parseInt(fields[2]);
                }catch(NumberFormatException bad){reset();return;}
                if(cursor.page<1||cursor.misses<0||cursor.misses>1){reset();return;}
                sources.add(cursor);
            }
        }else for(String term:valid)sources.addLast(new Cursor(term));
    }
    String snapshot(){
        StringBuilder state=new StringBuilder();
        for(Cursor c:sources)state.append(c.keyword).append('|').append(c.page).append('|').append(c.misses).append('\n');
        return state.toString();
    }
    int page(){return sources.isEmpty()?0:sources.getFirst().page;}
    String keyword(){return sources.getFirst().keyword;}
    void accept(Catalog275.Results result,boolean added){
        Cursor source=sources.removeFirst();
        if(!result.more||result.books.isEmpty())return;
        List<String> current=new ArrayList<>();
        for(Book b:result.books)current.add(b.id);
        if(current.equals(source.previous))return;
        source.misses=added?0:source.misses+1;
        // has_more includes records with no playable album. Avoid endless empty pages.
        if(source.misses>=2)return;
        source.previous=current;
        source.page++;
        sources.addLast(source);
    }
}
