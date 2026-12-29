package com.feiniu.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlaybackPolicyTest {
    @Test
    public void watchedThresholdRequiresActualPlayback() {
        assertFalse(PlaybackPolicy.shouldMarkWatched(0L));
        assertFalse(PlaybackPolicy.shouldMarkWatched(4999L));
        assertTrue(PlaybackPolicy.shouldMarkWatched(5000L));
        assertTrue(PlaybackPolicy.shouldMarkWatched(60000L));
    }

    @Test
    public void resumePositionResumesInMiddle() {
        long duration = 28 * 60 * 1000L;
        assertEquals(30000L, PlaybackPolicy.resumePosition(30000L, duration));
        assertEquals(1L, PlaybackPolicy.resumePosition(1L, duration));
    }

    @Test
    public void resumePositionRestartsWhenNearEndOrFinished() {
        long duration = 100000L;
        assertEquals(0L, PlaybackPolicy.resumePosition(0L, duration));
        assertEquals(0L, PlaybackPolicy.resumePosition(duration - 5000L, duration));
        assertEquals(0L, PlaybackPolicy.resumePosition(duration - 10000L, duration));
        assertEquals(0L, PlaybackPolicy.resumePosition(duration, duration));
        assertEquals(0L, PlaybackPolicy.resumePosition(96000L, duration));
    }

    @Test
    public void resumePositionWithoutKnownDuration() {
        assertEquals(120000L, PlaybackPolicy.resumePosition(120000L, 0L));
        assertEquals(0L, PlaybackPolicy.resumePosition(0L, 0L));
    }
}
