package com.videoplayer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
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
import androidx.media3.ui.SubtitleView;
import androidx.media3.ui.CaptionStyleCompat;

import android.graphics.Typeface;

import java.util.Locale;
import java.util.ArrayList;
import java.util.Collections;

public class PlayerActivity extends Activity {

    private ExoPlayer player;
    private PlayerView playerView;

    // زیرساخت نمایش زیرنویس
    private SubtitleView subtitleView;
    private TextView subtitleButton;
    private Uri currentVideoUri;
    private MediaItem.SubtitleConfiguration externalSubtitleConfiguration;
    private static final int REQUEST_SUBTITLE_FILE = 4102;
    private static final int REQUEST_SUBTITLE_FOLDER = 4103;
    private boolean userSubtitleChoiceMade = false;
    private static final String SUBTITLE_PREFS = "subtitle_settings";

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

        @Override
        public void onTracksChanged(Tracks tracks) {
            autoSelectInternalSubtitle(tracks);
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
            applySavedSubtitleSettings();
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

        Object videoUriExtra = getIntent().hasExtra("video_uri")
                ? getIntent().getExtras().get("video_uri") : null;

        Uri videoUri = null;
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

            player.setMediaItem(
                    buildMediaItemWithAutoSubtitle(videoUri)
            );

            player.prepare();

            if (savedPosition > 0) {
                player.seekTo(savedPosition);
            }

            player.play();
        }

        playerView.setPlayer(player);

        player.addListener(playerListener);
        autoSelectInternalSubtitle(player.getCurrentTracks());

        updateVideoTitle(singleTitle);

        updateNavigationButtons();

        setupButtons();
        setupSubtitleButton();

        setupSeekBar();

        createGestureInfoOverlay();

        setupGestureControls();

        updatePlayPauseButton();

        updateSpeedText();

        updateProgress();

        handler.post(progressRunnable);

        showControls();
        promptForSubtitleFolderOnce();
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

        labels.add("تنظیمات نمایش زیرنویس");
        groupIndexes.add(-3);
        trackIndexes.add(-3);
        selectedStates.add(false);

        labels.add("انتخاب پوشه برای شناسایی خودکار");
        groupIndexes.add(-4);
        trackIndexes.add(-4);
        selectedStates.add(false);

