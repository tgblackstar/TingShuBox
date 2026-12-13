package com.tingshubox.app;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** All mutations run on the main thread, including callbacks from the playback service. */
final class Listening {
    static final String LOCAL = "LOCAL_MEDIA";
    static final String KEY = "listening_order";
    static final class Entry {
        final Book book;
        final String track, uri;
        final int index;
        final long position, duration, time;
        Entry(SharedPreferences prefs, Book book) {
            this.book=book;
            String id=book.id;
            track=prefs.getString("track_"+id,"");
            uri=prefs.getString("uri_"+id,"");
            index=prefs.getInt("index_"+id,0);
            position=prefs.getLong("position_"+id,0);
            duration=prefs.getLong("duration_"+id,0);
            time=prefs.getLong("time_"+id,0);
        }
        int resolve(List<Track> tracks) {
            if(!uri.isEmpty()) {
                for(int i=0;i<tracks.size();i++) if(tracks.get(i).sourceUri.equals(uri)) return i;
                return -1;
            }
            return index>=0 && index<tracks.size() ? index : -1;
        }
        boolean matches(int i,Track t) { return uri.isEmpty()?index==i:uri.equals(t.sourceUri); }
    }
    static Book local(Track track) {
        return new Book("local:"+track.sourceUri,track.title,"本地音频","","",1);
    }
    static List<Book> read(SharedPreferences prefs,String key) {
        List<Book> books=new ArrayList<>();
        try {
            JSONArray a=new JSONArray(prefs.getString(key,"[]"));
            for(int i=0;i<a.length();i++) if(a.optJSONObject(i)!=null) books.add(Book.fromJson(a.optJSONObject(i)));
        } catch(JSONException ignored) {}
        return books;
    }
    static String encode(List<Book> books) {
        JSONArray a=new JSONArray();
        for(Book b:books) a.put(b.toJson());
        return a.toString();
    }
    static void save(SharedPreferences prefs,Book b,Track track,int index,long pos,long duration,boolean promote) {
        String id=b.id;
        SharedPreferences.Editor editor=prefs.edit();
        if(promote) {
            List<Book> books=read(prefs,KEY);
            books.removeIf(old->old.id.equals(id));
            books.add(0,b);
            editor.putString(KEY,encode(books));
        }
        editor.putInt("index_"+id,index).putString("uri_"+id,track.sourceUri)
                .putString("track_"+id,track.title).putLong("position_"+id,Math.max(0,pos))
                .putLong("duration_"+id,Math.max(0,duration)).putLong("time_"+id,System.currentTimeMillis()).apply();
    }
    static void forget(SharedPreferences prefs,String id) {
        List<Book> books=read(prefs,KEY);
        SharedPreferences.Editor editor=prefs.edit();
        for(Book b:books) if(id==null || b.id.equals(id)) {
            for(String key:new String[]{"index_","uri_","track_","position_","duration_","time_"}) editor.remove(key+b.id);
        }
        books.removeIf(b->id==null || b.id.equals(id));
        editor.putString(KEY,encode(books)).apply();
    }
}
