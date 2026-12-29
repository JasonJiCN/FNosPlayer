package com.feiniu.player;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays a video through the server's HLS transcode endpoint.
 *
 * <p>All player controls live in one fixed bottom bar (play/pause, time, seek bar, favorite and
 * landscape/portrait toggle); the stock PlayerView controller is disabled so nothing floats in the
 * middle of the video. Landscape mode hides the header and system bars for full-screen playback,
 * while the control bar stays anchored to the bottom above the gesture/navigation area.</p>
 *
 * <p>Favorites are stored on the NAS account: the button reads the authoritative
 * {@code is_favorite} flag from the server, and toggling calls PUT/DELETE
 * {@code /v/api/v1/item/favorite} followed by a confirmation read. A legacy favorite store from
 * app 1.0.0 is migrated once by {@link FavoriteStore}.</p>
 */
public class PlayerActivity extends AppCompatActivity {
    public static final String EXTRA_GUID = "guid";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_TYPE = "type";
    public static final String EXTRA_POSTER = "poster";
    public static final String EXTRA_QUEUE = "play_queue";
    public static final String EXTRA_QUEUE_INDEX = "play_queue_index";

    private static final long PERIODIC_SAVE_INTERVAL_MS = 1000L;
    private static final long CONTROLS_AUTO_HIDE_MS = 2000L;
    private static final long UNLOCK_AUTO_HIDE_MS = 2000L;
    private static final long GESTURE_HINT_HIDE_MS = 800L;

    private PlayerView playerView;
    private ExoPlayer player;
    private View playerTouchLayer;
    private View topBar;
    private View bottomBar;
    private ImageButton btnBack;
    private ImageButton btnPrev;
    private ImageButton btnPlayPause;
    private ImageButton btnNext;
    private ImageButton btnFavorite;
    private ImageButton btnRotate;
    private ImageButton btnFullscreen;
    private ImageButton btnLock;
    private ImageButton btnUnlock;
    private ImageButton btnRetry;
    private View lockOverlay;
    private TextView tvTitle;
    private TextView tvTime;
    private TextView tvError;
    private ProgressBar progressPlayer;
    private View errorBox;
    private SeekBar seekBar;
    private TextView tvGestureHint;