        String[] choices = labels.toArray(new String[0]);
        final int checkedSelectedChoice = selectedChoice;
        new AlertDialog.Builder(this)
                .setTitle("انتخاب زیرنویس")
                .setSingleChoiceItems(choices, checkedSelectedChoice, (dialog, which) -> {
                    int groupIndex = groupIndexes.get(which);
                    int trackIndex = trackIndexes.get(which);
                    dialog.dismiss();

                    if (groupIndex == -4) {
                        requestSubtitleFolder();
                    } else if (groupIndex == -3) {
                        showSubtitleSettings();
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


    // انتخاب خودکار ترک داخلی: زبان دستگاه، سپس انگلیسی و در نهایت اولین ترک
    private void autoSelectInternalSubtitle(Tracks tracks) {
        if (player == null || userSubtitleChoiceMade || tracks == null) return;

        int preferredGroup = -1;
        int preferredTrack = -1;
        int englishGroup = -1;
        int englishTrack = -1;
        int firstGroup = -1;
        int firstTrack = -1;
        String deviceLanguage = Locale.getDefault().getLanguage();

        for (int g = 0; g < tracks.getGroups().size(); g++) {
            Tracks.Group group = tracks.getGroups().get(g);
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;

            for (int t = 0; t < group.length; t++) {
                if (group.isTrackSelected(t)) return;

                if (firstGroup == -1) {
                    firstGroup = g;
                    firstTrack = t;
                }

                Format format = group.getTrackFormat(t);
                String language = format.language == null
                        ? "" : format.language.toLowerCase(Locale.ROOT);

                if (!deviceLanguage.isEmpty()
                        && (language.equals(deviceLanguage)
                        || language.startsWith(deviceLanguage + "-")
                        || language.startsWith(deviceLanguage + "_"))) {
                    preferredGroup = g;
                    preferredTrack = t;
                    break;
                }

                if (language.equals("en") || language.startsWith("en-")
                        || language.startsWith("en_")) {
                    if (englishGroup == -1) {
                        englishGroup = g;
                        englishTrack = t;
                    }
                }
            }
            if (preferredGroup != -1) break;
        }

        int groupIndex = preferredGroup != -1 ? preferredGroup
                : (englishGroup != -1 ? englishGroup : firstGroup);
        int trackIndex = preferredGroup != -1 ? preferredTrack
                : (englishGroup != -1 ? englishTrack : firstTrack);

        if (groupIndex >= 0 && trackIndex >= 0) {
            Tracks.Group group = tracks.getGroups().get(groupIndex);
            TrackSelectionOverride override = new TrackSelectionOverride(
                    group.getMediaTrackGroup(), trackIndex
            );
            player.setTrackSelectionParameters(
                    player.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .addOverride(override)
                            .build()
            );
        }
    }


    // درخواست دسترسی یک‌باره به پوشه ویدئوها؛ Android بدون این مجوز
    // اجازه جست‌وجوی فایل‌های SRT کنار ویدئو را نمی‌دهد.
    private void promptForSubtitleFolderOnce() {
        SharedPreferences prefs = getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE);
        if (prefs.getString("folder_uri", null) != null
                || prefs.getBoolean("folder_prompted", false)) return;

        handler.postDelayed(() -> {
            if (isFinishing()) return;
            new AlertDialog.Builder(this)
                    .setTitle("فعال‌سازی زیرنویس خودکار")
                    .setMessage("برای پیدا کردن خودکار فایل زیرنویس کنار فیلم، یک‌بار پوشه‌ای را که ویدئوها و زیرنویس‌ها در آن قرار دارند انتخاب کنید.")
                    .setPositiveButton("انتخاب پوشه", (d, w) -> requestSubtitleFolder())
                    .setNegativeButton("فعلاً نه", (d, w) ->
                            prefs.edit().putBoolean("folder_prompted", true).apply())
                    .show();
        }, 700);
    }

    private void requestSubtitleFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_SUBTITLE_FOLDER);
    }

    private void reloadCurrentVideoWithAutoSubtitle() {
        if (player == null || currentVideoUri == null) return;
        long position = player.getCurrentPosition();
        boolean wasPlaying = player.getPlayWhenReady();
        externalSubtitleConfiguration = null;
        userSubtitleChoiceMade = false;
        player.setMediaItem(buildMediaItemWithAutoSubtitle(currentVideoUri), position);
        player.prepare();
        player.setPlayWhenReady(wasPlaying);
    }

    private MediaItem buildMediaItemWithAutoSubtitle(Uri videoUri) {
        Uri subtitleUri = findMatchingSubtitle(videoUri);
        if (subtitleUri == null) return MediaItem.fromUri(videoUri);

        String mime = getSubtitleMimeType(subtitleUri);
        if (mime == null) return MediaItem.fromUri(videoUri);

        externalSubtitleConfiguration =
                new MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                        .setMimeType(mime)
                        .setLanguage(Locale.getDefault().getLanguage().isEmpty()
                                ? "und" : Locale.getDefault().getLanguage())
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build();

        return new MediaItem.Builder()
                .setUri(videoUri)
                .setSubtitleConfigurations(
                        Collections.singletonList(externalSubtitleConfiguration)
                )
                .build();
    }

    // این نسخه پوشه انتخاب‌شده را می‌خواند؛ برای دقت، کاربر باید همان
    // پوشه‌ای را انتخاب کند که فایل ویدئو و زیرنویس هم‌نام داخل آن است.
    private Uri findMatchingSubtitle(Uri videoUri) {
        String treeText = getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE)
                .getString("folder_uri", null);
        if (treeText == null) return null;

