package com.tingshubox.app;

import java.io.IOException;
import java.util.List;
import org.json.JSONObject;

// Run with Java 17, org.json and the three platform-independent model classes.
public final class CatalogCheck {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        Catalog275 catalog = new Catalog275((path, ref) -> {
            if (path.startsWith("/tingyou-app/")) {
                check(path.equals("/tingyou-app/search?keyword=%E6%8D%9E%E5%B0%B8%E4%BA%BA&page=1&client=h5"));
                return new JSONObject("""
                {"code":200,"data":{"has_more":true,"items":[
                  {"id":"25","album_id":0,"extracted":false,"title":"暂未开放"},
                  {"id":"9999","album_id":81,"extracted":true,"title":"演播版","count":2}]}}
                """);
            }
            check(path.startsWith("/api/albums/81/tracks?user_id=-1&page="));
            check(path.endsWith("&page_size=2000"));
            return new JSONObject(path.contains("page=1&") ?
                "{\"total\":2,\"data\":[{\"id\":301,\"track_no\":1}]}" :
                "{\"total\":2,\"data\":[{\"id\":301,\"track_no\":1},{\"id\":304,\"track_no\":2}]}");
        });
        Catalog275.Results result = catalog.search("捞尸人", 1);
        check(result.more && result.books.size() == 2);
        Book first = Book.fromJson(result.books.get(0).toJson());
        check(first.available() && !result.books.get(1).available());
        List<Track> tracks = catalog.tracks(first, null);
        check(tracks.size() == 2 && tracks.get(1).sourceUri.equals("https://m.i275.com/api/audio/304"));
        for (int status : new int[]{200,404,429,503}) {
            try {
                Catalog275.parse(status, "<html>nginx</html>");
                throw new AssertionError();
            } catch (IOException expected) {
                check(!expected.getMessage().contains("nginx"));
            }
        }
        try {
            catalog.search("  ",1);
            throw new AssertionError("Blank search sent");
        } catch(IOException expected) {}
        Catalog275 feed = new Catalog275((path, ref) -> {
            if(path.contains("tracks?")) {
                check(path.endsWith("page_size=1"));
                return new JSONObject("{\"total\":403}");
            }
            check(path.equals("/tingyou-app/rank?type=play&limit=10") ||
                path.equals("/tingyou-app/rank?type=extract&limit=20"));
            return new JSONObject("""
                {"data":{"items":[{"title":"未入库","album_id":0,"extracted":false},
                 {"album_id":31,"title":"书名｜演播版","cover_url":"/img/a.png","extracted":true}]}}
                """);
        });
        for(boolean popular : new boolean[]{true,false}) {
            List<Book> books=feed.rank(popular).books;
            check(books.size()==1);
            Book b=books.get(0);
            check(b.shortTitle().equals("书名") && b.cover.equals("/img/a.png") && feed.count(b)==403);
        }
        System.out.println("CatalogCheck OK");
    }
}
