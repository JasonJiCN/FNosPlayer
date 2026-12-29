package com.feiniu.player;

import org.json.JSONObject;

/** A media library returned by /v/api/v1/mediadb/list. */
public class Library {
    public String guid = "";
    public String title = "";
    public String category = "";
    public String poster = "";

    public static Library fromJson(JSONObject o) {
        Library lib = new Library();
        if (o == null) {
            return lib;
        }
        lib.guid = o.optString("guid", "");
        lib.title = o.optString("title", "");
        lib.category = o.optString("category", "");
        lib.poster = MediaItem.extractPoster(o);
        return lib;
    }

    public String categoryLabel() {
        switch (category) {
            case "Movie":
                return "影视";
            case "TV":
                return "剧集";
            case "Others":
                return "其他";
            case "IPTV":
                return "直播";
            case "Music":
                return "音乐";
            default:
                return category.isEmpty() ? "媒体库" : category;
        }
    }
}
