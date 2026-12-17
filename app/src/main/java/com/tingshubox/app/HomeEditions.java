package com.tingshubox.app;

import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Per-tab candidates. Row order belongs to the list, even after rotation or paging. */
final class HomeEditions {
    private final Map<String,LinkedHashMap<String,Book>> groups=new HashMap<>();
    private final Map<String,String> titles=new HashMap<>();
    private final Function<Book,Book> details;
    private final ToIntFunction<Book> count;
    private final BiPredicate<Book,Integer> allowed;
    private final Map<String,String> genres=new HashMap<>();
    private final Set<String> excluded=new HashSet<>();
    private final Map<String,Book> missing=new LinkedHashMap<>();
    HomeEditions(Function<Book,Book> details,ToIntFunction<Book> count){
        this(details,count,(view,n)->true);
    }
    HomeEditions(Function<Book,Book> details,ToIntFunction<Book> count,BiPredicate<Book,Integer> allowed){
        this.details=details;this.count=count;this.allowed=allowed;
    }
    Collection<Book> missingCounts(){return missing.values();}
    void clear(){groups.clear();titles.clear();genres.clear();missing.clear();excluded.clear();}

    private int quality(Book b){
        return (CoverLinks.usable(b.cover)?4:0)+(!b.teller.isEmpty()?2:0)+(!b.intro.isEmpty()?1:0);
    }
    boolean contains(Book b){return groups.containsKey(Discovery.homeKey(b));}
    private void classify(String title,Book b){
        if(!genres.containsKey(title)&&Discovery.matchesChannel(b,2)){
            String genre=Discovery.genre(b);
            if(!genre.equals("未分类"))genres.put(title,genre);
        }
    }
    private Book best(String title){
        Map<String,Book> group=groups.get(title);
        if(excluded.contains(title))return null;
        if(!genres.containsKey(title)&&group.size()>1){
            for(Book raw:group.values()){
                classify(title,details.apply(raw));
                if(genres.containsKey(title))break;
            }
        }
        String genre=genres.get(title);
        Book best=null;
        int most=-1,score=-1;
        for(Book b:group.values()){
            Book view=details.apply(b);
            if(Discovery.news(view)){missing.remove(b.id);continue;}
            if(Discovery.hiddenGenre(view)){
                exclude(title,group);
                return null;
            }
            int n=count.applyAsInt(view);
            Book candidate=n<b.count?b.withCount(n):b;
            if(genre!=null&&!NovelFilter.accepts(view)&&NovelFilter.unlabelled(view)){
                view=view.withCount(n);view.genre=genre;
                candidate=b.withCount(n);candidate.genre=genre;
            }
            if(!allowed.test(view,n)){
                if(n<=0&&b.web&&!Discovery.forChildren(view))missing.put(b.id,b);
                else missing.remove(b.id);
                continue;
            }
            missing.remove(b.id);
            if(best==null||n>most||n==most&&quality(view)>score){
                best=candidate;most=n;score=quality(view);
            }
        }
        return best;
    }
    private void exclude(String title,Map<String,Book> group){
        excluded.add(title);
        for(String id:group.keySet())missing.remove(id);
    }
    boolean merge(List<Book> feed,List<Book> pending,Collection<Book> batch){
        if(batch.isEmpty())return false;
        LinkedHashSet<String> touched=new LinkedHashSet<>();
        for(Book b:batch){
            String title=titles.computeIfAbsent(b.id,id->Discovery.homeKey(b));
            Map<String,Book> group=groups.computeIfAbsent(title,k->new LinkedHashMap<>());
            if(Discovery.news(b)){group.put(b.id,b);touched.add(title);continue;}
            if(Discovery.hiddenGenre(b))exclude(title,group);
            else classify(title,b);
            Book old=group.get(b.id);
            if(old==null||b.count>old.count||b.count==old.count&&quality(b)>quality(old))group.put(b.id,b);
            touched.add(title);
        }
        return reconcile(feed,pending,touched);
    }
    private boolean reconcile(List<Book> feed,List<Book> pending,Set<String> touched){
        boolean changed=update(feed,touched);
        update(pending,touched);
        for(String title:touched){
            Book next=best(title);
            if(next!=null)pending.add(next);
        }
        return changed;
    }
    private boolean update(List<Book> rows,Set<String> touched){
        boolean changed=false;
        for(int i=0;i<rows.size()&&!touched.isEmpty();i++){
            Book old=rows.get(i);
            String title=titles.get(old.id);
            if(!touched.remove(title))continue;
            Book next=best(title);
            if(next==null){rows.remove(i--);changed=true;}
            else if(next.id.equals(old.id)&&next.count==old.count&&next.genre.equals(old.genre)
                    &&next.title.equals(old.title)&&next.cover.equals(old.cover)&&next.teller.equals(old.teller)
                    &&next.intro.equals(old.intro)&&next.siteState==old.siteState)continue;
            else if(next!=old){rows.set(i,next);changed=true;}
        }
        return changed;
    }
    boolean refresh(List<Book> feed,List<Book> pending,Book changed){
        String title=titles.get(changed.id);
        if(title==null)return false;
        Set<String> touched=new HashSet<>();
        touched.add(title);
        return reconcile(feed,pending,touched);
    }
    void refreshAll(List<Book> feed,List<Book> pending){
        reconcile(feed,pending,new LinkedHashSet<>(groups.keySet()));
    }
    Collection<Book> alternatives(Book b){
        Map<String,Book> group=groups.get(titles.getOrDefault(b.id,Discovery.homeKey(b)));
        return group==null?Collections.emptyList():group.values();
    }
    // Let the visible cards load first. Then check alternate web editions for updated totals.
    List<Book> window(List<Book> feed,int start,int end){
        List<Book> visible=new ArrayList<>(),unknown=new ArrayList<>();
        for(int i=Math.max(0,start);i<Math.min(end,feed.size());i++){
            Book row=feed.get(i);visible.add(row);
            for(Book other:alternatives(row))
                if(!other.id.equals(row.id)&&other.web)unknown.add(other);
        }
        visible.addAll(unknown);
        return visible;
    }
}
