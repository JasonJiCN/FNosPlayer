package com.feiniu.player;

/**
 * Pure rules for local playback progress and "watched" marks.
 *
 * <ul>
 *   <li>A leaf video is considered watched once actual playback reaches
 *       {@link #WATCHED_THRESHOLD_MS} (5 seconds). Simply opening a video does not mark it.</li>
 *   <li>When reopening, the saved position is resumed unless it is at/near the end:
 *       remaining time &le; 10 seconds or progress &ge; 95%. In that case playback starts at 0
 *       so the user does not get stuck at the end credits.</li>
 * </ul>
 */
public final class PlaybackPolicy {
    public static final long WATCHED_THRESHOLD_MS = 5000L;
    public static final long NEAR_END_REMAINING_MS = 10000L;
    public static final double NEAR_END_RATIO = 0.95d;

    private PlaybackPolicy() {
    }

    public static boolean shouldMarkWatched(long positionMs) {
        return positionMs >= WATCHED_THRESHOLD_MS;
    }

    /**
     * @param savedPositionMs last saved playback position
     * @param durationMs      known duration (saved or from the server), or 0 when unknown
     * @return position to start from (0 means start from the beginning)
     */
    public static long resumePosition(long savedPositionMs, long durationMs) {
        if (savedPositionMs <= 0) {
            return 0L;
        }
        if (durationMs > 0) {
            if (savedPositionMs >= durationMs) {
                return 0L;
            }
            if (durationMs - savedPositionMs <= NEAR_END_REMAINING_MS) {
                return 0L;
            }
            if (savedPositionMs >= (long) (durationMs * NEAR_END_RATIO)) {
                return 0L;
            }
        }
        return savedPositionMs;
    }
}
