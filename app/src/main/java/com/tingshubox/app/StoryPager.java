package com.tingshubox.app;

import java.util.*;

/** A single paced search at a time. One exhausted keyword cannot end the entire feed. */
final class StoryPager {
    private static final class Cursor {
        final String keyword;
        int page=1;
        List<String> previous;
        Cursor(String keyword){this.keyword=keyword;}
    }
    private final Deque<Cursor> sources=new ArrayDeque<>();
    void reset(){
        sources.clear();
        Set<String> terms=new LinkedHashSet<>(Arrays.asList("评书","刘兰芳","田连元","袁阔成","单田芳"));
        for(Topics.Topic t:Topics.ALL)if(t.storytelling)terms.add(t.terms[0]);
        terms.addAll(Arrays.asList("评话","讲古"));
        for(String term:terms)sources.addLast(new Cursor(term));
    }
    int page(){return sources.isEmpty()?0:sources.getFirst().page;}
    String keyword(){return sources.getFirst().keyword;}
    void accept(Catalog275.Results result){
        Cursor source=sources.removeFirst();
        if(!result.more||result.books.isEmpty())return;
        List<String> current=new ArrayList<>();
        for(Book b:result.books)current.add(b.id);
        if(current.equals(source.previous))return;
        source.previous=current;
        source.page++;
        sources.addLast(source);
    }
}
