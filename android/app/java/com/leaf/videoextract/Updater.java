package com.leaf.videoextract;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 自更新：远端 update.json 里带 versionCode / versionName / APK 地址，
 * 比对本地版本后下载并交给系统安装器。
 */
final class Updater {

    /** 版本索引的候选地址，依次尝试（国内 jsDelivr 一般比 raw 稳）。 */
    private static final String[] INDEX_URLS = {
            "https://gh-proxy.com/https://raw.githubusercontent.com/xiaoye-leaf/daily-video-extractor/main/dist_android/update.json",
            "https://raw.githubusercontent.com/xiaoye-leaf/daily-video-extractor/main/dist_android/update.json",
            "https://cdn.jsdelivr.net/gh/xiaoye-leaf/daily-video-extractor@main/dist_android/update.json",
            "https://testingcf.jsdelivr.net/gh/xiaoye-leaf/daily-video-extractor@main/dist_android/update.json",
    };

    interface Progress {
        void onProgress(long received, long total);
    }

    static final class Info {
        int versionCode;
        String versionName = "";
        String notes = "";
        final List<String> urls = new ArrayList<String>();
    }

    private Updater() {
    }

    static int localVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionCode;
        } catch (Exception error) {
            return 1;
        }
    }

    static String localVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "?" : info.versionName;
        } catch (Exception error) {
            return "?";
        }
    }

    /** 阻塞调用，请放在后台线程：四个镜像并行取，最多等 9 秒，取版本号最高的。 */
    static Info check() throws IOException {
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(INDEX_URLS.length);
        java.util.List<java.util.concurrent.Future<Info>> futures =
                new ArrayList<java.util.concurrent.Future<Info>>();
        for (final String base : INDEX_URLS) {
            futures.add(pool.submit(new java.util.concurrent.Callable<Info>() {
                @Override
                public Info call() {
                    return fetchOne(base);
                }
            }));
        }
        Info best = null;
        IOException last = null;
        long deadline = System.currentTimeMillis() + 9000L;
        for (java.util.concurrent.Future<Info> future : futures) {
            long wait = Math.max(1L, deadline - System.currentTimeMillis());
            try {
                Info info = future.get(wait, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (info != null && (best == null
                        || info.versionCode > best.versionCode)) {
                    best = info;
                }
            } catch (Exception error) {
                future.cancel(true);
                last = new IOException(error.getClass().getSimpleName());
            }
        }
        pool.shutdownNow();
        if (best != null) {
            return best;
        }
        throw last == null ? new IOException("没有可用的更新地址") : last;
    }

    private static Info fetchOne(String base) {
        try {
            String bust = base + (base.contains("?") ? "&" : "?")
                    + "t=" + (System.currentTimeMillis() / 60000L);
            String body = Net.getText(bust, null, "", Net.UA_PC);
            JSONObject root = new JSONObject(body.trim());
            Info info = new Info();
            info.versionCode = root.optInt("versionCode", 0);
            info.versionName = root.optString("versionName", "");
            info.notes = root.optString("notes", "");
            JSONArray list = root.optJSONArray("urls");
            if (list != null) {
                for (int index = 0; index < list.length(); index++) {
                    String url = list.optString(index, "");
                    if (!url.isEmpty()) {
                        info.urls.add(url);
                    }
                }
            }
            String single = root.optString("url", "");
            if (!single.isEmpty() && !info.urls.contains(single)) {
                info.urls.add(single);
            }
            if (info.versionCode <= 0 || info.urls.isEmpty()) {
                return null;
            }
            return info;
        } catch (Exception error) {
            return null;
        }
    }
    static File directory(Context context) {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    /** 下载 APK，返回落盘文件；失败抛 IOException。 */
    static File download(Context context, Info info, CancelToken token,
                         Progress callback) throws IOException {
        File target = new File(directory(context),
                "video-extractor-" + info.versionCode + ".apk");
        if (target.exists() && target.length() > 20000L) {
            return target;
        }
        IOException last = null;
        for (String url : info.urls) {
            try {
                Publisher.deleteQuietly(target);
                Net.download(url, target, "https://github.com/", "", Net.UA_PC,
                        token, new Net.Progress() {
                            @Override
                            public void onProgress(long received, long total) {
                                if (callback != null) {
                                    callback.onProgress(received, total);
                                }
                            }
                        });
                if (target.length() > 20000L) {
                    return target;
                }
            } catch (Exception error) {
                last = error instanceof IOException
                        ? (IOException) error
                        : new IOException(error.getMessage());
            }
        }
        Publisher.deleteQuietly(target);
        throw last == null ? new IOException("下载失败") : last;
    }

    /** 拉起系统安装器；未授权“安装未知应用”时先跳设置页。 */
    static boolean install(Activity activity, File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            try {
                activity.startActivity(settings);
            } catch (Exception ignored) {
            }
            return false;
        }
        Uri uri = Uri.parse("content://" + UpdateProvider.AUTHORITY
                + "/" + apk.getName());
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(intent);
            return true;
        } catch (Exception error) {
            return false;
        }
    }
}