        Uri treeUri = Uri.parse(treeText);
        String videoName = getDisplayName(videoUri);
        if (videoName == null) return null;

        int dot = videoName.lastIndexOf('.');
        String base = (dot > 0 ? videoName.substring(0, dot) : videoName)
                .toLowerCase(Locale.ROOT);

        ArrayList<Uri> exact = new ArrayList<>();
        ArrayList<Uri> localized = new ArrayList<>();
        ArrayList<Uri> english = new ArrayList<>();
        ArrayList<Uri> other = new ArrayList<>();

        try {
            String treeDocumentId = android.provider.DocumentsContract
                    .getTreeDocumentId(treeUri);
            Uri childrenUri = android.provider.DocumentsContract
                    .buildChildDocumentsUriUsingTree(treeUri, treeDocumentId);

            String[] projection = {
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
            };

            try (android.database.Cursor cursor = getContentResolver().query(
                    childrenUri, projection, null, null, null)) {
                if (cursor == null) return null;

                int idColumn = cursor.getColumnIndex(
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int nameColumn = cursor.getColumnIndex(
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int mimeColumn = cursor.getColumnIndex(
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE);

                while (cursor.moveToNext()) {
                    if (idColumn < 0 || nameColumn < 0) continue;
                    String documentName = cursor.getString(nameColumn);
                    if (documentName == null || !isSubtitleFileName(documentName)) continue;

                    String lower = documentName.toLowerCase(Locale.ROOT);
                    String withoutExtension = lower.substring(0, lower.lastIndexOf('.'));
                    if (!(withoutExtension.equals(base)
                            || withoutExtension.startsWith(base + "."))) continue;

                    String documentId = cursor.getString(idColumn);
                    Uri candidate = android.provider.DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, documentId);

                    if (withoutExtension.equals(base)) {
                        exact.add(candidate);
                    } else {
                        String suffix = withoutExtension.substring(base.length() + 1);
                        String deviceLanguage = Locale.getDefault().getLanguage()
                                .toLowerCase(Locale.ROOT);
                        if (!deviceLanguage.isEmpty()
                                && (suffix.equals(deviceLanguage)
                                || suffix.startsWith(deviceLanguage + "-")
                                || suffix.startsWith(deviceLanguage + "_"))) {
                            localized.add(candidate);
                        } else if (suffix.equals("en") || suffix.startsWith("en-")
                                || suffix.startsWith("en_")) {
                            english.add(candidate);
                        } else {
                            other.add(candidate);
                        }
                    }
                }
            }
        } catch (Exception e) {
            return null;
        }

        if (!exact.isEmpty()) return exact.get(0);
        if (!localized.isEmpty()) return localized.get(0);
        if (!english.isEmpty()) return english.get(0);
        if (!other.isEmpty()) return other.get(0);
        return null;
    }

