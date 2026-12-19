package com.leaf.videoextract;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Copies finished files into the shared media library (or public folders). */
final class Publisher {

    static final class Result {
        final String location;
        final String error;

        Result(String location, String error) {
            this.location = location;
            this.error = error;
        }
    }

    private Publisher() {
    }

    static String tempRoot(Context context) {
        File dir = context.getExternalFilesDir("dl");
        if (dir == null) {
            dir = new File(context.getCacheDir(), "dl");
        }
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir.getAbsolutePath();
    }

    static String folderFor(String kind, String platform, String author, String date) {
        String base;
        if ("audio".equals(kind)) {
            base = Environment.DIRECTORY_MUSIC;
        } else if ("image".equals(kind)) {
            base = Environment.DIRECTORY_PICTURES;
        } else {
            base = Environment.DIRECTORY_MOVIES;
        }
        String label = Valid.blank(author) ? "未知作者" : author;
        return base + "/视频提取器/" + Platforms.label(platform) + "/"
                + Valid.sanitize(label, 40) + "/" + date + "/";
    }

    static Result publish(Context context, File source, String displayName,
                          String relativeDir, String kind) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return publishModern(context, source, displayName, relativeDir, kind);
        }
        return publishLegacy(context, source, displayName, relativeDir, kind);
    }

    private static Result publishLegacy(Context context, File source, String displayName,
                                        String relativeDir, String kind) {
        try {
            String root = Environment.getExternalStorageDirectory().getAbsolutePath();
            String sub = relativeDir.replace('/', File.separatorChar);
            File target = new File(root, sub);
            if (!target.exists()) {
                target.mkdirs();
            }
            File output = new File(target, displayName);
            copy(source, output);
            MediaScannerConnection.scanFile(context,
                    new String[]{output.getAbsolutePath()},
                    new String[]{mimeFor(kind, displayName)}, null);
            return new Result(output.getAbsolutePath(), "");
        } catch (Exception error) {
            return new Result("", "保存失败：" + error.getMessage());
        }
    }

    private static Result publishModern(Context context, File source, String displayName,
                                        String relativeDir, String kind) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection;
        if ("audio".equals(kind)) {
            collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        } else if ("image".equals(kind)) {
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        } else {
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(kind, displayName));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri;
        try {
            uri = resolver.insert(collection, values);
        } catch (Exception error) {
            return new Result("", "无法写入媒体库：" + error.getMessage());
        }
        if (uri == null) {
            return new Result("", "无法写入媒体库");
        }
        try {
            InputStream input = new FileInputStream(source);
            OutputStream output = resolver.openOutputStream(uri);
            if (output == null) {
                throw new IOException("媒体库返回空输出流");
            }
            byte[] buffer = new byte[256 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            input.close();
            output.flush();
            output.close();
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            return new Result(relativeDir + displayName, "");
        } catch (Exception error) {
            try {
                resolver.delete(uri, null, null);
            } catch (Exception ignored) {
            }
            return new Result("", "保存失败：" + error.getMessage());
        }
    }

    static String mimeFor(String kind, String name) {
        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".m4a")) {
            return "audio/mp4";
        }
        if (lower.endsWith(".mp3")) {
            return "audio/mpeg";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".mp4")) {
            return "video/mp4";
        }
        return "application/octet-stream";
    }

    private static void copy(File source, File target) throws IOException {
        InputStream input = new FileInputStream(source);
        FileOutputStream output = new FileOutputStream(target);
        try {
            byte[] buffer = new byte[256 * 1024];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
        } finally {
            try {
                input.close();
            } catch (IOException ignored) {
            }
            try {
                output.close();
            } catch (IOException ignored) {
            }
        }
    }

    static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) {
                file.delete();
            }
        } catch (Exception ignored) {
        }
    }
}

/** Tiny SharedPreferences wrapper for settings and the download history. */
final class Store {

    private final android.content.SharedPreferences prefs;

    Store(android.content.Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences("video_extract", android.content.Context.MODE_PRIVATE);
    }

    int jobs() {
        return Math.max(1, Math.min(6, prefs.getInt("jobs", 3)));
    }

    void setJobs(int value) {
        prefs.edit().putInt("jobs", Math.max(1, Math.min(6, value))).apply();
    }

    boolean audioOnly() {
        return prefs.getBoolean("audio_only", false);
    }

    void setAudioOnly(boolean value) {
        prefs.edit().putBoolean("audio_only", value).apply();
    }

    String lastUrl() {
        return prefs.getString("last_url", "");
    }

    void setLastUrl(String value) {
        prefs.edit().putString("last_url", value).apply();
    }

    boolean downloaded(String key) {
        return prefs.getBoolean("done_" + key, false);
    }

    /** 0=跟随系统，1=浅色，2=深色 */
    int themeMode() {
        return Math.max(0, Math.min(2, prefs.getInt("theme_mode", 0)));
    }

    void setThemeMode(int mode) {
        prefs.edit().putInt("theme_mode", Math.max(0, Math.min(2, mode))).apply();
    }

    void markDownloaded(String key, String location) {
        prefs.edit()
                .putBoolean("done_" + key, true)
                .putString("path_" + key, location)
                .apply();
    }

    void clearHistory() {
        android.content.SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith("done_") || key.startsWith("path_")) {
                editor.remove(key);
            }
        }
        editor.apply();
    }
}
