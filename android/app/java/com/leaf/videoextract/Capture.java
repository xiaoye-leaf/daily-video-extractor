package com.leaf.videoextract;

import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 抖音抓取：让 WebView 打开页面，页面自己发出带签名的接口请求，
 * 我们拦下这些 URL 再用同一份 Cookie 重新取一遍 JSON。
 */
final class Capture {

    interface Log {
        void log(String message);
    }

    interface Listener {
        void onLog(String message);

        void onItems(List<VideoMeta> items, int total);

        void onDone(List<VideoMeta> items);

        void onError(String message);
    }

    private static final long SCROLL_INTERVAL = 1300L;
    private static final long IDLE_DONE = 2000L;
    private static final long STALL_LIMIT = 12000L;
    private static final long TOTAL_TIMEOUT = 180000L;

    private final WebView web;
    private final Listener listener;
    private final boolean detailMode;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Set<String> requested = new HashSet<String>();
    private final List<VideoMeta> items = new ArrayList<VideoMeta>();
    private final Set<String> keys = new HashSet<String>();

    private volatile boolean finished = false;
    private long startedAt = 0L;
    private long lastNewAt = 0L;
    private boolean hasMore = true;
    private int requestedCount = 0;

    Capture(WebView web, boolean detailMode, Listener listener) {
        this.web = web;
        this.detailMode = detailMode;
        this.listener = listener;
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    static void prepare(WebView view) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(Net.UA_PC);
        settings.setMediaPlaybackRequiresUserGesture(true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            cookies.setAcceptThirdPartyCookies(view, true);
        }
    }

    void start(String url) {
        startedAt = System.currentTimeMillis();
        lastNewAt = startedAt;
        prepare(web);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                try {
                    return capture(request);
                } catch (Exception ignored) {
                    return null;
                }
            }

            @Override
            public void onPageFinished(WebView view, String pageUrl) {
                log("页面已加载，开始读取数据…");
            }
        });
        web.loadUrl(url);
        handler.postDelayed(scroller, SCROLL_INTERVAL);
    }

    void stop() {
        finished = true;
        handler.removeCallbacksAndMessages(null);
        pool.shutdownNow();
    }

    private boolean looksInteresting(String url) {
        if (detailMode) {
            return url.contains("/aweme/v1/web/aweme/detail/");
        }
        return url.contains("/aweme/v1/web/aweme/post")
                || url.contains("/aweme/v1/web/aweme/daily")
                || url.contains("/aweme/v1/web/aweme/favorite");
    }

    /** 在拦截点直接取响应体：用页面自己的请求头 + 同一份 Cookie，拿到后原样回给页面。 */
    private android.webkit.WebResourceResponse capture(WebResourceRequest request) {
        if (finished || request == null || request.getUrl() == null) {
            return null;
        }
        String url = request.getUrl().toString();
        if (!looksInteresting(url)) {
            return null;
        }
        synchronized (requested) {
            if (!requested.add(url)) {
                return null;
            }
            requestedCount++;
        }
        listener.onLog("拦截到接口：" + (url.length() > 90
                ? url.substring(0, 90) + "…" : url));
        try {
            java.net.HttpURLConnection conn = Net.openWithHeaders(
                    url, request.getRequestHeaders());
            int code = conn.getResponseCode();
            if (code != 200) {
                listener.onLog("接口返回 HTTP " + code);
                return null;
            }
            java.io.InputStream input = conn.getInputStream();
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int read;
            while ((read = input.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            input.close();
            final byte[] raw = buffer.toByteArray();
            if (raw.length < 200) {
                listener.onLog("接口返回空数据（" + raw.length + " 字节）");
                return null;
            }
            final String body = new String(raw, "UTF-8");
            final Page page = detailMode
                    ? Parsers.parseDouyinDetail(body)
                    : Parsers.parseDouyinPost(body);
            if (!page.error.isEmpty()) {
                listener.onLog(page.error);
            } else {
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        merge(page);
                    }
                });
            }
            java.util.Map<String, String> headers =
                    new java.util.HashMap<String, String>();
            headers.put("Content-Type", "application/json; charset=utf-8");
            return new android.webkit.WebResourceResponse("application/json", "utf-8",
                    200, "OK", headers,
                    new java.io.ByteArrayInputStream(raw));
        } catch (Exception error) {
            listener.onLog("接口取回失败：" + error.getClass().getSimpleName());
            return null;
        }
    }
    private void merge(Page page) {
        int added = 0;
        synchronized (items) {
            for (VideoMeta video : page.items) {
                if (keys.add(video.key())) {
                    items.add(video);
                    added++;
                }
            }
            if (!detailMode) {
                hasMore = page.hasMore;
            } else {
                hasMore = false;
            }
        }
        if (added > 0) {
            lastNewAt = System.currentTimeMillis();
        }
        if (added > 0) {
            listener.onItems(new ArrayList<VideoMeta>(items), items.size());
        }
        if (detailMode && !items.isEmpty()) {
            complete();
            return;
        }
    }

    private final Runnable scroller = new Runnable() {
        @Override
        public void run() {
            if (finished) {
                return;
            }
            long now = System.currentTimeMillis();
            if (!hasMore && now - lastNewAt >= IDLE_DONE) {
                complete();
                return;
            }
            if (now - lastNewAt >= STALL_LIMIT) {
                complete();
                return;
            }
            if (now - startedAt >= TOTAL_TIMEOUT) {
                complete();
                return;
            }
            if (items.isEmpty() && now - startedAt >= 45000L) {
                fail("没有读到作品数据。请先点“登录”在抖音完成登录，然后再读取。");
                return;
            }
            web.evaluateJavascript(
                    "(function(){try{var h=document.body.scrollHeight;"
                            + "window.scrollTo(0,h);"
                            + "var w=document.querySelector('.video-list,.user-post,main,div');"
                            + "if(w){w.scrollTop=w.scrollHeight;}return h;}catch(e){return 0;}})()",
                    null);
            handler.postDelayed(this, SCROLL_INTERVAL);
        }
    };

    private void complete() {
        if (finished) {
            return;
        }
        finished = true;
        handler.removeCallbacksAndMessages(null);
        pool.shutdown();
        final List<VideoMeta> snapshot = new ArrayList<VideoMeta>(items);
        if (snapshot.isEmpty()) {
            fail("没有读到作品。请先登录抖音，或换一个链接重试。");
            return;
        }
        listener.onDone(snapshot);
    }

    private void fail(String message) {
        if (finished) {
            return;
        }
        finished = true;
        handler.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        listener.onError(message);
    }

    private void log(final String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                listener.onLog(message);
            }
        });
    }
}
