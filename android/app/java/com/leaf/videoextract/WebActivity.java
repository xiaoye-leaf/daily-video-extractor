package com.leaf.videoextract;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/** 应用内浏览器。默认移动版 UA，页面更轻，滚动更顺。 */
public class WebActivity extends Activity {

    private WebView web;
    private EditText address;
    private ProgressBar bar;
    private Button mode;
    private boolean desktop = false;
    private boolean liteOn = false;
    private Button stop;
    private Button lite;
    private final android.os.Handler ui = new android.os.Handler();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ThemeKit.wrap(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(dp(8), dp(8), dp(8), 4);

        Button back = button("返回");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (web.canGoBack()) {
                    web.goBack();
                } else {
                    finish();
                }
            }
        });
        toolbar.addView(back);

        address = new EditText(this);
        address.setTextSize(12f);
        address.setSingleLine(true);
        address.setTextColor(getColor(R.color.text));
        toolbar.addView(address, new LinearLayout.LayoutParams(0, dp(40), 1f));

        Button go = button("打开");
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                String url = address.getText().toString().trim();
                if (!url.isEmpty()) {
                    if (!url.startsWith("http")) {
                        url = "https://" + url;
                    }
                    web.loadUrl(url);
                }
            }
        });
        toolbar.addView(go);

        stop = button("停止");
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                web.stopLoading();
                bar.setVisibility(View.GONE);
            }
        });
        lite = button("省流");
        lite.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                liteOn = !liteOn;
                lite.setText(liteOn ? "图文" : "省流");
                web.getSettings().setBlockNetworkImage(liteOn);
                web.reload();
            }
        });
        mode = button("电脑版");
        mode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                desktop = !desktop;
                mode.setText(desktop ? "手机版" : "电脑版");
                applyUserAgent();
                web.reload();
            }
        });
        root.addView(toolbar);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(dp(8), 0, dp(8), 4);
        tools.addView(stop);
        tools.addView(lite);
        tools.addView(mode);
        root.addView(tools);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        web = new WebView(this);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        settings.setLoadsImagesAutomatically(true);
        settings.setUseWideViewPort(false);
        settings.setLoadWithOverviewMode(false);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setRenderPriority(WebSettings.RenderPriority.HIGH);
        CookieManager.getInstance().setAcceptCookie(true);
        applyUserAgent();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap icon) {
                address.setText(url);
                bar.setVisibility(View.VISIBLE);
                bar.setProgress(0);
                ui.removeCallbacksAndMessages(null);
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        bar.setVisibility(View.GONE);
                    }
                }, 12000L);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                address.setText(url);
                bar.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, int code, String description, String url) {
                bar.setVisibility(View.GONE);
                android.widget.Toast.makeText(WebActivity.this,
                        "加载失败：" + description, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                bar.setProgress(progress);
                if (progress >= 100) {
                    bar.setVisibility(View.GONE);
                }
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        String url = getIntent() == null ? "" : getIntent().getStringExtra("url");
        if (url == null || url.isEmpty()) {
            url = "https://github.com";
        }
        web.loadUrl(url);
    }

    private void applyUserAgent() {
        web.getSettings().setUserAgentString(desktop ? Net.UA_PC : Net.UA_MOBILE);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.setWebChromeClient(null);
            web.setWebViewClient(null);
            web.destroy();
        }
        super.onDestroy();
    }

    private Button button(String label) {
        Button item = new Button(this);
        item.setText(label);
        item.setTextSize(12f);
        item.setAllCaps(false);
        return item;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}