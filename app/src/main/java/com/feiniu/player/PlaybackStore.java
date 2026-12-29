package com.feiniu.player;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persistent per-item playback position and watched flag. Stored in private SharedPreferences;
 * explicit saves use commit() so pause/exit/switch/background events are durable.
 */
public final class PlaybackStore {
    private static final String PREFS = "feiniu_playback";
    private static final String KEY_POS_PREFIX = "pos_";
    private static final String KEY_DUR_PREFIX = "dur_";
    private static final String KEY_WATCHED_PREFIX = "watched_";

    private PlaybackStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String posKey(String guid) {
        return KEY_POS_PREFIX + guid;
    }

    private static String durKey(String guid) {
        return KEY_DUR_PREFIX + guid;
    }

    private static String watchedKey(String guid) {
        return KEY_WATCHED_PREFIX + guid;
    }

    /** Saves the current position; marks the item watched once the position reaches 5 seconds. */
    public static synchronized void saveProgress(Context context, String guid,
                                                 long positionMs, long durationMs) {
        if (guid == null || guid.isEmpty()) {
            return;
        }
        long pos = Math.max(0L, positionMs);
        long dur = Math.max(0L, durationMs);
        SharedPreferences.Editor editor = prefs(context).edit();
        editor.putLong(posKey(guid), pos);
        if (dur > 0) {
            editor.putLong(durKey(guid), dur);
        }
        if (PlaybackPolicy.shouldMarkWatched(pos)) {
            editor.putBoolean(watchedKey(guid), true);
        }
        editor.commit();
    }

    /** Called when playback reaches the end: clear resume position, keep watched = true. */
    public static synchronized void markFinished(Context context, String guid, long durationMs) {
        if (guid == null || guid.isEmpty()) {
            return;
        }
        SharedPreferences.Editor editor = prefs(context).edit();
        editor.putLong(posKey(guid), 0L);
        if (durationMs > 0) {
            editor.putLong(durKey(guid), durationMs);
        }
        editor.putBoolean(watchedKey(guid), true);
        editor.commit();
    }

    public static synchronized boolean isWatched(Context context, String guid) {
        return guid != null && !guid.isEmpty()
                && prefs(context).getBoolean(watchedKey(guid), false);
    }

    /** Whether this item has any saved local state (position or watched flag). */
    public static synchronized boolean hasSavedState(Context context, String guid) {
        if (guid == null || guid.isEmpty()) {
            return false;
        }
        SharedPreferences p = prefs(context);
        return p.contains(posKey(guid)) || p.contains(watchedKey(guid));
    }

    public static synchronized long getResumePositionMs(Context context, String guid,
                                                        long durationHintMs) {
        if (guid == null || guid.isEmpty()) {
            return 0L;
        }
        SharedPreferences p = prefs(context);
        long pos = p.getLong(posKey(guid), 0L);
        if (pos <= 0) {
            return 0L;
        }
        long dur = p.getLong(durKey(guid), 0L);
        if (dur <= 0) {
            dur = Math.max(0L, durationHintMs);
        }
        return PlaybackPolicy.resumePosition(pos, dur);
    }
}