    // Brightness/volume gestures and original system state restoration.
    private AudioManager audioManager;
    private int originalStreamVolume;
    private int originalStreamVolumeMax;
    private float originalWindowBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    private int originalSystemBrightness;
    private int originalSystemBrightnessMode;
    private boolean systemStateRestored;
    private int touchSlop;
    private float gestureDownX;
    private float gestureDownY;
    private int gestureMode = GesturePolicy.MODE_NONE;
    private boolean gestureHorizontal;
    private float gestureStartBrightness;
    private int gestureStartVolume;
    private final Handler gestureHintHandler = new Handler(Looper.getMainLooper());
    private final Runnable gestureHintHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvGestureHint != null) {
                tvGestureHint.setVisibility(View.GONE);
            }
        }
    };

    private ApiClient api;
    private DefaultHttpDataSource.Factory httpDataSourceFactory;
    private ExecutorService executor;
    private ExecutorService favoriteExecutor;
    private String itemGuid;
    private String itemTitle;
    private String itemType;
    private String itemPoster;
    private boolean loadingPlayback;
    private boolean resumeOnStart;
    private boolean activityStarted;

    // Play queue (previous / next) and async generations.
    private final List<PlayQueueItem> queue = new ArrayList<>();
    private int currentIndex = 0;
    private int playbackGeneration = 0;
    private int favoriteGeneration = 0;

    // Local progress persistence.
    private boolean suppressProgressSave;
    private long lastProgressSaveAtMs = 0L;

    // Seek bar / progress state.
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Handler controlsHandler = new Handler(Looper.getMainLooper());
    private final Handler lockHandler = new Handler(Looper.getMainLooper());
    private boolean controlsVisible = true;
    private final Runnable controlsHideRunnable = new Runnable() {
        @Override
        public void run() {
            hideControls();
        }
    };
    private final Runnable unlockHideRunnable = new Runnable() {
        @Override
        public void run() {
            resetUnlockButtonAfterTimeout();
        }
    };
    private boolean userSeeking;
    private long userSeekPositionMs;
    private long fallbackDurationMs;
    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            updateProgressUi();
            progressHandler.postDelayed(this, 500);
        }
    };

    // Server-synced favorite state.
    private boolean isFavorite;
    private boolean favoriteStateKnown;
    private boolean favoriteBusy;
    private boolean favoriteStateLoading;
    private boolean pendingToggleAfterSync;
    private boolean favoriteConfirmShowing;

    // Fullscreen (immersive system bars) and screen-lock state.
    private boolean fullscreen;
    private boolean locked;
    private boolean unlockButtonRevealed;

    // Silent playback recovery after transient network/link/token failures.
    private final Handler retryHandler = new Handler(Looper.getMainLooper());
    private boolean autoRecovering;
    private int autoRecoverAttempt;
    private long playingSinceMs;
    private long recoveryPositionMs;
    private boolean recoveryAutoPlay;
    private final Runnable autoRecoverRunnable = new Runnable() {
        @Override
        public void run() {
            autoRecovering = false;
            if (isFinishing() || isDestroyed() || !activityStarted) {
                return;
            }
            if (player != null) {
                player.stop();
            }
            loadPlayback(recoveryPositionMs, recoveryAutoPlay);
        }
    };

    /** Builds an intent carrying the full play queue and the selected index. */
    public static Intent createQueueIntent(Context context, List<PlayQueueItem> sourceQueue,
                                           int index) {
        Intent intent = new Intent(context, PlayerActivity.class);
        if (sourceQueue == null || sourceQueue.isEmpty()) {
            return intent;
        }
        int safeIndex = Math.max(0, Math.min(index, sourceQueue.size() - 1));
        PlayQueueItem current = sourceQueue.get(safeIndex);
        intent.putExtra(EXTRA_GUID, current.guid);
        intent.putExtra(EXTRA_TITLE, current.title);
        intent.putExtra(EXTRA_TYPE, current.type);
        intent.putExtra(EXTRA_POSTER, current.poster);
        intent.putExtra(EXTRA_QUEUE, new ArrayList<>(sourceQueue));
        intent.putExtra(EXTRA_QUEUE_INDEX, safeIndex);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SessionManager.isLoggedIn(this)) {
            SessionManager.expire(this, "请先登录");
            return;
        }
        // Draw edge-to-edge; the bottom bar handles navigation-bar/gesture insets itself.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_player);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        captureOriginalSystemState();

        itemGuid = getIntent().getStringExtra(EXTRA_GUID);
        if (TextUtils.isEmpty(itemGuid)) {
            finish();
            return;
        }
        itemTitle = safe(getIntent().getStringExtra(EXTRA_TITLE), "视频");
        itemType = safe(getIntent().getStringExtra(EXTRA_TYPE), "");
        itemPoster = safe(getIntent().getStringExtra(EXTRA_POSTER), "");
        initQueueFromIntent();

        api = SessionManager.api(this);
        executor = Executors.newSingleThreadExecutor();
        favoriteExecutor = Executors.newSingleThreadExecutor();

        playerView = findViewById(R.id.playerView);
        playerTouchLayer = findViewById(R.id.playerTouchLayer);
        topBar = findViewById(R.id.topBar);
        bottomBar = findViewById(R.id.bottomBar);
        btnBack = findViewById(R.id.btnBack);
        btnPrev = findViewById(R.id.btnPrev);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        btnNext = findViewById(R.id.btnNext);
        btnFavorite = findViewById(R.id.btnFavorite);
        btnRotate = findViewById(R.id.btnRotate);
        btnFullscreen = findViewById(R.id.btnFullscreen);
        btnLock = findViewById(R.id.btnLock);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnRetry = findViewById(R.id.btnRetry);
        lockOverlay = findViewById(R.id.lockOverlay);
        tvTitle = findViewById(R.id.tvTitle);
        tvTime = findViewById(R.id.tvTime);
        tvError = findViewById(R.id.tvError);
        progressPlayer = findViewById(R.id.progressPlayer);
        errorBox = findViewById(R.id.errorBox);
        seekBar = findViewById(R.id.seekBar);
        tvGestureHint = findViewById(R.id.tvGestureHint);

        tvTitle.setText(itemTitle);
        btnBack.setOnClickListener(v -> {
            if (locked) {
                revealUnlock();
            } else {
                finish();
            }
        });
        setupGestureTouchLayer();
        bottomBar.setOnClickListener(v -> {
            if (!locked) {
                showControls();
            }
        });
        btnFavorite.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            toggleFavorite();
        });
        btnRetry.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            retryPlayback();
        });
        btnRotate.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            toggleOrientation();
        });
        btnFullscreen.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            toggleFullscreen();
        });
        btnLock.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            lockPlayer();
        });
        btnUnlock.setOnClickListener(v -> unlockPlayer());
        lockOverlay.setOnClickListener(v -> revealUnlock());
        btnPrev.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            switchRelative(-1);
        });
        btnNext.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            switchRelative(1);
        });
        btnPlayPause.setOnClickListener(v -> {
            if (locked) {
                return;
            }
            showControls();
            togglePlayPause();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (locked) {
                    revealUnlock();
                } else {
                    finish();
                }
            }
        });

        btnPlayPause.setEnabled(false);
        btnPlayPause.setImageResource(R.drawable.ic_play);
        btnPlayPause.setContentDescription("播放");
        btnFavorite.setEnabled(false);
        btnFavorite.setImageResource(R.drawable.ic_star_outline);
        btnFavorite.setContentDescription("收藏状态加载中");
        btnFavorite.setAlpha(0.5f);
        setupBottomBarInsets();
        setupSeekBar();
        updateNavButtons();

        loadFavoriteStateAsync(false);

        // Entering the player in landscape keeps the previous full-screen behaviour; portrait
        // starts with system bars visible. The fullscreen button can toggle either way.
        fullscreen = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        applyPlayerUi();
        showControls();
        setupPlayer();
        loadPlayback(-1L, true);
    }

    // ---------------------------------------------------------------------
    // Play queue, progress persistence and navigation helpers
    // ---------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private void initQueueFromIntent() {
        Serializable raw = getIntent().getSerializableExtra(EXTRA_QUEUE);
        if (raw instanceof ArrayList) {
            List<PlayQueueItem> parsed = (List<PlayQueueItem>) raw;
            for (PlayQueueItem entry : parsed) {
                if (entry != null && entry.guid != null && !entry.guid.isEmpty()) {
                    queue.add(entry);
                }
            }
        }
        int requestedIndex = getIntent().getIntExtra(EXTRA_QUEUE_INDEX, -1);
        if (!queue.isEmpty() && requestedIndex >= 0 && requestedIndex < queue.size()
                && queue.get(requestedIndex).guid.equals(itemGuid)) {
            currentIndex = requestedIndex;
        } else {
            int found = -1;
            for (int i = 0; i < queue.size(); i++) {
                if (queue.get(i).guid.equals(itemGuid)) {
                    found = i;
                    break;
                }
            }
            if (found >= 0) {
                currentIndex = found;
            } else {
                queue.clear();
                queue.add(new PlayQueueItem(itemGuid, itemTitle, itemType, itemPoster));
                currentIndex = 0;
            }
        }
        PlayQueueItem current = queue.get(currentIndex);
        if (!current.title.isEmpty()) {
            itemTitle = current.title;
        }
        if (!current.type.isEmpty()) {
            itemType = current.type;
        }
        if (!current.poster.isEmpty()) {
            itemPoster = current.poster;
        }
    }

    private boolean hasPrevious() {
        return currentIndex > 0;
    }

    private boolean hasNext() {
        return currentIndex < queue.size() - 1;
    }

    private void updateNavButtons() {
        boolean enabled = !locked;
        boolean canPrev = enabled && hasPrevious();
        boolean canNext = enabled && hasNext();
        btnPrev.setEnabled(canPrev);
        btnPrev.setAlpha(canPrev ? 1f : 0.35f);
        btnPrev.setContentDescription(canPrev ? "上一个" : "没有上一个");
        btnNext.setEnabled(canNext);
        btnNext.setAlpha(canNext ? 1f : 0.35f);
        btnNext.setContentDescription(canNext ? "下一个" : "没有下一个");
    }

    private void switchRelative(int delta) {
        if (locked) {
            return;
        }
        int target = currentIndex + delta;
        if (target < 0 || target >= queue.size()) {
            return;
        }
        switchToIndex(target);
    }

    /** Saves the current item, switches to another queue entry and loads its state/progress. */
    private void switchToIndex(int index) {
        if (index == currentIndex || index < 0 || index >= queue.size()) {
            return;
        }
        saveCurrentProgressNow();
        suppressProgressSave = true;
        currentIndex = index;
        PlayQueueItem next = queue.get(currentIndex);
        itemGuid = next.guid;
        itemTitle = next.title.isEmpty() ? "视频" : next.title;
        itemType = next.type;
        itemPoster = next.poster;
        tvTitle.setText(itemTitle);

        // Invalidate stale playback/favorite callbacks for the previous item.
        playbackGeneration++;
        favoriteGeneration++;
        loadingPlayback = false;
        autoRecovering = false;
        autoRecoverAttempt = 0;
        playingSinceMs = 0L;
        retryHandler.removeCallbacks(autoRecoverRunnable);
        userSeeking = false;
        userSeekPositionMs = 0L;
        fallbackDurationMs = 0L;
        lastProgressSaveAtMs = 0L;

        if (player != null) {
            player.stop();
        }
        seekBar.setProgress(0);
        tvTime.setText("00:00/--:--");
        errorBox.setVisibility(View.GONE);
        progressPlayer.setVisibility(View.VISIBLE);
        btnPlayPause.setEnabled(false);
        btnPlayPause.setImageResource(R.drawable.ic_play);
        btnPlayPause.setContentDescription("播放");

        favoriteStateLoading = false;
        favoriteBusy = false;
        favoriteStateKnown = false;
        pendingToggleAfterSync = false;
        favoriteConfirmShowing = false;
        isFavorite = false;
        btnFavorite.setEnabled(false);
        btnFavorite.setAlpha(locked ? 0.35f : 0.5f);
        btnFavorite.setImageResource(R.drawable.ic_star_outline);
        btnFavorite.setContentDescription("收藏状态加载中");

        updateNavButtons();
        loadFavoriteStateAsync(false);
        showControls();
        loadPlayback(-1L, true);
    }

    private void saveCurrentProgressNow() {
        if (suppressProgressSave || player == null || TextUtils.isEmpty(itemGuid)) {
            return;
        }
        long duration = currentDurationMs();
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            PlaybackStore.markFinished(this, itemGuid, duration);
            lastProgressSaveAtMs = SystemClock.elapsedRealtime();
            return;
        }
        long position = userSeeking ? userSeekPositionMs : currentPositionSafe();
        if (position <= 0) {
            return;
        }
        PlaybackStore.saveProgress(this, itemGuid, position, duration);
        lastProgressSaveAtMs = SystemClock.elapsedRealtime();
    }

    private void maybeSaveProgress() {
        if (suppressProgressSave || player == null || userSeeking || TextUtils.isEmpty(itemGuid)) {
            return;
        }
        if (!player.isPlaying()) {
            return;
        }
        int state = player.getPlaybackState();
        if (state != Player.STATE_READY && state != Player.STATE_BUFFERING) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastProgressSaveAtMs < PERIODIC_SAVE_INTERVAL_MS) {
            return;
        }
        saveCurrentProgressNow();
    }

    // ---------------------------------------------------------------------
    // Brightness / volume swipe gestures and system state restoration
    // ---------------------------------------------------------------------

    private void captureOriginalSystemState() {
        originalWindowBrightness = getWindow().getAttributes().screenBrightness;
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audioManager != null) {
            originalStreamVolumeMax = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            originalStreamVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        }
        try {
            originalSystemBrightness = Settings.System.getInt(
                    getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        } catch (Exception e) {
            originalSystemBrightness = 128;
        }
        try {
            originalSystemBrightnessMode = Settings.System.getInt(
                    getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        } catch (Exception e) {
            originalSystemBrightnessMode = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL;
        }
    }

    /**
     * Restores the window brightness override and STREAM_MUSIC volume captured on entry, and makes
     * sure the system brightness value/mode still match the pre-entry snapshot. Called from
     * onPause/onStop/onDestroy so no exit path (back, finish, background, process teardown) skips it.
     */
    private void restoreOriginalSystemState() {
        if (systemStateRestored) {
            return;
        }
        systemStateRestored = true;
        hideGestureHint();
        gestureMode = GesturePolicy.MODE_NONE;
        gestureHorizontal = false;
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            if (lp.screenBrightness != originalWindowBrightness) {
                lp.screenBrightness = originalWindowBrightness;
                getWindow().setAttributes(lp);
            }
        } catch (Exception ignored) {
        }
        if (audioManager != null) {
            try {
                int currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                if (currentVolume != originalStreamVolume) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalStreamVolume, 0);
                }
            } catch (Exception ignored) {
            }
        }
        try {
            int currentMode = Settings.System.getInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE, originalSystemBrightnessMode);
            int currentBrightness = Settings.System.getInt(getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, originalSystemBrightness);
            if (currentBrightness != originalSystemBrightness) {
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, originalSystemBrightness);
            }
            if (currentMode != originalSystemBrightnessMode) {
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE, originalSystemBrightnessMode);
            }
        } catch (SecurityException ignored) {
            // We only modify the current window brightness, so system settings stay unchanged
            // unless another app/system changed them; without WRITE_SETTINGS we leave them as-is.
        } catch (Exception ignored) {
        }
    }

    private float currentEffectiveBrightness() {
        float windowBrightness = getWindow().getAttributes().screenBrightness;
        if (windowBrightness >= 0f) {
            return Math.max(0f, Math.min(1f, windowBrightness));
        }
        try {
            int systemBrightness = Settings.System.getInt(
                    getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            return Math.max(0f, Math.min(1f, systemBrightness / 255f));
        } catch (Exception e) {
            return 0.5f;
        }
    }

    private void applyWindowBrightness(float brightness) {
        float clamped = Math.max(0f, Math.min(1f, brightness));
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = clamped;
        getWindow().setAttributes(lp);
    }

    private void showGestureHint(String text) {
        if (tvGestureHint == null) {
            return;
        }
        gestureHintHandler.removeCallbacks(gestureHintHideRunnable);
        tvGestureHint.setText(text);
        tvGestureHint.setVisibility(View.VISIBLE);
    }

    private void scheduleGestureHintHide() {
        gestureHintHandler.removeCallbacks(gestureHintHideRunnable);
        gestureHintHandler.postDelayed(gestureHintHideRunnable, GESTURE_HINT_HIDE_MS);
    }

    private void hideGestureHint() {
        gestureHintHandler.removeCallbacks(gestureHintHideRunnable);
        if (tvGestureHint != null) {
            tvGestureHint.setVisibility(View.GONE);
        }
    }

    /**
     * Handles both the existing single-tap controls toggle and the new non-locked vertical swipe
     * gestures. Bottom bar / seek bar / top bar / lock overlay all sit above this layer and keep
     * their own touch handling; horizontal swipes on the video consume the gesture without changing
     * brightness or volume.
     */
    @SuppressWarnings("ClickableViewAccessibility")
    private void setupGestureTouchLayer() {
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        playerTouchLayer.setOnTouchListener((v, event) -> {
            if (locked) {
                hideGestureHint();
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    gestureDownX = event.getX();
                    gestureDownY = event.getY();
                    gestureMode = GesturePolicy.MODE_NONE;
                    gestureHorizontal = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getX() - gestureDownX;
                    float dy = event.getY() - gestureDownY;
                    if (gestureMode == GesturePolicy.MODE_NONE && !gestureHorizontal) {
                        int detected = GesturePolicy.detectMode(
                                dx, dy, touchSlop, gestureDownX, v.getWidth());
                        if (detected == GesturePolicy.MODE_NONE) {
                            return true;
                        }
                        if (detected == GesturePolicy.MODE_HORIZONTAL) {
                            gestureHorizontal = true;
                            return true;
                        }
                        gestureMode = detected;
                        gestureHintHandler.removeCallbacks(gestureHintHideRunnable);
                        if (gestureMode == GesturePolicy.MODE_BRIGHTNESS) {
                            gestureStartBrightness = currentEffectiveBrightness();
                        } else {
                            gestureStartVolume = audioManager == null
                                    ? 0 : audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                        }
                    }
                    if (gestureMode == GesturePolicy.MODE_BRIGHTNESS) {
                        float brightness = GesturePolicy.adjustBrightness(
                                gestureStartBrightness, dy, v.getHeight());
                        applyWindowBrightness(brightness);
                        showGestureHint("亮度 " + GesturePolicy.brightnessPercent(brightness) + "%");
                    } else if (gestureMode == GesturePolicy.MODE_VOLUME && audioManager != null) {
                        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                        int target = GesturePolicy.adjustVolume(
                                gestureStartVolume, max, dy, v.getHeight());
                        if (target != audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                        }
                        int current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                        showGestureHint("音量 " + GesturePolicy.volumePercent(current, max) + "%");
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (gestureMode == GesturePolicy.MODE_BRIGHTNESS
                            || gestureMode == GesturePolicy.MODE_VOLUME) {
                        scheduleGestureHintHide();
                    } else if (!gestureHorizontal && gestureMode == GesturePolicy.MODE_NONE) {
                        // Unchanged single-tap behavior: toggle bottom controls visibility.
                        if (controlsVisible) {
                            hideControls();
                        } else {
                            showControls();
                        }
                    }
                    gestureMode = GesturePolicy.MODE_NONE;
                    gestureHorizontal = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (gestureMode == GesturePolicy.MODE_BRIGHTNESS
                            || gestureMode == GesturePolicy.MODE_VOLUME) {
                        scheduleGestureHintHide();
                    }
                    gestureMode = GesturePolicy.MODE_NONE;
                    gestureHorizontal = false;
                    return true;
                default:
                    return true;
            }
        });
    }

    // ---------------------------------------------------------------------
    // Bottom bar layout / insets
    // ---------------------------------------------------------------------

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * Keeps the fixed bottom bar above the system navigation bar (portrait) and above the gesture
     * area (landscape immersive), while the video itself remains edge-to-edge.
     */
    private void setupBottomBarInsets() {
        final int sideBase = dp(6);
        final int bottomBase = dp(2);
        final int minBottomInset = dp(10);
        final int topBase = dp(4);
        final View root = findViewById(R.id.playerRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets gestures = windowInsets.getInsets(
                    WindowInsetsCompat.Type.mandatorySystemGestures());
            int bottomInset = Math.max(Math.max(bars.bottom, gestures.bottom), minBottomInset);
            bottomBar.setPadding(sideBase + bars.left, bottomBase,
                    sideBase + bars.right, bottomBase + bottomInset);
            topBar.setPadding(dp(6) + bars.left, topBase + bars.top,
                    dp(10) + bars.right, topBase);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    // ---------------------------------------------------------------------
    // Orientation, fullscreen and screen lock
    // ---------------------------------------------------------------------

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void toggleOrientation() {
        if (locked) {
            return;
        }
        boolean landscape = isLandscape();
        if (landscape) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
        btnRotate.setContentDescription(landscape ? "切换到横屏" : "切换到竖屏");
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Landscape is full-screen by default (existing behaviour); portrait restores the normal
        // chrome. The fullscreen button can still override the state in either orientation.
        fullscreen = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE;
        applyPlayerUi();
        ViewCompat.requestApplyInsets(findViewById(R.id.playerRoot));
        if (!locked) {
            showControls();
        }
    }

    private void toggleFullscreen() {
        if (locked) {
            return;
        }
        fullscreen = !fullscreen;
        applyPlayerUi();
        ViewCompat.requestApplyInsets(findViewById(R.id.playerRoot));
        showControls();
    }

    private void applyPlayerUi() {
        boolean landscape = isLandscape();
        topBar.setVisibility(fullscreen || landscape || locked ? View.GONE : View.VISIBLE);
        bottomBar.setVisibility(locked || !controlsVisible ? View.GONE : View.VISIBLE);
        btnRotate.setContentDescription(landscape ? "切换到竖屏" : "切换到横屏");
        btnFullscreen.setImageResource(fullscreen
                ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen);
        btnFullscreen.setContentDescription(fullscreen ? "退出全屏" : "进入全屏");
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (locked || fullscreen) {
            controller.setSystemBarsBehavior(
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    private void lockPlayer() {
        if (locked) {
            return;
        }
        locked = true;
        controlsVisible = false;
        hideGestureHint();
        controlsHandler.removeCallbacks(controlsHideRunnable);
        lockHandler.removeCallbacks(unlockHideRunnable);
        unlockButtonRevealed = false;
        btnUnlock.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        applyPlayerUi();
        applyLockState();
    }

    private void unlockPlayer() {
        if (!locked) {
            return;
        }
        lockHandler.removeCallbacks(unlockHideRunnable);
        locked = false;
        unlockButtonRevealed = false;
        btnUnlock.setVisibility(View.GONE);
        applyPlayerUi();
        applyLockState();
        showControls();
    }

    /**
     * A tap on the locked overlay only reveals the unlock button (no accidental unlock); the
     * button hides itself again after 2 seconds unless tapped.
     */
    private void revealUnlock() {
        if (!locked) {
            return;
        }
        unlockButtonRevealed = true;
        btnUnlock.setVisibility(View.VISIBLE);
        resetUnlockHideTimer();
    }

    private void resetUnlockHideTimer() {
        lockHandler.removeCallbacks(unlockHideRunnable);
        if (locked && unlockButtonRevealed) {
            lockHandler.postDelayed(unlockHideRunnable, UNLOCK_AUTO_HIDE_MS);
        }
    }

    private void resetUnlockButtonAfterTimeout() {
        if (!locked) {
            return;
        }
        unlockButtonRevealed = false;
        btnUnlock.setVisibility(View.GONE);
    }

    // ---------------------------------------------------------------------
    // Bottom controls auto-hide (2 seconds; never shown while locked)
    // ---------------------------------------------------------------------

    private void showControls() {
        if (locked) {
            controlsVisible = false;
            controlsHandler.removeCallbacks(controlsHideRunnable);
            bottomBar.setVisibility(View.GONE);
            return;
        }
        controlsVisible = true;
        bottomBar.setVisibility(View.VISIBLE);
        resetControlsHideTimer();
    }

    private void resetControlsHideTimer() {
        controlsHandler.removeCallbacks(controlsHideRunnable);
        if (!locked && controlsVisible) {
            controlsHandler.postDelayed(controlsHideRunnable, CONTROLS_AUTO_HIDE_MS);
        }
    }

    private void hideControls() {
        controlsHandler.removeCallbacks(controlsHideRunnable);
        if (locked || !controlsVisible) {
            return;
        }
        controlsVisible = false;
        bottomBar.setVisibility(View.GONE);
    }

    private void applyLockState() {
        boolean enabled = !locked;
        btnLock.setImageResource(locked ? R.drawable.ic_lock_open : R.drawable.ic_lock);
        btnLock.setContentDescription(locked ? "已锁定" : "锁定屏幕");
        btnLock.setAlpha(1f);
        btnLock.setEnabled(enabled);
        btnBack.setEnabled(enabled);
        btnBack.setAlpha(enabled ? 1f : 0.35f);
        btnPlayPause.setAlpha(enabled ? 1f : 0.35f);
        btnPlayPause.setEnabled(enabled && player != null
                && player.getPlaybackState() != Player.STATE_IDLE);
        seekBar.setEnabled(enabled);
        seekBar.setAlpha(enabled ? 1f : 0.35f);
        btnRotate.setEnabled(enabled);
        btnRotate.setAlpha(enabled ? 1f : 0.35f);
        btnFullscreen.setEnabled(enabled);
        btnFullscreen.setAlpha(enabled ? 1f : 0.35f);
        btnRetry.setEnabled(enabled);
        btnRetry.setAlpha(enabled ? 1f : 0.35f);
        btnFavorite.setEnabled(enabled && !favoriteBusy && !favoriteStateLoading);
        updateFavoriteButton();
        updateNavButtons();
        lockOverlay.setVisibility(locked ? View.VISIBLE : View.GONE);
        topBar.setVisibility(locked || fullscreen || isLandscape() ? View.GONE : View.VISIBLE);
        bottomBar.setVisibility(locked || !controlsVisible ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------------
    // Play / pause and seek bar
    // ---------------------------------------------------------------------

    private void togglePlayPause() {
        if (locked || player == null) {
            return;
        }
        if (player.isPlaying()) {
            player.pause();
        } else {
            if (player.getPlaybackState() == Player.STATE_ENDED) {
                player.seekTo(0);
            }
            if (player.getPlaybackState() == Player.STATE_IDLE) {
                retryPlayback();
            } else {
                player.setPlayWhenReady(true);
            }
        }
        updatePlayPauseLabel();
    }

    private void updatePlayPauseLabel() {
        boolean playing = false;
        if (player != null) {
            playing = player.isPlaying()
                    || (player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_BUFFERING);
        }
        btnPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlayPause.setContentDescription(playing ? "暂停" : "播放");
    }

    private void setupSeekBar() {
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    long duration = currentDurationMs();
                    if (duration > 0) {
                        userSeekPositionMs = duration * progress / 1000L;
                        tvTime.setText(formatTime(userSeekPositionMs) + "/" + formatTime(duration));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                if (locked) {
                    return;
                }
                userSeeking = true;
                showControls();
                controlsHandler.removeCallbacks(controlsHideRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                if (locked) {
                    return;
                }
                userSeeking = false;
                long duration = currentDurationMs();
                if (duration > 0 && player != null) {
                    long target = duration * bar.getProgress() / 1000L;
                    player.seekTo(target);
                    PlaybackStore.saveProgress(PlayerActivity.this, itemGuid, target, duration);
                    lastProgressSaveAtMs = SystemClock.elapsedRealtime();
                }
                showControls();
            }
        });
    }

    private long currentDurationMs() {
        if (player != null) {
            long d = player.getDuration();
            if (d != C.TIME_UNSET && d > 0) {
                return d;
            }
        }
        return fallbackDurationMs;
    }

    private void updateProgressUi() {
        if (player == null) {
            return;
        }
        if (loadingPlayback && player.getPlaybackState() == Player.STATE_IDLE) {
            return;
        }
        long duration = currentDurationMs();
        long position = userSeeking ? userSeekPositionMs : Math.max(0, player.getCurrentPosition());
        if (duration > 0) {
            if (!userSeeking) {
                int progress = (int) Math.max(0, Math.min(1000, position * 1000L / duration));
                if (seekBar.getProgress() != progress) {
                    seekBar.setProgress(progress);
                }
            }
            tvTime.setText(formatTime(userSeeking ? userSeekPositionMs : position)
                    + "/" + formatTime(duration));
        } else {
            tvTime.setText(formatTime(userSeeking ? userSeekPositionMs : position) + "/--:--");
        }
        if (!userSeeking) {
            maybeSaveProgress();
        }
    }

    private static String formatTime(long milliseconds) {
        long totalSeconds = Math.max(0, milliseconds / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    // ---------------------------------------------------------------------
    // Server-synced favorites
    // ---------------------------------------------------------------------

    /**
     * Reads is_favorite from the server. When {@code thenToggle} is true the button was pressed
     * while the state was unknown, so the toggle is performed once the state arrives.
     */
    private void loadFavoriteStateAsync(boolean thenToggle) {
        if (favoriteStateLoading || favoriteBusy) {
            return;
        }
        favoriteStateLoading = true;
        pendingToggleAfterSync = thenToggle;
        btnFavorite.setEnabled(false);
        if (!favoriteStateKnown) {
            btnFavorite.setAlpha(locked ? 0.35f : 0.5f);
            btnFavorite.setContentDescription("收藏状态加载中");
        }
        final ApiClient requestApi = api;
        final int favGen = favoriteGeneration;
        final String favGuid = itemGuid;
        favoriteExecutor.execute(() -> {
            try {
                boolean serverState = requestApi.getItemFavoriteState(favGuid);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || favGen != favoriteGeneration) {
                        return;
                    }
                    favoriteStateLoading = false;
                    favoriteStateKnown = true;
                    isFavorite = serverState;
                    btnFavorite.setEnabled(!locked);
                    updateFavoriteButton();
                    if (pendingToggleAfterSync) {
                        pendingToggleAfterSync = false;
                        toggleFavorite();
                    }
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (e.isSessionExpired()) {
                        SessionManager.expire(PlayerActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    if (favGen != favoriteGeneration) {
                        return;
                    }
                    favoriteStateLoading = false;
                    favoriteStateKnown = false;
                    btnFavorite.setEnabled(!locked);
                    updateFavoriteButton();
                    if (pendingToggleAfterSync) {
                        pendingToggleAfterSync = false;
                        Toast.makeText(PlayerActivity.this,
                                "无法读取收藏状态：" + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void toggleFavorite() {
        if (locked || favoriteBusy || favoriteStateLoading || favoriteConfirmShowing) {
            return;
        }
        if (!favoriteStateKnown) {
            loadFavoriteStateAsync(true);
            return;
        }
        if (isFavorite) {
            confirmUnfavorite();
            return;
        }
        performFavoriteSet(true);
    }

    /** Removing a favorite always asks for confirmation first; cancel keeps the state unchanged. */
    private void confirmUnfavorite() {
        if (favoriteConfirmShowing || isFinishing() || isDestroyed()) {
            return;
        }
        favoriteConfirmShowing = true;
        new MaterialAlertDialogBuilder(this)
                .setTitle("取消收藏")
                .setMessage("确定取消收藏「" + itemTitle + "」吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (dialog, which) -> performFavoriteSet(false))
                .setOnDismissListener(dialog -> {
                    favoriteConfirmShowing = false;
                    if (!isFinishing() && !isDestroyed() && !locked) {
                        showControls();
                    }
                })
                .show();
    }

    private void performFavoriteSet(boolean target) {
        if (favoriteBusy) {
            return;
        }
        favoriteBusy = true;
        btnFavorite.setEnabled(false);
        updateFavoriteButton();
        final ApiClient requestApi = api;
        final int favGen = favoriteGeneration;
        final String favGuid = itemGuid;
        favoriteExecutor.execute(() -> {
            try {
                if (target) {
                    requestApi.addFavorite(favGuid);
                } else {
                    requestApi.removeFavorite(favGuid);
                }
                // Confirm against the server so the UI (and the list page) reflects account state.
                boolean confirmed;
                try {
                    confirmed = requestApi.getItemFavoriteState(favGuid);
                } catch (ApiException verifyError) {
                    if (verifyError.isSessionExpired()) {
                        throw verifyError;
                    }
                    confirmed = target;
                }
                final boolean finalState = confirmed;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || favGen != favoriteGeneration) {
                        return;
                    }
                    favoriteBusy = false;
                    favoriteStateKnown = true;
                    isFavorite = finalState;
                    btnFavorite.setEnabled(!locked);
                    updateFavoriteButton();
                    if (finalState == target) {
                        Toast.makeText(PlayerActivity.this,
                                target ? "已收藏并同步到飞牛账号" : "已取消收藏并同步到飞牛账号",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(PlayerActivity.this,
                                "服务器收藏状态未按预期变化，已重新同步", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (e.isSessionExpired()) {
                        SessionManager.expire(PlayerActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    if (favGen != favoriteGeneration) {
                        return;
                    }
                    favoriteBusy = false;
                    favoriteStateKnown = false;
                    btnFavorite.setEnabled(!locked);
                    updateFavoriteButton();
                    Toast.makeText(PlayerActivity.this,
                            "收藏操作失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void updateFavoriteButton() {
        if (favoriteBusy) {
            btnFavorite.setAlpha(locked ? 0.35f : 0.5f);
            btnFavorite.setContentDescription("处理中");
            return;
        }
        boolean favorited = favoriteStateKnown && isFavorite;
        btnFavorite.setAlpha(locked ? 0.35f : 1f);
        btnFavorite.setImageResource(favorited
                ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
        btnFavorite.setContentDescription(favorited ? "取消收藏" : "收藏");
    }

    // ---------------------------------------------------------------------
    // Player setup and playback
    // ---------------------------------------------------------------------

    private void updateHttpHeaders() {
        if (httpDataSourceFactory == null || api == null) {
            return;
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", api.getToken());
        headers.put("X-Trim-Client", ApiClient.CLIENT_NAME);
        headers.put("X-Trim-Client-Version", ApiClient.CLIENT_VERSION);
        httpDataSourceFactory.setDefaultRequestProperties(headers);
    }

    /** Re-logins silently with the encrypted remembered password after a token expiry. */
    private ApiClient trySilentRelogin() {
        try {
            if (!CredentialStore.isRemembered(this)) {
                return null;
            }
            String password = CredentialStore.loadPassword(this);
            if (TextUtils.isEmpty(password)) {
                return null;
            }
            String server = SessionManager.getServer(this);
            String username = SessionManager.getUsername(this);
            ApiClient fresh = new ApiClient(server, null);
            String token = fresh.login(username, password);
            SessionManager.saveLogin(this, server, username, token);
            return new ApiClient(server, token);
        } catch (Exception e) {
            return null;
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void setupPlayer() {
        httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(20000)
                .setReadTimeoutMs(45000)
                .setAllowCrossProtocolRedirects(true);
        updateHttpHeaders();

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpDataSourceFactory))
                .build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    if (!loadingPlayback) {
                        progressPlayer.setVisibility(View.VISIBLE);
                    }
                    btnPlayPause.setEnabled(!locked);
                } else if (state == Player.STATE_READY) {
                    progressPlayer.setVisibility(View.GONE);
                    errorBox.setVisibility(View.GONE);
                    btnPlayPause.setEnabled(!locked);
                } else if (state == Player.STATE_ENDED) {
                    progressPlayer.setVisibility(View.GONE);
                    btnPlayPause.setEnabled(!locked);
                    if (!suppressProgressSave && !TextUtils.isEmpty(itemGuid)) {
                        PlaybackStore.markFinished(PlayerActivity.this, itemGuid, currentDurationMs());
                        lastProgressSaveAtMs = SystemClock.elapsedRealtime();
                    }
                }
                updatePlayPauseLabel();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                updatePlayPauseLabel();
                if (isPlaying) {
                    playingSinceMs = SystemClock.elapsedRealtime();
                    autoRecovering = false;
                    if (errorBox.getVisibility() == View.GONE) {
                        progressPlayer.setVisibility(View.GONE);
                    }
                } else {
                    playingSinceMs = 0L;
                    saveCurrentProgressNow();
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (!activityStarted) {
                    autoRecovering = false;
                    progressPlayer.setVisibility(View.GONE);
                    return;
                }
                if (isRecoverablePlaybackError(error) && scheduleAutoRecover()) {
                    return;
                }
                autoRecovering = false;
                progressPlayer.setVisibility(View.GONE);
                btnPlayPause.setEnabled(false);
                showPlaybackError(error);
            }
        });
        playerView.setPlayer(player);
    }

    private static boolean isRecoverablePlaybackError(PlaybackException error) {
        switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                return false;
            default:
                // Network timeouts, connection resets, HTTP 4xx/5xx, expired links,
                // auth/manifest errors returned as HTTP 200 JSON, etc. are all refreshed silently.
                return true;
        }
    }

    /**
     * Schedules a silent refresh of the playback URL and resumes at the same position.
     * No toast or error dialog is shown while automatic recovery is still being attempted.
     */
    private boolean scheduleAutoRecover() {
        if (isFinishing() || isDestroyed()) {
            return false;
        }
        if (autoRecovering) {
            return true;
        }
        if (loadingPlayback) {
            // A refresh request is already in flight; keep the controls quiet and wait for it.
            return true;
        }
        long now = SystemClock.elapsedRealtime();
        if (playingSinceMs > 0
                && PlaybackRecoveryPolicy.shouldResetAttempts(now - playingSinceMs)) {
            autoRecoverAttempt = 0;
        }
        int nextAttempt = autoRecoverAttempt + 1;
        long delay = PlaybackRecoveryPolicy.delayMsForAttempt(nextAttempt);
        if (delay < 0) {
            return false;
        }
        long position = currentPositionSafe();
        if (position <= 0 && userSeeking) {
            position = userSeekPositionMs;
        }
        if (position <= 0 && !TextUtils.isEmpty(itemGuid)) {
            position = PlaybackStore.getResumePositionMs(this, itemGuid, currentDurationMs());
        }
        boolean autoPlay = player != null && (player.isPlaying() || player.getPlayWhenReady());
        if (!autoPlay) {
            autoPlay = resumeOnStart;
        }
        recoveryPositionMs = Math.max(0L, position);
        recoveryAutoPlay = autoPlay;
        autoRecoverAttempt = nextAttempt;
        autoRecovering = true;
        progressPlayer.setVisibility(locked ? View.GONE : View.VISIBLE);
        errorBox.setVisibility(View.GONE);
        btnRetry.setEnabled(false);
        btnPlayPause.setEnabled(false);
        retryHandler.removeCallbacks(autoRecoverRunnable);
        retryHandler.postDelayed(autoRecoverRunnable, delay);
        return true;
    }

    /** Continues the silent retry budget when refreshing the playback URL fails transiently. */
    private boolean continueAutoRecoverAfterApiFailure() {
        if (autoRecoverAttempt <= 0) {
            return false;
        }
        if (!activityStarted) {
            // Do not pop an error while in background; onStart() will retry silently.
            return true;
        }
        int nextAttempt = autoRecoverAttempt + 1;
        long delay = PlaybackRecoveryPolicy.delayMsForAttempt(nextAttempt);
        if (delay < 0) {
            return false;
        }
        autoRecoverAttempt = nextAttempt;
        autoRecovering = true;
        progressPlayer.setVisibility(locked ? View.GONE : View.VISIBLE);
        errorBox.setVisibility(View.GONE);
        btnRetry.setEnabled(false);
        retryHandler.removeCallbacks(autoRecoverRunnable);
        retryHandler.postDelayed(autoRecoverRunnable, delay);
        return true;
    }

    /** Called when returning to the foreground after an error/background pause. */
    private void startSilentRecoveryOnResume() {
        if (isFinishing() || isDestroyed() || loadingPlayback) {
            return;
        }
        retryHandler.removeCallbacks(autoRecoverRunnable);
        autoRecovering = false;
        long position = currentPositionSafe();
        if (position <= 0 && !TextUtils.isEmpty(itemGuid)) {
            position = PlaybackStore.getResumePositionMs(this, itemGuid, currentDurationMs());
        }
        recoveryPositionMs = Math.max(0L, position);
        recoveryAutoPlay = true;
        autoRecoverAttempt = 1;
        errorBox.setVisibility(View.GONE);
        progressPlayer.setVisibility(locked ? View.GONE : View.VISIBLE);
        if (player != null) {
            player.stop();
        }
        loadPlayback(recoveryPositionMs, true);
    }

    /**
     * @param startPositionMs position to seek to after the new link is prepared. Pass a negative
     *                        value to use the resume timestamp reported by the server.
     * @param autoPlay        whether playback should start automatically once prepared
     */
    private void loadPlayback(long startPositionMs, boolean autoPlay) {
        if (loadingPlayback) {
            return;
        }
        loadingPlayback = true;
        progressPlayer.setVisibility(locked ? View.GONE : View.VISIBLE);
        errorBox.setVisibility(View.GONE);
        btnRetry.setEnabled(false);
        btnPlayPause.setEnabled(false);
        final long requestedPosition = startPositionMs;
        final boolean playWhenReady = autoPlay;
        final int playGen = playbackGeneration;
        final String playGuid = itemGuid;
        executor.execute(() -> {
            ApiClient effectiveApi = api;
            ApiClient refreshedApi = null;
            try {
                PlaybackData data;
                try {
                    data = effectiveApi.buildPlayback(playGuid);
                } catch (ApiException firstError) {
                    if (!firstError.isSessionExpired()) {
                        throw firstError;
                    }
                    refreshedApi = trySilentRelogin();
                    if (refreshedApi == null) {
                        throw firstError;
                    }
                    effectiveApi = refreshedApi;
                    data = effectiveApi.buildPlayback(playGuid);
                }
                final PlaybackData finalData = data;
                final ApiClient newApi = refreshedApi;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || playGen != playbackGeneration) {
                        return;
                    }
                    loadingPlayback = false;
                    autoRecovering = false;
                    if (newApi != null) {
                        api = newApi;
                        updateHttpHeaders();
                    }
                    btnRetry.setEnabled(!locked);
                    if (finalData.title != null && !finalData.title.isEmpty()) {
                        itemTitle = finalData.title;
                    }
                    if (finalData.type != null && !finalData.type.isEmpty()) {
                        itemType = finalData.type;
                    }
                    if (finalData.poster != null && !finalData.poster.isEmpty()) {
                        itemPoster = finalData.poster;
                    }
                    if (finalData.durationSec > 0) {
                        fallbackDurationMs = finalData.durationSec * 1000L;
                    }
                    tvTitle.setText(itemTitle);
                    MediaItem mediaItem = new MediaItem.Builder()
                            .setUri(finalData.fullUrl)
                            .setMimeType(MimeTypes.APPLICATION_M3U8)
                            .build();
                    long target;
                    if (requestedPosition >= 0) {
                        target = requestedPosition;
                    } else if (PlaybackStore.hasSavedState(PlayerActivity.this, itemGuid)) {
                        target = PlaybackStore.getResumePositionMs(
                                PlayerActivity.this, itemGuid, fallbackDurationMs);
                    } else {
                        target = PlaybackPolicy.resumePosition(
                                finalData.resumePositionMs, fallbackDurationMs);
                    }
                    suppressProgressSave = false;
                    if (target > 0) {
                        player.setMediaItem(mediaItem, target);
                    } else {
                        player.setMediaItem(mediaItem);
                    }
                    player.prepare();
                    player.setPlayWhenReady(playWhenReady);
                });
            } catch (ApiException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (e.isSessionExpired()) {
                        SessionManager.expire(PlayerActivity.this, "登录已失效，请重新登录");
                        return;
                    }
                    if (playGen != playbackGeneration) {
                        return;
                    }
                    suppressProgressSave = false;
                    loadingPlayback = false;
                    if (continueAutoRecoverAfterApiFailure()) {
                        return;
                    }
                    btnRetry.setEnabled(!locked);
                    progressPlayer.setVisibility(View.GONE);
                    errorBox.setVisibility(View.VISIBLE);
                    tvError.setText("获取播放地址失败：" + e.getMessage()
                            + "\n自动重连失败，可点击下方重试图标重试。");
                });
            }
        });
    }

    private void retryPlayback() {
        if (locked || loadingPlayback) {
            return;
        }
        retryHandler.removeCallbacks(autoRecoverRunnable);
        autoRecovering = false;
        autoRecoverAttempt = 0;
        playingSinceMs = 0L;
        long position = currentPositionSafe();
        if (position == 0 && userSeeking) {
            position = userSeekPositionMs;
        }
        if (player != null) {
            player.stop();
        }
        if (position > 0) {
            loadPlayback(position, true);
        } else {
            loadPlayback(-1L, true);
        }
    }

    private long currentPositionSafe() {
        if (player == null) {
            return 0;
        }
        try {
            return Math.max(0, player.getCurrentPosition());
        } catch (Exception e) {
            return 0;
        }
    }

    private void showPlaybackError(PlaybackException error) {
        String message;
        switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS:
                message = "播放地址已过期或服务器拒绝访问（HTTP 错误）";
                break;
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
                message = "网络连接失败，请检查网络后重试";
                break;
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                message = "设备解码失败，当前设备可能不支持该视频编码";
                break;
            default:
                message = "播放失败（" + error.getErrorCodeName() + "）";
                break;
        }
        tvError.setText(message + "\n自动重连失败，可点击下方重试图标重试。");
        errorBox.setVisibility(View.VISIBLE);
        btnRetry.setEnabled(!locked);
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        if (player != null && resumeOnStart) {
            int state = player.getPlaybackState();
            if (errorBox.getVisibility() == View.VISIBLE || state == Player.STATE_IDLE) {
                resumeOnStart = false;
                startSilentRecoveryOnResume();
            } else if (state != Player.STATE_ENDED) {
                player.setPlayWhenReady(true);
            }
        }
        progressHandler.removeCallbacks(progressUpdater);
        progressHandler.post(progressUpdater);
        if (locked) {
            if (unlockButtonRevealed) {
                resetUnlockHideTimer();
            }
        } else {
            showControls();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        systemStateRestored = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentProgressNow();
        restoreOriginalSystemState();
    }

    @Override
    protected void onStop() {
        super.onStop();
        activityStarted = false;
        retryHandler.removeCallbacks(autoRecoverRunnable);
        autoRecovering = false;
        saveCurrentProgressNow();
        restoreOriginalSystemState();
        progressHandler.removeCallbacks(progressUpdater);
        controlsHandler.removeCallbacks(controlsHideRunnable);
        lockHandler.removeCallbacks(unlockHideRunnable);
        if (player != null) {
            resumeOnStart = player.getPlayWhenReady();
            player.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        activityStarted = false;
        retryHandler.removeCallbacks(autoRecoverRunnable);
        saveCurrentProgressNow();
        restoreOriginalSystemState();
        progressHandler.removeCallbacks(progressUpdater);
        controlsHandler.removeCallbacks(controlsHideRunnable);
        lockHandler.removeCallbacks(unlockHideRunnable);
        if (executor != null) {
            executor.shutdownNow();
        }
        if (favoriteExecutor != null) {
            favoriteExecutor.shutdownNow();
        }
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }
}
