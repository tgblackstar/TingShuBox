package com.tingshubox.app;

import org.json.JSONException;
import org.json.JSONObject;

public final class Book {
    public final String id;
    public final String title;
    public final String teller;
    public final String author;
    public final String cover;
    public final int count;
    String intro="",genre="",alternateCover="";
    Boolean homeNovel,homeRomance,homeNews,homeOffice,homeKids,homeUnknown;
    BookSource source;
    String rotationTitle;
    boolean newsMetadata,childMetadata,romanceMetadata,officeBusinessMetadata;
    String discoveryKey,homeKey,homeGenre,siteDate="";
    int siteState;
    private static final java.util.regex.Pattern LOCAL=java.util.regex.Pattern.compile("album:[1-9][0-9]*");
    final boolean web,available;
    void addTags(String tags){
        if(tags.isEmpty())return;
        newsMetadata|=Discovery.newsTags(tags);
        romanceMetadata|=Discovery.romanceTags(tags);
        officeBusinessMetadata|=Discovery.officeBusinessTags(tags);
    }
    Book describe(JSONObject obj){
        newsMetadata=obj.optBoolean("news_metadata");
        romanceMetadata=obj.optBoolean("romance_metadata");
        officeBusinessMetadata=obj.optBoolean("office_business_metadata");
        addTags(obj.optString("tags"));
        addTags(obj.optString("category_name"));
        addTags(obj.optString("category"));
        addTags(obj.optString("genre"));
        alternateCover=obj.optString("cover_alt","");
        intro=obj.optString("intro",obj.optString("description",obj.optString("summary",""))).replaceAll("<[^>]*>","").trim();
        siteState=obj.optInt("site_state");siteDate=obj.optString("site_date");
        genre=obj.optString("category_name",obj.optString("genre",""));
        return this;
    }

    public Book(String id, String title, String teller, String author, String cover, int count) {
        this.id = id == null ? "" : id;
        web=WebBooks.album(this.id);available=web||LOCAL.matcher(this.id).matches();
        this.title = title == null ? "" : title;
        this.teller = teller == null ? "" : teller;
        this.author = author == null ? "" : author;
        this.cover = cover == null || (!web && this.id.startsWith("web:")) ? "" : cover;
        this.count = count;
    }

    public static Book fromJson(JSONObject json) {
        return new Book(json.optString("id"), json.optString("title"),
                json.optString("teller"), json.optString("author"),
                json.optString("cover_url"), json.optInt("count", 0)).describe(json);
    }

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("id", id);
            out.put("title", title);
            out.put("teller", teller);
            out.put("author", author);
            out.put("cover_url", cover);
            if(newsMetadata)out.put("news_metadata",true);
            if(romanceMetadata)out.put("romance_metadata",true);
            if(officeBusinessMetadata)out.put("office_business_metadata",true);
            if(!alternateCover.isEmpty())out.put("cover_alt",alternateCover);
            if(web)out.put("site_state",siteState).put("site_date",siteDate);
            out.put("count", count).put("intro",intro).put("genre",genre);
        } catch (JSONException ignored) { }
        return out;
    }

    public boolean available() { return available; }

    public Book withCount(int updated) {
        Book copy=new Book(id,title,teller,author,cover,updated);copy.newsMetadata=newsMetadata;copy.romanceMetadata=romanceMetadata;copy.officeBusinessMetadata=officeBusinessMetadata;copy.childMetadata=childMetadata;copy.alternateCover=alternateCover;copy.intro=intro;copy.genre=genre;copy.siteState=siteState;copy.siteDate=siteDate;return copy;
    }

    public String shortTitle() {
        String name = title.split("[|｜丨]", 2)[0].trim();
        return name.isEmpty() ? title : name;
    }

    public String byline() {
        if (author.isEmpty() || author.equals(teller)) return teller.isEmpty() ? "有声书" : teller + " 演播";
        return author + " 著" + (teller.isEmpty() ? "" : "   ·   " + teller + " 演播");
    }

    public String subtitle() {
        String artist = teller.isEmpty() ? (author.isEmpty() ? "未知演播" : author) : teller;
        return artist + (count > 0 ? ("  ·  " + count + "集") : "");
    }
}

