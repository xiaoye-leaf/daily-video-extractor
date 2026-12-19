package com.leaf.videoextract;

import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/** Thin HTTP layer: WebView cookies, referers, resume capable downloads. */
public final class Net {

    public static final String UA_PC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    public static final String UA_MOBILE =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
                    + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.6 "
                    + "Mobile/15E148 Safari/604.1";

    public interface Progress {
        void onProgress(long received, long total);
    }

    private Net() {
    }

    /** Cookies the WebView already collected for this host. */
    public static String cookieFor(String url) {
        try {
            CookieManager manager = CookieManager.getInstance();
            String cookie = manager.getCookie(url);
            if (cookie != null && !cookie.isEmpty()) {
                return cookie;
            }
            return CookieJar.fallbackFor(url);
        } catch (Throwable error) {
            return CookieJar.fallbackFor(url);
        }
    }

    public static String cookieForPlatform(String platform) {
        if ("bilibili".equals(platform)) {
            return cookieFor("https://www.bilibili.com/");
        }
        if ("kuaishou".equals(platform)) {
            return cookieFor("https://www.kuaishou.com/");
        }
        return cookieFor("https://www.douyin.com/");
    }

    public static HttpURLConnection open(String url, String referer, String cookie,
                                         String userAgent, String range) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent",
                userAgent == null || userAgent.isEmpty() ? UA_PC : userAgent);
        conn.setRequestProperty("Accept", "*/*");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null && !referer.isEmpty()) {
            conn.setRequestProperty("Referer", referer);
        }
        String cookieText = cookie;
        if (cookieText == null || cookieText.isEmpty()) {
            cookieText = cookieFor(url);
        }
        if (cookieText != null && !cookieText.isEmpty()) {
            conn.setRequestProperty("Cookie", cookieText);
        }
        if (range != null) {
            conn.setRequestProperty("Range", range);
        }
        conn.setInstanceFollowRedirects(true);
        return conn;
    }

    private static InputStream body(HttpURLConnection conn) throws IOException {
        int code = conn.getResponseCode();
        InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (stream == null) {
            throw new IOException("HTTP " + code);
        }
        String encoding = conn.getContentEncoding();
        if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")) {
            stream = new GZIPInputStream(stream);
        }
        return stream;
    }

    /** 用页面自己的请求头去取一次响应（Cookie 从 CookieManager 补）。 */
    static java.net.HttpURLConnection openWithHeaders(String url,
                                                     java.util.Map<String, String> headers)
            throws java.io.IOException {
        java.net.HttpURLConnection conn =
                (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA_PC);
        if (headers != null) {
            for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey();
                if (key == null) {
                    continue;
                }
                String lower = key.toLowerCase(java.util.Locale.US);
                if (lower.equals("accept-encoding") || lower.equals("host")
                        || lower.equals("connection") || lower.equals("content-length")) {
                    continue;
                }
                try {
                    conn.setRequestProperty(key, entry.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        String cookie = cookieFor(url);
        if (cookie != null && !cookie.isEmpty()) {
            conn.setRequestProperty("Cookie", cookie);
        }
        return conn;
    }
    public static String getText(String url, String referer, String cookie)
            throws IOException {
        return getText(url, referer, cookie, null);
    }

    public static String getText(String url, String referer, String cookie,
                                 String userAgent) throws IOException {
        HttpURLConnection conn = open(url, referer, cookie, userAgent, null);
        try {
            InputStream stream = body(conn);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int read;
            while ((read = stream.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            stream.close();
            return new String(buffer.toByteArray(), "UTF-8");
        } finally {
            conn.disconnect();
        }
    }

    /** Follow redirects and return the final URL (b23.tv, v.douyin.com ...). */
    public static String redirectTo(String url, String referer) {
        HttpURLConnection conn = null;
        try {
            conn = open(url, referer, null, null, null);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            return conn.getURL() == null ? url : conn.getURL().toString();
        } catch (IOException error) {
            return url;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Stream a URL into a file, resuming when the server honours Range.
     */
    public static long download(String url, File target, String referer, String cookie,
                                CancelToken token, Progress callback) throws IOException {
        return download(url, target, referer, cookie, null, token, callback);
    }

    public static long download(String url, File target, String referer, String cookie,
                                String userAgent, CancelToken token, Progress callback)
            throws IOException {
        long existing = target.exists() ? target.length() : 0L;
        HttpURLConnection conn = open(url, referer, cookie, userAgent,
                existing > 0L ? ("bytes=" + existing + "-") : null);
        try {
            int code = conn.getResponseCode();
            if (code == 416) {
                return existing;
            }
            if (existing > 0L && code != 206) {
                existing = 0L;
            }
            long length = conn.getContentLength();
            long total = length > 0 ? existing + length : 0L;
            InputStream stream = body(conn);
            RandomAccessFile file = new RandomAccessFile(target, "rw");
            try {
                file.seek(existing);
                long written = existing;
                long lastTick = 0L;
                byte[] chunk = new byte[128 * 1024];
                int read;
                boolean first = existing == 0L;
                while ((read = stream.read(chunk)) > 0) {
                    if (token != null) {
                        token.check();
                    }
                    if (first) {
                        first = false;
                        String head = new String(chunk, 0, Math.min(read, 64), "UTF-8")
                                .trim().toLowerCase(Locale.ROOT);
                        if (head.startsWith("<!doctype") || head.startsWith("<html")) {
                            throw new IOException("服务器返回了网页而不是视频");
                        }
                    }
                    file.write(chunk, 0, read);
                    written += read;
                    long now = System.currentTimeMillis();
                    if (callback != null && (now - lastTick > 150L
                            || (total > 0L && written >= total))) {
                        lastTick = now;
                        callback.onProgress(written, total);
                    }
                }
                return written;
            } finally {
                try {
                    file.close();
                } catch (IOException ignored) {
                }
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
        } finally {
            conn.disconnect();
        }
    }

    public static void writeFile(File target, byte[] data) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        FileOutputStream out = new FileOutputStream(target);
        try {
            out.write(data);
            out.flush();
        } finally {
            out.close();
        }
    }
}
