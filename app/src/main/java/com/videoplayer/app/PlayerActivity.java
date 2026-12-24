package com.videoplayer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.view.MotionEvent;
import android.view.GestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

import java.util.Locale;

public class PlayerActivity extends Activity {

    private ExoPlayer player;
    private PlayerView playerView;

    // زیرساخت نمایش زیرنویس
    private SubtitleView subtitleView;

    private View playerControls;

    private ImageButton playPauseButton;
    private ImageButton previousButton;
    private ImageButton nextButton;
    private ImageButton lockButton;
    private ImageButton playbackSettingsButton;

    private SeekBar seekBar;

    private TextView currentTimeText;
    private TextView totalTimeText;
    private TextView videoTitleText;
    private TextView playbackSpeedText;
    private TextView gestureInfoText;

    private String historyKey;

    private String[] videoUris;
    private String[] videoTitles;

    private int currentIndex = 0;

    private boolean userSeeking = false;
    private boolean screenLocked = false;

    private AudioManager audioManager;

    private Handler handler =
            new Handler(Looper.getMainLooper());

    private float playbackSpeed = 1.0f;

    private float brightness = 0.5f;

    private static final int GESTURE_NONE = 0;
    private static final int GESTURE_SEEK = 1;
    private static final int GESTURE_VOLUME = 2;
    private static final int GESTURE_BRIGHTNESS = 3;

    private int gestureMode = GESTURE_NONE;

    private long gestureStartPosition = 0;

    private float volumeDragAccumulator = 0f;

    private static final float VOLUME_STEP_DISTANCE = 24f;

    private static final float SEEK_RANGE_MS = 60000f;

    private static final float BRIGHTNESS_SENSITIVITY = 0.65f;

    private final Runnable progressRunnable =
            new Runnable() {
        @Override
        public void run() {
            if (player != null) {
                updateProgress();
                handler.postDelayed(this, 500);
            }
        }
    };

    private final Runnable hideControlsRunnable =
            new Runnable() {
        @Override
        public void run() {
            if (!screenLocked && playerControls != null) {
                playerControls.setVisibility(View.GONE);
            }
        }
    };

    private final Runnable hideGestureInfoRunnable =
            new Runnable() {
        @Override
        public void run() {
            if (gestureInfoText != null) {
                gestureInfoText.setVisibility(View.GONE);
            }
        }
    };

    private final Player.Listener playerListener =
            new Player.Listener() {

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updatePlayPauseButton();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            updateProgress();
            updatePlayPauseButton();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_player);

        playerView = findViewById(R.id.player_view);

        // دریافت نمایشگر زیرنویس داخلی Media3
        subtitleView = playerView.getSubtitleView();

        if (subtitleView != null) {
            subtitleView.setVisibility(View.VISIBLE);
        }

        playerControls = findViewById(R.id.player_controls);

        playPauseButton =
                findViewById(R.id.play_pause_button);

        previousButton =
                findViewById(R.id.previous_button);

        nextButton =
                findViewById(R.id.next_button);

        lockButton =
                findViewById(R.id.lock_button);

        playbackSettingsButton =
                findViewById(R.id.playback_settings_button);

        seekBar =
                findViewById(R.id.player_seekbar);

        currentTimeText =
                findViewById(R.id.player_current_time);

        totalTimeText =
                findViewById(R.id.player_total_time);

        videoTitleText =
                findViewById(R.id.player_video_title);

        playbackSpeedText =
                findViewById(R.id.playback_speed_text);

        audioManager =
                (AudioManager) getSystemService(AUDIO_SERVICE);

        brightness =
                getWindow().getAttributes().screenBrightness;

        if (brightness < 0) {
            brightness = 0.5f;
        }

        Uri videoUri =
                getIntent().getParcelableExtra("video_uri");

        videoUris =
                getIntent().getStringArrayExtra("video_list");

        videoTitles =
                getIntent().getStringArrayExtra("title_list");

