package com.leaf.videoextract;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Concurrent downloader: resolve → download → optional audio/merge → publish. */
final class Downloader {

    interface Listener {
        void onStatus(VideoMeta video);

        void onLog(String message);

        void onCounts(int ok, int skipped, int failed, int finished, int total);

        void onFinished(int ok, int skipped, int failed, boolean cancelled);
    }

    private final Context context;
    private final Store store;
    private final Listener listener;
    private final boolean audioOnly;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final AtomicInteger okCount = new AtomicInteger();
    private final AtomicInteger skipCount = new AtomicInteger();
    private final AtomicInteger failCount = new AtomicInteger();
    private final AtomicInteger doneCount = new AtomicInteger();

    private volatile CancelToken token = new CancelToken();
    private volatile boolean running = false;
    private volatile int total = 0;

    Downloader(Context context, Store store, Listener listener, boolean audioOnly) {
        this.context = context.getApplicationContext();
        this.store = store;
        this.listener = listener;
        this.audioOnly = audioOnly;
    }

    boolean isRunning() {
        return running;
    }

    void cancel() {
        token.cancel();
    }

    void start(final List<VideoMeta> videos, int concurrency) {
        if (running || videos.isEmpty()) {
            return;
        }
        running = true;
        token = new CancelToken();
        total = videos.size();
        okCount.set(0);
        skipCount.set(0);
        failCount.set(0);
        doneCount.set(0);
        final List<VideoMeta> work = new ArrayList<VideoMeta>(videos);
        final ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(6, concurrency)));
        Thread dispatcher = new Thread(new Runnable() {
            @Override
            public void run() {
                for (final VideoMeta video : work) {
                    if (token.cancelled) {
                        break;
                    }
                    pool.submit(new Runnable() {
                        @Override
                        public void run() {
                            handle(video);
                        }
                    });
                }
                pool.shutdown();
                try {
                    pool.awaitTermination(12, TimeUnit.HOURS);
                } catch (InterruptedException ignored) {
                }
                final boolean cancelled = token.cancelled;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        running = false;
                        listener.onFinished(okCount.get(), skipCount.get(),
                                failCount.get(), cancelled);
                    }
                });
            }
        }, "dl-dispatch");
        dispatcher.setDaemon(true);
        dispatcher.start();
    }

    private void handle(VideoMeta video) {
        if (token.cancelled) {
            return;
        }
        String key = video.key();
        if (store.downloaded(key)) {
            setStatus(video, "已跳过");
            skipCount.incrementAndGet();
            tick();
            return;
        }
        try {
            setStatus(video, "解析中");
            Resolver.resolve(video, token);
            if (video.isImages()) {
                downloadImages(video);
            } else {
                downloadVideo(video);
            }
            okCount.incrementAndGet();
            store.markDownloaded(key, video.savedPath);
        } catch (CancelToken.CancelledException cancelled) {
            setStatus(video, "已取消");
        } catch (Exception error) {
            failCount.incrementAndGet();
            setStatus(video, "失败");
            log("失败 " + video.safeTitle() + "：" + describe(error));
        } finally {
            tick();
        }
    }

    private void downloadVideo(final VideoMeta video) throws IOException {
        final String referer = Platforms.referer(video.platform);
        final String userAgent = "douyin".equals(video.platform)
                ? Net.UA_MOBILE : Net.UA_PC;
        File dir = new File(Publisher.tempRoot(context), "tmp");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File master = new File(dir, video.fileName() + ".src.part");
        String lastError = "";
        boolean downloaded = false;
        for (String url : video.urls) {
            token.check();
            try {
                setStatus(video, "下载中 0%");
                Net.download(url, master, referer, null, userAgent, token, new Net.Progress() {
                    @Override
                    public void onProgress(long received, long totalBytes) {
                        video.received = received;
                        video.total = totalBytes;
                        setStatus(video, progressText(received, totalBytes));
                    }
                });
                downloaded = true;
                break;
            } catch (CancelToken.CancelledException cancelled) {
                throw cancelled;
            } catch (IOException error) {
                lastError = describe(error);
                Publisher.deleteQuietly(master);
            }
        }
        if (!downloaded || master.length() < 1024L) {
            Publisher.deleteQuietly(master);
            throw new IOException(lastError.isEmpty() ? "下载失败" : lastError);
        }
        File current = master;
        if (!Valid.blank(video.audioUrl)) {
            File audioPart = new File(dir, video.fileName() + ".audio.part");
            try {
                Net.download(video.audioUrl, audioPart, referer, null, userAgent,
                        token, null);
                File merged = new File(dir, video.fileName() + ".merged.part");
                if (MediaTools.merge(master, audioPart, merged)) {
                    current = merged;
                }
            } catch (IOException error) {
                log("音频轨下载失败，保留无声视频：" + describe(error));
            } finally {
                Publisher.deleteQuietly(audioPart);
            }
        }
        if (audioOnly) {
            File audioFile = new File(dir, video.fileName() + ".m4a");
            if (MediaTools.copyAudioTrack(current, audioFile)) {
                Publisher.Result result = Publisher.publish(
                        context, audioFile, video.fileName() + ".m4a",
                        Publisher.folderFor("audio", video.platform, video.author,
                                video.dateStr()), "audio");
                if (!result.error.isEmpty()) {
                    throw new IOException(result.error);
                }
                video.savedPath = result.location;
                setStatus(video, "已完成");
                Publisher.deleteQuietly(audioFile);
                Publisher.deleteQuietly(current);
                Publisher.deleteQuietly(master);
                return;
            }
            log("这条作品抽不出音轨，已保留视频：" + video.safeTitle());
        }
        Publisher.Result result = Publisher.publish(
                context, current, video.fileName() + ".mp4",
                Publisher.folderFor("video", video.platform, video.author,
                        video.dateStr()), "video");
        if (!result.error.isEmpty()) {
            throw new IOException(result.error);
        }
        video.savedPath = result.location;
        setStatus(video, "已完成");
        Publisher.deleteQuietly(current);
        if (current != master) {
            Publisher.deleteQuietly(master);
        }
    }

    private void downloadImages(VideoMeta video) throws IOException {
        File dir = new File(Publisher.tempRoot(context), "img");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String folder = Publisher.folderFor("image", video.platform, video.author,
                video.dateStr());
        int saved = 0;
        int index = 0;
        for (String url : video.images) {
            token.check();
            index++;
            String ext = extensionOf(url);
            File part = new File(dir, video.fileName() + "_" + index + ext);
            try {
                setStatus(video, "下载图片 " + index + "/" + video.images.size());
                String imageAgent = "douyin".equals(video.platform)
                        ? Net.UA_MOBILE : Net.UA_PC;
                Net.download(url, part, Platforms.referer(video.platform), null,
                        imageAgent, token, null);
                Publisher.Result result = Publisher.publish(
                        context, part, video.fileName() + "_" + index + ext,
                        folder, "image");
                if (result.error.isEmpty()) {
                    saved++;
                }
            } catch (IOException error) {
                log("图片下载失败：" + describe(error));
            } finally {
                Publisher.deleteQuietly(part);
            }
        }
        if (saved == 0) {
            throw new IOException("所有图片都下载失败");
        }
        video.savedPath = folder;
        video.total = saved;
        setStatus(video, "已完成(" + saved + "张)");
    }

    private static String extensionOf(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        int query = lower.indexOf('?');
        if (query > 0) {
            lower = lower.substring(0, query);
        }
        if (lower.endsWith(".png")) {
            return ".png";
        }
        if (lower.endsWith(".webp")) {
            return ".webp";
        }
        return ".jpg";
    }

    private static String progressText(long received, long totalBytes) {
        if (totalBytes > 0) {
            int percent = (int) Math.min(100L, received * 100L / totalBytes);
            return "下载中 " + percent + "%";
        }
        return String.format(Locale.CHINA, "下载中 %.1fMB", received / 1048576.0);
    }

    private static String describe(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty()
                ? error.getClass().getSimpleName() : message;
    }

    private void setStatus(final VideoMeta video, final String status) {
        video.status = status;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener.onStatus(video);
        } else {
            main.post(new Runnable() {
                @Override
                public void run() {
                    listener.onStatus(video);
                }
            });
        }
    }

    private void log(final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onLog(message);
            }
        });
    }

    private void tick() {
        final int finished = doneCount.incrementAndGet();
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onCounts(okCount.get(), skipCount.get(), failCount.get(),
                        finished, total);
            }
        });
    }
}
