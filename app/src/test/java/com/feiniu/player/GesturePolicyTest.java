package com.feiniu.player;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GesturePolicyTest {
    @Test
    public void detectsVerticalModeByTouchDownHalf() {
        float slop = 10f;
        float width = 1080f;
        assertEquals(GesturePolicy.MODE_NONE,
                GesturePolicy.detectMode(3f, 4f, slop, 200f, width));
        assertEquals(GesturePolicy.MODE_BRIGHTNESS,
                GesturePolicy.detectMode(2f, -30f, slop, 200f, width));
        assertEquals(GesturePolicy.MODE_VOLUME,
                GesturePolicy.detectMode(-2f, 30f, slop, 800f, width));
        assertEquals(GesturePolicy.MODE_HORIZONTAL,
                GesturePolicy.detectMode(40f, -20f, slop, 200f, width));
        assertEquals(GesturePolicy.MODE_HORIZONTAL,
                GesturePolicy.detectMode(-40f, 20f, slop, 800f, width));
    }

    @Test
    public void brightnessSwipeClampsBetweenZeroAndOne() {
        float height = 1000f;
        assertEquals(0.6f, GesturePolicy.adjustBrightness(0.5f, -60f, height), 0.001f);
        assertEquals(0.4f, GesturePolicy.adjustBrightness(0.5f, 60f, height), 0.001f);
        assertEquals(1f, GesturePolicy.adjustBrightness(0.9f, -500f, height), 0.001f);
        assertEquals(0f, GesturePolicy.adjustBrightness(0.1f, 500f, height), 0.001f);
        assertEquals(50, GesturePolicy.brightnessPercent(0.5f));
        assertEquals(100, GesturePolicy.brightnessPercent(2f));
        assertEquals(0, GesturePolicy.brightnessPercent(-1f));
    }

    @Test
    public void volumeSwipeAdjustsAndClampsToStreamMax() {
        float height = 1000f;
        assertEquals(8, GesturePolicy.adjustVolume(5, 15, -120f, height));
        assertEquals(2, GesturePolicy.adjustVolume(5, 15, 120f, height));
        assertEquals(15, GesturePolicy.adjustVolume(14, 15, -500f, height));
        assertEquals(0, GesturePolicy.adjustVolume(1, 15, 500f, height));
        assertEquals(67, GesturePolicy.volumePercent(10, 15));
        assertEquals(100, GesturePolicy.volumePercent(20, 15));
        assertEquals(0, GesturePolicy.volumePercent(5, 0));
    }
}
