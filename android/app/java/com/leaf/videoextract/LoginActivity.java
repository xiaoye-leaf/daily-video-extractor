package com.leaf.videoextract;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visible WebView so the user can log in once; cookies are shared after that. */
public final class LoginActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeKit.wrap(base));
    }

    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        TextView tip = new TextView(this);
        tip.setText("登录后按返回键回到提取器（Cookie 会保存在本机）");
        tip.setTextColor(getColor(R.color.muted));
        tip.setTextSize(12f);
        tip.setGravity(Gravity.CENTER_VERTICAL);
        int padding = (int) (12 * getResources().getDisplayMetrics().density);
        tip.setPadding(padding, padding, padding, padding);
        root.addView(tip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        web = new WebView(this);
        Capture.prepare(web);
        web.setWebViewClient(new WebViewClient());
        String url = getIntent().getStringExtra("url");
        if (url == null || url.isEmpty()) {
            url = "https://www.douyin.com/";
        }
        web.loadUrl(url);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(web, params);
        setContentView(root);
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
        try {
            if (web != null) {
                web.loadUrl("about:blank");
                web.destroy();
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}