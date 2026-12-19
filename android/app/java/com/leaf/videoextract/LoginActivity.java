package com.leaf.videoextract;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 登录页：三个平台的入口 + 可缩放/可滚动的网页。 */
public final class LoginActivity extends Activity {

    private static final String[] TABS = {"抖音", "快手", "B站"};
    private static final String[] URLS = {
            "https://sso.douyin.com/",
            "https://passport.kuaishou.com/pc/account/login/",
            "https://passport.bilibili.com/login",
    };

    private WebView web;
    private Button[] tabButtons = new Button[3];
    private TextView stateView;
    private final android.os.Handler handler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable stateTick = new Runnable() {
        @Override
        public void run() {
            refreshState();
            handler.postDelayed(this, 1500L);
        }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeKit.wrap(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CookieJar.init(this);
        CookieJar.restoreToWebView();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));

        Button close = ghost("返回");
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
        bar.addView(close, new LinearLayout.LayoutParams(dp(56), dp(32)));

        for (int index = 0; index < TABS.length; index++) {
            final int position = index;
            final Button tab = ghost(TABS[index]);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    load(position);
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, dp(32), 1f);
            params.leftMargin = dp(6);
            tabButtons[index] = tab;
            bar.addView(tab, params);
        }

        Button refresh = ghost("刷新");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (web != null) {
                    web.reload();
                }
            }
        });
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(
                dp(56), dp(32));
        refreshParams.leftMargin = dp(6);
        bar.addView(refresh, refreshParams);

        final Button agent = ghost("手机版");
        agent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (web == null) {
                    return;
                }
                boolean mobile = !"手机版".equals(agent.getText());
                agent.setText(mobile ? "手机版" : "桌面版");
                web.getSettings().setUserAgentString(
                        mobile ? Net.UA_MOBILE : Net.UA_PC);
                web.reload();
            }
        });
        LinearLayout.LayoutParams agentParams = new LinearLayout.LayoutParams(
                dp(64), dp(32));
        agentParams.leftMargin = dp(6);
        bar.addView(agent, agentParams);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tip = new TextView(this);
        tip.setText("这里显示的是扫码登录页：用手机 App 扫二维码即可。"
                + "登录成功后按「返回」回到提取器，Cookie 保存在本机。");
        tip.setTextColor(getColor(R.color.muted));
        tip.setTextSize(11.5f);
        tip.setPadding(dp(12), 0, dp(12), dp(8));
        root.addView(tip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        stateView = new TextView(this);
        stateView.setTextColor(getColor(R.color.accent_text));
        stateView.setTextSize(11.5f);
        stateView.setPadding(dp(12), 0, dp(12), dp(8));
        root.addView(stateView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        web = new WebView(this);
        Capture.prepare(web);
        WebSettings settings = web.getSettings();
        settings.setUserAgentString(Net.UA_PC);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(110);
        settings.setTextZoom(100);
        web.setInitialScale(0);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                flushCookies();
                refreshState();
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        String wanted = getIntent().getStringExtra("url");
        int start = 0;
        if (wanted != null && wanted.contains("kuaishou")) {
            start = 1;
        } else if (wanted != null && wanted.contains("bilibili")) {
            start = 2;
        }
        load(start);
    }

    private void load(int index) {
        for (int position = 0; position < tabButtons.length; position++) {
            Button tab = tabButtons[position];
            if (tab == null) {
                continue;
            }
            boolean active = position == index;
            tab.setTextColor(getColor(active ? R.color.white : R.color.accent_text));
            tab.setBackgroundResource(active
                    ? R.drawable.btn_primary : R.drawable.btn_ghost);
            tab.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (web != null) {
            web.loadUrl(URLS[index]);
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Button ghost(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(11.5f);
        button.setTextColor(getColor(R.color.accent_text));
        button.setBackgroundResource(R.drawable.btn_ghost);
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        return button;
    }

    private void flushCookies() {
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        CookieJar.capture();
    }

    private boolean hasCookie(String host, String marker) {
        try {
            String cookie = CookieManager.getInstance().getCookie(host);
            return cookie != null && cookie.contains(marker);
        } catch (Exception error) {
            return false;
        }
    }

    private void refreshState() {
        if (stateView == null) {
            return;
        }
        String douyin = CookieJar.loggedIn("douyin", "sessionid", "sessionid_ss")
                ? "抖音 已登录" : "抖音 未登录";
        String kuaishou = CookieJar.loggedIn("kuaishou",
                "kuaishou.server.web_st", "kuaishou.server.web_ph", "userId", "passToken")
                ? "快手 已登录" : "快手 未登录";
        String bilibili = CookieJar.loggedIn("bilibili", "SESSDATA")
                ? "B站 已登录" : "B站 未登录";
        stateView.setText(douyin + "  ·  " + kuaishou + "  ·  " + bilibili);
    }

    @Override
    protected void onPause() {
        super.onPause();
        flushCookies();
        handler.removeCallbacks(stateTick);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshState();
        handler.postDelayed(stateTick, 1500L);
    }
    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        flushCookies();
        try {
            if (web != null) {
                web.loadUrl("about:blank");
                web.stopLoading();
                web.destroy();
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
