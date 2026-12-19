package com.leaf.videoextract;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Single screen app: read a profile or a batch of links, then download. */
public final class MainActivity extends Activity
        implements Downloader.Listener, Capture.Listener {

    private static final Pattern SEC_UID =
            Pattern.compile("MS4wLjAB[A-Za-z0-9_\\-]{12,}");
    private static final Pattern AWEME_ID =
            Pattern.compile("(?:/video/|/note/|modal_id=|aweme_id=)(\\d{10,25})");
    private static final Pattern KS_ID =
            Pattern.compile("/(?:short-video|fw/photo)/([A-Za-z0-9_\\-]{6,40})");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<VideoMeta> all = new ArrayList<VideoMeta>();
    private final List<VideoMeta> visible = new ArrayList<VideoMeta>();

    private Store store;
    private VideoAdapter adapter;

    private EditText inputUrl;
    private EditText inputSearch;
    private Spinner spinnerPlatform;
    private Spinner spinnerDate;
    private Button buttonRead;
    private Button buttonDownload;
    private Button buttonCancel;
    private Button buttonLogin;
    private Button buttonUpdate;

    private LinearLayout resultCard;
    private LinearLayout listBox;
    private FrameLayout previewBox;
    private ImageView previewImage;
    private TextView previewHint;
    private File previewFile;
    private volatile boolean previewReady;
    private Bitmap coverBitmap;
    private LinearLayout imageGrid;
    private final java.util.Map<String, Boolean> imagePicks =
            new java.util.HashMap<String, Boolean>();
    private ImageView coverView;
    private TextView resultTitle;
    private TextView resultStatus;
    private TextView coverHint;
    private TextureView textureView;
    private android.media.MediaPlayer player;
    private VideoMeta current;
    private HistoryStore historyStore;
    private Button buttonTheme;
    private CheckBox checkAudio;
    private CheckBox checkOnlyNew;
    private ProgressBar progress;
    private TextView textStatus;
    private TextView textCounts;
    private TextView textLog;
    private WebView web;

    private Downloader downloader;
    private Capture capture;
    private CancelToken readToken;
    private boolean reading = false;
    private final List<String> pendingDouyin = new ArrayList<String>();
    private int pendingIndex = 0;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeKit.wrap(base));
    }

    /** 从抖音/快手/B站「分享 → 其他应用」进来时，直接解析。 */
    private void handleShareIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) {
            return;
        }
        final String share = text.trim();
        if (share.isEmpty()) {
            return;
        }
        inputUrl.setText(share);
        inputUrl.setSelection(inputUrl.getText().length());
        log("收到分享：" + shorten(share));
        autoExpandAndParse();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }
    private void cycleTheme() {
        int next = (store.themeMode() + 1) % 3;
        store.setThemeMode(next);
        recreate();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // 主题在 attachBaseContext 里已经按设置覆写过 uiMode
        store = new Store(this);
        historyStore = new HistoryStore(this);
        CookieJar.init(this);
        CookieJar.restoreToWebView();
        buildUi();
        String last = store.lastUrl();
        if (!last.isEmpty()) {
            inputUrl.setText(last);
        }
        checkAudio.setChecked(store.audioOnly());
        askPermissions();
        log("应用已启动 v" + Updater.localVersionName(this) + "。");
        handleShareIntent(getIntent());
        autoCheckUpdate();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWidthTop(int top) {
        LinearLayout.LayoutParams params = matchWidth();
        params.topMargin = dp(top);
        return params;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundResource(R.drawable.bg_gradient);

        column.addView(buildHeader(), matchWidth());
        View accent = new View(this);
        accent.setBackgroundColor(getColor(R.color.border));
        column.addView(accent, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(12), dp(14), dp(26));
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.addView(buildInputCard(), matchWidth());
        body.addView(buildHistoryRow(), matchWidthTop(10));
        body.addView(buildResultCard(), matchWidthTop(10));
        body.addView(buildStatusRow(), matchWidthTop(10));
        body.addView(buildListSection(), matchWidthTop(12));

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(listBox, matchWidthTop(2));

        textLog = new TextView(this);
        textLog.setTextColor(getColor(R.color.faint));
        textLog.setTextSize(10.5f);
        textLog.setMaxLines(4);
        textLog.setPadding(0, dp(10), 0, 0);
        body.addView(textLog, matchWidth());

        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        web = new WebView(this);
        Capture.prepare(web);
        web.setAlpha(0.01f);
        FrameLayout.LayoutParams webParams =
                new FrameLayout.LayoutParams(dp(2), dp(2));
        webParams.gravity = Gravity.BOTTOM | Gravity.END;
        root.addView(web, webParams);

        adapter = new VideoAdapter(this, listBox);
        setContentView(root);
    }
    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        buttonTheme = ghostButton(ThemeKit.label(store.themeMode()));
        buttonTheme.setTextSize(11.5f);
        buttonTheme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                cycleTheme();
            }
        });
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(getColor(R.color.header));
        header.setPadding(dp(16), dp(10), dp(10), dp(10));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("视频提取器");
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView sub = new TextView(this);
        sub.setText("抖音 · B站");
        sub.setTextColor(getColor(R.color.header_sub));
        sub.setTextSize(10.5f);
        titles.addView(title);
        titles.addView(sub);
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        buttonUpdate = ghostButton("更新");
        buttonUpdate.setTextSize(11.5f);
        buttonUpdate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                checkForUpdate(true);
            }
        });
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        updateParams.rightMargin = dp(6);
        header.addView(buttonUpdate, updateParams);
        LinearLayout.LayoutParams themeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        themeParams.rightMargin = dp(6);
        header.addView(buttonTheme, themeParams);

        buttonLogin = ghostButton("GitHub");
        buttonLogin.setTextSize(11.5f);
        buttonLogin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startActivity(new Intent(MainActivity.this, GitHubActivity.class));
            }
        });
        header.addView(buttonLogin, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        return header;
    }

    private View buildInputCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card_soft);
        card.setPadding(dp(14), dp(14), dp(14), dp(18));
        card.setElevation(dp(2));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        FrameLayout box = new FrameLayout(this);
        box.setBackgroundResource(R.drawable.input_bg);

        inputUrl = new EditText(this);
        inputUrl.setHint(R.string.hint_url);
        inputUrl.setTextSize(14f);
        inputUrl.setTextColor(getColor(R.color.text));
        inputUrl.setHintTextColor(getColor(R.color.faint));
        inputUrl.setBackground(null);
        inputUrl.setPadding(dp(12), dp(12), dp(12), dp(38));
        inputUrl.setMinLines(3);
        inputUrl.setMaxLines(5);
        inputUrl.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        box.addView(inputUrl, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView paste = new TextView(this);
        paste.setText("粘贴");
        paste.setTextColor(getColor(R.color.accent_text));
        paste.setTextSize(12f);
        paste.setTypeface(Typeface.DEFAULT_BOLD);
        paste.setBackgroundResource(R.drawable.pill_soft);
        paste.setPadding(dp(14), dp(5), dp(14), dp(5));
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                pasteFromClipboard();
            }
        });
        FrameLayout.LayoutParams pasteParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pasteParams.gravity = Gravity.BOTTOM | Gravity.END;
        pasteParams.setMargins(0, 0, dp(6), dp(8));
        box.addView(paste, pasteParams);
        card.addView(box, matchWidth());

        TextView tip = new TextView(this);
        tip.setText("可整段粘贴分享口令；支持抖音、B站链接");
        tip.setTextColor(getColor(R.color.faint));
        tip.setTextSize(10.5f);
        card.addView(tip, matchWidthTop(6));

        LinearLayout pickers = new LinearLayout(this);
        pickers.setOrientation(LinearLayout.HORIZONTAL);
        spinnerPlatform = new Spinner(this);
        spinnerPlatform.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"自动识别", "抖音", "快手", "B站"}));
        spinnerDate = new Spinner(this);
        spinnerDate.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"全部日期", "今天", "昨天", "近 7 天"}));
        pickers.addView(spinnerPlatform, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pickers.addView(spinnerDate, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(pickers, matchWidthTop(6));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        buttonRead = primaryButton("去水印");
        actions.setClipChildren(false);
        actions.setClipToPadding(false);
        buttonRead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onRead();
            }
        });
        Button clear = ghostButton("清空");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                inputUrl.setText("");
                all.clear();
                refreshVisible();
                setStatus("就绪");
            }
        });
        actions.addView(buttonRead, new LinearLayout.LayoutParams(0, dp(46), 1f));
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(
                dp(76), dp(46));
        clearParams.leftMargin = dp(8);
        actions.addView(clear, clearParams);
        card.addView(actions, matchWidthTop(10));

        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.HORIZONTAL);
        checkAudio = new CheckBox(this);
        checkAudio.setText("仅音频 (m4a)");
        checkAudio.setTextSize(12f);
        checkAudio.setTextColor(getColor(R.color.text));
        checkOnlyNew = new CheckBox(this);
        checkOnlyNew.setText("只看未下载");
        checkOnlyNew.setTextSize(12f);
        checkOnlyNew.setTextColor(getColor(R.color.text));
        checkOnlyNew.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton button,
                                                 boolean checked) {
                        refreshVisible();
                    }
                });
        options.addView(checkAudio, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        options.addView(checkOnlyNew, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(options, matchWidthTop(2));
        return card;
    }

    private View buildStatusRow() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        progress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(
                android.content.res.ColorStateList.valueOf(getColor(R.color.accent)));
        column.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        textStatus = new TextView(this);
        textStatus.setText("就绪");
        textStatus.setTextColor(getColor(R.color.muted));
        textStatus.setTextSize(10.5f);
        textStatus.setMaxLines(1);
        textStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.addView(textStatus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCounts = new TextView(this);
        textCounts.setTextColor(getColor(R.color.accent_text));
        textCounts.setTextSize(10.5f);
        textCounts.setTypeface(Typeface.DEFAULT_BOLD);
        textCounts.setPadding(dp(8), 0, 0, 0);
        line.addView(textCounts);
        column.addView(line, matchWidthTop(6));
        return column;
    }

    private View buildListSection() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        TextView title = new TextView(this);
        title.setText("解析记录");
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(13f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        buttonDownload = primaryButton("下载选中");
        buttonDownload.setEnabled(false);
        buttonDownload.setTextSize(12f);
        buttonDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onDownload();
            }
        });
        head.addView(buttonDownload, new LinearLayout.LayoutParams(dp(104), dp(36)));
        column.addView(head, matchWidth());

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        inputSearch = new EditText(this);
        inputSearch.setHint(R.string.hint_search);
        inputSearch.setTextSize(12f);
        inputSearch.setSingleLine(true);
        inputSearch.setTextColor(getColor(R.color.text));
        inputSearch.setHintTextColor(getColor(R.color.faint));
        inputSearch.setBackgroundResource(R.drawable.input_bg);
        inputSearch.setPadding(dp(10), dp(6), dp(10), dp(6));
        inputSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                refreshVisible();
            }
        });
        tools.addView(inputSearch, new LinearLayout.LayoutParams(0, dp(34), 1f));
        Button retry = smallButton("重试失败");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                retryFailed();
            }
        });
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
                dp(78), dp(34));
        retryParams.leftMargin = dp(6);
        tools.addView(retry, retryParams);
        buttonCancel = smallButton("取消");
        buttonCancel.setEnabled(false);
        buttonCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onCancel();
            }
        });
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                dp(58), dp(34));
        cancelParams.leftMargin = dp(6);
        tools.addView(buttonCancel, cancelParams);
        column.addView(tools, matchWidthTop(8));

        Button selectAll = smallButton("全选");
        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                for (VideoMeta video : visible) {
                    video.selected = true;
                }
                adapter.notifyDataSetChanged();
            }
        });
        Button clearSel = smallButton("取消选择");
        clearSel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                for (VideoMeta video : all) {
                    video.selected = false;
                }
                adapter.notifyDataSetChanged();
            }
        });
        LinearLayout selection = new LinearLayout(this);
        selection.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams allParams = new LinearLayout.LayoutParams(0, dp(30), 1f);
        allParams.rightMargin = dp(6);
        selection.addView(selectAll, allParams);
        selection.addView(clearSel, new LinearLayout.LayoutParams(0, dp(30), 1f));
        column.addView(selection, matchWidthTop(6));
        return column;
    }
    private Button primaryButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(getColorStateList(R.color.primary_text));
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackgroundResource(R.drawable.btn_primary);
        button.setPadding(0, 0, 0, 0);
        button.setStateListAnimator(null);
        button.setElevation(dp(2));
        return button;
    }

    private Button ghostButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(12f);
        button.setTextColor(getColor(R.color.accent_text));
        button.setBackgroundResource(R.drawable.btn_ghost);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setAllCaps(false);
        return button;
    }

    private Button smallButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(11.5f);
        button.setTextColor(getColor(R.color.accent_text));
        button.setBackgroundResource(R.drawable.btn_ghost);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setStateListAnimator(null);
        return button;
    }

    private void askPermissions() {
        List<String> wanted = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        if (!wanted.isEmpty()) {
            requestPermissions(wanted.toArray(new String[0]), 7);
        }
    }

    private void openLogin() {
        String platform = chosenPlatform(inputUrl.getText().toString());
        String url = Platforms.referer(platform);
        Intent intent = new Intent(this, LoginActivity.class);
        intent.putExtra("url", url);
        startActivity(intent);
    }

    private String chosenPlatform(String raw) {
        int index = spinnerPlatform.getSelectedItemPosition();
        if (index == 1) {
            return "douyin";
        }
        if (index == 2) {
            return "kuaishou";
        }
        if (index == 3) {
            return "bilibili";
        }
        return Platforms.detect(raw);
    }

    private boolean isAuthorLink(String raw, String platform) {
        if ("bilibili".equals(platform)) {
            return raw.contains("space.bilibili.com")
                    || raw.matches("^\\s*\\d{3,}\\s*$");
        }
        if ("douyin".equals(platform)) {
            return raw.contains("/user/") || raw.contains("sec_uid");
        }
        if ("kuaishou".equals(platform)) {
            return raw.contains("/profile/");
        }
        return false;
    }

    private long floorDay() {
        int index = spinnerDate.getSelectedItemPosition();
        if (index == 0) {
            return 0L;
        }
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("GMT+8"));
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        if (index == 2) {
            calendar.add(Calendar.DAY_OF_YEAR, -1);
        } else if (index == 3) {
            calendar.add(Calendar.DAY_OF_YEAR, -6);
        }
        return calendar.getTimeInMillis();
    }

    private void onRead() {
        if (reading) {
            toast("正在读取，请稍候");
            return;
        }
        String raw = inputUrl.getText().toString().trim();
        if (raw.isEmpty()) {
            toast("请先粘贴主页或视频链接");
            return;
        }
        final String platform = chosenPlatform(raw);
        if (platform.isEmpty()) {
            toast("无法识别平台，请在上方手动选择");
            return;
        }
        store.setLastUrl(raw);
        store.setAudioOnly(checkAudio.isChecked());
        if (!isAuthorLink(raw, platform)) {
            log("开始解析 " + Platforms.label(platform) + " 单条链接");
            resolveSingle(raw);
            return;
        }
        reading = true;
        readToken = new CancelToken();
        setReading(true);
        all.clear();
        visible.clear();
        adapter.setItems(visible);
        textCounts.setText("");
        progress.setProgress(0);
        setStatus("正在读取…");
        log("开始读取 " + Platforms.label(platform) + " 主页");
        startAuthor(raw, platform);
    }

    private void startAuthor(final String raw, final String platform) {
        if ("bilibili".equals(platform)) {
            final String mid = BiliApi.midFromUrl(raw);
            if (mid.isEmpty()) {
                finishWithError("没有解析出 B站 UID，请复制 space.bilibili.com/数字 的链接");
                return;
            }
            final long floor = floorDay();
            final CancelToken token = readToken;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final List<VideoMeta> list = BiliApi.allVideos(mid, floor, 60,
                                token, new Capture.Log() {
                                    @Override
                                    public void log(final String message) {
                                        ui.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                log(message);
                                                setStatus(message);
                                            }
                                        });
                                    }
                                });
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                finishRead(list);
                            }
                        });
                    } catch (final Exception error) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                finishWithError(error.getMessage() == null
                                        ? "B站读取失败" : error.getMessage());
                            }
                        });
                    }
                }
            }, "bili-author").start();
            return;
        }
        if ("douyin".equals(platform)) {
            Matcher matcher = SEC_UID.matcher(raw);
            String secUid = matcher.find() ? matcher.group(0) : raw.trim();
            startDouyinCapture("https://www.douyin.com/user/" + secUid, false);
            return;
        }
        final String profileUrl = raw.startsWith("http") ? raw : "https://" + raw;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String html = Net.getText(profileUrl,
                            "https://www.kuaishou.com/", null);
                    List<String> ids = Parsers.kuaishouProfileIds(html);
                    Set<String> seen = new HashSet<String>();
                    final List<VideoMeta> list = new ArrayList<VideoMeta>();
                    for (String id : ids) {
                        if (!seen.add(id)) {
                            continue;
                        }
                        VideoMeta video = new VideoMeta();
                        video.platform = "kuaishou";
                        video.id = id;
                        video.desc = "快手作品 " + id;
                        video.shareUrl = "https://www.kuaishou.com/short-video/" + id;
                        list.add(video);
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (list.isEmpty()) {
                                finishWithError(
                                        "快手主页没有读到作品（需要先登录，主页只支持首屏）");
                                return;
                            }
                            log("快手主页首屏读到 " + list.size() + " 条");
                            finishRead(list);
                        }
                    });
                } catch (final IOException error) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            finishWithError("快手主页读取失败：" + error.getMessage());
                        }
                    });
                }
            }
        }, "ks-author").start();
    }

    private void startLinks(final String raw, final String platform) {
        final CancelToken token = readToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<VideoMeta> immediate = new ArrayList<VideoMeta>();
                final List<String> douyinIds = new ArrayList<String>();
                final List<String> messages = new ArrayList<String>();
                String[] lines = raw.split("[\\r\\n]+");
                for (String line : lines) {
                    String text = line.trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    if (token != null && token.cancelled) {
                        return;
                    }
                    String linePlatform = Platforms.detect(text);
                    if (linePlatform.isEmpty()) {
                        linePlatform = platform;
                    }
                    if ("bilibili".equals(linePlatform)) {
                        String bvid = BiliApi.toBvid(text);
                        if (bvid.isEmpty()) {
                            messages.add("跳过无法识别的 B站链接：" + shorten(text));
                            continue;
                        }
                        VideoMeta video = new VideoMeta();
                        video.platform = "bilibili";
                        video.id = bvid;
                        video.desc = bvid;
                        video.shareUrl = "https://www.bilibili.com/video/" + bvid;
                        immediate.add(video);
                    } else if ("kuaishou".equals(linePlatform)) {
                        String id = extractKuaishouId(text);
                        if (id.isEmpty()) {
                            messages.add("跳过无法识别的快手链接：" + shorten(text));
                            continue;
                        }
                        VideoMeta video = new VideoMeta();
                        video.platform = "kuaishou";
                        video.id = id;
                        video.desc = "快手作品 " + id;
                        video.shareUrl = "https://www.kuaishou.com/short-video/" + id;
                        immediate.add(video);
                    } else {
                        // 先走分享页：免登录、免 WebView，大部分抖音链接都能直接出直链
                        try {
                            Page page = DouyinShare.parse(text, token);
                            if (!page.items.isEmpty()) {
                                immediate.add(page.items.get(0));
                                continue;
                            }
                        } catch (Exception error) {
                            messages.add("分享页解析失败，改用浏览器读取：" + describe(error));
                        }
                        String id = DouyinShare.extractId(text);
                        if (id.isEmpty() && text.contains("v.douyin.com")) {
                            String shareUrl = DouyinShare.firstUrl(text);
                            if (!shareUrl.isEmpty()) {
                                String finalUrl = Net.redirectTo(
                                        shareUrl, "https://www.douyin.com/");
                                id = DouyinShare.extractId(finalUrl);
                            }
                        }
                        if (id.isEmpty()) {
                            messages.add("跳过无法识别的抖音链接：" + shorten(text));
                            continue;
                        }
                        douyinIds.add(id);
                    }
                }
                final List<VideoMeta> found = immediate;
                final List<String> pending = douyinIds;
                final List<String> logLines = messages;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        for (String message : logLines) {
                            log(message);
                        }
                        finishLinkParse(found, pending);
                    }
                });
            }
        }, "parse-links").start();
    }

    private void finishLinkParse(List<VideoMeta> immediate, List<String> douyinIds) {
        all.addAll(immediate);
        pendingDouyin.clear();
        pendingDouyin.addAll(douyinIds);
        pendingIndex = 0;
        if (!pendingDouyin.isEmpty()) {
            setStatus("正在解析抖音链接 1/" + pendingDouyin.size() + "…");
            startDouyinCapture("https://www.douyin.com/video/"
                    + pendingDouyin.get(0), true);
            return;
        }
        if (all.isEmpty()) {
            finishWithError("没有识别到可解析的链接");
            return;
        }
        reading = false;
        setReading(false);
        refreshVisible();
        if (all.size() == 1) {
            VideoMeta only = all.get(0);
            showResult(only);
            try {
                historyStore.add(inputUrl.getText().toString().trim(),
                        only.safeTitle(), only.shareUrl);
            } catch (Exception ignored) {
            }
        } else {
            showResult(null);
        }
        setStatus("已获取 " + all.size() + " 条视频");
    }

    private static String describe(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty()
                ? error.getClass().getSimpleName() : message;
    }
    private static String extractKuaishouId(String text) {
        Matcher matcher = KS_ID.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        if (text.contains("v.kuaishou.com") || text.contains("chenzhongtech")) {
            String finalUrl = Net.redirectTo(
                    text.startsWith("http") ? text : "https://" + text,
                    "https://www.kuaishou.com/");
            Matcher after = KS_ID.matcher(finalUrl);
            if (after.find()) {
                return after.group(1);
            }
        }
        return "";
    }

    private static String shorten(String text) {
        return text.length() > 48 ? text.substring(0, 48) + "…" : text;
    }

    private void startDouyinCapture(String url, boolean detail) {
        if (detail) {
            String onlyId = DouyinShare.extractId(url);
            if (!onlyId.isEmpty()) {
                resolveDouyinViaPage(onlyId);
                return;
            }
        }
        if (!detail
                && !CookieJar.loggedIn("douyin", "sessionid", "sessionid_ss")) {
            promptLogin("https://www.douyin.com/",
                    "读取某个人的主页 / 日常作品列表需要先登录抖音。"
                            + "单条视频和图文不需要登录。");
            reading = false;
            setReading(false);
            setStatus("需要登录抖音");
            return;
        }
        if (capture != null) {
            capture.stop();
        }
        capture = new Capture(web, detail, this);
        capture.start(url);
    }

    private void finishRead(List<VideoMeta> list) {
        reading = false;
        setReading(false);
        long floor = floorDay();
        Set<String> seen = new HashSet<String>();
        List<VideoMeta> filtered = new ArrayList<VideoMeta>();
        for (VideoMeta video : all) {
            if (seen.add(video.key())) {
                filtered.add(video);
            }
        }
        for (VideoMeta video : list) {
            if (floor > 0 && video.createTime > 0
                    && video.createTime * 1000L < floor) {
                continue;
            }
            if (seen.add(video.key())) {
                filtered.add(video);
            }
        }
        java.util.Collections.sort(filtered, new java.util.Comparator<VideoMeta>() {
            @Override
            public int compare(VideoMeta left, VideoMeta right) {
                if (left.createTime == right.createTime) {
                    return 0;
                }
                return left.createTime > right.createTime ? -1 : 1;
            }
        });
        all.clear();
        all.addAll(filtered);
        refreshVisible();
        setStatus(all.isEmpty() ? "该日期范围没有作品"
                : "已获取 " + all.size() + " 条作品");
        if (all.isEmpty() && floor > 0) {
            log("当前日期范围内没有作品，可把日期改成“全部日期”。");
        }
    }

    private void finishWithError(String message) {
        reading = false;
        setReading(false);
        setStatus("读取失败");
        log("错误：" + message);
        toast(message);
    }

    private void refreshVisible() {
        if (adapter == null) {
            return;
        }
        String needle = inputSearch == null ? ""
                : inputSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean onlyNew = checkOnlyNew != null && checkOnlyNew.isChecked();
        visible.clear();
        for (VideoMeta video : all) {
            if (onlyNew && (video.status.startsWith("已完成")
                    || video.status.startsWith("已跳过"))) {
                continue;
            }
            if (!needle.isEmpty()) {
                String haystack = (video.safeTitle() + " " + video.dateStr()
                        + " " + video.status + " " + video.platformLabel())
                        .toLowerCase(Locale.ROOT);
                if (!haystack.contains(needle)) {
                    continue;
                }
            }
            visible.add(video);
        }
        adapter.setItems(visible);
        if (buttonDownload != null) {
            buttonDownload.setEnabled(!all.isEmpty());
        }
        textCounts.setText(all.isEmpty() ? ""
                : (visible.size() == all.size()
                ? ("共 " + all.size() + " 条")
                : ("显示 " + visible.size() + " / " + all.size())));
    }

    private void onDownload() {
        List<VideoMeta> chosen = new ArrayList<VideoMeta>();
        for (VideoMeta video : all) {
            if (video.selected) {
                chosen.add(video);
            }
        }
        if (chosen.isEmpty()) {
            chosen.addAll(visible);
            log("没有勾选作品，默认下载列表里的 " + chosen.size() + " 条");
        }
        if (chosen.isEmpty()) {
            toast("列表里没有作品");
            return;
        }
        downloadList(chosen);
    }

    private void retryFailed() {
        List<VideoMeta> failed = new ArrayList<VideoMeta>();
        for (VideoMeta video : all) {
            if (video.status.startsWith("失败")) {
                video.status = "待下载";
                failed.add(video);
            }
        }
        if (failed.isEmpty()) {
            toast("没有失败的任务");
            return;
        }
        log("重试 " + failed.size() + " 条失败任务");
        downloadList(failed);
    }

    private void downloadList(List<VideoMeta> items) {
        if (downloader != null && downloader.isRunning()) {
            toast("已有下载任务在跑");
            return;
        }
        for (VideoMeta video : items) {
            video.status = "等待中";
        }
        adapter.notifyDataSetChanged();
        progress.setProgress(0);
        textCounts.setText("");
        store.setAudioOnly(checkAudio.isChecked());
        downloader = new Downloader(this, store, this, checkAudio.isChecked());
        buttonCancel.setEnabled(true);
        buttonDownload.setEnabled(false);
        setStatus("开始下载 " + items.size() + " 条");
        log("开始下载 " + items.size() + " 条，并发 " + store.jobs()
                + (checkAudio.isChecked() ? "，仅音频" : ""));
        downloader.start(items, store.jobs());
    }

    private void onCancel() {
        if (downloader != null && downloader.isRunning()) {
            downloader.cancel();
            setStatus("正在取消…");
            log("已请求取消下载");
        }
        if (reading) {
            if (readToken != null) {
                readToken.cancel();
            }
            if (capture != null) {
                capture.stop();
            }
            reading = false;
            setReading(false);
            setStatus("已取消读取");
        }
    }

    private View buildHistoryRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.card_soft);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setElevation(dp(2));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        TextView label = new TextView(this);
        label.setText("解析记录");
        label.setTextColor(getColor(R.color.text));
        label.setTextSize(13f);
        row.addView(label);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextColor(getColor(R.color.muted));
        arrow.setTextSize(18f);
        row.addView(arrow);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startActivityForResult(
                        new Intent(MainActivity.this, HistoryActivity.class), 21);
            }
        });
        return row;
    }

    private View buildResultCard() {
        resultCard = new LinearLayout(this);
        resultCard.setOrientation(LinearLayout.VERTICAL);
        resultCard.setBackgroundResource(R.drawable.card_soft);
        resultCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        resultCard.setVisibility(View.GONE);
        resultCard.setElevation(dp(2));
        resultCard.setClipChildren(false);
        resultCard.setClipToPadding(false);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        resultStatus = new TextView(this);
        resultStatus.setText("✓ 已去除水印");
        resultStatus.setTextColor(getColor(R.color.green));
        resultStatus.setTextSize(13f);
        resultStatus.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(resultStatus);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView retry = new TextView(this);
        retry.setText("结果不对？点这里重试");
        retry.setTextColor(getColor(R.color.accent_text));
        retry.setTextSize(11f);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onRead();
            }
        });
        head.addView(retry);
        resultCard.addView(head, matchWidth());

        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout coverBox = new FrameLayout(this);
        coverBox.setBackgroundColor(getColor(R.color.heading));
        coverView = new ImageView(this);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverBox.addView(coverView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        coverHint = new TextView(this);
        coverHint.setText("保存封面");
        coverHint.setTextColor(0xFFFFFFFF);
        coverHint.setTextSize(10.5f);
        coverHint.setGravity(Gravity.CENTER);
        coverHint.setBackgroundColor(0x66000000);
        coverHint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveCurrentCover();
            }
        });
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26));
        hintParams.gravity = Gravity.BOTTOM;
        coverBox.addView(coverHint, hintParams);
        LinearLayout.LayoutParams coverParams = new LinearLayout.LayoutParams(
                dp(80), dp(106));
        coverParams.topMargin = dp(12);
        mediaRow.addView(coverBox, coverParams);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), dp(12), 0, 0);
        resultTitle = new TextView(this);
        resultTitle.setTextColor(getColor(R.color.text));
        resultTitle.setTextSize(14f);
        resultTitle.setMaxLines(3);
        texts.addView(resultTitle);
        TextView copyTitle = new TextView(this);
        copyTitle.setText("复制标题文案");
        copyTitle.setTextColor(getColor(R.color.accent_text));
        copyTitle.setTextSize(11.5f);
        copyTitle.setPadding(0, dp(8), 0, 0);
        copyTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                copyResultTitle();
            }
        });
        texts.addView(copyTitle);
        mediaRow.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        resultCard.addView(mediaRow, matchWidth());

        previewBox = new FrameLayout(this);
        previewBox.setBackgroundColor(0xFF000000);
        previewBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                togglePlayback();
            }
        });
        previewImage = new ImageView(this);
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewBox.addView(previewImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        textureView = new TextureView(this);
        textureView.setVisibility(View.GONE);
        previewBox.addView(textureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        previewHint = new TextView(this);
        previewHint.setText("正在准备预览…");
        previewHint.setTextColor(0xFFFFFFFF);
        previewHint.setTextSize(12f);
        previewHint.setGravity(Gravity.CENTER);
        previewHint.setBackgroundColor(0x55000000);
        previewBox.addView(previewHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200));
        previewParams.topMargin = dp(12);
        resultCard.addView(previewBox, previewParams);
        previewBox.post(new Runnable() {
            @Override
            public void run() {
                applyLandscapePreview();
            }
        });

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button saveCoverButton = ghostButton("保存封面");
        actions.setClipChildren(false);
        actions.setClipToPadding(false);
        saveCoverButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveCurrentCover();
            }
        });
        actions.addView(saveCoverButton, new LinearLayout.LayoutParams(0, dp(46), 1f));
        Button saveButton = primaryButton("保存相册");
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveCurrent();
            }
        });
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                0, dp(46), 1.2f);
        saveParams.leftMargin = dp(8);
        actions.addView(saveButton, saveParams);
        LinearLayout.LayoutParams actionParams = matchWidth();
        actionParams.topMargin = dp(10);
        resultCard.addView(actions, actionParams);

        imageGrid = new LinearLayout(this);
        imageGrid.setOrientation(LinearLayout.VERTICAL);
        imageGrid.setVisibility(View.GONE);
        LinearLayout.LayoutParams gridParams = matchWidth();
        gridParams.topMargin = dp(12);
        resultCard.addView(imageGrid, gridParams);
        return resultCard;
    }

    /** 预览框固定 16:9（横屏小窗），竖屏视频在里面居中，两侧留黑边。 */
    private void applyLandscapePreview() {
        if (previewBox == null) {
            return;
        }
        int width = previewBox.getWidth();
        if (width <= 0) {
            width = getResources().getDisplayMetrics().widthPixels - dp(56);
        }
        int height = (int) (width * 9f / 16f);
        ViewGroup.LayoutParams params = previewBox.getLayoutParams();
        params.height = height;
        previewBox.setLayoutParams(params);
    }

    private void showResult(VideoMeta video) {
        releasePlayer();
        current = video;
        previewReady = false;
        previewFile = null;
        if (resultCard == null) {
            return;
        }
        if (video == null) {
            resultCard.setVisibility(View.GONE);
            return;
        }
        resultCard.setVisibility(View.VISIBLE);
        resultTitle.setText(video.safeTitle());
        resultStatus.setText(video.isImages()
                ? ("✓ 已解析（" + video.images.size() + " 张图）")
                : "✓ 已去除水印");
        loadCover(video.cover, video.platform);
        if (video.isImages()) {
            if (previewBox != null) {
                previewBox.setVisibility(View.GONE);
            }
            showImageGrid(video);
        } else {
            if (imageGrid != null) {
                imageGrid.setVisibility(View.GONE);
            }
            preparePreview(video);
        }
    }

    private void loadCover(final String url, final String platform) {
        coverView.setImageDrawable(null);
        if (Valid.blank(url)) {
            coverHint.setVisibility(View.GONE);
            return;
        }
        coverHint.setVisibility(View.VISIBLE);
        final String referer = Platforms.referer(platform);
        final String agent = "douyin".equals(platform) || "kuaishou".equals(platform)
                ? Net.UA_MOBILE : Net.UA_PC;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "cover");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File file = new File(dir, "c" + Math.abs(url.hashCode()) + ".img");
                    if (!file.exists() || file.length() < 512L) {
                        Net.download(url, file, referer, "", agent, null, null);
                    }
                   final Bitmap bitmap = BitmapFactory.decodeFile(
                           file.getAbsolutePath());
                   if (bitmap != null) {
                        coverBitmap = bitmap;
                        ui.post(new Runnable() {
                           @Override
                           public void run() {
                               coverView.setImageBitmap(bitmap);
                           }
                       });
                   }
                } catch (Exception ignored) {
                }
            }
        }, "cover").start();
    }

    /** 先把视频缓存到本地，抽首帧当画面；不自动播放。 */
    private void preparePreview(final VideoMeta video) {
        if (previewBox == null) {
            return;
        }
        releasePlayer();
        textureView.setVisibility(View.GONE);
        previewImage.setVisibility(View.VISIBLE);
        previewImage.setImageDrawable(null);
        previewHint.setVisibility(View.VISIBLE);
        previewHint.setText("正在准备预览…");
        applyLandscapePreview();
        if (video == null || video.urls.isEmpty()) {
            previewBox.setVisibility(View.GONE);
            return;
        }
        previewBox.setVisibility(View.VISIBLE);
        final String url = video.urls.get(0);
        final String referer = Platforms.referer(video.platform);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "preview");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    final File file = new File(dir, "p" + video.id + ".mp4");
                    if (!file.exists() || file.length() < 20000L) {
                        Net.download(url, file, referer, "", Net.UA_MOBILE, null,
                                new Net.Progress() {
                                    @Override
                                    public void onProgress(long received, long total) {
                                        if (total <= 0L) {
                                            return;
                                        }
                                        final int percent =
                                                (int) (received * 100L / total);
                                        ui.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                previewHint.setText(
                                                        "正在缓存预览 " + percent + "%");
                                            }
                                        });
                                    }
                                });
                    }
                    Bitmap frame = null;
                    android.media.MediaMetadataRetriever retriever =
                            new android.media.MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(file.getAbsolutePath());
                        frame = retriever.getFrameAtTime(500000L,
                                android.media.MediaMetadataRetriever
                                        .OPTION_CLOSEST_SYNC);
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            retriever.release();
                        } catch (Exception ignored) {
                        }
                    }
                    final Bitmap picture = frame;
                    previewFile = file;
                    previewReady = true;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                           if (picture != null) {
                               previewImage.setImageBitmap(picture);
                               previewHint.setText("▶  点击播放");
                           } else {
                               previewHint.setText("▶  点击播放");
                           }
                            if (picture == null && coverBitmap != null) {
                                previewImage.setImageBitmap(coverBitmap);
                                previewHint.setText("▶  点击播放");
                            }
                        }
                    });
                } catch (final Exception error) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            previewHint.setText("预览不可用，可直接保存相册");
                            log("预览准备失败：" + describe(error));
                        }
                    });
                }
            }
        }, "preview").start();
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    /** 按视频真实比例在 16:9 的框里居中排布，避免拉伸。 */
    private void layoutVideo(int width, int height) {
        if (previewBox == null || width <= 0 || height <= 0) {
            return;
        }
        int boxWidth = previewBox.getWidth();
        int boxHeight = previewBox.getHeight();
        if (boxWidth <= 0 || boxHeight <= 0) {
            return;
        }
        float scale = Math.min((float) boxWidth / width, (float) boxHeight / height);
        int target = (int) (width * scale);
        int targetHeight = (int) (height * scale);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                target, targetHeight);
        params.gravity = Gravity.CENTER;
        textureView.setLayoutParams(params);
    }

    /** 点一下就播；再点一下暂停；暂停后再点继续。 */
    private void togglePlayback() {
        if (player == null) {
            playLocalPreview();
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                previewHint.setVisibility(View.VISIBLE);
                previewHint.setText("▶  继续播放");
            } else {
                previewHint.setVisibility(View.GONE);
                player.start();
            }
        } catch (Exception error) {
            toast("播放控制失败：" + describe(error));
        }
    }

    private void playLocalPreview() {
        if (previewFile == null || !previewFile.exists()) {
            toast(previewReady ? "预览文件不见了" : "预览还在准备，稍等一下");
            return;
        }
        textureView.setVisibility(View.VISIBLE);
        previewImage.setVisibility(View.GONE);
        previewHint.setVisibility(View.GONE);
        if (textureView.isAvailable()) {
            startPlayer();
            return;
        }
        textureView.setSurfaceTextureListener(
                new TextureView.SurfaceTextureListener() {
                    @Override
                    public void onSurfaceTextureAvailable(
                            android.graphics.SurfaceTexture texture, int width, int height) {
                        startPlayer();
                    }

                    @Override
                    public void onSurfaceTextureSizeChanged(
                            android.graphics.SurfaceTexture texture, int width, int height) {
                    }

                    @Override
                    public boolean onSurfaceTextureDestroyed(
                            android.graphics.SurfaceTexture texture) {
                        releasePlayer();
                        return true;
                    }

                    @Override
                    public void onSurfaceTextureUpdated(
                            android.graphics.SurfaceTexture texture) {
                    }
                });
    }

    private void startPlayer() {
        try {
            releasePlayer();
            player = new android.media.MediaPlayer();
            player.setSurface(new android.view.Surface(textureView.getSurfaceTexture()));
            player.setLooping(true);
            player.setDataSource(previewFile.getAbsolutePath());
            player.setOnVideoSizeChangedListener(
                    new android.media.MediaPlayer.OnVideoSizeChangedListener() {
                        @Override
                        public void onVideoSizeChanged(android.media.MediaPlayer mp,
                                                       int width, int height) {
                            layoutVideo(width, height);
                        }
                    });
            player.setOnPreparedListener(
                    new android.media.MediaPlayer.OnPreparedListener() {
                        @Override
                        public void onPrepared(android.media.MediaPlayer mp) {
                            mp.start();
                        }
                    });
            player.setOnErrorListener(
                    new android.media.MediaPlayer.OnErrorListener() {
                        @Override
                        public boolean onError(android.media.MediaPlayer mp,
                                               int what, int extra) {
                            toast("这个视频播放不了，可直接保存相册");
                            releasePlayer();
                            textureView.setVisibility(View.GONE);
                            previewImage.setVisibility(View.VISIBLE);
                            previewHint.setVisibility(View.VISIBLE);
                            previewHint.setText("预览不可用，可直接保存相册");
                            return true;
                        }
                    });
            player.prepareAsync();
        } catch (Exception error) {
            toast("播放失败：" + describe(error));
        }
    }
    /** 图文作品：两列缩略图，可勾选后批量保存。 */
    private void showImageGrid(final VideoMeta video) {
        if (imageGrid == null) {
            return;
        }
        imageGrid.removeAllViews();
        imagePicks.clear();
        if (video == null || video.images.isEmpty()) {
            imageGrid.setVisibility(View.GONE);
            return;
        }
        imageGrid.setVisibility(View.VISIBLE);
        for (String url : video.images) {
            imagePicks.put(url, Boolean.TRUE);
        }

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView count = new TextView(this);
        count.setText("共" + video.images.size() + "张图片");
        count.setTextColor(getColor(R.color.muted));
        count.setTextSize(12.5f);
        head.addView(count);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView selectAll = new TextView(this);
        selectAll.setText("全选");
        selectAll.setTextColor(getColor(R.color.accent_text));
        selectAll.setTextSize(12.5f);
        selectAll.setPadding(dp(12), dp(4), dp(12), dp(4));
        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                for (String url : current.images) {
                    imagePicks.put(url, Boolean.TRUE);
                }
                showImageGrid(current);
            }
        });
        head.addView(selectAll);
        TextView saveAll = new TextView(this);
        saveAll.setText("保存相册");
        saveAll.setTextColor(getColor(R.color.accent_text));
        saveAll.setTextSize(12.5f);
        saveAll.setTypeface(Typeface.DEFAULT_BOLD);
        saveAll.setPadding(dp(8), dp(4), 0, dp(4));
        saveAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveSelectedImages();
            }
        });
        head.addView(saveAll);
        LinearLayout.LayoutParams headParams = matchWidth();
        headParams.topMargin = dp(4);
        imageGrid.addView(head, headParams);

        int index = 0;
        while (index < video.images.size()) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int column = 0; column < 2 && index < video.images.size(); column++) {
                final String url = video.images.get(index);
                View cell = buildImageCell(url);
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                        0, dp(170), 1f);
                if (column == 1) {
                    cellParams.leftMargin = dp(8);
                }
                row.addView(cell, cellParams);
                index++;
            }
            if (row.getChildCount() == 1) {
                View spacer = new View(this);
                row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            }
            LinearLayout.LayoutParams rowParams = matchWidth();
            rowParams.topMargin = dp(8);
            imageGrid.addView(row, rowParams);
        }
    }

    private View buildImageCell(final String url) {
        FrameLayout cell = new FrameLayout(this);
        cell.setBackgroundResource(R.drawable.card_bg);
        cell.setClipChildren(false);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        final TextView badge = new TextView(this);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(11f);
        badge.setTextColor(0xFFFFFFFF);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                dp(22), dp(22));
        badgeParams.gravity = Gravity.TOP | Gravity.END;
        badgeParams.setMargins(0, dp(7), dp(7), 0);
        cell.addView(badge, badgeParams);
        applyBadge(badge, !Boolean.FALSE.equals(imagePicks.get(url)));
        cell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                boolean picked = !Boolean.TRUE.equals(imagePicks.get(url));
                imagePicks.put(url, picked);
                applyBadge(badge, picked);
            }
        });
        loadThumb(url, image);
        return cell;
    }

    private void applyBadge(TextView badge, boolean picked) {
        badge.setText(picked ? "✓" : "");
        badge.setBackgroundResource(picked ? R.drawable.badge_on
                : R.drawable.badge_off);
    }

    private void loadThumb(final String url, final ImageView view) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "thumb");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File file = new File(dir, "t" + Math.abs(url.hashCode()) + ".img");
                    if (!file.exists() || file.length() < 256L) {
                        Net.download(url, file, "https://www.douyin.com/", "",
                                Net.UA_MOBILE, null, null);
                    }
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                    int sample = 1;
                    while (options.outWidth / sample > 640) {
                        sample *= 2;
                    }
                    options.inJustDecodeBounds = false;
                    options.inSampleSize = sample;
                    final Bitmap bitmap = BitmapFactory.decodeFile(
                            file.getAbsolutePath(), options);
                    if (bitmap != null) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                view.setImageBitmap(bitmap);
                            }
                        });
                    }
                } catch (Exception ignored) {
                }
            }
        }, "thumb").start();
    }

    private void saveSelectedImages() {
        if (current == null || current.images.isEmpty()) {
            toast("没有可保存的图片");
            return;
        }
        final List<String> picked = new ArrayList<String>();
        for (String url : current.images) {
            if (!Boolean.FALSE.equals(imagePicks.get(url))) {
                picked.add(url);
            }
        }
        if (picked.isEmpty()) {
            toast("先勾选要保存的图片");
            return;
        }
        final VideoMeta video = current;
        setStatus("正在保存 " + picked.size() + " 张图片…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int saved = 0;
                for (int index = 0; index < picked.size(); index++) {
                    String url = picked.get(index);
                    File temp = null;
                    try {
                        setStatus("正在保存图片 " + (index + 1) + "/" + picked.size());
                        File dir = new File(getCacheDir(), "image");
                        if (!dir.exists()) {
                            dir.mkdirs();
                        }
                        String ext = url.contains(".png") ? ".png"
                                : (url.contains(".webp") ? ".webp" : ".jpg");
                        temp = new File(dir, "s" + Math.abs(url.hashCode()) + ext);
                        Net.download(url, temp, "https://www.douyin.com/", "",
                                Net.UA_MOBILE, null, null);
                        Publisher.Result result = Publisher.publish(
                                MainActivity.this, temp,
                                video.fileName() + "_" + (index + 1) + ext,
                                Publisher.folderFor("image", video.platform,
                                        video.author, video.dateStr()), "image");
                        if (result.error.isEmpty()) {
                            saved++;
                        }
                    } catch (Exception ignored) {
                    } finally {
                        Publisher.deleteQuietly(temp);
                    }
                }
                final int done = saved;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setStatus("已保存 " + done + " 张图片");
                        toast("已保存 " + done + " 张图片到相册");
                    }
                });
            }
        }, "save-images").start();
    }
    private void copyResultTitle() {
        if (current == null) {
            return;
        }
        try {
            ClipboardManager manager =
                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText(
                        "title", current.safeTitle()));
                toast("已复制标题文案");
            }
        } catch (Exception ignored) {
        }
    }

    private void saveCurrent() {
        if (current == null) {
            toast("还没有解析结果");
            return;
        }
        if (current.isImages()) {
            saveSelectedImages();
            return;
        }
        if (previewFile != null && previewFile.exists()
                && previewFile.length() > 20000L) {
            final File source = previewFile;
            final VideoMeta video = current;
            setStatus("正在保存…");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final Publisher.Result result = Publisher.publish(
                                MainActivity.this, source, video.fileName() + ".mp4",
                                Publisher.folderFor("video", video.platform,
                                        video.author, video.dateStr()), "video");
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (result.error.isEmpty()) {
                                    video.status = "已完成";
                                    setStatus("已保存到相册");
                                    toast("已保存到相册");
                                } else {
                                    setStatus("保存失败");
                                    toast(result.error);
                                }
                                adapter.notifyDataSetChanged();
                            }
                        });
                    } catch (final Exception error) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                toast(describe(error));
                            }
                        });
                    }
                }
            }, "save-preview").start();
            return;
        }
        List<VideoMeta> one = new ArrayList<VideoMeta>();
        one.add(current);
        downloadList(one);
    }

    private void saveCurrentCover() {
        if (current == null || Valid.blank(current.cover)) {
            toast("这条没有封面");
            return;
        }
        final String url = current.cover;
        final String name = current.fileName() + "_cover.jpg";
        setStatus("正在保存封面…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                File temp = null;
                try {
                    File dir = new File(getCacheDir(), "cover");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    temp = new File(dir, "save-" + Math.abs(url.hashCode()) + ".jpg");
                    Net.download(url, temp, "https://www.douyin.com/", "",
                            Net.UA_MOBILE, null, null);
                    final Publisher.Result result = Publisher.publish(
                            MainActivity.this, temp, name,
                            Publisher.folderFor("image", current.platform,
                                    current.author, current.dateStr()), "image");
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (result.error.isEmpty()) {
                                setStatus("封面已保存");
                                toast("封面已保存到相册");
                            } else {
                                setStatus("封面保存失败");
                                toast(result.error);
                            }
                        }
                    });
                } catch (final Exception error) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus("封面保存失败");
                            toast(describe(error));
                        }
                    });
                } finally {
                    Publisher.deleteQuietly(temp);
                }
            }
        }, "cover-save").start();
    }

    /** 单条链接：抖音/快手走浏览器截获，B站走 API。 */
    private void resolveSingle(final String shareText) {
        final String text = shareText == null ? "" : shareText.trim();
        if (text.isEmpty()) {
            toast("请先粘贴链接");
            return;
        }
        readToken = new CancelToken();
        reading = true;
        setReading(true);
        setStatus("正在解析…");
        log("开始解析：" + shorten(text));
        final CancelToken token = readToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String url = DouyinShare.firstUrl(text);
                if (url.isEmpty()) {
                    url = text;
                }
                String platform = Platforms.detect(url);
                if ("kuaishou".equals(platform)) {
                    final String id = extractKuaishouId(url);
                    if (id.isEmpty()) {
                        ui.post(fail("没有识别出快手作品 ID"));
                        return;
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            resolveKuaishouViaPage(id);
                        }
                    });
                    return;
                }
                if (!"douyin".equals(platform)) {
                    String bvid = BiliApi.toBvid(text);
                    if (bvid.isEmpty()) {
                        ui.post(fail("没有识别出 B站视频号"));
                        return;
                    }
                    try {
                        String viewJson = Net.getText(
                                "https://api.bilibili.com/x/web-interface/view?bvid="
                                        + bvid,
                                "https://www.bilibili.com/", null);
                        Page page = Parsers.parseBiliView(viewJson);
                        if (!page.error.isEmpty() || page.items.isEmpty()) {
                            ui.post(fail(page.error.isEmpty()
                                    ? "B站没有返回视频信息" : page.error));
                            return;
                        }
                        VideoMeta video = page.items.get(0);
                        video.platform = "bilibili";
                        video.id = bvid;
                        video.shareUrl = "https://www.bilibili.com/video/" + bvid;
                        Resolver.resolve(video, token);
                        final VideoMeta ready = video;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                accept(ready);
                            }
                        });
                    } catch (Exception error) {
                        ui.post(fail("B站解析失败：" + describe(error)));
                    }
                    return;
                }
                try {
                    Page page = DouyinShare.parse(text, token);
                    if (!page.items.isEmpty()) {
                        final VideoMeta video = page.items.get(0);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                accept(video);
                            }
                        });
                        return;
                    }
                } catch (Exception error) {
                    log("分享页解析失败：" + describe(error));
                }
                String id = DouyinShare.extractId(url);
                if (id.isEmpty() && url.contains("v.douyin.com")) {
                    try {
                        id = DouyinShare.extractId(
                                Net.redirectTo(url, "https://www.douyin.com/"));
                    } catch (Exception ignored) {
                    }
                }
                if (id.isEmpty()) {
                    ui.post(fail("没有识别出抖音作品 ID"));
                    return;
                }
                final String awemeId = id;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        resolveDouyinViaPage(awemeId);
                    }
                });
            }
        }, "resolve-single").start();
    }

    private void accept(final VideoMeta video) {
        reading = false;
        setReading(false);
        all.clear();
        all.add(video);
        refreshVisible();
        showResult(video);
        setStatus("已获取 1 条");
        log("解析成功：" + video.safeTitle());
        try {
            historyStore.add(inputUrl.getText().toString().trim(),
                    video.safeTitle(), video.shareUrl);
        } catch (Exception ignored) {
        }
    }

    private Runnable fail(final String message) {
        return new Runnable() {
            @Override
            public void run() {
                reading = false;
                setReading(false);
                setStatus("读取失败");
                log("读取失败：" + message);
                toast(message);
            }
        };
    }

    private boolean loggedIn(String host, String marker) {
        try {
            String cookie = android.webkit.CookieManager.getInstance()
                    .getCookie(host);
            return cookie != null && cookie.contains(marker);
        } catch (Exception error) {
            return false;
        }
    }

    private void promptLogin(final String url, String reason) {
        new AlertDialog.Builder(this)
                .setTitle("需要登录")
                .setMessage(reason)
                .setPositiveButton("去登录", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Intent intent = new Intent(MainActivity.this,
                                LoginActivity.class);
                        intent.putExtra("url", url);
                        startActivity(intent);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
    private void resolveDouyinViaPage(final String id) {
        setStatus("正在用浏览器读取抖音作品…");
        log("改用浏览器读取（aweme/detail）…");
        CookieJar.syncDouyinSession();
        log("Cookie：" + CookieJar.diagnose());
        PageBridge.run(web, "https://www.douyin.com/note/" + id,
                "aweme/detail", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:126.0) Gecko/20100101 Firefox/126.0", new PageBridge.Listener() {
                    @Override
                    public boolean onJson(String body) {
                        if (body.startsWith("__vxDom:")) {
                            Page dom = Parsers.parseDouyinDom(body.substring(8));
                            if (!dom.items.isEmpty()) {
                                log("从页面抓到 " + dom.items.get(0).images.size() + " 张图");
                                accept(dom.items.get(0));
                                return true;
                            }
                            return false;
                        }
                        Page page = Parsers.parseDouyinDetail(body);
                        if (!page.error.isEmpty() || page.items.isEmpty()) {
                            String message = page.error.isEmpty() ? "没有作品数据" : page.error;
                            log("抖音详情解析失败：" + message);
                            if (body.startsWith("__vxStatus:")) {
                                promptLogin("https://sso.douyin.com/",
                                        "这个抖音作品需要登录才能读取（接口返回 403）。"
                                                + "点「去登录」扫码登录后，回到这里重新解析。");
                                reading = false;
                                setReading(false);
                                setStatus("抖音需要登录");
                                return true;
                            }
                            return false;
                        }
                        accept(page.items.get(0));
                        return true;
                    }

                    @Override
                    public void onLog(String message) {
                        log(message);
                    }

                    @Override
                    public void onFail(String message) {
                        log("抖音读取失败：" + message);
                        reading = false;
                        setReading(false);
                        setStatus("读取失败");
                        toast(message);
                    }
                });
    }

    private void resolveKuaishouViaPage(final String id) {
        if (!CookieJar.loggedIn("kuaishou", "kuaishou.server.web_st",
                "kuaishou.server.web_ph", "userId", "passToken")) {
            log("没有检测到快手登录态，先直接尝试解析");
        }
        setStatus("正在用浏览器读取快手作品…");
        log("改用浏览器读取（graphql）…");
        PageBridge.run(web, "https://www.kuaishou.com/short-video/" + id,
                "graphql", new PageBridge.Listener() {
                    @Override
                    public boolean onJson(String body) {
                        Page page = Parsers.parseKuaishouGraphql(body, id);
                        if (!page.error.isEmpty() || page.items.isEmpty()) {
                            String message = page.error.isEmpty() ? "没有作品数据" : page.error;
                            log("这条响应不是作品详情，继续等下一个："
                                    + body.substring(0, Math.min(300, body.length())));
                            if (message.contains("人机验证")) {
                                promptLogin("https://passport.kuaishou.com/pc/account/login/",
                                        "快手要求过一次人机验证，请在登录页完成后再试。");
                                return true;
                            }
                            if (body.startsWith("__vxStatus:")) {
                                promptLogin("https://passport.kuaishou.com/pc/account/login/",
                                        "快手这个作品需要登录才能读取。登录后回来重新解析。");
                                reading = false;
                                setReading(false);
                                setStatus("快手需要登录");
                                return true;
                            }
                            return false;
                        }
                        accept(page.items.get(0));
                        return true;
                    }

                    @Override
                    public void onLog(String message) {
                        log(message);
                    }

                    @Override
                    public void onFail(String message) {
                        log("快手读取失败：" + message);
                        reading = false;
                        setReading(false);
                        setStatus("读取失败");
                        toast(message);
                    }
                });
    }
    private void autoExpandAndParse() {
        final String share = inputUrl.getText().toString().trim();
        if (share.isEmpty()) {
            toast("请先粘贴链接");
            return;
        }
        setStatus("正在展开链接…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String expanded = share;
                try {
                    String url = DouyinShare.firstUrl(share);
                    if (url.isEmpty()) {
                        url = share;
                    }
                    String platform = Platforms.detect(url);
                    if ("douyin".equals(platform)) {
                        String id = DouyinShare.extractId(url);
                        if (id.isEmpty()) {
                            String finalUrl = Net.redirectTo(
                                    url, "https://www.douyin.com/");
                            id = DouyinShare.extractId(finalUrl);
                        }
                        if (!id.isEmpty()) {
                            expanded = "https://www.douyin.com/video/" + id;
                        }
                    } else if (url.contains("b23.tv")) {
                        String finalUrl = Net.redirectTo(url,
                                "https://www.bilibili.com/");
                        String bvid = BiliApi.toBvid(finalUrl);
                        if (!bvid.isEmpty()) {
                            expanded = "https://www.bilibili.com/video/" + bvid;
                        }
                    }
                } catch (Exception ignored) {
                }
                final String finalUrl = expanded;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!finalUrl.equals(share)) {
                            inputUrl.setText(finalUrl);
                            inputUrl.setSelection(inputUrl.getText().length());
                            log("已展开为：" + finalUrl);
                        }
                        resolveSingle(finalUrl);
                    }
                });
            }
        }, "expand-link").start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 21 && resultCode == RESULT_OK && data != null) {
            String share = data.getStringExtra("share");
            if (!Valid.blank(share)) {
                inputUrl.setText(share);
                autoExpandAndParse();
            }
        }
    }
    private void pasteFromClipboard() {
        try {
            ClipboardManager manager =
                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (manager == null || !manager.hasPrimaryClip()) {
                toast("剪贴板是空的");
                return;
            }
            ClipData clip = manager.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                toast("剪贴板是空的");
                return;
            }
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            if (text == null || text.length() == 0) {
                toast("剪贴板是空的");
                return;
            }
            inputUrl.setText(text.toString().trim());
            inputUrl.setSelection(inputUrl.getText().length());
            setStatus("已粘贴，正在解析…");
            log("已从剪贴板粘贴");
            autoExpandAndParse();
        } catch (Exception error) {
            toast("粘贴失败：" + error.getClass().getSimpleName());
        }
    }

    private void autoCheckUpdate() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String localName =
                            Updater.localVersionName(MainActivity.this);
                    final Updater.Info info = Updater.check(localName,
                            Updater.localVersionCode(MainActivity.this));
                    if (Updater.isNewer(info, localName,
                            Updater.localVersionCode(MainActivity.this))) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                log("发现新版本 v" + info.versionName);
                                showUpdateDialog(info);
                            }
                        });
                    }
                } catch (Exception ignored) {
                }
            }
        }, "update-check").start();
    }

    private void checkForUpdate(final boolean manual) {
        if (manual) {
            setStatus("正在检查更新…");
            log("检查更新…");
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String localName =
                            Updater.localVersionName(MainActivity.this);
                    final Updater.Info info = Updater.check(localName,
                            Updater.localVersionCode(MainActivity.this));
                    final boolean newer = Updater.isNewer(info, localName,
                            Updater.localVersionCode(MainActivity.this));
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (newer) {
                                showUpdateDialog(info);
                            } else {
                                setStatus("已是最新版本 v" + localName);
                                if (manual) {
                                    toast("已是最新版本 v" + localName);
                                }
                            }
                        }
                    });
                } catch (final Exception error) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            String message = error.getMessage() == null
                                    ? "检查更新失败" : error.getMessage();
                            setStatus("检查更新失败");
                            log("检查更新失败：" + message);
                            if (manual) {
                                toast(message);
                            }
                        }
                    });
                }
            }
        }, "update-check").start();
    }
    private void showUpdateDialog(final Updater.Info info) {
        final Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.dialog_bg);
        card.setPadding(dp(22), dp(22), dp(22), dp(16));

        TextView title = new TextView(this);
        title.setText("发现新版本");
        title.setTextSize(17f);
        title.setTextColor(getColor(R.color.text));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView version = new TextView(this);
        version.setText("v" + info.versionName);
        version.setTextSize(12f);
        version.setTextColor(getColor(R.color.accent_text));
        version.setTypeface(Typeface.DEFAULT_BOLD);
        version.setBackgroundResource(R.drawable.pill_soft);
        version.setPadding(dp(10), dp(3), dp(10), dp(3));
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        versionParams.topMargin = dp(10);
        card.addView(version, versionParams);

        TextView notes = new TextView(this);
        String text = info.notes == null || info.notes.trim().isEmpty()
                ? "建议更新到最新版本。" : info.notes.trim();
        notes.setText(text);
        notes.setTextColor(getColor(R.color.muted));
        notes.setTextSize(12.5f);
        notes.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams notesParams = matchWidth();
        notesParams.topMargin = dp(14);
        card.addView(notes, notesParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button later = ghostButton("稍后");
        later.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dialog.dismiss();
            }
        });
        actions.addView(later, new LinearLayout.LayoutParams(0, dp(46), 1f));
        Button now = primaryButton("立即更新");
        now.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                dialog.dismiss();
                downloadUpdate(info);
            }
        });
        LinearLayout.LayoutParams nowParams = new LinearLayout.LayoutParams(
                0, dp(46), 1.3f);
        nowParams.leftMargin = dp(10);
        actions.addView(now, nowParams);
        LinearLayout.LayoutParams actionParams = matchWidth();
        actionParams.topMargin = dp(20);
        card.addView(actions, actionParams);

        TextView manual = new TextView(this);
        manual.setText("打不开更新？点这里复制下载链接");
        manual.setTextColor(getColor(R.color.faint));
        manual.setTextSize(11f);
        manual.setGravity(Gravity.CENTER);
        manual.setPadding(0, dp(14), 0, 0);
        manual.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                try {
                    ClipboardManager manager =
                            (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) {
                        String link = info.urls.isEmpty() ? "" : info.urls.get(0);
                        manager.setPrimaryClip(ClipData.newPlainText("url", link));
                        toast("下载链接已复制，可粘到浏览器打开");
                    }
                } catch (Exception error) {
                    toast("复制失败");
                }
            }
        });
        card.addView(manual, matchWidth());

        dialog.setContentView(card);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(0x00000000));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
            dialog.getWindow().setLayout(width,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
    private void downloadUpdate(final Updater.Info info) {
        setStatus("正在下载更新 v" + info.versionName + "…");
        log("开始下载更新 v" + info.versionName);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File apk = Updater.download(MainActivity.this, info,
                            new CancelToken(), new Updater.Progress() {
                                @Override
                                public void onProgress(long received, long total) {
                                    final String text = total > 0
                                            ? ("更新下载 " + (received * 100 / total) + "%")
                                            : ("更新下载 " + (received / 1024) + " KB");
                                    ui.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            setStatus(text);
                                        }
                                    });
                                }
                            });
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            boolean started = Updater.install(MainActivity.this, apk);
                            if (started) {
                                setStatus("安装包已交给系统");
                            } else {
                                setStatus("已下载，请允许“安装未知应用”后再点更新");
                                toast("请允许安装未知应用，然后重新点“更新”");
                            }
                        }
                    });
                } catch (final Exception error) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            String message = error.getMessage() == null
                                    ? "更新下载失败" : error.getMessage();
                            setStatus("更新下载失败");
                            log("更新下载失败：" + message);
                            toast(message);
                        }
                    });
                }
            }
        }, "update-download").start();
    }
    @Override
    public void onStatus(VideoMeta video) {
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onLog(String message) {
        log(message);
    }

    @Override
    public void onCounts(int ok, int skipped, int failed, int finished, int total) {
        int percent = total <= 0 ? 0 : (int) (finished * 100.0 / total);
        progress.setProgress(percent);
        textCounts.setText("成功 " + ok + " · 跳过 " + skipped + " · 失败 " + failed);
        setStatus("下载中 " + finished + "/" + total);
    }

    @Override
    public void onFinished(int ok, int skipped, int failed, boolean cancelled) {
        buttonCancel.setEnabled(false);
        buttonDownload.setEnabled(!all.isEmpty());
        if (!cancelled && failed == 0) {
            progress.setProgress(100);
        }
        String summary = "成功 " + ok + "，跳过 " + skipped + "，失败 " + failed;
        setStatus(cancelled ? "已取消" : "下载结束：" + summary);
        log((cancelled ? "下载已取消：" : "下载结束：") + summary);
        toast(summary);
        refreshVisible();
    }

    @Override
    public void onItems(List<VideoMeta> items, int total) {
        setStatus("已读取 " + total + " 条…");
    }

    @Override
    public void onDone(List<VideoMeta> items) {
        if (!pendingDouyin.isEmpty() && pendingIndex + 1 < pendingDouyin.size()) {
            pendingIndex++;
            all.addAll(items);
            setStatus("正在解析抖音链接 " + (pendingIndex + 1) + "/"
                    + pendingDouyin.size() + "…");
            startDouyinCapture("https://www.douyin.com/video/"
                    + pendingDouyin.get(pendingIndex), true);
            return;
        }
        if (!pendingDouyin.isEmpty()) {
            all.addAll(items);
            pendingDouyin.clear();
        }
        finishRead(items);
    }

    @Override
    public void onError(String message) {
        if (!all.isEmpty()) {
            log("抖音解析中断：" + message);
            finishRead(new ArrayList<VideoMeta>());
            return;
        }
        finishWithError(message);
    }

    private void setStatus(String text) {
        textStatus.setText(text);
    }

    private void log(String message) {
        String line = message == null ? "" : message.trim();
        if (!line.isEmpty()) {
            android.util.Log.i("VXAPP", line);
        }
        if (line.isEmpty() || textLog == null) {
            return;
        }
        String existing = textLog.getText().toString();
        String next = existing.isEmpty() ? line : existing + "\n" + line;
        String[] parts = next.split("\n");
        if (parts.length > 3) {
            StringBuilder builder = new StringBuilder();
            for (int index = parts.length - 3; index < parts.length; index++) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append(parts[index]);
            }
            next = builder.toString();
        }
        textLog.setText(next);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void setReading(boolean busy) {
        buttonRead.setEnabled(!busy);
        buttonLogin.setEnabled(!busy);
        spinnerPlatform.setEnabled(!busy);
        spinnerDate.setEnabled(!busy);
        buttonCancel.setEnabled(busy);
    }

    @Override
    protected void onDestroy() {
        try {
            if (capture != null) {
                capture.stop();
            }
        } catch (Exception ignored) {
        }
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
