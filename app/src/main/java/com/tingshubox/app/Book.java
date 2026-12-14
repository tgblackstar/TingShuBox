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
    String intro="",genre="";
    String discoveryKey;
    Book describe(JSONObject obj){
        intro=obj.optString("intro",obj.optString("description",obj.optString("summary",""))).replaceAll("<[^>]*>","").trim();
        genre=obj.optString("category_name",obj.optString("genre",""));
        return this;
    }

    public Book(String id, String title, String teller, String author, String cover, int count) {
        this.id = id == null ? "" : id;
        this.title = title == null ? "" : title;
        this.teller = teller == null ? "" : teller;
        this.author = author == null ? "" : author;
        this.cover = cover == null ? "" : cover;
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
            out.put("count", count).put("intro",intro).put("genre",genre);
        } catch (JSONException ignored) { }
        return out;
    }

    public boolean available() { return id.matches("album:[1-9][0-9]*"); }

    public Book withCount(int updated) {
        Book copy=new Book(id,title,teller,author,cover,updated);copy.intro=intro;copy.genre=genre;return copy;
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

