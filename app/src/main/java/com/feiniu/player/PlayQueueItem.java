package com.feiniu.player;

import java.io.Serializable;

/** One playable entry in the queue passed from a directory or the favorites list to the player. */
public class PlayQueueItem implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String guid;
    public final String title;
    public final String type;
    public final String poster;

    public PlayQueueItem(String guid, String title, String type, String poster) {
        this.guid = guid == null ? "" : guid;
        this.title = title == null ? "" : title;
        this.type = type == null ? "" : type;
        this.poster = poster == null ? "" : poster;
    }
}
