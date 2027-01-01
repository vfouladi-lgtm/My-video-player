package com.videoplayer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.database.Cursor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.ContentResolver;
import android.content.pm.PackageManager;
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
import android.widget.LinearLayout;
import android.widget.Button;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import androidx.media3.common.MediaItem;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.SubtitleView;

import java.io.IOException;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends Activity {

    private ExoPlayer player;
    private PlayerView playerView;

    // زیرساخت نمایش زیرنویس
    private SubtitleView subtitleView;
    private TextView subtitleButton;
    private TextView subtitleDelayText;
    private TextView subtitleDelayBackButton;
    private TextView subtitleDelayForwardButton;
    private static final long SUBTITLE_DELAY_STEP_MS = 500L;
    private static final long MAX_SUBTITLE_DELAY_MS = 30000L;
    private Uri currentVideoUri;
    private MediaItem.SubtitleConfiguration externalSubtitleConfiguration;
    private static final int REQUEST_SUBTITLE_FILE = 4102;
    private static final int REQUEST_SUBTITLE_FOLDER = 4103;
    private static final String SUBTITLE_FOLDER_PREFS = "subtitle_scan_folders";
    private static final String SUBTITLE_FOLDER_SET = "tree_uris";

    private final ExecutorService subtitleScanExecutor =
            Executors.newSingleThreadExecutor();
    private Uri pendingSubtitleVideoUri;
    private String pendingSubtitleVideoTitle;
    private long pendingSubtitlePosition;
    private boolean pendingSubtitlePlay;
    private volatile int subtitleScanRequestId = 0;
    private final ArrayList<SubtitleCandidate> discoveredSubtitleCandidates =
            new ArrayList<>();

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
            updateSubtitleButtonCount();
        }

        @Override
        public void onTracksChanged(Tracks tracks) {
            updateSubtitleButtonCount();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_player);

        playerView = findViewById(R.id.player_view);
        playerView.setUseController(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setKeepContentOnPlayerReset(true);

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

        subtitleButton = findViewById(R.id.subtitle_button);
        subtitleDelayText = findViewById(R.id.subtitle_delay_text);
        subtitleDelayBackButton = findViewById(R.id.subtitle_delay_back);
        subtitleDelayForwardButton = findViewById(R.id.subtitle_delay_forward);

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

        Uri videoUri = null;
        Object videoUriExtra = getIntent().getExtras() == null
                ? null : getIntent().getExtras().get("video_uri");
        if (videoUriExtra instanceof Uri) {
            videoUri = (Uri) videoUriExtra;
        } else if (videoUriExtra instanceof String) {
            videoUri = Uri.parse((String) videoUriExtra);
        }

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

        currentVideoUri = videoUri;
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
            player.setTrackSelectionParameters(
                    player.getTrackSelectionParameters().buildUpon()
                            .setPreferredTextLanguages(
                                    Locale.getDefault().toLanguageTag())
                            .build()
            );

            enableTextTracks();
            prepareVideoWithAutoSubtitles(
                    videoUri, singleTitle, savedPosition, true
            );
        }

        playerView.setPlayer(player);

        player.addListener(playerListener);

        updateVideoTitle(singleTitle);

        updateNavigationButtons();

        setupButtons();
        setupSubtitleButton();
        setupSubtitleDelayControls();
        updateSubtitleButtonCount();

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

    // مدیریت زیرنویس‌ها: ترک‌های داخلی و فایل خارجی

    private void setupSubtitleButton() {
        if (subtitleButton == null) return;
        subtitleButton.setOnClickListener(v -> {
            if (!screenLocked) showSubtitleOptions();
        });
        updateSubtitleButtonCount();
    }

    private void setupSubtitleDelayControls() {
        if (subtitleDelayBackButton != null) {
            subtitleDelayBackButton.setOnClickListener(v -> {
                if (!screenLocked) {
                    adjustSubtitleDelay(-SUBTITLE_DELAY_STEP_MS);
                    showControls();
                }
            });
        }
        if (subtitleDelayForwardButton != null) {
            subtitleDelayForwardButton.setOnClickListener(v -> {
                if (!screenLocked) {
                    adjustSubtitleDelay(SUBTITLE_DELAY_STEP_MS);
                    showControls();
                }
            });
        }
        updateSubtitleDelayText();
    }

    /**
     * Applies subtitle timing offset when the Media3 version provides this API.
     * Reflection keeps this source compatible with Media3 versions where the
     * SubtitleConfiguration.Builder method is not available at compile time.
     */
    private MediaItem.SubtitleConfiguration.Builder applySubtitleDelay(
            MediaItem.SubtitleConfiguration.Builder builder, long offsetUs) {
        try {
            java.lang.reflect.Method method =
                    builder.getClass().getMethod("setTimeOffsetUs", long.class);
            method.invoke(builder, offsetUs);
        } catch (ReflectiveOperationException ignored) {
            // Media3 version does not expose subtitle offset; keep subtitle loading functional.
        }
        return builder;
    }

    private long getSubtitleDelayMs(Uri videoUri) {
        if (videoUri == null) return 0L;
        return getSubtitlePreferences().getLong(
                getSubtitleKey(videoUri) + "_delay_ms", 0L
        );
    }

    private void updateSubtitleDelayText() {
        if (subtitleDelayText == null) return;
        long delayMs = getSubtitleDelayMs(currentVideoUri);
        String value = String.format(Locale.US, "%+.1f", delayMs / 1000.0);
        if (delayMs == 0L) value = "0.0";
        subtitleDelayText.setText("تأخیر: " + value + " ثانیه");
    }

    private void adjustSubtitleDelay(long changeMs) {
        if (player == null || currentVideoUri == null) return;

        if (externalSubtitleConfiguration == null) {
            showGestureInfo("تنظیم زمان برای زیرنویس‌های خارجی است");
            return;
        }

        long currentDelay = getSubtitleDelayMs(currentVideoUri);
        long newDelay = Math.max(
                -MAX_SUBTITLE_DELAY_MS,
                Math.min(MAX_SUBTITLE_DELAY_MS, currentDelay + changeMs)
        );

        if (newDelay == currentDelay) {
            showGestureInfo("حداکثر محدوده تنظیم تأخیر");
            return;
        }

        getSubtitlePreferences().edit()
                .putLong(getSubtitleKey(currentVideoUri) + "_delay_ms", newDelay)
                .apply();

        MediaItem updatedItem = buildMediaItemForVideo(
                currentVideoUri, discoveredSubtitleCandidates
        );
        int currentItemIndex = player.getCurrentMediaItemIndex();
        if (currentItemIndex != C.INDEX_UNSET) {
            player.replaceMediaItem(currentItemIndex, updatedItem);
        }

        updateSubtitleDelayText();
        String value = String.format(Locale.US, "%+.1f", newDelay / 1000.0);
        if (newDelay == 0L) value = "0.0";
        showGestureInfo("تأخیر زیرنویس: " + value + " ثانیه");
    }

    private void updateSubtitleButtonCount() {
        if (subtitleButton == null || player == null) return;
        int count = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() == C.TRACK_TYPE_TEXT) {
                for (int i = 0; i < group.length; i++) {
                    if (group.isTrackSupported(i)) count++;
                }
            }
        }
        subtitleButton.setText(count > 0 ? "زیرنویس‌ها · " + count : "زیرنویس");
    }

    private void showSubtitleOptions() {
        if (player == null) return;

        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Integer> groupIndexes = new ArrayList<>();
        ArrayList<Integer> trackIndexes = new ArrayList<>();
        ArrayList<Boolean> selectedStates = new ArrayList<>();
        int selectedChoice = -1;

        labels.add("خاموش کردن زیرنویس");
        groupIndexes.add(-1);
        trackIndexes.add(-1);
        selectedStates.add(false);

        Tracks tracks = player.getCurrentTracks();
        int groupNumber = 0;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_TEXT) {
                groupNumber++;
                continue;
            }
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                String language = format.language == null ? "" : format.language;
                String name = format.label;
                if (name == null || name.trim().isEmpty()) {
                    name = language.isEmpty() ? "زیرنویس " + (i + 1) : language;
                } else if (!language.isEmpty()) {
                    name += " (" + language + ")";
                }
                labels.add(name);
                groupIndexes.add(groupNumber);
                trackIndexes.add(i);
                selectedStates.add(group.isTrackSelected(i));
                if (group.isTrackSelected(i)) {
                    selectedChoice = labels.size() - 1;
                }
            }
            groupNumber++;
        }

        labels.add("باز کردن فایل زیرنویس از دستگاه");
        groupIndexes.add(-2);
        trackIndexes.add(-2);
        selectedStates.add(false);

        labels.add("افزودن پوشه برای اسکن خودکار");
        groupIndexes.add(-4);
        trackIndexes.add(-4);
        selectedStates.add(false);

        if (selectedChoice >= 0) {
            labels.set(selectedChoice, "✓ " + labels.get(selectedChoice));
        }

        String[] choices = labels.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("انتخاب زیرنویس")
                .setItems(choices, (dialog, which) -> {
                    int groupIndex = groupIndexes.get(which);
                    int trackIndex = trackIndexes.get(which);
                    dialog.dismiss();

                    if (groupIndex == -4) {
                        openSubtitleFolderPicker(null, null, 0, false);
                    } else if (groupIndex == -2) {
                        openSubtitleFilePicker();
                    } else if (groupIndex == -1) {
                        disableSubtitles();
                    } else {
                        selectInternalSubtitle(groupIndex, trackIndex);
                    }
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    private void disableSubtitles() {
        if (player == null) return;
        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
        );
        clearSavedExternalSubtitle(currentVideoUri);
        externalSubtitleConfiguration = null;
        showGestureInfo("زیرنویس خاموش شد");
    }

    private void selectInternalSubtitle(int groupIndex, int trackIndex) {
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        if (groupIndex < 0 || groupIndex >= tracks.getGroups().size()) return;

        Tracks.Group group = tracks.getGroups().get(groupIndex);
        if (group.getType() != C.TRACK_TYPE_TEXT ||
                trackIndex < 0 || trackIndex >= group.length ||
                !group.isTrackSupported(trackIndex)) return;

        TrackSelectionOverride override = new TrackSelectionOverride(
                group.getMediaTrackGroup(), trackIndex
        );

        Format selectedFormat = group.getTrackFormat(trackIndex);
        String selectedLabel = selectedFormat.label;
        boolean selectedAutoSubtitle = false;
        for (SubtitleCandidate candidate : discoveredSubtitleCandidates) {
            if (candidate.displayName.equals(selectedLabel)) {
                getSubtitlePreferences().edit()
                        .putString(getSubtitleKey(currentVideoUri) + "_selected_auto",
                                candidate.uri.toString()).apply();
                selectedAutoSubtitle = true;
                break;
            }
        }
        clearSavedExternalSubtitle(currentVideoUri);
        if (!selectedAutoSubtitle) {
            getSubtitlePreferences().edit()
                    .remove(getSubtitleKey(currentVideoUri) + "_selected_auto")
                    .apply();
            externalSubtitleConfiguration = null;
        }

        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .addOverride(override)
                        .build()
        );
        showGestureInfo("زیرنویس انتخاب شد");
    }

    private void openSubtitleFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/x-subrip",
                "text/plain",
                "text/vtt",
                "application/ttml+xml",
                "text/x-ssa",
                "application/octet-stream"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_SUBTITLE_FILE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_SUBTITLE_FOLDER) {
            boolean folderGranted = false;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                int flags = data.getFlags() &
                        (Intent.FLAG_GRANT_READ_URI_PERMISSION |
                         Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
                        throw new SecurityException("Read permission was not granted");
                    }
                    getContentResolver().takePersistableUriPermission(treeUri, flags);
                    Set<String> savedTrees = new HashSet<>(
                            getSharedPreferences(SUBTITLE_FOLDER_PREFS, MODE_PRIVATE)
                                    .getStringSet(SUBTITLE_FOLDER_SET, new HashSet<>())
                    );
                    savedTrees.add(treeUri.toString());
                    getSharedPreferences(SUBTITLE_FOLDER_PREFS, MODE_PRIVATE)
                            .edit().putStringSet(SUBTITLE_FOLDER_SET, savedTrees).apply();
                    folderGranted = true;
                    showGestureInfo("پوشه اسکن زیرنویس ذخیره شد");
                } catch (RuntimeException e) {
                    showGestureInfo("مجوز پوشه ذخیره نشد");
                }
            }

            if (pendingSubtitleVideoUri != null && player != null) {
                Uri pendingUri = pendingSubtitleVideoUri;
                String pendingTitle = pendingSubtitleVideoTitle;
                long pendingPosition = pendingSubtitlePosition;
                boolean pendingPlay = pendingSubtitlePlay;
                pendingSubtitleVideoUri = null;
                if (folderGranted) {
                    prepareVideoWithAutoSubtitles(
                            pendingUri, pendingTitle, pendingPosition, pendingPlay
                    );
                } else {
                    prepareVideoWithoutAutoScan(
                            pendingUri, pendingPosition, pendingPlay
                    );
                }
            } else if (folderGranted && currentVideoUri != null && player != null) {
                prepareVideoWithAutoSubtitles(
                        currentVideoUri,
                        videoTitleText == null ? null : videoTitleText.getText().toString(),
                        player.getCurrentPosition(),
                        player.getPlayWhenReady()
                );
            } else {
                updateSubtitleButtonCount();
            }
            return;
        }

        if (requestCode != REQUEST_SUBTITLE_FILE ||
                resultCode != RESULT_OK || data == null ||
                data.getData() == null || player == null ||
                currentVideoUri == null) return;

        Uri subtitleUri = data.getData();
        try {
            int grantedFlags = data.getFlags() &
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION |
                     Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if ((grantedFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                getContentResolver().takePersistableUriPermission(
                        subtitleUri, grantedFlags
                );
            }
        } catch (RuntimeException ignored) {
            // Some document providers grant only temporary access.
        }

        String mimeType = getSubtitleMimeType(subtitleUri);
        if (mimeType == null) {
            showGestureInfo("فرمت زیرنویس پشتیبانی نمی‌شود");
            return;
        }

        long resumePosition = player.getCurrentPosition();
        boolean wasPlaying = player.getPlayWhenReady();

        MediaItem.SubtitleConfiguration.Builder manualSubtitleBuilder =
                new MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                        .setMimeType(mimeType)
                        .setLanguage("und")
                        .setLabel(getSubtitleDisplayName(subtitleUri))
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT);
        externalSubtitleConfiguration =
                applySubtitleDelay(manualSubtitleBuilder,
                        getSubtitleDelayMs(currentVideoUri) * 1000L).build();

        saveExternalSubtitle(currentVideoUri, subtitleUri, mimeType);
        getSubtitlePreferences().edit()
                .remove(getSubtitleKey(currentVideoUri) + "_selected_auto")
                .apply();

        // اگر قبلاً زیرنویس خاموش شده باشد، پیش از آماده‌سازی ویدئو دوباره فعالش کن.
        enableTextTracks();

        MediaItem mediaItem = new MediaItem.Builder()
                .setUri(currentVideoUri)
                .setSubtitleConfigurations(
                        Collections.singletonList(externalSubtitleConfiguration)
                )
                .build();

        enableTextTracks();
        player.setMediaItem(mediaItem, resumePosition);
        player.prepare();
        player.setPlayWhenReady(wasPlaying);
        showGestureInfo("زیرنویس بارگذاری شد");
    }

    // فعال‌سازی دوباره ترک‌های متنی و پاک‌کردن انتخاب قبلیِ ناسازگار
    private void enableTextTracks() {
        if (player == null) return;
        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
        );
    }

    // ذخیره و بازیابی زیرنویس خارجی برای هر ویدئو
    private SharedPreferences getSubtitlePreferences() {
        return getSharedPreferences("subtitle_history", MODE_PRIVATE);
    }

    private String getSubtitleKey(Uri videoUri) {
        return "external_" + videoUri.toString();
    }

    private void saveExternalSubtitle(Uri videoUri, Uri subtitleUri, String mimeType) {
        if (videoUri == null || subtitleUri == null || mimeType == null) return;
        getSubtitlePreferences().edit()
                .putString(getSubtitleKey(videoUri), subtitleUri.toString())
                .putString(getSubtitleKey(videoUri) + "_mime", mimeType)
                .apply();
    }

    private void clearSavedExternalSubtitle(Uri videoUri) {
        if (videoUri == null) return;
        getSubtitlePreferences().edit()
                .remove(getSubtitleKey(videoUri))
                .remove(getSubtitleKey(videoUri) + "_mime")
                .apply();
    }

    private SharedPreferences subtitleFolderPreferences() {
        return getSharedPreferences(SUBTITLE_FOLDER_PREFS, MODE_PRIVATE);
    }

    private Set<String> getSubtitleTreeUris() {
        return new HashSet<>(subtitleFolderPreferences()
                .getStringSet(SUBTITLE_FOLDER_SET, new HashSet<>()));
    }

    private void openSubtitleFolderPicker(
            Uri videoUri, String title, long position, boolean playWhenReady) {
        if (videoUri != null) {
            pendingSubtitleVideoUri = videoUri;
            pendingSubtitleVideoTitle = title;
            pendingSubtitlePosition = position;
            pendingSubtitlePlay = playWhenReady;
        }

        // Explain the scope before Android opens its folder picker.
        new AlertDialog.Builder(this)
                .setTitle("انتخاب پوشه‌های زیرنویس")
                .setMessage(
                        "پوشه‌ای را انتخاب کنید که فایل‌های زیرنویس این ویدئو " +
                        "در آن قرار دارند؛ برای مثال پوشه‌ای داخل Downloads، " +
                        "Movies یا پوشه مخصوص زیرنویس‌ها.\n\n" +
                        "برنامه فقط فایل‌های زیرنویس موجود در پوشه انتخاب‌شده " +
                        "و زیرپوشه‌های آن را جست‌وجو می‌کند. اگر زیرنویس‌ها در " +
                        "چند محل هستند، می‌توانید هر پوشه را جداگانه اضافه کنید.\n\n" +
                        "به دلیل محدودیت‌های اندروید ممکن است انتخاب ریشه اصلی " +
                        "حافظه یا خود پوشه Downloads در بعضی دستگاه‌ها ممکن نباشد؛ " +
                        "در این صورت یک پوشه داخل آن را انتخاب کنید."
                )
                .setPositiveButton("انتخاب پوشه", (dialog, which) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION |
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(intent, REQUEST_SUBTITLE_FOLDER);
                })
                .setNegativeButton("فعلاً نه", (dialog, which) -> {
                    if (pendingSubtitleVideoUri != null && player != null) {
                        Uri pendingUri = pendingSubtitleVideoUri;
                        long pendingPosition = pendingSubtitlePosition;
                        boolean pendingPlay = pendingSubtitlePlay;
                        pendingSubtitleVideoUri = null;
                        pendingSubtitleVideoTitle = null;
                        prepareVideoWithoutAutoScan(
                                pendingUri, pendingPosition, pendingPlay
                        );
                    }
                })
                .show();
    }

    private void prepareVideoWithoutAutoScan(
            Uri videoUri, long position, boolean playWhenReady) {
        if (player == null || videoUri == null) return;
        subtitleScanRequestId++;
        discoveredSubtitleCandidates.clear();
        enableTextTracks();
        player.setMediaItem(
                buildMediaItemForVideo(videoUri, new ArrayList<>()),
                Math.max(0, position)
        );
        player.prepare();
        player.setPlayWhenReady(playWhenReady);
        updateSubtitleButtonCount();
    }

    private void prepareVideoWithAutoSubtitles(
            Uri videoUri, String title, long position, boolean playWhenReady) {
        if (player == null || videoUri == null) return;

        Set<String> trees = getSubtitleTreeUris();
        if (trees.isEmpty()) {
            openSubtitleFolderPicker(videoUri, title, position, playWhenReady);
            return;
        }

        final int requestId = ++subtitleScanRequestId;
        final String baseName = removeFileExtension(
                title == null || title.trim().isEmpty()
                        ? videoUri.getLastPathSegment() : title
        );

        subtitleScanExecutor.execute(() -> {
            ArrayList<SubtitleCandidate> found = scanSubtitleTrees(trees, baseName, requestId);
            runOnUiThread(() -> {
                if (isFinishing() || player == null ||
                        requestId != subtitleScanRequestId ||
                        currentVideoUri == null ||
                        !currentVideoUri.equals(videoUri)) return;

                discoveredSubtitleCandidates.clear();
                discoveredSubtitleCandidates.addAll(found);

                MediaItem mediaItem = buildMediaItemForVideo(videoUri, found);
                enableTextTracks();
                player.setMediaItem(mediaItem, Math.max(0, position));
                player.prepare();
                player.setPlayWhenReady(playWhenReady);
                updateSubtitleButtonCount();

                if (found.size() > 1) {
                    showGestureInfo("تعداد زیرنویس‌های پیدا شده: " + found.size());
                } else if (found.size() == 1) {
                    showGestureInfo("زیرنویس مرتبط به‌صورت خودکار فعال شد");
                } else {
                    showGestureInfo("زیرنویس مرتبطی پیدا نشد");
                }
            });
        });
    }

    private static final int MAX_SUBTITLE_SCAN_DEPTH = 32;
    private static final int MAX_SUBTITLE_SCAN_RESULTS = 300;

    private ArrayList<SubtitleCandidate> scanSubtitleTrees(
            Set<String> treeStrings, String videoBaseName, int requestId) {
        ArrayList<SubtitleCandidate> matches = new ArrayList<>();
        for (String treeString : treeStrings) {
            if (requestId != subtitleScanRequestId ||
                    matches.size() >= MAX_SUBTITLE_SCAN_RESULTS) break;
            try {
                HashSet<String> visited = new HashSet<>();
                Uri treeUri = Uri.parse(treeString);
                String rootId = DocumentsContract.getTreeDocumentId(treeUri);
                scanSubtitleDirectory(
                        treeUri, rootId, videoBaseName, matches, visited, 0, requestId
                );
            } catch (Exception ignored) {
                // A folder may have been moved or its permission revoked.
            }
        }

        final String preferredLanguage = Locale.getDefault().getLanguage();
        Collections.sort(matches, (a, b) -> {
            int languageA = preferredLanguage.equals(a.language) ? 1 : 0;
            int languageB = preferredLanguage.equals(b.language) ? 1 : 0;
            if (languageA != languageB) return Integer.compare(languageB, languageA);
            int score = Integer.compare(b.matchScore, a.matchScore);
            if (score != 0) return score;
            return a.displayName.compareToIgnoreCase(b.displayName);
        });

        // Avoid duplicate document URIs if the user selected overlapping folders.
        HashSet<String> unique = new HashSet<>();
        ArrayList<SubtitleCandidate> result = new ArrayList<>();
        for (SubtitleCandidate candidate : matches) {
            if (unique.add(candidate.uri.toString())) result.add(candidate);
        }
        return result;
    }

    private void scanSubtitleDirectory(
            Uri treeUri,
            String parentDocumentId,
            String videoBaseName,
            ArrayList<SubtitleCandidate> matches,
            HashSet<String> visited,
            int depth,
            int requestId) {
        if (requestId != subtitleScanRequestId ||
                depth > MAX_SUBTITLE_SCAN_DEPTH ||
                matches.size() >= MAX_SUBTITLE_SCAN_RESULTS ||
                !visited.add(parentDocumentId)) return;

        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri, parentDocumentId
        );
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };

        try (Cursor cursor = getContentResolver().query(
                childrenUri, projection, null, null, null)) {
            if (cursor == null) return;

            int idColumn = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameColumn = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeColumn = cursor.getColumnIndex(
                    DocumentsContract.Document.COLUMN_MIME_TYPE);
            if (idColumn < 0 || nameColumn < 0 || mimeColumn < 0) return;

            while (cursor.moveToNext()) {
                if (requestId != subtitleScanRequestId ||
                        matches.size() >= MAX_SUBTITLE_SCAN_RESULTS) return;
                String documentId = cursor.getString(idColumn);
                String displayName = cursor.getString(nameColumn);
                String mime = cursor.getString(mimeColumn);

                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanSubtitleDirectory(
                            treeUri, documentId, videoBaseName,
                            matches, visited, depth + 1, requestId
                    );
                    continue;
                }

                if (displayName == null) continue;
                String lowerName = displayName.toLowerCase(Locale.ROOT);
                String extension = getFileExtension(lowerName);
                String subtitleMime = mimeForSubtitleExtension(extension);
                if (subtitleMime == null) continue;

                String candidateBase = removeFileExtension(displayName);
                String normalizedVideo = normalizeSubtitleName(videoBaseName);
                String normalizedCandidate = normalizeSubtitleName(candidateBase);

                int score = 0;
                if (normalizedCandidate.equals(normalizedVideo)) {
                    score = 100;
                } else if (normalizedCandidate.startsWith(normalizedVideo + ".") ||
                        normalizedCandidate.startsWith(normalizedVideo + "_") ||
                        normalizedCandidate.startsWith(normalizedVideo + "-")) {
                    score = 80;
                } else {
                    continue;
                }

                Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, documentId
                );
                String language = detectSubtitleLanguage(candidateBase, videoBaseName);
                matches.add(new SubtitleCandidate(
                        documentUri, displayName, subtitleMime, language, score
                ));
            }
        } catch (Exception ignored) {
            // Continue scanning other accessible folders.
        }
    }

    private String normalizeSubtitleName(String value) {
        if (value == null) return "";
        return value.trim().toLowerCase(Locale.ROOT)
                .replace('ي', 'ی')
                .replace('ك', 'ک');
    }

    private String removeFileExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private String getFileExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private String mimeForSubtitleExtension(String extension) {
        if ("srt".equals(extension)) return "application/x-subrip";
        if ("vtt".equals(extension)) return "text/vtt";
        if ("ttml".equals(extension) || "xml".equals(extension)) {
            return "application/ttml+xml";
        }
        if ("ass".equals(extension) || "ssa".equals(extension)) {
            return "text/x-ssa";
        }
        return null;
    }

    private String detectSubtitleLanguage(String candidateBase, String videoBase) {
        if (candidateBase == null || videoBase == null) return "und";
        String suffix = candidateBase.length() > videoBase.length()
                ? candidateBase.substring(videoBase.length()) : "";
        String[] tokens = suffix.toLowerCase(Locale.ROOT)
                .replace('-', '.').replace('_', '.').split("\\.");
        for (String raw : tokens) {
            String token = raw.trim();
            if ("farsi".equals(token) || "persian".equals(token)) return "fa";
            if ("english".equals(token)) return "en";
            if ("arabic".equals(token)) return "ar";
            if ("french".equals(token)) return "fr";
            if ("german".equals(token)) return "de";
            if ("spanish".equals(token)) return "es";
            if ("russian".equals(token)) return "ru";
            if (token.length() == 2) {
                for (String isoLanguage : Locale.getISOLanguages()) {
                    if (isoLanguage.equals(token)) return token;
                }
            }
            if ("eng".equals(token)) return "en";
            if ("fas".equals(token) || "per".equals(token)) return "fa";
            if ("ara".equals(token)) return "ar";
            if ("fra".equals(token) || "fre".equals(token)) return "fr";
            if ("deu".equals(token) || "ger".equals(token)) return "de";
            if ("spa".equals(token)) return "es";
            if ("rus".equals(token)) return "ru";
        }
        return "und";
    }

    private MediaItem buildMediaItemForVideo(
            Uri videoUri, ArrayList<SubtitleCandidate> autoCandidates) {
        ArrayList<MediaItem.SubtitleConfiguration> configurations =
                new ArrayList<>();

        // Keep a previously selected manual subtitle available.
        SharedPreferences prefs = getSubtitlePreferences();
        String key = getSubtitleKey(videoUri);
        String savedUri = prefs.getString(key, null);
        String savedMime = prefs.getString(key + "_mime", null);
        boolean hasSavedManualSubtitle = savedUri != null && savedMime != null;
        if (hasSavedManualSubtitle) {
            try {
                Uri manualUri = Uri.parse(savedUri);
                try (ParcelFileDescriptor descriptor =
                             getContentResolver().openFileDescriptor(manualUri, "r")) {
                    if (descriptor == null) {
                        throw new IllegalStateException("Subtitle is unavailable");
                    }
                }
                configurations.add(
                        applySubtitleDelay(
                                new MediaItem.SubtitleConfiguration.Builder(manualUri)
                                        .setMimeType(savedMime)
                                        .setLanguage("und")
                                        .setLabel("زیرنویس انتخاب‌شده")
                                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT),
                                getSubtitleDelayMs(videoUri) * 1000L).build()
                );
            } catch (IOException | RuntimeException ignored) {
                hasSavedManualSubtitle = false;
                clearSavedExternalSubtitle(videoUri);
            }
        }

        String selectedUri = prefs.getString(key + "_selected_auto", null);
        boolean selectedFound = false;
        for (SubtitleCandidate candidate : autoCandidates) {
            if (candidate.uri.toString().equals(selectedUri)) {
                selectedFound = true;
                break;
            }
        }
        for (int i = 0; i < autoCandidates.size(); i++) {
            SubtitleCandidate candidate = autoCandidates.get(i);
            boolean selected = candidate.uri.toString().equals(selectedUri);
            boolean makeDefault = !hasSavedManualSubtitle &&
                    (selected || (!selectedFound && i == 0));
            configurations.add(
                    applySubtitleDelay(
                            new MediaItem.SubtitleConfiguration.Builder(candidate.uri)
                                    .setMimeType(candidate.mimeType)
                                    .setLanguage(candidate.language)
                                    .setLabel(candidate.displayName)
                                    .setSelectionFlags(makeDefault ? C.SELECTION_FLAG_DEFAULT : 0),
                            getSubtitleDelayMs(videoUri) * 1000L).build()
            );
        }

        if (!selectedFound && selectedUri != null && !autoCandidates.isEmpty()) {
            // The previously selected file may have been renamed or removed.
            prefs.edit().remove(key + "_selected_auto").apply();
        }

        externalSubtitleConfiguration = configurations.isEmpty()
                ? null : configurations.get(0);
        updateSubtitleDelayText();

        if (configurations.isEmpty()) return MediaItem.fromUri(videoUri);
        return new MediaItem.Builder()
                .setUri(videoUri)
                .setSubtitleConfigurations(configurations)
                .build();
    }

    private static class SubtitleCandidate {
        final Uri uri;
        final String displayName;
        final String mimeType;
        final String language;
        final int matchScore;

        SubtitleCandidate(
                Uri uri, String displayName, String mimeType,
                String language, int matchScore) {
            this.uri = uri;
            this.displayName = displayName;
            this.mimeType = mimeType;
            this.language = language;
            this.matchScore = matchScore;
        }
    }

    private String getSubtitleDisplayName(Uri uri) {
        if (uri == null) return "زیرنویس";
        String displayName = null;
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) displayName = cursor.getString(column);
            }
        } catch (Exception ignored) { }
        if (displayName == null || displayName.trim().isEmpty()) {
            displayName = uri.getLastPathSegment();
        }
        return displayName == null ? "زیرنویس" : displayName;
    }

    private String getSubtitleMimeType(Uri uri) {
        String extension = getFileExtension(getSubtitleDisplayName(uri).toLowerCase(Locale.ROOT));
        String byExtension = mimeForSubtitleExtension(extension);
        if (byExtension != null) return byExtension;

        String providerMime = getContentResolver().getType(uri);
        if (providerMime == null) return null;
        if ("application/x-subrip".equalsIgnoreCase(providerMime) ||
                "text/srt".equalsIgnoreCase(providerMime)) return "application/x-subrip";
        if ("text/vtt".equalsIgnoreCase(providerMime)) return "text/vtt";
        if ("application/ttml+xml".equalsIgnoreCase(providerMime) ||
                "application/xml".equalsIgnoreCase(providerMime)) return "application/ttml+xml";
        if ("text/x-ssa".equalsIgnoreCase(providerMime) ||
                "text/ssa".equalsIgnoreCase(providerMime)) return "text/x-ssa";
        return null;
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
        currentVideoUri = uri;
        externalSubtitleConfiguration = null;

        historyKey = "position_" + uri.toString();

        SharedPreferences preferences =
                getSharedPreferences("video_history", MODE_PRIVATE);

        long saved = preferences.getLong(historyKey, 0);

        enableTextTracks();
        prepareVideoWithAutoSubtitles(
                uri,
                videoTitles != null && index < videoTitles.length
                        ? videoTitles[index] : uri.getLastPathSegment(),
                saved,
                true
        );

        updateVideoTitle(
                videoTitles != null && index < videoTitles.length
                        ? videoTitles[index] : ""
        );

        updateNavigationButtons();
        updateSubtitleDelayText();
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
        subtitleScanRequestId++;
        subtitleScanExecutor.shutdownNow();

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