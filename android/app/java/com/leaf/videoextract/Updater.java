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

    private static final String OWNER = "xiaoye-leaf";
    private static final String REPO = "daily-video-extractor";
    private static final String API_URL =
            "https://api.github.com/repos/" + OWNER + "/" + REPO
                    + "/contents/dist_android";
    /** 版本号索引：每个版本一个独立文件名，CDN 不可能返回旧内容。 */
    private static final String[] INDEX_ROOTS = {
            "https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO
                    + "@main/dist_android/idx/",
            "https://fastly.jsdelivr.net/gh/" + OWNER + "/" + REPO
                    + "@main/dist_android/idx/",
            "https://gh-proxy.com/https://raw.githubusercontent.com/" + OWNER
                    + "/" + REPO + "/main/dist_android/idx/",
            "https://raw.githubusercontent.com/" + OWNER + "/" + REPO
                    + "/main/dist_android/idx/",
    };

    /** 谁先报出新版本就用谁：命中即返回，其余任务立刻取消。 */
    static Info check(String localVersion, int localCode) throws IOException {
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(9);
        java.util.concurrent.CompletionService<Info> queue =
                new java.util.concurrent.ExecutorCompletionService<Info>(pool);
        int tasks = 0;
        for (int delta = 1; delta <= 2; delta++) {
            final int code = localCode + delta;
            for (final String root : INDEX_ROOTS) {
                queue.submit(new java.util.concurrent.Callable<Info>() {
                    @Override
                    public Info call() {
                        return fetchIndex(root + code + ".json");
                    }
                });
                tasks++;
            }
        }
        queue.submit(new java.util.concurrent.Callable<Info>() {
            @Override
            public Info call() {
                return fromApi();
            }
        });
        tasks++;

        Info best = null;
        long deadline = System.currentTimeMillis() + 2600L;
        for (int done = 0; done < tasks; done++) {
            long wait = deadline - System.currentTimeMillis();
            if (wait <= 0L) {
                break;
            }
            try {
                java.util.concurrent.Future<Info> future =
                        queue.poll(wait, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (future == null) {
                    break;
                }
                Info info = future.get();
                if (info == null) {
                    continue;
                }
                if (best == null || compare(info.versionName, best.versionName) > 0) {
                    best = info;
                }
                if (best != null && isNewer(best, localVersion, localCode)) {
                    break;
                }
            } catch (Exception error) {
                break;
            }
        }
        pool.shutdownNow();
        if (best != null) {
            return best;
        }
        return checkMirrors();
    }
    private static int compare(String left, String right) {
        int[] a = parseVersion(left);
        int[] b = parseVersion(right);
        if (a == null || b == null) {
            return 0;
        }
        for (int index = 0; index < 3; index++) {
            if (a[index] != b[index]) {
                return a[index] > b[index] ? 1 : -1;
            }
        }
        return 0;
    }

    private static Info fetchIndex(String url) {
        try {
            String body = Net.getText(url, null, "", "VideoExtractor/2.2");
            JSONObject root = new JSONObject(body.trim());
            String name = root.optString("versionName", "");
            if (name.isEmpty()) {
                return null;
            }
            return build(name, root.optString("notes", ""));
        } catch (Exception error) {
            return null;
        }
    }

    private static Info build(String version, String notes) {
        Info info = new Info();
        info.versionName = version;
        info.versionCode = 0;
        info.notes = notes;
        String file = "video-extractor-" + version + ".apk";
        String raw = "https://raw.githubusercontent.com/" + OWNER + "/"
                + REPO + "/main/dist_android/" + file;
        info.urls.add("https://gh-proxy.com/" + raw);
        info.urls.add(raw);
        info.urls.add("https://cdn.jsdelivr.net/gh/" + OWNER + "/" + REPO
                + "@main/dist_android/" + file);
        return info;
    }

    /** 版本号比较：远端比本地新返回 true。 */
    static boolean isNewer(Info info, String localVersion, int localCode) {
        if (info == null) {
            return false;
        }
        int[] remote = parseVersion(info.versionName);
        int[] local = parseVersion(localVersion);
        if (remote != null && local != null) {
            for (int index = 0; index < 3; index++) {
                if (remote[index] != local[index]) {
                    return remote[index] > local[index];
                }
            }
            return false;
        }
        return info.versionCode > localCode;
    }

    static int[] parseVersion(String text) {
        if (text == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(text);
        if (!matcher.find()) {
            return null;
        }
        int patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
        return new int[]{Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2)), patch};
    }

    private static Info fromApi() {
        try {
            String body = Net.getText(API_URL, null, "",
                    "VideoExtractor/2.2 (+https://github.com/" + OWNER + ")");
            JSONArray array = new JSONArray(body.trim());
            String best = null;
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.optJSONObject(index);
                if (item == null) {
                    continue;
                }
                String name = item.optString("name", "");
                if (!name.startsWith("video-extractor-") || !name.endsWith(".apk")) {
                    continue;
                }
                String version = name.substring("video-extractor-".length(),
                        name.length() - 4);
                if (parseVersion(version) == null) {
                    continue;
                }
                if (best == null || compare(version, best) > 0) {
                    best = version;
                }
            }
            if (best == null) {
                return null;
            }
            return build(best, "");
        } catch (Exception error) {
            return null;
        }
    }
    /** 阻塞调用，请放在后台线程：四个镜像并行取，最多等 9 秒，取版本号最高的。 */
    static Info checkMirrors() throws IOException {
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
        String label = info.versionName == null || info.versionName.isEmpty()
                ? String.valueOf(info.versionCode) : info.versionName;
        File dir = directory(context);
        // 清掉旧版本残留（曾经用 versionCode 命名，索引模式拿不到 code 会全部撞成 0）
        File[] stale = dir.listFiles();
        if (stale != null) {
            for (File file : stale) {
                if (file.getName().endsWith(".apk")
                        && !file.getName().contains(label)) {
                    Publisher.deleteQuietly(file);
                }
            }
        }
        File target = new File(dir, "video-extractor-" + label + ".apk");
        if (target.exists() && target.length() > 20000L
                && label.equals(apkVersionName(context, target))) {
            return target;
        }
        Publisher.deleteQuietly(target);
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
                if (target.length() <= 20000L) {
                    continue;
                }
                String actual = apkVersionName(context, target);
                if (!actual.isEmpty() && !actual.equals(label)) {
                    Publisher.deleteQuietly(target);
                    last = new IOException("下载到的是 v" + actual
                            + "，不是 v" + label);
                    continue;
                }
                return target;
            } catch (Exception error) {
                last = error instanceof IOException
                        ? (IOException) error
                        : new IOException(error.getMessage());
            }
        }
        Publisher.deleteQuietly(target);
        throw last == null ? new IOException("下载失败") : last;
    }

    /** 读 APK 包里的 versionName（校验下载到的确实是目标版本）。 */
    static String apkVersionName(Context context, File apk) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (info == null) {
                return "";
            }
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception error) {
            return "";
        }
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