        currentIndex =
                getIntent().getIntExtra("current_index", 0);

        String singleTitle =
                getIntent().getStringExtra("video_title");

        if (videoUri == null &&
                videoUris != null &&
                currentIndex >= 0 &&
                currentIndex < videoUris.length) {

            videoUri = Uri.parse(videoUris[currentIndex]);
        }

        if (videoUri == null) {
            finish();
            return;
        }

        historyKey = "position_" + videoUri.toString();

        SharedPreferences preferences =
                getSharedPreferences(
                        "video_history",
                        MODE_PRIVATE
                );

        long savedPosition =
                preferences.getLong(historyKey, 0);

        Object retainedObject =
                getLastNonConfigurationInstance();

        if (retainedObject instanceof ExoPlayer) {

            player = (ExoPlayer) retainedObject;

        } else {

            player = new ExoPlayer.Builder(this).build();

            player.setMediaItem(
                    MediaItem.fromUri(videoUri)
            );

            player.prepare();

            if (savedPosition > 0) {
                player.seekTo(savedPosition);
            }

            player.play();
        }

        playerView.setPlayer(player);

        player.addListener(playerListener);

        updateVideoTitle(singleTitle);

        updateNavigationButtons();

        setupButtons();

        setupSeekBar();

        createGestureInfoOverlay();

        setupGestureControls();

        updatePlayPauseButton();

        updateSpeedText();

        updateProgress();

        handler.post(progressRunnable);

