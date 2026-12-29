package com.feiniu.player;

import org.json.JSONObject;

/** Locally stored favorite. */
public class FavoriteItem {
    public String guid = "";
    public String title = "";
    public String type = "";
    public String poster = "";

    public FavoriteItem() {
    }

    public FavoriteItem(String guid, String title, String type, String poster) {
        this.guid = guid == null ? "" : guid;
        this.title = title == null ? "" : title;
        this.type = type == null ? "" : type;
        this.poster = poster == null ? "" : poster;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("guid", guid);
            o.put("title", title);
            o.put("type", type);
            o.put("poster", poster);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static FavoriteItem fromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        String guid = o.optString("guid", "");
        if (guid.isEmpty()) {
            return null;
        }
        return new FavoriteItem(guid, o.optString("title", ""), o.optString("type", ""),
                o.optString("poster", ""));
    }

    public String typeLabel() {
        switch (type == null ? "" : type) {
            case "Movie":
                return "电影";
            case "Episode":
                return "单集";
            case "Video":
                return "视频";
            case "TV":
                return "剧集";
            case "Season":
                return "季";
            default:
                return type == null || type.isEmpty() ? "视频" : type;
        }
    }
}
