package com.leaf.videoextract;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/** 直连 GitHub：搜索仓库、浏览网页、看自己的仓库、下载文件。 */
public class GitHubActivity extends Activity {

    private static final String API = "https://api.github.com";
    private static final String UA = "video-extractor/1.0";
    private static final String PREFS = "github";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<String> rows = new ArrayList<String>();
    private final List<String> repos = new ArrayList<String>();
    private ArrayAdapter<String> adapter;
    private EditText input;
    private TextView status;
    private boolean showingMine = false;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ThemeKit.wrap(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setPadding(dp(14), dp(14), dp(14), 0);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("GitHub");
        title.setTextSize(19f);
        title.setTextColor(getColor(R.color.text));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button back = small("返回");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
        head.addView(back);
        root.addView(head);

        input = new EditText(this);
        input.setHint("搜索关键词，或 owner/repo");
        input.setTextSize(13f);
        input.setSingleLine(true);
        input.setTextColor(getColor(R.color.text));
        root.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button search = small("搜索");
        search.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                doSearch(input.getText().toString().trim());
            }
        });
        Button mine = small("我的仓库");
        mine.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                loadMine();
            }
        });
        Button web = small("网页版");
        web.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openWeb("https://github.com");
            }
        });
        Button token = small("令牌");
        token.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                askToken();
            }
        });
        actions.addView(search);
        actions.addView(mine);
        actions.addView(web);
        actions.addView(token);
        root.addView(actions);

        status = new TextView(this);
        status.setTextSize(11.5f);
        status.setTextColor(getColor(R.color.faint));
        status.setText("输入关键词搜索，或点“我的仓库”（需先填令牌）");
        root.addView(status);

        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows) {
            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convert, parent);
                item.setTextColor(getColor(R.color.text));
                item.setTextSize(13f);
                return item;
            }
        };
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < repos.size()) {
                    showRepo(repos.get(position));
                }
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        String preset = getIntent() == null ? null : getIntent().getStringExtra("q");
        if (preset != null && !preset.isEmpty()) {
            input.setText(preset);
            doSearch(preset);
        }
    }

    private String token() {
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString("token", "");
    }

    private void askToken() {
        final EditText field = new EditText(this);
        field.setHint("ghp_... 或 github_pat_...");
        field.setText(token());
        field.setTextSize(13f);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle("GitHub 令牌")
                .setMessage("只看公开仓库不需要令牌。要看自己的仓库、下载私有文件，填一个带 repo 权限的令牌。")
                .setView(field)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString("token", field.getText().toString().trim()).apply();
                        toast("已保存");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doSearch(final String query) {
        if (query.isEmpty()) {
            toast("先输入关键词");
            return;
        }
        showingMine = false;
        status.setText("搜索中…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = API + "/search/repositories?per_page=30&sort=stars&q="
                            + URLEncoder.encode(query, "UTF-8");
                    JSONObject root = new JSONObject(get(url));
                    JSONArray items = root.optJSONArray("items");
                    final List<String> names = new ArrayList<String>();
                    final List<String> lines = new ArrayList<String>();
                    for (int index = 0; items != null && index < items.length(); index++) {
                        JSONObject repo = items.optJSONObject(index);
                        if (repo == null) {
                            continue;
                        }
                        names.add(repo.optString("full_name", ""));
                        lines.add(repo.optString("full_name", "")
                                + "  ★" + repo.optInt("stargazers_count", 0)
                                + "\n" + repo.optString("description", ""));
                    }
                    show(names, lines, "找到 " + names.size() + " 个仓库");
                } catch (final Exception error) {
                    fail("搜索失败：" + error.getMessage());
                }
            }
        }).start();
    }

    private void loadMine() {
        if (token().isEmpty()) {
            askToken();
            return;
        }
        showingMine = true;
        status.setText("读取我的仓库…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray items = new JSONArray(get(API + "/user/repos?per_page=30&sort=updated"));
                    final List<String> names = new ArrayList<String>();
                    final List<String> lines = new ArrayList<String>();
                    for (int index = 0; index < items.length(); index++) {
                        JSONObject repo = items.optJSONObject(index);
                        if (repo == null) {
                            continue;
                        }
                        names.add(repo.optString("full_name", ""));
                        lines.add(repo.optString("full_name", "")
                                + (repo.optBoolean("private", false) ? "  (私有)" : "")
                                + "\n" + repo.optString("description", ""));
                    }
                    show(names, lines, "我的仓库 " + names.size() + " 个");
                } catch (final Exception error) {
                    fail("读取失败：" + error.getMessage());
                }
            }
        }).start();
    }

    private void show(final List<String> names, final List<String> lines, final String hint) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                repos.clear();
                repos.addAll(names);
                rows.clear();
                rows.addAll(lines);
                adapter.notifyDataSetChanged();
                status.setText(hint);
            }
        });
    }

    private void fail(final String message) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                status.setText(message);
            }
        });
    }

    private void showRepo(final String fullName) {
        new AlertDialog.Builder(this)
                .setTitle(fullName)
                .setItems(new String[]{"浏览网页", "浏览文件", "下载最新 Release", "复制仓库地址"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    openWeb("https://github.com/" + fullName);
                                } else if (which == 1) {
                                    browseFiles(fullName, "");
                                } else if (which == 2) {
                                    downloadRelease(fullName);
                                } else {
                                    android.content.ClipboardManager cm =
                                            (android.content.ClipboardManager) getSystemService(
                                                    Context.CLIPBOARD_SERVICE);
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                            "url", "https://github.com/" + fullName));
                                    toast("已复制");
                                }
                            }
                        })
                .show();
    }

    private void browseFiles(final String fullName, final String path) {
        status.setText("读取目录…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = API + "/repos/" + fullName + "/contents/"
                            + URLEncoder.encode(path, "UTF-8");
                    String body = get(url);
                    JSONArray items = new JSONArray(body);
                    final List<String> labels = new ArrayList<String>();
                    final List<String> kinds = new ArrayList<String>();
                    final List<String> paths = new ArrayList<String>();
                    for (int index = 0; index < items.length(); index++) {
                        JSONObject item = items.optJSONObject(index);
                        if (item == null) {
                            continue;
                        }
                        String type = item.optString("type", "");
                        String name = item.optString("name", "");
                        labels.add(("dir".equals(type) ? "[目录] " : "[文件] ") + name
                                + ("file".equals(type)
                                ? "  " + humanSize(item.optLong("size", 0)) : ""));
                        kinds.add(type);
                        paths.add(item.optString("path", name));
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(fullName + (path.isEmpty() ? "" : "/" + path));
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(path.isEmpty() ? fullName : path)
                                    .setItems(labels.toArray(new String[0]),
                                            new DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(DialogInterface dialog, int which) {
                                                    if ("dir".equals(kinds.get(which))) {
                                                        browseFiles(fullName, paths.get(which));
                                                    } else {
                                                        confirmDownload(fullName, paths.get(which));
                                                    }
                                                }
                                            })
                                    .setNegativeButton("关闭", null)
                                    .show();
                        }
                    });
                } catch (final Exception error) {
                    fail("读取目录失败：" + error.getMessage());
                }
            }
        }).start();
    }

    private void confirmDownload(final String fullName, final String path) {
        new AlertDialog.Builder(this)
                .setTitle("下载")
                .setMessage(path)
                .setPositiveButton("下载", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        download(fullName, path);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void download(final String fullName, final String path) {
        status.setText("下载中… " + path);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = "https://raw.githubusercontent.com/" + fullName + "/HEAD/" + path;
                    byte[] data = getBytes(url);
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    File dir = getExternalFilesDir("github");
                    if (dir == null) {
                        dir = getFilesDir();
                    }
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File target = new File(dir, name);
                    FileOutputStream out = new FileOutputStream(target);
                    out.write(data);
                    out.close();
                    final String done = "已保存 " + target.getAbsolutePath()
                            + "（" + humanSize(data.length) + "）";
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(done);
                        }
                    });
                } catch (final Exception error) {
                    fail("下载失败：" + error.getMessage());
                }
            }
        }).start();
    }

    private void downloadRelease(final String fullName) {
        status.setText("查 Release…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject release = new JSONObject(
                            get(API + "/repos/" + fullName + "/releases/latest"));
                    JSONArray assets = release.optJSONArray("assets");
                    final List<String> names = new ArrayList<String>();
                    final List<String> urls = new ArrayList<String>();
                    for (int index = 0; assets != null && index < assets.length(); index++) {
                        JSONObject asset = assets.optJSONObject(index);
                        if (asset == null) {
                            continue;
                        }
                        names.add(asset.optString("name", "")
                                + "  " + humanSize(asset.optLong("size", 0)));
                        urls.add(asset.optString("browser_download_url", ""));
                    }
                    if (names.isEmpty()) {
                        fail("这个仓库没有 Release 附件");
                        return;
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("最新 Release：" + release.optString("tag_name", ""));
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle("Release 附件")
                                    .setItems(names.toArray(new String[0]),
                                            new DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(DialogInterface dialog, int which) {
                                                    saveUrl(urls.get(which));
                                                }
                                            })
                                    .setNegativeButton("关闭", null)
                                    .show();
                        }
                    });
                } catch (final Exception error) {
                    fail("没有 Release：" + error.getMessage());
                }
            }
        }).start();
    }

    private void saveUrl(final String url) {
        status.setText("下载中…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] data = getBytes(url);
                    String name = url.substring(url.lastIndexOf('/') + 1);
                    int cut = name.indexOf('?');
                    if (cut > 0) {
                        name = name.substring(0, cut);
                    }
                    if (name.isEmpty()) {
                        name = "download.bin";
                    }
                    File dir = getExternalFilesDir("github");
                    if (dir == null) {
                        dir = getFilesDir();
                    }
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File target = new File(dir, name);
                    FileOutputStream out = new FileOutputStream(target);
                    out.write(data);
                    out.close();
                    final String done = "已保存 " + target.getAbsolutePath()
                            + "（" + humanSize(data.length) + "）";
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(done);
                        }
                    });
                } catch (final Exception error) {
                    fail("下载失败：" + error.getMessage());
                }
            }
        }).start();
    }

    private void openWeb(String url) {
        Intent intent = new Intent(this, WebActivity.class);
        intent.putExtra("url", url);
        startActivity(intent);
    }

    private String get(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        String token = token();
        if (!token.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }
        int code = conn.getResponseCode();
        InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String body = read(stream);
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code + " " + trim(body));
        }
        return body;
    }

    private byte[] getBytes(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code);
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        InputStream stream = conn.getInputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) > 0) {
            buffer.write(chunk, 0, read);
        }
        stream.close();
        return buffer.toByteArray();
    }

    private static String read(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) > 0) {
            buffer.write(chunk, 0, read);
        }
        stream.close();
        return new String(buffer.toByteArray(), "UTF-8");
    }

    private static String trim(String body) {
        String text = body == null ? "" : body.replace('\n', ' ').trim();
        return text.length() > 120 ? text.substring(0, 120) : text;
    }

    private static String humanSize(long size) {
        if (size < 1024) {
            return size + " B";
        }
        if (size < 1024 * 1024) {
            return (size / 1024) + " KB";
        }
        return String.format(java.util.Locale.US, "%.1f MB", size / 1048576.0);
    }

    private Button small(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12f);
        button.setAllCaps(false);
        return button;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}