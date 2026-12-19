package com.leaf.videoextract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Platform specific JSON / HTML parsers. */
public final class Parsers {

    private static final Pattern KV_SHORT_VIDEO =
            Pattern.compile("/short-video/([A-Za-z0-9_-]{6,40})");

    private Parsers() {
    }

    // ------------------------------------------------------------ 抖音

    public static Page parseDouyinPost(String json) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            int status = root.optInt("status_code", 0);
            if (status != 0) {
                page.error = "抖音接口返回 status_code=" + status;
                return page;
            }
            JSONArray list = root.optJSONArray("aweme_list");
            if (list != null) {
                for (int index = 0; index < list.length(); index++) {
                    JSONObject item = list.optJSONObject(index);
                    if (item == null) {
                        continue;
                    }
                    VideoMeta video = douyinAweme(item);
                    if (video != null) {
                        page.items.add(video);
                    }
                }
            }
            page.hasMore = root.optInt("has_more", 0) == 1;
            page.cursor = root.optLong("max_cursor", 0L);
        } catch (Exception error) {
            page.error = "抖音数据解析失败：" + error.getMessage();
        }
        return page;
    }

    public static Page parseDouyinDetail(String json) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject item = root.optJSONObject("aweme_detail");
            if (item == null) {
                JSONArray list = root.optJSONArray("aweme_list");
                if (list != null && list.length() > 0) {
                    item = list.optJSONObject(0);
                }
            }
            if (item == null) {
                page.error = "抖音没有返回作品详情";
                return page;
            }
            VideoMeta video = douyinAweme(item);
            if (video == null) {
                page.error = "抖音作品缺少播放地址";
                return page;
            }
            page.items.add(video);
        } catch (Exception error) {
            page.error = "抖音详情解析失败：" + error.getMessage();
        }
        return page;
    }


    /** 解析页面 DOM 抓到的图文数据。 */
    public static Page parseDouyinDom(String json) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            String title = root.optString("title", "");
            JSONArray images = root.optJSONArray("images");
            String media = root.optString("video", "");
            if ((images == null || images.length() == 0) && media.isEmpty()) {
                return page;
            }
            VideoMeta video = new VideoMeta();
            video.platform = "dom";
            if (!media.isEmpty() && media.startsWith("http")) {
                video.urls.add(media);
            }
            video.desc = title;
            video.id = "dom" + Math.abs(title.hashCode());
            for (int index = 0; index < images.length() && index < 40; index++) {
                String url = images.optString(index, "");
                if (!url.isEmpty() && !video.images.contains(url)) {
                    video.images.add(url);
                }
            }
            if (!video.images.isEmpty() && video.urls.isEmpty()) {
                video.shareUrl = "";
            }
            if (!video.images.isEmpty() && video.urls.isEmpty() && video.urls.isEmpty()) {
                // 纯图集
            }
            if (!video.images.isEmpty()) {
                video.cover = video.images.get(0);
            }
            if (!video.urls.isEmpty() || !video.images.isEmpty()) {
                page.items.add(video);
            }
        } catch (Exception ignored) {
        }
        return page;
    }

    static VideoMeta douyinAweme(JSONObject item) {
        String id = item.optString("aweme_id", "");
        if (id.isEmpty()) {
            return null;
        }
        VideoMeta video = new VideoMeta();
        video.platform = "douyin";
        video.id = id;
        video.desc = item.optString("desc", "");
        video.createTime = item.optLong("create_time", 0L);
        JSONObject author = item.optJSONObject("author");
        if (author != null) {
            video.author = author.optString("nickname", "");
        }
        JSONObject media = item.optJSONObject("video");
        if (media != null) {
            video.durationMs = media.optInt("duration", 0);
            addUrls(video.urls, objectUrls(media.optJSONObject("play_addr")));
            addUrls(video.urls, objectUrls(media.optJSONObject("play_addr_h264")));
            video.cover = firstUrl(objectUrls(media.optJSONObject("cover")));
        }
        JSONArray images = item.optJSONArray("images");
        if (images != null) {
            for (int index = 0; index < images.length(); index++) {
                JSONObject image = images.optJSONObject(index);
                if (image == null) {
                    continue;
                }
                String url = firstUrl(objectUrls(image));
                if (url.isEmpty()) {
                    url = firstUrl(objectUrls(image.optJSONObject("display_image")));
                }
                if (!url.isEmpty()) {
                    video.images.add(url);
                }
            }
        }
        // 图文作品在网页接口里叫 image_infos：{"url_list": [...]}
        JSONArray infos = item.optJSONArray("image_infos");
        if (infos != null) {
            for (int index = 0; index < infos.length(); index++) {
                JSONObject info = infos.optJSONObject(index);
                if (info == null) {
                    continue;
                }
                String url = firstUrl(objectUrls(info));
                if (url.isEmpty()) {
                    url = info.optString("url", "");
                }
                if (!url.isEmpty() && !video.images.contains(url)) {
                    video.images.add(url);
                }
            }
        }
        if (video.urls.isEmpty() && video.images.isEmpty()) {
            return null;
        }
        video.shareUrl = "https://www.douyin.com/video/" + id;
        return video;
    }

    // ------------------------------------------------------------ B站

    public static Page parseBiliArcSearch(String json) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("code", 0) != 0) {
                page.error = "B站接口返回 " + root.optInt("code", 0)
                        + "：" + root.optString("message", "");
                return page;
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                page.error = "B站没有返回数据";
                return page;
            }
            JSONObject list = data.optJSONObject("list");
            JSONArray items = list == null ? null : list.optJSONArray("vlist");
            if (items != null) {
                for (int index = 0; index < items.length(); index++) {
                    JSONObject item = items.optJSONObject(index);
                    if (item == null) {
                        continue;
                    }
                    String bvid = item.optString("bvid", "");
                    if (bvid.isEmpty()) {
                        continue;
                    }
                    VideoMeta video = new VideoMeta();
                    video.platform = "bilibili";
                    video.id = bvid;
                    video.desc = item.optString("title", "");
                    video.createTime = item.optLong("created",
                            item.optLong("pubdate", 0L));
                    video.author = item.optString("author", "");
                    video.cover = Valid.stripScheme(item.optString("pic", ""));
                    video.durationMs = biliLength(item.optString("length", ""));
                    video.shareUrl = "https://www.bilibili.com/video/" + bvid;
                    page.items.add(video);
                }
            }
            JSONObject info = data.optJSONObject("page");
            if (info == null && list != null) {
                info = list.optJSONObject("page");
            }
            if (info != null) {
                page.total = info.optInt("count", 0);
                page.cursor = info.optInt("pn", 0);
                page.hasMore = page.total > 0 && page.cursor * 30L < page.total;
            }
        } catch (Exception error) {
            page.error = "B站数据解析失败：" + error.getMessage();
        }
        return page;
    }

    public static Page parseBiliView(String json) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("code", 0) != 0) {
                page.error = "B站接口返回 " + root.optInt("code", 0)
                        + "：" + root.optString("message", "");
                return page;
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                page.error = "B站没有返回视频信息";
                return page;
            }
            VideoMeta video = new VideoMeta();
            video.platform = "bilibili";
            video.id = data.optString("bvid", "");
            video.desc = data.optString("title", "");
            video.createTime = data.optLong("pubdate", 0L);
            video.durationMs = data.optInt("duration", 0) * 1000;
            video.cover = Valid.stripScheme(data.optString("pic", ""));
            JSONObject owner = data.optJSONObject("owner");
            if (owner != null) {
                video.author = owner.optString("name", "");
            }
            video.cid = String.valueOf(data.optLong("cid", 0L));
            video.shareUrl = "https://www.bilibili.com/video/" + video.id;
            page.items.add(video);
        } catch (Exception error) {
            page.error = "B站视频信息解析失败：" + error.getMessage();
        }
        return page;
    }

    /** Result of a playurl query: either a plain MP4 or a DASH pair. */
    static final class BiliPlay {
        String durl = "";
        String video = "";
        String audio = "";
        String quality = "";
    }

    static BiliPlay parseBiliPlay(String json) {
        BiliPlay play = new BiliPlay();
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("code", 0) != 0) {
                return play;
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                return play;
            }
            JSONArray durl = data.optJSONArray("durl");
            if (durl != null && durl.length() > 0) {
                JSONObject first = durl.optJSONObject(0);
                if (first != null) {
                    play.durl = clean(first.optString("url", ""));
                    JSONArray backups = first.optJSONArray("backup_url");
                    if (play.durl.isEmpty() && backups != null && backups.length() > 0) {
                        play.durl = clean(backups.optString(0, ""));
                    }
                }
            }
            JSONObject dash = data.optJSONObject("dash");
            if (dash != null) {
                JSONArray videos = dash.optJSONArray("video");
                JSONArray audios = dash.optJSONArray("audio");
                if (videos != null) {
                    JSONObject best = null;
                    int bestHeight = -1;
                    for (int index = 0; index < videos.length(); index++) {
                        JSONObject item = videos.optJSONObject(index);
                        if (item == null) {
                            continue;
                        }
                        String codecs = item.optString("codecs", "").toLowerCase(Locale.ROOT);
                        if (!codecs.startsWith("avc")) {
                            continue;
                        }
                        int height = item.optInt("height", 0);
                        int id = item.optInt("id", 0);
                        if (height > bestHeight || (height == bestHeight
                                && item.optInt("bandwidth", 0) > (best == null ? 0
                                : best.optInt("bandwidth", 0)))) {
                            bestHeight = height;
                            best = item;
                            play.quality = id + "";
                        }
                    }
                    if (best != null) {
                        play.video = clean(best.optString("baseUrl",
                                best.optString("base_url", "")));
                    }
                }
                if (audios != null && audios.length() > 0) {
                    JSONObject best = audios.optJSONObject(0);
                    for (int index = 1; index < audios.length(); index++) {
                        JSONObject item = audios.optJSONObject(index);
                        if (item != null && best != null
                                && item.optInt("bandwidth", 0) > best.optInt("bandwidth", 0)) {
                            best = item;
                        }
                    }
                    if (best != null) {
                        play.audio = clean(best.optString("baseUrl",
                                best.optString("base_url", "")));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return play;
    }

    // ------------------------------------------------------------ 快手

    /** Pull the Apollo state JSON object out of a Kuaishou page. */
    public static String apolloJson(String html) {
        if (html == null) {
            return "";
        }
        int marker = html.indexOf("__APOLLO_STATE__=");
        if (marker < 0) {
            return "";
        }
        int start = html.indexOf('{', marker);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < html.length(); index++) {
            char ch = html.charAt(index);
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
                    return html.substring(start, index + 1);
                }
            }
        }
        return "";
    }

    /** 快手 Web 端 graphql（visionVideoDetail）返回的 JSON。 */
    public static Page parseKuaishouGraphql(String json, String wantId) {
        Page page = new Page();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject data = root.optJSONObject("data");
            JSONObject detail = data == null ? null
                    : data.optJSONObject("visionVideoDetail");
            if (detail == null) {
                JSONObject reco = data == null ? null : data.optJSONObject("visionShortVideoReco");
                JSONArray feeds = reco == null ? null : reco.optJSONArray("feeds");
                if (feeds != null) {
                    for (int index = 0; index < feeds.length(); index++) {
                        JSONObject feed = feeds.optJSONObject(index);
                        JSONObject candidate = feed == null ? null : feed.optJSONObject("photo");
                        if (candidate == null) {
                            continue;
                        }
                        String cid = candidate.optString("id", "");
                        if (!wantId.isEmpty() && !cid.equals(wantId)) {
                            continue;
                        }
                        JSONObject holder = new JSONObject();
                        holder.put("photo", candidate);
                        JSONObject feedAuthor = feed.optJSONObject("author");
                        if (feedAuthor != null) {
                            holder.put("author", feedAuthor);
                        }
                        detail = holder;
                        break;
                    }
                }
            }
            if (detail == null) {
                int result = data == null ? 0 : data.optInt("result", 0);
                page.error = result == 400002
                        ? "快手要求人机验证，请先在“登录”里打开快手验证一次"
                        : "快手接口没有返回作品数据";
                return page;
            }
            JSONObject photo = detail.optJSONObject("photo");
            if (photo == null) {
                page.error = "快手接口里没有 photo 字段";
                return page;
            }
            VideoMeta video = new VideoMeta();
            video.platform = "kuaishou";
            video.id = photo.optString("id", wantId);
            video.desc = photo.optString("caption", "");
            video.durationMs = photo.optInt("duration", 0);
            JSONObject author = detail.optJSONObject("author");
            if (author != null) {
                video.author = author.optString("name", "");
            }
            String direct = photo.optString("photoUrl", "");
            if (!direct.isEmpty()) {
                video.urls.add(clean(direct));
            }
            if (video.urls.isEmpty()) {
                String h265 = photo.optString("photoH265Url", "");
                if (!h265.isEmpty()) {
                    video.urls.add(clean(h265));
                }
            }
            JSONObject manifest = photo.optJSONObject("manifest");
            if (video.urls.isEmpty() && manifest != null) {
                JSONArray sets = manifest.optJSONArray("adaptionSet");
                if (sets != null) {
                    for (int index = 0; index < sets.length() && video.urls.isEmpty(); index++) {
                        JSONObject set = sets.optJSONObject(index);
                        JSONArray reps = set == null ? null
                                : set.optJSONArray("representation");
                        if (reps == null) {
                            continue;
                        }
                        for (int position = 0; position < reps.length(); position++) {
                            JSONObject rep = reps.optJSONObject(position);
                            String url = rep == null ? "" : rep.optString("url", "");
                            if (!url.isEmpty()) {
                                video.urls.add(clean(url));
                                break;
                            }
                        }
                    }
                }
            }
            if (video.urls.isEmpty()) {
                page.error = "快手作品缺少播放地址";
                return page;
            }
            video.shareUrl = "https://www.kuaishou.com/short-video/" + video.id;
            page.items.add(video);
        } catch (Exception error) {
            page.error = "快手数据解析失败：" + error.getMessage();
        }
        return page;
    }
    public static Page parseKuaishouPage(String html, String wantId) {
        Page page = new Page();
        String raw = apolloJson(html);
        if (raw.isEmpty()) {
            page.error = "快手页面里没有找到播放数据（可能需要先登录）";
            return page;
        }
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject photo = findKuaishouPhoto(root, wantId);
            if (photo == null) {
                page.error = "快手里没有找到该作品的播放地址";
                return page;
            }
            VideoMeta video = kuaishouPhoto(photo);
            if (video == null) {
                page.error = "快手作品缺少播放地址";
                return page;
            }
            page.items.add(video);
        } catch (Exception error) {
            page.error = "快手数据解析失败：" + error.getMessage();
        }
        return page;
    }

    static VideoMeta kuaishouPhoto(JSONObject photo) {
        VideoMeta video = new VideoMeta();
        video.platform = "kuaishou";
        video.id = photo.optString("photoId", photo.optString("id", ""));
        video.desc = photo.optString("caption", photo.optString("title", ""));
        long stamp = photo.optLong("timestamp", 0L);
        if (stamp > 10000000000L) {
            stamp = stamp / 1000L;
        }
        video.createTime = stamp;
        video.durationMs = photo.optInt("duration", 0);
        JSONObject user = photo.optJSONObject("user");
        if (user != null) {
            video.author = user.optString("name", user.optString("userName", ""));
        }
        addUrls(video.urls, photoUrls(photo.optJSONArray("mainMvUrls")));
        if (video.urls.isEmpty()) {
            String direct = photo.optString("photoUrl", "");
            if (!direct.isEmpty()) {
                video.urls.add(clean(direct));
            }
        }
        JSONArray covers = photo.optJSONArray("coverUrls");
        if (covers != null && covers.length() > 0) {
            JSONObject cover = covers.optJSONObject(0);
            if (cover != null) {
                video.cover = cover.optString("url", "");
            }
        }
        if (video.urls.isEmpty()) {
            return null;
        }
        if (!video.id.isEmpty()) {
            video.shareUrl = "https://www.kuaishou.com/short-video/" + video.id;
        }
        return video;
    }

    static JSONObject findKuaishouPhoto(JSONObject root, String wantId) {
        List<Object> queue = new ArrayList<Object>();
        queue.add(root);
        JSONObject fallback = null;
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 200000) {
            Object node = queue.remove(0);
            if (node instanceof JSONArray) {
                JSONArray array = (JSONArray) node;
                for (int index = 0; index < array.length(); index++) {
                    Object child = array.opt(index);
                    if (child != null) {
                        queue.add(child);
                    }
                }
            } else if (node instanceof JSONObject) {
                JSONObject object = (JSONObject) node;
                boolean hasMedia = object.optJSONArray("mainMvUrls") != null
                        || !object.optString("photoUrl", "").isEmpty();
                if (hasMedia) {
                    String id = object.optString("photoId", object.optString("id", ""));
                    if (wantId == null || wantId.isEmpty() || wantId.equals(id)) {
                        return object;
                    }
                    if (fallback == null) {
                        fallback = object;
                    }
                }
                java.util.Iterator<String> keys = object.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    Object child = object.opt(key);
                    if (child instanceof JSONObject || child instanceof JSONArray) {
                        queue.add(child);
                    }
                }
            }
        }
        return fallback;
    }

    public static List<String> kuaishouProfileIds(String html) {
        Set<String> ids = new LinkedHashSet<String>();
        if (html == null) {
            return new ArrayList<String>(ids);
        }
        Matcher matcher = KV_SHORT_VIDEO.matcher(html);
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return new ArrayList<String>(ids);
    }

    // ------------------------------------------------------------ helpers

    static List<String> objectUrls(JSONObject object) {
        List<String> urls = new ArrayList<String>();
        if (object == null) {
            return urls;
        }
        JSONArray list = object.optJSONArray("url_list");
        if (list == null) {
            list = object.optJSONArray("urlList");
        }
        if (list == null) {
            return urls;
        }
        for (int index = 0; index < list.length(); index++) {
            String url = clean(list.optString(index, ""));
            if (!url.isEmpty()) {
                urls.add(url);
            }
        }
        return urls;
    }

    static List<String> photoUrls(JSONArray array) {
        List<String> urls = new ArrayList<String>();
        if (array == null) {
            return urls;
        }
        for (int index = 0; index < array.length(); index++) {
            JSONObject item = array.optJSONObject(index);
            if (item == null) {
                continue;
            }
            String url = clean(item.optString("url", ""));
            if (!url.isEmpty()) {
                urls.add(url);
            }
        }
        return urls;
    }

    static void addUrls(List<String> target, List<String> extra) {
        for (String url : extra) {
            if (!target.contains(url)) {
                target.add(url);
            }
        }
    }

    static String firstUrl(List<String> urls) {
        return urls.isEmpty() ? "" : urls.get(0);
    }

    /** Prefer the un-watermarked CDN path when Douyin hands out playwm. */
    static String clean(String url) {
        if (url == null) {
            return "";
        }
        String text = url.trim();
        if (text.isEmpty()) {
            return "";
        }
        text = Valid.stripScheme(text);
        if (text.contains("/playwm/")) {
            text = text.replace("/playwm/", "/play/");
        }
        return text;
    }

    static int biliLength(String text) {
        if (text == null || text.trim().isEmpty()) {
            return 0;
        }
        String[] parts = text.trim().split(":");
        try {
            if (parts.length == 2) {
                return (Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1])) * 1000;
            }
            if (parts.length == 3) {
                return (Integer.parseInt(parts[0]) * 3600
                        + Integer.parseInt(parts[1]) * 60
                        + Integer.parseInt(parts[2])) * 1000;
            }
            return Integer.parseInt(text.trim()) * 1000;
        } catch (NumberFormatException error) {
            return 0;
        }
    }
}