    private String getDisplayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(
                uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                        android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    private boolean isSubtitleFileName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".srt") || lower.endsWith(".vtt")
                || lower.endsWith(".ttml") || lower.endsWith(".xml")
                || lower.endsWith(".ass") || lower.endsWith(".ssa");
    }

    private void applySavedSubtitleSettings() {
        if (subtitleView == null) return;
        SharedPreferences prefs = getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE);
        float size = prefs.getFloat("size", 0.0533f);
        float bottom = prefs.getFloat("bottom", 0.08f);
        int foreground = prefs.getInt("foreground", Color.WHITE);
        int background = prefs.getInt("background", 0x99000000);
        int edge = prefs.getInt("edge", CaptionStyleCompat.EDGE_TYPE_OUTLINE);

        subtitleView.setFractionalTextSize(size);
        subtitleView.setBottomPaddingFraction(bottom);
        subtitleView.setStyle(new CaptionStyleCompat(
                foreground, background, Color.TRANSPARENT,
                edge, Color.BLACK, Typeface.DEFAULT
        ));
    }

    private void showSubtitleSettings() {
        String[] options = {
                "اندازه نوشته",
                "رنگ نوشته",
                "پس‌زمینه نوشته",
                "موقعیت زیرنویس"
        };
        new AlertDialog.Builder(this)
                .setTitle("تنظیمات زیرنویس")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) chooseSubtitleSize();
                    else if (which == 1) chooseSubtitleColor();
                    else if (which == 2) chooseSubtitleBackground();
                    else chooseSubtitlePosition();
                })
                .setNegativeButton("بستن", null)
                .show();
    }

    private void chooseSubtitleSize() {
        String[] labels = {"خیلی کوچک", "کوچک", "معمولی", "بزرگ", "خیلی بزرگ"};
        float[] values = {0.038f, 0.046f, 0.0533f, 0.065f, 0.078f};
        new AlertDialog.Builder(this).setTitle("اندازه زیرنویس")
                .setItems(labels, (d, which) -> {
                    getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE).edit()
                            .putFloat("size", values[which]).apply();
                    applySavedSubtitleSettings();
                    showSubtitleSettings();
                }).setNegativeButton("انصراف", null).show();
    }

    private void chooseSubtitleColor() {
        String[] labels = {"سفید", "زرد", "فیروزه‌ای", "سبز"};
        int[] colors = {Color.WHITE, Color.YELLOW, Color.CYAN, 0xFF80FF80};
        new AlertDialog.Builder(this).setTitle("رنگ نوشته")
                .setItems(labels, (d, which) -> {
                    getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE).edit()
                            .putInt("foreground", colors[which]).apply();
                    applySavedSubtitleSettings();
                    showSubtitleSettings();
                }).setNegativeButton("انصراف", null).show();
    }

    private void chooseSubtitleBackground() {
        String[] labels = {"مشکی نیمه‌شفاف", "مشکی کم‌رنگ", "بدون پس‌زمینه"};
        int[] colors = {0xCC000000, 0x66000000, Color.TRANSPARENT};
        new AlertDialog.Builder(this).setTitle("پس‌زمینه زیرنویس")
                .setItems(labels, (d, which) -> {
                    getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE).edit()
                            .putInt("background", colors[which]).apply();
                    applySavedSubtitleSettings();
                    showSubtitleSettings();
                }).setNegativeButton("انصراف", null).show();
    }

    private void chooseSubtitlePosition() {
        String[] labels = {"پایین صفحه", "کمی بالاتر", "وسط بخش پایینی"};
        float[] values = {0.04f, 0.12f, 0.22f};
        new AlertDialog.Builder(this).setTitle("موقعیت زیرنویس")
                .setItems(labels, (d, which) -> {
                    getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE).edit()
                            .putFloat("bottom", values[which]).apply();
                    applySavedSubtitleSettings();
                    showSubtitleSettings();
                }).setNegativeButton("انصراف", null).show();
    }

    private void disableSubtitles() {
        userSubtitleChoiceMade = true;
        if (player == null) return;
        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
        );
        showGestureInfo("زیرنویس خاموش شد");
    }

    private void selectInternalSubtitle(int groupIndex, int trackIndex) {
        userSubtitleChoiceMade = true;
        if (player == null) return;
        Tracks tracks = player.getCurrentTracks();
        if (groupIndex < 0 || groupIndex >= tracks.getGroups().size()) return;

        Tracks.Group group = tracks.getGroups().get(groupIndex);
        if (group.getType() != C.TRACK_TYPE_TEXT ||
                trackIndex < 0 || trackIndex >= group.length) return;

        TrackSelectionOverride override = new TrackSelectionOverride(
                group.getMediaTrackGroup(), trackIndex
        );

        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters().buildUpon()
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
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                try {
                    int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    getContentResolver().takePersistableUriPermission(treeUri, flags);
                    getSharedPreferences(SUBTITLE_PREFS, MODE_PRIVATE).edit()
                            .putString("folder_uri", treeUri.toString())
                            .putBoolean("folder_prompted", true).apply();
                    reloadCurrentVideoWithAutoSubtitle();
                    showGestureInfo("پوشه زیرنویس ذخیره شد");
                } catch (Exception e) {
                    showGestureInfo("دسترسی پوشه ذخیره نشد");
                }
            }
            return;
        }

        if (requestCode != REQUEST_SUBTITLE_FILE ||
                resultCode != RESULT_OK || data == null ||
                data.getData() == null || player == null ||
                currentVideoUri == null) return;

        userSubtitleChoiceMade = true;
        Uri subtitleUri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(
                    subtitleUri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (SecurityException ignored) {
            // Some document providers grant only temporary access.
        }

        String mimeType = getSubtitleMimeType(subtitleUri);
        if (mimeType == null) {
            showGestureInfo("فرمت زیرنویس پشتیبانی نمی‌شود");
            return;
        }

        long resumePosition = player.getCurrentPosition();
        boolean wasPlaying = player.getPlayWhenReady();

        externalSubtitleConfiguration =
                new MediaItem.SubtitleConfiguration.Builder(subtitleUri)
                        .setMimeType(mimeType)
                        .setLanguage("und")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build();

        MediaItem mediaItem = new MediaItem.Builder()
                .setUri(currentVideoUri)
                .setSubtitleConfigurations(
                        Collections.singletonList(externalSubtitleConfiguration)
                )
                .build();

        player.setMediaItem(mediaItem, resumePosition);
        player.prepare();
        player.setPlayWhenReady(wasPlaying);
        showGestureInfo("زیرنویس بارگذاری شد");
    }

    private String getSubtitleMimeType(Uri uri) {
        String name = null;

        // نام واقعی فایل را از DocumentProvider می‌خوانیم؛
        // آخرین بخش URI همیشه نام فایل نیست.
        try (android.database.Cursor cursor = getContentResolver().query(
                uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(
                        android.provider.OpenableColumns.DISPLAY_NAME
                );
                if (nameIndex >= 0) {
                    name = cursor.getString(nameIndex);
                }
            }
        } catch (Exception ignored) {
        }

        if (name == null || name.trim().isEmpty()) {
            name = uri.getLastPathSegment();
        }
        if (name != null) {
            name = name.toLowerCase(Locale.ROOT);

            if (name.endsWith(".srt")) return "application/x-subrip";
            if (name.endsWith(".vtt")) return "text/vtt";
            if (name.endsWith(".ttml") || name.endsWith(".xml")) {
                return "application/ttml+xml";
            }
            if (name.endsWith(".ass") || name.endsWith(".ssa")) {
                return "text/x-ssa";
            }
        }

        // اگر پسوند در دسترس نبود، MIME اعلام‌شده توسط ارائه‌دهنده را بررسی می‌کنیم.
        String providerMime = getContentResolver().getType(uri);
        if (providerMime == null) return null;

        providerMime = providerMime.toLowerCase(Locale.ROOT);
        if ("application/x-subrip".equals(providerMime)) {
            return "application/x-subrip";
        }
        if ("text/vtt".equals(providerMime)) {
            return "text/vtt";
        }
        if ("application/ttml+xml".equals(providerMime)) {
            return "application/ttml+xml";
        }
        if ("text/x-ssa".equals(providerMime)) {
            return "text/x-ssa";
        }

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
        userSubtitleChoiceMade = false;

        historyKey = "position_" + uri.toString();

        SharedPreferences preferences =
                getSharedPreferences("video_history", MODE_PRIVATE);

        long saved = preferences.getLong(historyKey, 0);

        player.setMediaItem(buildMediaItemWithAutoSubtitle(uri));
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