package com.feiniu.player;

/** Pure rules for player brightness/volume swipe gestures (left/right half vertical swipes). */
public final class GesturePolicy {
    public static final int MODE_NONE = 0;
    public static final int MODE_BRIGHTNESS = 1;
    public static final int MODE_VOLUME = 2;
    public static final int MODE_HORIZONTAL = 3;

    /** A swipe across 60% of the view height covers the full 0..100% adjustment range. */
    public static final float SWIPE_RANGE_FRACTION = 0.6f;

    private GesturePolicy() {
    }

    /**
     * Determines which gesture (if any) a touch has become.
     * Horizontal swipes are ignored; vertical swipes use the touch-down X position to choose
     * brightness (left half) or volume (right half).
     */
    public static int detectMode(float dx, float dy, float touchSlop,
                                 float downX, float viewWidth) {
        if (Math.abs(dx) < touchSlop && Math.abs(dy) < touchSlop) {
            return MODE_NONE;
        }
        if (Math.abs(dx) >= Math.abs(dy)) {
            return MODE_HORIZONTAL;
        }
        return downX < viewWidth / 2f ? MODE_BRIGHTNESS : MODE_VOLUME;
    }

    public static float adjustBrightness(float startBrightness, float dy, float viewHeight) {
        float height = Math.max(1f, viewHeight);
        float delta = -dy / (height * SWIPE_RANGE_FRACTION);
        return clamp(startBrightness + delta, 0f, 1f);
    }

    public static int adjustVolume(int startVolume, int maxVolume, float dy, float viewHeight) {
        if (maxVolume <= 0) {
            return 0;
        }
        float height = Math.max(1f, viewHeight);
        float delta = -dy / (height * SWIPE_RANGE_FRACTION) * maxVolume;
        int target = Math.round(startVolume + delta);
        return Math.max(0, Math.min(maxVolume, target));
    }

    public static int brightnessPercent(float brightness) {
        return Math.round(clamp(brightness, 0f, 1f) * 100f);
    }

    public static int volumePercent(int volume, int maxVolume) {
        if (maxVolume <= 0) {
            return 0;
        }
        int clamped = Math.max(0, Math.min(maxVolume, volume));
        return Math.round(clamped * 100f / maxVolume);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
