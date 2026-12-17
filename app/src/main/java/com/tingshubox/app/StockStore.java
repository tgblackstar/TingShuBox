package com.tingshubox.app;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.JSONObject;
import java.util.*;

/** Metadata only. Playback addresses must be obtained from the current directory. */
final class StockStore extends SQLiteOpenHelper {
    StockStore(Context c){super(c.getApplicationContext(),"discover41.db",null,2);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE items(id TEXT PRIMARY KEY, book TEXT NOT NULL, checked INTEGER, due INTEGER, misses INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        if(oldVersion<2)db.execSQL("UPDATE items SET checked=0,due=0,misses=0 WHERE id LIKE 'web:%'");
    }
    static final class Row {
        final Book book;
        final long checked,due;
        final int misses;
        Row(Book book,long checked,long due,int misses){
            this.book=book;this.checked=checked;this.due=due;this.misses=misses;
        }
    }
    void save(Collection<Row> rows,boolean onlyNew){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            for(Row r:rows){
                ContentValues v=new ContentValues();
                v.put("id",r.book.id);v.put("book",r.book.toJson().toString());
                v.put("checked",r.checked);v.put("due",r.due);v.put("misses",r.misses);
                db.insertWithOnConflict("items",null,v,onlyNew?SQLiteDatabase.CONFLICT_IGNORE:SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    List<Row> read(){
        List<Row> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT book,checked,due,misses FROM items ORDER BY checked DESC,rowid",null)){
            while(c.moveToNext())try{
                Book b=Book.fromJson(new JSONObject(c.getString(0)));
                if(!b.available())continue;
                Discovery.prepare(b);
                out.add(new Row(b,c.getLong(1),c.getLong(2),c.getInt(3)));
            }catch(org.json.JSONException ignored){}
        }
        return out;
    }
}
