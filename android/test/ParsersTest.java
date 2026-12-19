package com.leaf.videoextract;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 用真实接口返回喂给解析器，跑在普通 JVM 上（不需要模拟器）。 */
public final class ParsersTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args.length > 0 ? args[0] : "android/test/fixtures");

        String kuaishouComments = read(dir, "kuaishou_comments.json");
        Page comments = Parsers.parseKuaishouGraphql(kuaishouComments, "3xsg9irxtv5n3ra");
        check("快手评论响应不应被当成作品", comments.items.isEmpty());
        check("快手评论响应应带错误信息", !comments.error.isEmpty());

        String kuaishouDetail = read(dir, "kuaishou_detail.json");
        Page detail = Parsers.parseKuaishouGraphql(kuaishouDetail, "3xsg9irxtv5n3ra");
        check("快手详情应解析出 1 条", detail.items.size() == 1);
        if (!detail.items.isEmpty()) {
            VideoMeta video = detail.items.get(0);
            check("快手标题", !video.desc.isEmpty());
            check("快手作者", video.author.equals("A8在逃车主"));
            check("快手播放地址", !video.urls.isEmpty());
            check("快手地址是 https", video.urls.get(0).startsWith("https://"));
        }

        String douyinVideo = read(dir, "douyin_detail_video.json");
        Page videoPage = Parsers.parseDouyinDetail(douyinVideo);
        check("抖音视频应解析出 1 条", videoPage.items.size() == 1);
        if (!videoPage.items.isEmpty()) {
            VideoMeta video = videoPage.items.get(0);
            check("抖音视频作者", video.author.equals("醒不了的星期八"));
            check("抖音视频有播放地址", !video.urls.isEmpty());
            check("抖音视频有封面", !video.cover.isEmpty());
            check("抖音视频封面是 https", video.cover.startsWith("https://"));
        }

        String douyinNote = read(dir, "douyin_detail_note.json");
        Page notePage = Parsers.parseDouyinDetail(douyinNote);
        check("抖音图文应解析出 1 条", notePage.items.size() == 1);
        if (!notePage.items.isEmpty()) {
            VideoMeta note = notePage.items.get(0);
            check("抖音图文应有 2 张图", note.images.size() == 2);
            check("抖音图文 isImages", note.isImages());
        }

        String biliView = read(dir, "bilibili_view.json");
        Page biliPage = Parsers.parseBiliView(biliView);
        check("B站 view 应解析出 1 条", biliPage.items.size() == 1);
        if (!biliPage.items.isEmpty()) {
            VideoMeta bili = biliPage.items.get(0);
            check("B站标题", !bili.desc.isEmpty());
            check("B站 cid", !bili.cid.isEmpty());
            check("B站封面是 https", bili.cover.startsWith("https://"));
        }

        System.out.println();
        System.out.println("通过 " + passed + " 项，失败 " + failed + " 项");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static String read(Path dir, String name) throws Exception {
        return new String(Files.readAllBytes(dir.resolve(name)), StandardCharsets.UTF_8);
    }

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  ok   " + label);
        } else {
            failed++;
            System.out.println("  FAIL " + label);
        }
    }
}
