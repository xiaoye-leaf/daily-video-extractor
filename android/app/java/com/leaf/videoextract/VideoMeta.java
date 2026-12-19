package com.leaf.videoextract;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** One video / one 图文 album. */
public final class VideoMeta {
    public String platform = "douyin";
    public String id = "";
    public String desc = "";
    public long createTime = 0L;
    public int durationMs = 0;
    public String author = "";
    public String cover = "";
    public String shareUrl = "";
    public final List<String> urls = new ArrayList<String>();
    public final List<String> images = new ArrayList<String>();
    public String audioUrl = "";
    public int partIndex = 0;
    public String partName = "";
    public String cid = "";

    public String status = "待下载";
    public long received = 0L;
    public long total = 0L;
    public String savedPath = "";
    public boolean selected = false;

    public boolean isImages() {
        return !images.isEmpty();
    }

    public String key() {
        return platform + ":" + id + (partIndex > 0 ? "_p" + partIndex : "");
    }

    private static SimpleDateFormat fmt(String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.CHINA);
        format.setTimeZone(TimeZone.getTimeZone("GMT+8"));
        return format;
    }

    public String dateStr() {
        if (createTime <= 0L) {
            return "未知日期";
        }
        return fmt("yyyy-MM-dd").format(new Date(createTime * 1000L));
    }

    public String timeStr() {
        if (createTime <= 0L) {
            return "00-00-00";
        }
        return fmt("HH-mm-ss").format(new Date(createTime * 1000L));
    }

    public String durationText() {
        if (isImages()) {
            return "图文x" + images.size();
        }
        int seconds = Math.max(0, durationMs / 1000);
        return String.format(Locale.CHINA, "%02d:%02d", seconds / 60, seconds % 60);
    }

    public void expectBytes(long value) {
        total = value;
    }

    public String platformLabel() {
        return Platforms.label(platform);
    }

    public String safeTitle() {
        String text = desc == null ? "" : desc.trim();
        if (text.isEmpty()) {
            text = "无标题";
        }
        return text;
    }

    public String fileName() {
        String base = dateStr() + "_" + timeStr() + "_" + id;
        if (partIndex > 1) {
            base = base + "_P" + partIndex;
        }
        String title = safeTitle();
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < title.length() && builder.length() < 60; index++) {
            char ch = title.charAt(index);
            if ("\\/:*?\"<>|\n\r\t".indexOf(ch) >= 0) {
                builder.append('_');
            } else {
                builder.append(ch);
            }
        }
        return Valid.sanitize(base + "_" + builder.toString(), 120);
    }
}

final class Platforms {
    private Platforms() {
    }

    static String label(String platform) {
        if ("bilibili".equals(platform)) {
            return "B站";
        }
        if ("kuaishou".equals(platform)) {
            return "快手";
        }
        if ("douyin".equals(platform)) {
            return "抖音";
        }
        return "视频";
    }

    static String referer(String platform) {
        if ("bilibili".equals(platform)) {
            return "https://www.bilibili.com/";
        }
        if ("kuaishou".equals(platform)) {
            return "https://www.kuaishou.com/";
        }
        return "https://www.douyin.com/";
    }

    static String detect(String raw) {
        String text = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        if (text.contains("bilibili.com") || text.contains("b23.tv")
                || text.contains("bili2233") || text.matches(".*\\bbv[0-9a-z]{10}.*")
                || text.matches(".*\\bav\\d{1,12}.*")) {
            return "bilibili";
        }
        if (text.contains("kuaishou.com") || text.contains("chenzhongtech.com")
                || text.contains("gifshow.com")) {
            return "kuaishou";
        }
        if (text.contains("douyin.com") || text.contains("iesdouyin.com")) {
            return "douyin";
        }
        return "";
    }
}

/** Small helpers shared by the app. */
final class Valid {
    private Valid() {
    }

    static String sanitize(String text, int max) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.length() > max) {
            trimmed = trimmed.substring(0, max);
        }
        return trimmed;
    }

    static String nn(String value) {
        return value == null ? "" : value;
    }

    static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    static String stripScheme(String url) {
        if (url == null) {
            return "";
        }
        String text = url.trim();
        if (text.startsWith("//")) {
            return "https:" + text;
        }
        if (text.startsWith("http://")) {
            return "https://" + text.substring(7);
        }
        return text;
    }
}

/** One page of parsed results. */
final class Page {
    final List<VideoMeta> items = new ArrayList<VideoMeta>();
    boolean hasMore = false;
    long cursor = 0L;
    int total = 0;
    String author = "";
    String error = "";
}

/** Cooperative cancellation shared by UI and workers. */
final class CancelToken {
    volatile boolean cancelled = false;

    void cancel() {
        cancelled = true;
    }

    void reset() {
        cancelled = false;
    }

    void check() {
        if (cancelled) {
            throw new CancelledException();
        }
    }

    static final class CancelledException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        CancelledException() {
            super("已取消");
        }
    }
}
