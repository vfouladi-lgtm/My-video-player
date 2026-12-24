package com.videoplayer.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.graphics.Bitmap;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.LayoutInflater;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;

public class MainActivity extends Activity {

    private static final int REQUEST_VIDEO = 2001;

    private GridView videoGrid;
    private TextView emptyHint;
    private VideoAdapter adapter;

    private final ArrayList<VideoItem> videos =
            new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_main);

        videoGrid = findViewById(R.id.video_grid);
        emptyHint = findViewById(R.id.empty_hint);

        adapter = new VideoAdapter();
        videoGrid.setAdapter(adapter);

        videoGrid.setOnItemClickListener(
                (parent, view, position, id) -> {

            VideoItem video = videos.get(position);

            android.content.SharedPreferences prefs =
                    getSharedPreferences(
                            "video_history",
                            MODE_PRIVATE
                    );

            String key = "views_" + video.uri.toString();

            int count = prefs.getInt(key, 0);

            prefs.edit()
                    .putInt(key, count + 1)
                    .apply();

            String[] videoUris =
                    new String[videos.size()];

            String[] videoTitles =
                    new String[videos.size()];

            for (int i = 0; i < videos.size(); i++) {

                videoUris[i] =
                        videos.get(i).uri.toString();

                videoTitles[i] =
                        videos.get(i).title;
            }

            Intent intent = new Intent(
                    MainActivity.this,
                    PlayerActivity.class
            );

            intent.putExtra(
                    "video_uri",
                    video.uri.toString()
            );

            intent.putExtra(
                    "video_title",
                    video.title
            );

            intent.putExtra(
                    "video_list",
                    videoUris
            );

            intent.putExtra(
                    "title_list",
                    videoTitles
            );

            intent.putExtra(
                    "current_index",
                    position
            );

            startActivity(intent);
        });

        checkPermission();
    }

    private void checkPermission() {

        if (hasVideoPermission()) {
            loadVideos();
            return;
        }

        if (Build.VERSION.SDK_INT >= 34) {

            requestPermissions(
                    new String[]{
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                    },
                    REQUEST_VIDEO
            );

        } else if (Build.VERSION.SDK_INT >= 33) {

            requestPermissions(
                    new String[]{
                            Manifest.permission.READ_MEDIA_VIDEO
                    },
                    REQUEST_VIDEO
            );

        } else if (Build.VERSION.SDK_INT >= 23) {

            requestPermissions(
                    new String[]{
                            Manifest.permission.READ_EXTERNAL_STORAGE
                    },
                    REQUEST_VIDEO
            );
        }
    }

    private boolean hasVideoPermission() {

        if (Build.VERSION.SDK_INT >= 34) {

            return checkSelfPermission(
                    Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED;

        } else if (Build.VERSION.SDK_INT >= 33) {

            return checkSelfPermission(
                    Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED;

        } else if (Build.VERSION.SDK_INT >= 23) {

            return checkSelfPermission(
                    Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED;
        }

        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == REQUEST_VIDEO) {

            if (hasVideoPermission()) {
                loadVideos();
            } else {
                emptyHint.setText(
                        "برای نمایش ویدئوها اجازه دسترسی لازم است"
                );
            }
        }
    }

    private void loadVideos() {

        videos.clear();

        String[] projection = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_ADDED
        };

        try (Cursor cursor = getContentResolver().query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                MediaStore.Video.Media.DATE_ADDED + " DESC"
        )) {

            if (cursor != null) {

                int idColumn =
                        cursor.getColumnIndexOrThrow(
                                MediaStore.Video.Media._ID
                        );

                int nameColumn =
                        cursor.getColumnIndexOrThrow(
                                MediaStore.Video.Media.DISPLAY_NAME
                        );

                int durationColumn =
                        cursor.getColumnIndexOrThrow(
                                MediaStore.Video.Media.DURATION
                        );

                while (cursor.moveToNext()) {

                    long id = cursor.getLong(idColumn);

                    String name =
                            cursor.getString(nameColumn);

                    long duration =
                            cursor.getLong(durationColumn);

                    Uri uri = Uri.withAppendedPath(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            String.valueOf(id)
                    );

                    videos.add(
                            new VideoItem(uri, name, duration)
                    );
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        sortVideos();

        adapter.notifyDataSetChanged();

        emptyHint.setVisibility(
                videos.isEmpty() ? View.VISIBLE : View.GONE
        );
    }

    private void sortVideos() {

        android.content.SharedPreferences prefs =
                getSharedPreferences(
                        "video_history",
                        MODE_PRIVATE
                );

        Collections.sort(videos, (a, b) -> {

            int countA = prefs.getInt(
                    "views_" + a.uri.toString(),
                    0
            );

            int countB = prefs.getInt(
                    "views_" + b.uri.toString(),
                    0
            );

            return Integer.compare(countB, countA);
        });
    }

    private String formatDuration(long duration) {

        long seconds = duration / 1000;

        long hours = seconds / 3600;

        long minutes = (seconds % 3600) / 60;

        long remaining = seconds % 60;

        if (hours > 0) {

            return String.format(
                    java.util.Locale.getDefault(),
                    "%d:%02d:%02d",
                    hours,
                    minutes,
                    remaining
            );
        }

        return String.format(
                java.util.Locale.getDefault(),
                "%02d:%02d",
                minutes,
                remaining
        );
    }

    private class VideoAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return videos.size();
        }

        @Override
        public Object getItem(int position) {
            return videos.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(
                int position,
                View convertView,
                ViewGroup parent) {

            View view = convertView;

            if (view == null) {

                view = LayoutInflater.from(MainActivity.this)
                        .inflate(
                                R.layout.item_video,
                                parent,
                                false
                        );
            }

            ImageView thumbnail =
                    view.findViewById(
                            R.id.video_thumbnail
                    );

            TextView title =
                    view.findViewById(
                            R.id.video_title
                    );

            TextView duration =
                    view.findViewById(
                            R.id.video_duration
                    );

            VideoItem item = videos.get(position);

            title.setText(item.title);

            duration.setText(
                    formatDuration(item.duration)
            );

            thumbnail.setImageDrawable(null);

            try {

                Bitmap bitmap;

                if (Build.VERSION.SDK_INT >= 29) {

                    bitmap = getContentResolver().loadThumbnail(
                            item.uri,
                            new Size(480, 270),
                            null
                    );

                } else {

                    bitmap = MediaStore.Video.Thumbnails.getThumbnail(
                            getContentResolver(),
                            Long.parseLong(
                                    item.uri.getLastPathSegment()
                            ),
                            MediaStore.Video.Thumbnails.MINI_KIND,
                            null
                    );
                }

                if (bitmap != null) {
                    thumbnail.setImageBitmap(bitmap);
                }

            } catch (Exception e) {
                e.printStackTrace();
            }

            return view;
        }
    }

    private static class VideoItem {

        Uri uri;
        String title;
        long duration;

        VideoItem(
                Uri uri,
                String title,
                long duration) {

            this.uri = uri;
            this.title = title;
            this.duration = duration;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (adapter != null && hasVideoPermission()) {
            loadVideos();
        }
    }
}
