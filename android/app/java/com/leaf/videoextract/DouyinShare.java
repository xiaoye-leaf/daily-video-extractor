package com.leaf.videoextract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Iterator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抖音分享页解析：https://www.iesdouyin.com/share/video/<id>/ 里的 _ROUTER_DATA
 * 直接带 play_addr，把 playwm 换成 play 就是无水印直链，不需要登录、不需要 WebView。
 */
final class DouyinShare {

    private static final Pattern ID_PATTERN = Pattern.compile(
            "(?:/video/|/note/|modal_id=|aweme_id=|share/video/)(\\d{10,25})");
    private static final Pattern DIGITS = Pattern.compile("(\\d{15,25})");
    private static final Pattern LINK = Pattern.compile("https?://[^\\s]+");

    private DouyinShare() {
    }

    static Page parse(String raw, CancelToken token) throws IOException {
        String url = firstUrl(raw);
        if (url.isEmpty()) {
            url = Valid.nn(raw).trim();
        }
        if (!url.startsWith("http")) {
            url = "https://" + url;
        }
        if (url.contains("v.douyin.com")) {
            String finalUrl = Net.redirectTo(url, "https://www.douyin.com/");
            if (!Valid.blank(finalUrl)) {
                url = finalUrl;
            }
        }
        String id = extractId(url);
        if (id.isEmpty()) {
            throw new IOException("没有从链接里找到抖音作品 ID");
        }
        if (token != null) {
            token.check();
        }
        String html = Net.getText(
                "https://www.iesdouyin.com/share/video/" + id + "/",
                "https://www.iesdouyin.com/", "", Net.UA_MOBILE);
        JSONObject item = itemFrom(html);
        if (item == null) {
            throw new IOException("分享页没有返回作品数据");
        }
        VideoMeta video = toVideo(item, id);
        if (video == null) {
            throw new IOException("分享页里没有可用地址");
        }
        Page page = new Page();
        page.items.add(video);
        return page;
    }

    static String extractId(String url) {
        Matcher matcher = ID_PATTERN.matcher(Valid.nn(url));
        if (matcher.find()) {
            return matcher.group(1);
        }
        Matcher digits = DIGITS.matcher(Valid.nn(url));
        return digits.find() ? digits.group(1) : "";
    }

    /** 分享文案里挑出真正的链接：前面常带“5.33 复制打开抖音…”这类文字。 */
    static String firstUrl(String raw) {
        Matcher matcher = LINK.matcher(Valid.nn(raw));
        if (!matcher.find()) {
            return "";
        }
        String url = matcher.group(0);
        String tail = "，。；、）】》\"'";
        while (!url.isEmpty() && tail.indexOf(url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static JSONObject itemFrom(String html) {
        int marker = html.indexOf("_ROUTER_DATA");
        if (marker < 0) {
            return null;
        }
        int start = html.indexOf('{', marker);
        if (start < 0) {
            return null;
        }
        String raw = balanced(html, start);
        if (raw.isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject loader = root.optJSONObject("loaderData");
            if (loader == null) {
                return null;
            }
            Iterator<String> keys = loader.keys();
            while (keys.hasNext()) {
                JSONObject value = loader.optJSONObject(keys.next());
                if (value == null) {
                    continue;
                }
                JSONObject info = value.optJSONObject("videoInfoRes");
                if (info == null) {
                    continue;
                }
                JSONArray items = info.optJSONArray("item_list");
                if (items != null && items.length() > 0) {
                    JSONObject item = items.optJSONObject(0);
                    if (item != null) {
                        return item;
                    }
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static String balanced(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < text.length(); index++) {
            char ch = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, index + 1);
                }
            }
        }
        return "";
    }

    private static VideoMeta toVideo(JSONObject item, String fallbackId) {
        VideoMeta video = new VideoMeta();
        video.platform = "douyin";
        video.id = item.optString("aweme_id", fallbackId);
        video.desc = item.optString("desc", "");
        video.createTime = item.optLong("create_time", 0L);
        JSONObject author = item.optJSONObject("author");
        if (author != null) {
            video.author = author.optString("nickname", "");
        }
        JSONObject media = item.optJSONObject("video");
        if (media != null) {
            video.durationMs = media.optInt("duration", 0);
            JSONObject play = media.optJSONObject("play_addr");
            if (play != null) {
                JSONArray list = play.optJSONArray("url_list");
                if (list != null) {
                    for (int index = 0; index < list.length(); index++) {
                        String url = smooth(list.optString(index, ""));
                        if (!url.isEmpty() && !video.urls.contains(url)) {
                            video.urls.add(url);
                        }
                    }
                }
            }
            JSONObject cover = media.optJSONObject("cover");
            if (cover != null) {
                JSONArray list = cover.optJSONArray("url_list");
                if (list != null && list.length() > 0) {
                    video.cover = list.optString(0, "");
                }
            }
        }
        JSONArray images = item.optJSONArray("image_infos");
        if (images == null) {
            images = item.optJSONArray("images");
        }
        if (images != null) {
            for (int index = 0; index < images.length(); index++) {
                JSONObject image = images.optJSONObject(index);
                if (image == null) {
                    continue;
                }
                JSONArray list = image.optJSONArray("url_list");
                if (list != null && list.length() > 0) {
                    String url = list.optString(0, "");
                    if (!url.isEmpty()) {
                        video.images.add(url);
                    }
                }
            }
        }
        if (!video.images.isEmpty()) {
            video.urls.clear();
        }
        video.shareUrl = "https://www.douyin.com/video/" + video.id;
        if (video.urls.isEmpty() && video.images.isEmpty()) {
            return null;
        }
        return video;
    }

    private static String smooth(String url) {
        if (url == null) {
            return "";
        }
        String text = url.trim();
        if (text.isEmpty()) {
            return "";
        }
        if (text.contains("/playwm/")) {
            text = text.replace("/playwm/", "/play/");
        }
        if (text.contains("&watermark=1")) {
            text = text.replace("&watermark=1", "");
        }
        return text;
    }
}
