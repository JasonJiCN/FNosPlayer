package com.feiniu.player;

import org.json.JSONArray;
import org.json.JSONObject;

/** One row of the media browser (library root, directory, movie, episode or video). */
public class MediaItem {
    public String guid = "";
    public String title = "";
    public String type = "";
    public String poster = "";
    public String singleChildGuid = "";
    public String playItemGuid = "";
    public String parentGuid = "";
    public boolean canPlay;
    public long durationSec;

    public static MediaItem fromJson(JSONObject o) {
        MediaItem item = new MediaItem();
        if (o == null) {
            return item;
        }
        item.guid = o.optString("guid", "");
        item.title = o.optString("title", "");
        if (item.title.isEmpty()) {
            item.title = o.optString("file_name", "");
        }
        if (item.title.isEmpty()) {
            item.title = o.optString("tv_title", "");
        }
        item.type = o.optString("type", "");
        item.singleChildGuid = o.optString("single_child_guid", "");
        item.playItemGuid = o.optString("play_item_guid", "");
        item.parentGuid = o.optString("parent_guid", "");
        item.canPlay = o.optInt("can_play", 0) == 1;
        item.durationSec = o.optLong("duration", 0);
        item.poster = extractPoster(o);
        return item;
    }

    /** The API uses different fields for posters depending on the item type. */
    public static String extractPoster(JSONObject o) {
        if (o == null) {
            return "";
        }
        String[] keys = {"poster", "posters", "still_path", "backdrops"};
        for (String key : keys) {
            Object raw = o.opt(key);
            if (raw instanceof JSONArray) {
                JSONArray array = (JSONArray) raw;
                if (array.length() > 0) {
                    String value = array.optString(0, "");
                    if (!value.isEmpty()) {
                        return value;
                    }
                }
            } else if (raw instanceof String) {
                String value = (String) raw;
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        JSONArray list = o.optJSONArray("poster_list");
        if (list != null && list.length() > 0) {
            String value = list.optString(0, "");
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    public String typeLabel() {
        switch (type) {
            case "Directory":
                return "文件夹";
            case "TV":
                return "剧集";
            case "Season":
                return "季";
            case "Episode":
                return "单集";
            case "Movie":
                return "电影";
            case "Video":
                return "视频";
            case "MediaDB":
                return "媒体库";
            default:
                return type.isEmpty() ? "视频" : type;
        }
    }

    public boolean isEpisodeOrVideo() {
        return "Episode".equals(type) || "Video".equals(type);
    }

    /** Whether this row can be played directly instead of opening another directory level. */
    public boolean isLeafPlayable() {
        return "Movie".equals(type) || isEpisodeOrVideo();
    }
}