        showControls();
    }

    // ساخت نشانگر حرکتی

    private void createGestureInfoOverlay() {

        gestureInfoText = new TextView(this);

        gestureInfoText.setTextColor(Color.WHITE);
        gestureInfoText.setTextSize(17);

        gestureInfoText.setGravity(
                android.view.Gravity.CENTER
        );

        gestureInfoText.setPadding(24, 14, 24, 14);

        GradientDrawable background =
                new GradientDrawable();

        background.setColor(0xCC222222);
        background.setCornerRadius(20);

        gestureInfoText.setBackground(background);

        gestureInfoText.setVisibility(View.GONE);

        FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.CENTER
                );

        playerView.addView(gestureInfoText, params);
    }

    private void showGestureInfo(String message) {

        if (gestureInfoText == null) {
            return;
        }

        handler.removeCallbacks(
                hideGestureInfoRunnable
        );

        gestureInfoText.setText(message);

        gestureInfoText.setVisibility(View.VISIBLE);

        handler.postDelayed(
                hideGestureInfoRunnable,
                800
        );
    }

    // دکمه ها

    private void setupButtons() {

        playPauseButton.setOnClickListener(v -> {

            if (screenLocked || player == null) {
                return;
            }

            if (player.isPlaying()) {
                player.pause();
            } else {
                player.play();
            }

            updatePlayPauseButton();
            showControls();
        });

        previousButton.setOnClickListener(v -> {

            if (!screenLocked) {
                playPrevious();
            }
        });

        nextButton.setOnClickListener(v -> {

            if (!screenLocked) {
                playNext();
            }
        });

        lockButton.setOnClickListener(v -> {

            toggleScreenLock();
        });

        playbackSettingsButton.setOnClickListener(v -> {

            if (!screenLocked) {
                showPlaybackSpeedDialog();
            }
        });
    }

    // تنظیم سرعت پخش

    private void showPlaybackSpeedDialog() {

        String[] speeds = {
                "0.5x",
                "0.75x",
                "1.0x",
                "1.25x",
                "1.5x",
                "2.0x"
        };

        float[] values = {
                0.5f,
                0.75f,
                1.0f,
                1.25f,
                1.5f,
                2.0f
        };

        int selected = 2;

        for (int i = 0; i < values.length; i++) {

            if (Math.abs(values[i] - playbackSpeed) < 0.01f) {
                selected = i;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle("سرعت پخش")
                .setSingleChoiceItems(
                        speeds,
                        selected,
                        (dialog, which) -> {

                            setPlaybackSpeed(values[which]);

                            dialog.dismiss();
                        }
                )
                .setNegativeButton("بستن", null)
                .show();
    }

    private void setPlaybackSpeed(float speed) {

        playbackSpeed = speed;

        if (player != null) {

            player.setPlaybackParameters(
                    new PlaybackParameters(speed)
            );
        }

        updateSpeedText();

        showGestureInfo("سرعت پخش  " + speed + "x");
    }

    private void updateSpeedText() {

        if (playbackSpeedText != null) {

            playbackSpeedText.setText(
                    String.format(
                            Locale.US,
                            "%.2fx",
                            playbackSpeed
                    )
            );
        }
    }

    // نوار زمان

    private void setupSeekBar() {

        seekBar.setMax(1000);

        seekBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {

            @Override
            public void onProgressChanged(
                    SeekBar seekBar,
                    int progress,
                    boolean fromUser
            ) {

                if (fromUser &&
                        player != null &&
                        player.getDuration() > 0) {

                    long position =
                            player.getDuration()
                                    * progress / 1000;

                    currentTimeText.setText(
                            formatTime(position)
                    );
                }
            }

            @Override
            public void onStartTrackingTouch(
                    SeekBar seekBar
            ) {

                if (screenLocked) {
                    return;
                }

                userSeeking = true;

                handler.removeCallbacks(
                        hideControlsRunnable
                );
            }

            @Override
            public void onStopTrackingTouch(
                    SeekBar seekBar
            ) {

                if (screenLocked) {
                    return;
                }

                if (player != null &&
                        player.getDuration() > 0) {

                    long position =
                            player.getDuration()
                                    * seekBar.getProgress()
                                    / 1000;

                    player.seekTo(position);
                }

                userSeeking = false;

                showControls();
            }
        });
    }

    // سیستم اصلی حرکات انگشت

    private void setupGestureControls() {

        GestureDetector detector =
                new GestureDetector(
                        this,
                        new GestureDetector.SimpleOnGestureListener() {

            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(
                    MotionEvent event
            ) {

                if (screenLocked) {
                    return true;
                }

                if (playerControls.getVisibility()
                        == View.VISIBLE) {

                    hideControls();

                } else {

                    showControls();
                }

                return true;
            }

            @Override
            public boolean onDoubleTap(
                    MotionEvent event
            ) {

                if (screenLocked || player == null) {
                    return true;
                }

                if (player.isPlaying()) {
                    player.pause();
                } else {
                    player.play();
                }

                updatePlayPauseButton();

                return true;
            }

            @Override
            public boolean onScroll(
                    MotionEvent first,
                    MotionEvent current,
                    float distanceX,
                    float distanceY
            ) {

                if (screenLocked ||
                        first == null ||
                        current == null) {

                    return true;
                }

                float width = playerView.getWidth();

                float height = playerView.getHeight();

                if (width <= 0 || height <= 0) {
                    return true;
                }

                float totalX =
                        current.getX() - first.getX();

                float totalY =
                        current.getY() - first.getY();

                if (gestureMode == GESTURE_NONE) {

                    if (Math.abs(totalX) >
                            Math.abs(totalY)) {

                        gestureMode = GESTURE_SEEK;

                    } else {

                        if (first.getX() > width / 2f) {

                            gestureMode = GESTURE_VOLUME;

                        } else {

                            gestureMode = GESTURE_BRIGHTNESS;
                        }
                    }
                }

                if (gestureMode == GESTURE_SEEK) {

                    changeVideoPosition(
                            totalX,
                            width
                    );

                } else if (gestureMode == GESTURE_VOLUME) {

                    changeVolume(distanceY);

                } else if (gestureMode == GESTURE_BRIGHTNESS) {

                    changeBrightness(
                            distanceY,
                            height
                    );
                }

                return true;
            }
        });

        playerView.setOnTouchListener(
                (view, event) -> {

            if (screenLocked) {
                return true;
            }

            switch (event.getActionMasked()) {

                case MotionEvent.ACTION_DOWN:

                    gestureMode = GESTURE_NONE;

                    volumeDragAccumulator = 0f;

                    if (player != null) {

                        gestureStartPosition =
                                player.getCurrentPosition();

                    } else {

                        gestureStartPosition = 0;
                    }

                    break;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:

                    gestureMode = GESTURE_NONE;

                    volumeDragAccumulator = 0f;

                    break;
            }

            detector.onTouchEvent(event);

            return true;
        });
    }

    // جلو و عقب بردن دقیق

    private void changeVideoPosition(
            float displacementX,
            float width
    ) {

        if (player == null) {
            return;
        }

        long duration = player.getDuration();

        if (duration <= 0) {
            return;
        }

        long change =
                (long) (
                        -displacementX /
                                Math.max(1f, width)
                                * SEEK_RANGE_MS
                );

        long newPosition =
                gestureStartPosition + change;

        newPosition = Math.max(
                0,
                Math.min(newPosition, duration)
        );

        player.seekTo(newPosition);

        showGestureInfo(
                "زمان  " +
                        formatTime(newPosition) +
                        " / " +
                        formatTime(duration)
        );
    }

    // کنترل تدریجی صدا

    private void changeVolume(float distanceY) {

        if (audioManager == null) return;

        int maxVolume = audioManager.getStreamMaxVolume(
                AudioManager.STREAM_MUSIC
        );

        int currentVolume = audioManager.getStreamVolume(
                AudioManager.STREAM_MUSIC
        );

        if (maxVolume <= 0) return;

        volumeDragAccumulator += distanceY;

        int change = 0;

        while (volumeDragAccumulator >= VOLUME_STEP_DISTANCE) {
            change++;
            volumeDragAccumulator -= VOLUME_STEP_DISTANCE;
        }

        while (volumeDragAccumulator <= -VOLUME_STEP_DISTANCE) {
            change--;
            volumeDragAccumulator += VOLUME_STEP_DISTANCE;
        }

        if (change != 0) {

            int newVolume = Math.max(
                    0,
                    Math.min(maxVolume, currentVolume + change)
            );

            audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    newVolume,
                    0
            );
        }

        int finalVolume = audioManager.getStreamVolume(
                AudioManager.STREAM_MUSIC
        );

        int percent = (int) (
                finalVolume * 100f / maxVolume
        );

        showGestureInfo("صدا  " + percent + "%");
    }

    // کنترل روشنایی صفحه

    private void changeBrightness(
            float distanceY,
            float height
    ) {

        if (height <= 0) {
            return;
        }

        brightness +=
                (distanceY / height) * BRIGHTNESS_SENSITIVITY;

        brightness = Math.max(
                0.01f,
                Math.min(1f, brightness)
        );

        WindowManager.LayoutParams params =
                getWindow().getAttributes();

        params.screenBrightness = brightness;

        getWindow().setAttributes(params);

        int percent = (int) (brightness * 100);

        showGestureInfo(
                "روشنایی  " + percent + "%"
        );
    }

    // قفل صفحه

    private void toggleScreenLock() {

        screenLocked = !screenLocked;

        setLockedControlsVisibility();

        if (screenLocked) {
            handler.removeCallbacks(hideControlsRunnable);
            playerControls.setVisibility(View.GONE);
            lockButton.setVisibility(View.VISIBLE);
        } else {
            showControls();
        }
    }

    private void setLockedControlsVisibility() {

        if (lockButton == null) return;

        lockButton.setVisibility(View.VISIBLE);

        if (screenLocked) {

            int orientation = getResources()
                    .getConfiguration().orientation;

            if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                );
            } else {
                setRequestedOrientation(
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                );
            }

        } else {

            setRequestedOrientation(
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            );
        }
    }

    // ویدئوی قبلی

    private void playPrevious() {
        if (videoUris == null || currentIndex <= 0) return;
        changeVideo(currentIndex - 1);
    }

    // ویدئوی بعدی

    private void playNext() {
        if (videoUris == null ||
                currentIndex >= videoUris.length - 1) return;

        changeVideo(currentIndex + 1);
    }

    private void changeVideo(int index) {

        if (videoUris == null ||
                index < 0 ||
                index >= videoUris.length ||
                player == null) return;

        savePosition();

        currentIndex = index;

        Uri uri = Uri.parse(videoUris[index]);

        historyKey = "position_" + uri.toString();

        SharedPreferences preferences =
                getSharedPreferences("video_history", MODE_PRIVATE);

        long saved = preferences.getLong(historyKey, 0);

        player.setMediaItem(MediaItem.fromUri(uri));
        player.prepare();

        if (saved > 0) player.seekTo(saved);

        player.play();

        updateVideoTitle(
                videoTitles != null && index < videoTitles.length
                        ? videoTitles[index] : ""
        );

        updateNavigationButtons();
        updatePlayPauseButton();
        showControls();
    }

    private void updateVideoTitle(String title) {
        if (videoTitleText != null) {
            videoTitleText.setText(
                    title == null ? "" : title
            );
        }
    }

    private void updateNavigationButtons() {
        if (previousButton != null) {
            previousButton.setEnabled(
                    videoUris != null && currentIndex > 0
            );
        }

        if (nextButton != null) {
            nextButton.setEnabled(
                    videoUris != null &&
                    currentIndex < videoUris.length - 1
            );
        }
    }

    private void updatePlayPauseButton() {
        if (playPauseButton != null && player != null) {
            playPauseButton.setImageResource(
                    player.isPlaying()
                            ? android.R.drawable.ic_media_pause
                            : android.R.drawable.ic_media_play
            );
        }
    }

    private void updateProgress() {

        if (player == null) return;

        long position = player.getCurrentPosition();
        long duration = player.getDuration();

        if (duration < 0) duration = 0;

        if (currentTimeText != null) {
            currentTimeText.setText(formatTime(position));
        }

        if (totalTimeText != null) {
            totalTimeText.setText(formatTime(duration));
        }

        if (!userSeeking && seekBar != null && duration > 0) {
            seekBar.setProgress(
                    (int) (position * 1000 / duration)
            );
        }
    }

    private String formatTime(long milliseconds) {

        long totalSeconds = Math.max(0, milliseconds / 1000);

        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format(
                    Locale.US,
                    "%d:%02d:%02d",
                    hours, minutes, seconds
            );
        }

        return String.format(
                Locale.US,
                "%02d:%02d",
                minutes, seconds
        );
    }

    // نمایش کنترل‌ها

    private void showControls() {

        if (playerControls == null) return;

        handler.removeCallbacks(hideControlsRunnable);

        playerControls.setVisibility(View.VISIBLE);

        if (!screenLocked) {
            handler.postDelayed(
                    hideControlsRunnable,
                    5000
            );
        }
    }

    private void hideControls() {

        if (screenLocked || playerControls == null) return;

        handler.removeCallbacks(hideControlsRunnable);

        playerControls.setVisibility(View.GONE);
    }

    // ذخیره موقعیت پخش

    private void savePosition() {

        if (player == null || historyKey == null) return;

        getSharedPreferences(
                "video_history",
                MODE_PRIVATE
        ).edit().putLong(
                historyKey,
                player.getCurrentPosition()
        ).apply();
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return player;
    }

    @Override
    protected void onStop() {
        super.onStop();
        savePosition();
    }

    @Override
    protected void onDestroy() {

        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(hideControlsRunnable);
        handler.removeCallbacks(hideGestureInfoRunnable);

        if (playerView != null) {
            playerView.setPlayer(null);
        }

        if (!isChangingConfigurations() && player != null) {
            player.removeListener(playerListener);
            player.release();
            player = null;
        }

        super.onDestroy();
    }
}