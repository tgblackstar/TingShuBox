package com.tingshubox.app;

import org.json.JSONObject;

public final class Track {
    public final int number;
    public final String title;
    public final String sourceUri;

    final String[] streams;
    public final int seconds;
    final long playCount;
    final String created;

    public Track(int number, String title, String sourceUri) {
        this(number, title, sourceUri, 0);
    }

    public Track(int number, String title, String sourceUri, int seconds) {
        this(number,title,sourceUri,seconds,-1,"");
    }
    private Track(int number,String title,String sourceUri,int seconds,long plays,String created,String... streams) {
        this.streams=streams;
        this.playCount=plays;
        this.created=created;
        this.seconds = seconds;
        this.number = number;
        this.title = title == null ? "" : title;
        this.sourceUri = sourceUri == null ? "" : sourceUri;
    }

    public static Track remote(JSONObject item, int fallbackNumber) {
        int number = item.optInt("track_no", fallbackNumber);
        if (number <= 0) number = fallbackNumber;
        String title = item.optString("title", "");
        if (title.isEmpty()) title = "第" + number + "集";
        return new Track(number, title, Catalog275.HOST + "/api/audio/" + item.optLong("id"), item.optInt("duration"),
                item.optLong("play_count",-1),item.optString("created_at",""),
                AlbumData.alternate(item.optString("audio_url2")),AlbumData.alternate(item.optString("audio_url")));
    }
}
