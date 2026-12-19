package com.leaf.videoextract;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.json.JSONObject;

/** B站 public API with wbi signing: no browser needed. */
final class BiliApi {

    private static final int[] MIXIN_TABLE = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    };

    private static final String REFERER = "https://www.bilibili.com/";
    private static String mixinKey = "";
    private static long mixinStamp = 0L;

    private BiliApi() {
    }

    /** Load (and cache) the img/sub key pair used for wbi signing. */
    private static synchronized String mixinKey() throws IOException {
        long now = System.currentTimeMillis();
        if (!mixinKey.isEmpty() && now - mixinStamp < 3600_000L) {
            return mixinKey;
        }
        String json = Net.getText(
                "https://api.bilibili.com/x/web-interface/nav", REFERER, null);
        String imgKey;
        String subKey;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject data = root.optJSONObject("data");
            JSONObject wbi = data == null ? null : data.optJSONObject("wbi_img");
            if (wbi == null) {
                throw new IOException("B站没有返回 wbi 密钥");
            }
            imgKey = stem(wbi.optString("img_url", ""));
            subKey = stem(wbi.optString("sub_url", ""));
        } catch (org.json.JSONException error) {
            throw new IOException("B站 wbi 密钥解析失败");
        }
        String origin = imgKey + subKey;
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < MIXIN_TABLE.length; index++) {
            int position = MIXIN_TABLE[index];
            if (position < origin.length()) {
                builder.append(origin.charAt(position));
            }
        }
        String result = builder.substring(0, Math.min(32, builder.length()));
        if (result.length() < 32) {
            throw new IOException("B站 wbi 密钥长度异常");
        }
        mixinKey = result;
        mixinStamp = now;
        return mixinKey;
    }

    private static String stem(String url) {
        int start = url.lastIndexOf('/');
        String name = start >= 0 ? url.substring(start + 1) : url;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String md5(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(text.getBytes("UTF-8"));
            StringBuilder builder = new StringBuilder();
            for (byte value : bytes) {
                builder.append(String.format(Locale.US, "%02x", value & 0xFF));
            }
            return builder.toString();
        } catch (Exception error) {
            return "";
        }
    }

    /** Append wts + w_rid to a query map and return the final URL. */
    static String sign(String base, Map<String, String> params) throws IOException {
        TreeMap<String, String> sorted = new TreeMap<String, String>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            sorted.put(entry.getKey(), clean(entry.getValue()));
        }
        sorted.put("wts", String.valueOf(System.currentTimeMillis() / 1000L));
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(entry.getKey()).append('=').append(encode(entry.getValue()));
        }
        String rid = md5(query + mixinKey());
        return base + "?" + query + "&w_rid=" + rid;
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("!", "").replace("'", "").replace("(", "")
                .replace(")", "").replace("*", "");
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8")
                    .replace("+", "%20");
        } catch (UnsupportedEncodingException error) {
            return "";
        }
    }

    /** One page (30 items) of an uploader's video list. */
    static Page spaceVideos(String mid, int pageNumber) throws IOException {
        TreeMap<String, String> params = new TreeMap<String, String>();
        params.put("mid", mid);
        params.put("ps", "30");
        params.put("pn", String.valueOf(pageNumber));
        params.put("order", "pubdate");
        params.put("platform", "web");
        params.put("web_location", "1550101");
        String url = sign(
                "https://api.bilibili.com/x/space/wbi/arc/search", params);
        String json = Net.getText(url, REFERER, null);
        return Parsers.parseBiliArcSearch(json);
    }

    /** Every upload page, newest first, stopping at the date floor. */
    static List<VideoMeta> allVideos(String mid, long floorDay, int maxPages,
                                     CancelToken token, Capture.Log log)
            throws IOException {
        List<VideoMeta> collected = new ArrayList<VideoMeta>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (int pageNumber = 1; pageNumber <= Math.max(1, maxPages); pageNumber++) {
            if (token != null) {
                token.check();
            }
            Page page = spaceVideos(mid, pageNumber);
            if (!page.error.isEmpty()) {
                if (collected.isEmpty()) {
                    throw new IOException(page.error);
                }
                break;
            }
            if (page.items.isEmpty()) {
                break;
            }
            int added = 0;
            for (VideoMeta video : page.items) {
                if (!seen.add(video.key())) {
                    continue;
                }
                collected.add(video);
                added++;
            }
            if (log != null) {
                log.log("B站第 " + pageNumber + " 页：+" + added
                        + "，累计 " + collected.size()
                        + (page.total > 0 ? (" / 共 " + page.total) : ""));
            }
            if (floorDay > 0L) {
                long oldest = Long.MAX_VALUE;
                for (VideoMeta video : page.items) {
                    if (video.createTime > 0 && video.createTime < oldest) {
                        oldest = video.createTime;
                    }
                }
                if (oldest != Long.MAX_VALUE && oldest * 1000L < floorDay) {
                    break;
                }
            }
            if (!page.hasMore) {
                break;
            }
        }
        return collected;
    }

    /** b23.tv / BV / av / full URL to a BV id. */
    /** WBI 签名的播放地址接口（未签名版本 B站已拒绝）。 */
    static String playUrl(String bvid, String cid, int fnval) throws IOException {
        TreeMap<String, String> params = new TreeMap<String, String>();
        params.put("bvid", bvid);
        params.put("cid", cid);
        params.put("qn", "80");
        params.put("fnval", String.valueOf(fnval));
        params.put("fnver", "0");
        params.put("fourk", "1");
        String url = sign("https://api.bilibili.com/x/player/wbi/playurl", params);
        return Net.getText(url, REFERER, null);
    }

    static String toBvid(String raw) {
        String text = Valid.nn(raw).trim();
        if (text.isEmpty()) {
            return "";
        }
        java.util.regex.Matcher direct =
                java.util.regex.Pattern.compile("(BV[0-9A-Za-z]{10})").matcher(text);
        if (direct.find()) {
            return direct.group(1);
        }
        if (text.contains("b23.tv") || text.contains("bili2233")) {
            String finalUrl = Net.redirectTo(text.startsWith("http") ? text : "https://" + text,
                    REFERER);
            java.util.regex.Matcher after =
                    java.util.regex.Pattern.compile("(BV[0-9A-Za-z]{10})").matcher(finalUrl);
            if (after.find()) {
                return after.group(1);
            }
        }
        return "";
    }

    static String midFromUrl(String raw) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("space\\.bilibili\\.com/(\\d+)").matcher(Valid.nn(raw));
        if (matcher.find()) {
            return matcher.group(1);
        }
        java.util.regex.Matcher plain = java.util.regex.Pattern
                .compile("^\\s*(\\d{3,})$|uid[=/](\\d{3,})")
                .matcher(Valid.nn(raw));
        if (plain.find()) {
            return plain.group(1) != null ? plain.group(1) : plain.group(2);
        }
        return "";
    }
}
