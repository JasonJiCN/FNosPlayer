package com.feiniu.player;

/** Backoff policy for silent playback reconnection after transient network/link failures. */
public final class PlaybackRecoveryPolicy {
    private static final long[] RETRY_DELAYS_MS = {400L, 1000L, 2000L, 4000L, 6000L};
    public static final long RESET_AFTER_PLAYING_MS = 5000L;

    private PlaybackRecoveryPolicy() {
    }

    public static int maxAttempts() {
        return RETRY_DELAYS_MS.length;
    }

    /** @param attempt 1-based attempt number; returns -1 when no attempts remain. */
    public static long delayMsForAttempt(int attempt) {
        if (attempt < 1 || attempt > RETRY_DELAYS_MS.length) {
            return -1L;
        }
        return RETRY_DELAYS_MS[attempt - 1];
    }

    /** Once playback has run continuously for 5s, a later failure starts a fresh retry budget. */
    public static boolean shouldResetAttempts(long continuousPlayingMs) {
        return continuousPlayingMs >= RESET_AFTER_PLAYING_MS;
    }
}
