package com.leaf.videoextract;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;

/** Cookie 快照：CookieManager 落盘靠不住时，用这份手动恢复。 */
final class CookieJar {

    private static final String HOST_DOUYIN = "https://www.douyin.com";
    private static final String HOST_KUAISHOU = "https://www.kuaishou.com";
    private static final String HOST_BILIBILI = "https://www.bilibili.com";

    private static Context app;

    private CookieJar() {
    }

    static void init(Context context) {
        app = context.getApplicationContext();
    }

    private static SharedPreferences prefs() {
        return app.getSharedPreferences("video_extract", Context.MODE_PRIVATE);
    }

    static String hostOf(String platform) {
        if ("kuaishou".equals(platform)) {
            return HOST_KUAISHOU;
        }
        if ("bilibili".equals(platform)) {
            return HOST_BILIBILI;
        }
        return HOST_DOUYIN;
    }

    /** 把三个平台当前的 Cookie 各存一份。 */
    static void capture() {
        if (app == null) {
            return;
        }
        save("douyin", read(HOST_DOUYIN));
        save("kuaishou", read(HOST_KUAISHOU));
        save("bilibili", read(HOST_BILIBILI));
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
    }

    private static String read(String host) {
        try {
            String cookie = CookieManager.getInstance().getCookie(host);
            return cookie == null ? "" : cookie;
        } catch (Exception error) {
            return "";
        }
    }

    private static void save(String platform, String cookie) {
        if (cookie == null || cookie.isEmpty()) {
            return;
        }
        prefs().edit().putString("cookie_" + platform, cookie).apply();
    }

    static String load(String platform) {
        if (app == null) {
            return "";
        }
        return prefs().getString("cookie_" + platform, "");
    }

    /** CookieManager 里没有时，把快照写回去。 */
    static void restoreToWebView() {
        if (app == null) {
            return;
        }
        // 只在浏览器里确实没有 Cookie 时才回填，避免用旧快照盖掉刚登录的会话
        if (read(HOST_DOUYIN).isEmpty()) {
            seed(HOST_DOUYIN, load("douyin"));
        }
        if (read(HOST_KUAISHOU).isEmpty()) {
            seed(HOST_KUAISHOU, load("kuaishou"));
        }
        if (read(HOST_BILIBILI).isEmpty()) {
            seed(HOST_BILIBILI, load("bilibili"));
        }
    }

    private static void seed(String host, String cookie) {
        if (cookie == null || cookie.isEmpty()) {
            return;
        }
        try {
            CookieManager manager = CookieManager.getInstance();
            manager.setAcceptCookie(true);
            for (String part : cookie.split(";")) {
                String item = part.trim();
                if (item.isEmpty()) {
                    continue;
                }
                manager.setCookie(host, item + "; path=/");
            }
            manager.flush();
        } catch (Exception ignored) {
        }
    }

    /** 诊断：列出几个域下现有的 Cookie 名字。 */
    static String diagnose() {
        StringBuilder builder = new StringBuilder();
        builder.append("www.douyin: ").append(names("https://www.douyin.com"));
        builder.append(" | sso.douyin: ").append(names("https://sso.douyin.com"));
        builder.append(" | kuaishou: ").append(names("https://www.kuaishou.com"));
        builder.append(" | bilibili: ").append(names("https://www.bilibili.com"));
        return builder.toString();
    }

    private static String names(String host) {
        String cookie = read(host);
        if (cookie.isEmpty()) {
            return "空";
        }
        StringBuilder builder = new StringBuilder();
        for (String part : cookie.split(";")) {
            String item = part.trim();
            int eq = item.indexOf('=');
            String name = eq > 0 ? item.substring(0, eq) : item;
            if (name.isEmpty()) {
                continue;
            }
            builder.append(name).append(' ');
        }
        String text = builder.toString().trim();
        return text.isEmpty() ? "空" : text;
    }

    /** 短信登录可能把会话种在 sso.douyin.com，复制到 www.douyin.com。 */
    static void syncDouyinSession() {
        String sso = read("https://sso.douyin.com");
        if (sso.isEmpty()) {
            return;
        }
        String www = read(HOST_DOUYIN);
        if (www.contains("sessionid=")) {
            return;
        }
        seed(HOST_DOUYIN, sso);
    }
    /** 判定某平台是否已登录：先看 CookieManager，再看快照。 */
    static boolean loggedIn(String platform, String... markers) {
        String live = read(hostOf(platform));
        String saved = load(platform);
        for (String marker : markers) {
            if (live.contains(marker) || saved.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** 给 Net 用：Cookie 头优先取浏览器，空了就用快照。 */
    static String fallbackFor(String url) {
        if (url == null) {
            return "";
        }
        if (url.contains("kuaishou")) {
            return load("kuaishou");
        }
        if (url.contains("bilibili")) {
            return load("bilibili");
        }
        if (url.contains("douyin") || url.contains("amemv")) {
            return load("douyin");
        }
        return "";
    }
}
