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
import android.widget.TextView;

/** 应用内浏览器：浏览 GitHub 或其它网页。 */
public class WebActivity extends Activity {

    private WebView web;
    private EditText address;
    private ProgressBar bar;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ThemeKit.wrap(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(dp(10), dp(10), dp(10), 6);

        Button back = new Button(this);
        back.setText("返回");
        back.setTextSize(12f);
        back.setAllCaps(false);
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
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                0, dp(40), 1f);
        toolbar.addView(address, inputParams);

        Button go = new Button(this);
        go.setText("打开");
        go.setTextSize(12f);
        go.setAllCaps(false);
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
        root.addView(toolbar);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setUserAgentString(Net.UA_PC);
        CookieManager.getInstance().setAcceptCookie(true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap icon) {
                address.setText(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                address.setText(url);
                bar.setProgress(100);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                bar.setProgress(progress);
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

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}