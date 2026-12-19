package com.leaf.videoextract;

import java.io.IOException;

/** Turns a list item into downloadable URLs (B站 / 快手 resolve lazily). */
final class Resolver {

    private Resolver() {
    }

    static void resolve(VideoMeta video, CancelToken token) throws IOException {
        if (token != null) {
            token.check();
        }
        if (video.isImages() || !video.urls.isEmpty()) {
            return;
        }
        if ("bilibili".equals(video.platform)) {
            resolveBilibili(video, token);
        } else if ("kuaishou".equals(video.platform)) {
            resolveKuaishou(video, token);
        }
        if (video.urls.isEmpty()) {
            throw new IOException("没有拿到播放地址");
        }
    }

    private static void resolveBilibili(VideoMeta video, CancelToken token)
            throws IOException {
        String bvid = video.id;
        if (bvid.startsWith("av")) {
            String converted = BiliApi.toBvid(bvid);
            if (!converted.isEmpty()) {
                bvid = converted;
                video.id = converted;
            }
        }
        String cid = video.cid;
        if (Valid.blank(cid) || "0".equals(cid)) {
            String viewJson = Net.getText(
                    "https://api.bilibili.com/x/web-interface/view?bvid=" + bvid,
                    "https://www.bilibili.com/", null);
            Page page = Parsers.parseBiliView(viewJson);
            if (!page.error.isEmpty() || page.items.isEmpty()) {
                throw new IOException(page.error.isEmpty()
                        ? "B站没有返回视频信息" : page.error);
            }
            VideoMeta info = page.items.get(0);
            cid = info.cid;
            video.cid = cid;
            if (video.durationMs == 0) {
                video.durationMs = info.durationMs;
            }
            if (Valid.blank(video.desc)) {
                video.desc = info.desc;
            }
            if (video.createTime == 0L) {
                video.createTime = info.createTime;
            }
            if (Valid.blank(video.author)) {
                video.author = info.author;
            }
        }
        if (token != null) {
            token.check();
        }
        String playUrl = "https://api.bilibili.com/x/player/playurl?bvid=" + bvid
                + "&cid=" + cid + "&qn=80&fnval=4048&fnver=0&fourk=1";
        Parsers.BiliPlay play = Parsers.parseBiliPlay(
                Net.getText(playUrl, "https://www.bilibili.com/", null));
        if (!play.video.isEmpty() && !play.audio.isEmpty()) {
            video.urls.add(play.video);
            video.audioUrl = play.audio;
            return;
        }
        if (!play.durl.isEmpty()) {
            video.urls.add(play.durl);
            return;
        }
        String plain = "https://api.bilibili.com/x/player/playurl?bvid=" + bvid
                + "&cid=" + cid + "&qn=64&fnval=0&fnver=0&fourk=0";
        Parsers.BiliPlay fallback = Parsers.parseBiliPlay(
                Net.getText(plain, "https://www.bilibili.com/", null));
        if (!fallback.durl.isEmpty()) {
            video.urls.add(fallback.durl);
            return;
        }
        throw new IOException("B站没有可直接下载的视频流（可能需要登录）");
    }

    private static void resolveKuaishou(VideoMeta video, CancelToken token)
            throws IOException {
        String url = "https://www.kuaishou.com/short-video/" + video.id;
        String html = Net.getText(url, "https://www.kuaishou.com/", null);
        if (token != null) {
            token.check();
        }
        Page page = Parsers.parseKuaishouPage(html, video.id);
        if (!page.error.isEmpty() || page.items.isEmpty()) {
            throw new IOException(page.error.isEmpty()
                    ? "快手没有播放地址" : page.error);
        }
        VideoMeta found = page.items.get(0);
        video.urls.clear();
        video.urls.addAll(found.urls);
        if (Valid.blank(video.desc)) {
            video.desc = found.desc;
        }
        if (video.createTime == 0L) {
            video.createTime = found.createTime;
        }
        if (video.durationMs == 0) {
            video.durationMs = found.durationMs;
        }
        if (Valid.blank(video.author)) {
            video.author = found.author;
        }
    }
}

