package com.tingshubox.app;

import android.net.Uri;
import org.json.JSONObject;

public final class Track {
    public final int number;
    public final String title;
    public final String sourceUri;

    public Track(int number, String title, String sourceUri) {
        this.number = number;
        this.title = title == null ? "" : title;
        this.sourceUri = sourceUri == null ? "" : sourceUri;
    }

    public static Track remote(JSONObject item, int fallbackNumber) {
        int number = item.optInt("track_no", fallbackNumber);
        if (number <= 0) number = fallbackNumber;
        String title = item.optString("title", "");
        if (title.isEmpty()) title = "第" + number + "集";
        return new Track(number, title, "");
    }

    public String url(String remoteAlbumId) {
        if (!sourceUri.isEmpty()) return sourceUri;
        return new Uri.Builder()
                .scheme("https").authority("api.365ting.com")
                .appendPath("tingyou").appendPath("stream")
                .appendQueryParameter("album", remoteAlbumId)
                .appendQueryParameter("idx", String.valueOf(number))
                .build().toString();
    }
}
