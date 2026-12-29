package com.feiniu.player;

/** Resolved playback information: metadata plus a fresh HLS URL. */
public class PlaybackData {
    public String guid = "";
    public String title = "";
    public String type = "";
    public String poster = "";
    public String playLink = "";
    public String fullUrl = "";
    public long durationSec;
    public long resumePositionMs;
}
