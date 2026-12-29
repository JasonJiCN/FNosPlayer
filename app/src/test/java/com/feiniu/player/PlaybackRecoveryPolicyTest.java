package com.feiniu.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlaybackRecoveryPolicyTest {
    @Test
    public void retryDelaysAreBoundedAndOrdered() {
        assertEquals(5, PlaybackRecoveryPolicy.maxAttempts());
        assertEquals(400L, PlaybackRecoveryPolicy.delayMsForAttempt(1));
        assertEquals(1000L, PlaybackRecoveryPolicy.delayMsForAttempt(2));
        assertEquals(2000L, PlaybackRecoveryPolicy.delayMsForAttempt(3));
        assertEquals(4000L, PlaybackRecoveryPolicy.delayMsForAttempt(4));
        assertEquals(6000L, PlaybackRecoveryPolicy.delayMsForAttempt(5));
    }

    @Test
    public void exhaustedOrInvalidAttemptsReturnMinusOne() {
        assertEquals(-1L, PlaybackRecoveryPolicy.delayMsForAttempt(0));
        assertEquals(-1L, PlaybackRecoveryPolicy.delayMsForAttempt(-2));
        assertEquals(-1L, PlaybackRecoveryPolicy.delayMsForAttempt(6));
    }

    @Test
    public void attemptsResetOnlyAfterContinuousPlayback() {
        assertFalse(PlaybackRecoveryPolicy.shouldResetAttempts(0L));
        assertFalse(PlaybackRecoveryPolicy.shouldResetAttempts(4999L));
        assertTrue(PlaybackRecoveryPolicy.shouldResetAttempts(5000L));
    }
}