/** B站 DASH 高清需要把音视频两条流合成一个 MP4；仅音频模式直接抽音轨。 */
final class MediaTools {

    private MediaTools() {
    }

    /** Copy the audio track of a downloaded MP4 into an .m4a without re-encoding. */
    static boolean copyAudioTrack(java.io.File source, java.io.File target) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        android.media.MediaMuxer muxer = null;
        try {
            extractor.setDataSource(source.getAbsolutePath());
            int track = -1;
            android.media.MediaFormat format = null;
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                android.media.MediaFormat candidate = extractor.getTrackFormat(index);
                String mime = candidate.getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = index;
                    format = candidate;
                    break;
                }
            }
            if (track < 0 || format == null) {
                return false;
            }
            extractor.selectTrack(track);
            muxer = new android.media.MediaMuxer(target.getAbsolutePath(),
                    android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = muxer.addTrack(format);
            muxer.start();
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(512 * 1024);
            android.media.MediaCodec.BufferInfo info =
                    new android.media.MediaCodec.BufferInfo();
            while (true) {
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) {
                    break;
                }
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = extractor.getSampleFlags();
                muxer.writeSampleData(outTrack, buffer, info);
                if (!extractor.advance()) {
                    break;
                }
            }
            return true;
        } catch (Exception error) {
            return false;
        } finally {
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
            if (muxer != null) {
                try {
                    muxer.stop();
                } catch (Exception ignored) {
                }
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Merge a video-only and an audio-only MP4 into one file. */
    static boolean merge(java.io.File videoFile, java.io.File audioFile,
                         java.io.File target) {
        android.media.MediaExtractor videoIn = new android.media.MediaExtractor();
        android.media.MediaExtractor audioIn = new android.media.MediaExtractor();
        android.media.MediaMuxer muxer = null;
        try {
            videoIn.setDataSource(videoFile.getAbsolutePath());
            audioIn.setDataSource(audioFile.getAbsolutePath());
            muxer = new android.media.MediaMuxer(target.getAbsolutePath(),
                    android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int videoTrack = select(videoIn, "video/");
            int audioTrack = select(audioIn, "audio/");
            if (videoTrack < 0 || audioTrack < 0) {
                return false;
            }
            videoIn.selectTrack(videoTrack);
            audioIn.selectTrack(audioTrack);
            android.media.MediaFormat videoFormat = videoIn.getTrackFormat(videoTrack);
            android.media.MediaFormat audioFormat = audioIn.getTrackFormat(audioTrack);
            int outVideo = muxer.addTrack(videoFormat);
            int outAudio = muxer.addTrack(audioFormat);
            muxer.start();
            pump(videoIn, muxer, outVideo);
            pump(audioIn, muxer, outAudio);
            return true;
        } catch (Exception error) {
            return false;
        } finally {
            try {
                videoIn.release();
            } catch (Exception ignored) {
            }
            try {
                audioIn.release();
            } catch (Exception ignored) {
            }
            if (muxer != null) {
                try {
                    muxer.stop();
                } catch (Exception ignored) {
                }
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static int select(android.media.MediaExtractor extractor, String prefix) {
        for (int index = 0; index < extractor.getTrackCount(); index++) {
            android.media.MediaFormat format = extractor.getTrackFormat(index);
            String mime = format.getString(android.media.MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) {
                return index;
            }
        }
        return -1;
    }

    private static void pump(android.media.MediaExtractor extractor,
                             android.media.MediaMuxer muxer, int track) {
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(512 * 1024);
        android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
        while (true) {
            int size = extractor.readSampleData(buffer, 0);
            if (size < 0) {
                break;
            }
            info.offset = 0;
            info.size = size;
            info.presentationTimeUs = extractor.getSampleTime();
            info.flags = extractor.getSampleFlags();
            muxer.writeSampleData(track, buffer, info);
            if (!extractor.advance()) {
                break;
            }
        }
    }
}