package com.tingshubox.app;

import android.content.SharedPreferences;
import java.util.*;

/** One immutable view of the last visit, even if the initial catalogue arrives in stages. */
final class HomeRotation {
    static final int WINDOW=12;
    private final SharedPreferences prefs;
    private final String key,priorSource,priorTitle,priorId;
    private final Set<String> recent,previous,older,other;
    // Remember the quick-start rows as well as the full catalogue for this visit.
    private final Set<String> displayed=new HashSet<>();
    private final long turn;
    private final int channel;
    private final Map<String,String> titles=new HashMap<>();

    HomeRotation(SharedPreferences prefs,int channel){
        this.prefs=prefs;this.channel=channel;
        key="home_rotation_"+channel;
        turn=prefs.getLong(key+"_turn",0)+1;
        priorId=prefs.getString(key+"_id","");
        priorSource=prefs.getString(key+"_source","");
        priorTitle=prefs.getString(key+"_title","");
        recent=prefs.getStringSet(key+"_recent",Collections.emptySet());
        previous=channel==4?Collections.emptySet():prefs.getStringSet(key+"_previous",Collections.emptySet());
        older=channel==4?Collections.emptySet():prefs.getStringSet(key+"_older",Collections.emptySet());
        other=prefs.getStringSet("home_last_visible",Collections.emptySet());
    }
    private String title(Book book){
        String value=titles.get(book.id);
        if(value==null){
            value=CardDetails.title(book).split("[|丨｜]",2)[0].replace(" ","").replace("《","").replace("》","").toLowerCase(Locale.ROOT);
            if(value.isEmpty())value=book.id;
            titles.put(book.id,value);
        }
        return value;
    }

    // Feed is already filtered and deduplicated. Interleave independent source queues.
    void arrange(List<Book> feed){
        if(channel==1||feed.isEmpty())return;
        EnumMap<BookSource,List<Book>> groups=new EnumMap<>(BookSource.class);
        for(Book b:feed){
            BookSource site=BookSource.of(b);
            if(site==null)throw new IllegalArgumentException("Unknown home source");
            groups.computeIfAbsent(site,k->new ArrayList<>()).add(b);
        }
        List<BookSource> order=new ArrayList<>(groups.keySet());
        int first=Math.floorMod((int)(turn-1),order.size());
        for(int i=0;i<order.size();i++)if(order.get(i).key.equals(priorSource))first=(i+1)%order.size();
        Collections.rotate(order,-first);
        for(BookSource site:order){
            List<Book> books=groups.get(site);
            // Latest arrives sorted by update time. Vary only the head of each source.
            if(channel==0){
                int n=Math.min(books.size(),WINDOW+4);
                Collections.rotate(books.subList(0,n),-(int)((turn-1)%n));
            }else Collections.shuffle(books,new Random(turn*1000003L+site.key.hashCode()*31L+channel));
        }
        ArrayList<Book> arranged=new ArrayList<>(feed.size());
        Set<String> seen=new HashSet<>(),used=new HashSet<>();
        // Prefer new titles, including when the same book has several narrators.
        for(int pass=0;pass<6 && arranged.size()<WINDOW;pass++){
            boolean progressed;
            do{
                progressed=false;
                for(BookSource site:order){
                    for(Book b:groups.get(site)){
                        if(used.contains(b.id))continue;
                        String name=title(b);
                        if(seen.contains(name)||pass<1&&other.contains(name)
                                ||pass<2&&older.contains(name)||pass<3&&previous.contains(name)
                                ||pass<4&&recent.contains(name)||pass<5&&name.equals(priorTitle))continue;
                        used.add(b.id);seen.add(name);arranged.add(b);progressed=true;
                        break;
                    }
                    if(arranged.size()>=WINDOW)break;
                }
            }while(progressed&&arranged.size()<WINDOW);
        }
        // Even a single-title library may have multiple editions.
        if(arranged.size()==1&&feed.size()>1&&arranged.get(0).id.equals(priorId)){
            Book alternative=feed.get(0).id.equals(arranged.get(0).id)?feed.get(1):feed.get(0);
            used.clear();used.add(alternative.id);arranged.set(0,alternative);
        }
        Book leader=arranged.get(0);
        displayed.addAll(seen);
        SharedPreferences.Editor edit=prefs.edit();
        if(channel!=4)edit.putStringSet(key+"_older",previous).putStringSet(key+"_previous",recent);
        edit.putLong(key+"_turn",turn).putString(key+"_source",BookSource.of(leader).key)
            .putString(key+"_title",title(leader)).putString(key+"_id",leader.id)
            .putStringSet(key+"_recent",new HashSet<>(displayed)).putStringSet("home_last_visible",seen).apply();
        ArrayDeque<Iterator<Book>> queues=new ArrayDeque<>();
        for(BookSource site:order)queues.add(groups.get(site).iterator());
        while(!queues.isEmpty()){
            Iterator<Book> it=queues.remove();
            while(it.hasNext()){
                Book b=it.next();
                if(!used.contains(b.id)){arranged.add(b);break;}
            }
            if(it.hasNext())queues.add(it);
        }
        feed.clear();feed.addAll(arranged);
    }
}
