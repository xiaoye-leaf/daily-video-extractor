package com.leaf.videoextract;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 解析记录页：卡片列表，可再次去水印 / 复制 / 删除。 */
public final class HistoryActivity extends Activity {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeKit.wrap(base));
    }

    private HistoryStore store;
    private final List<HistoryStore.Entry> entries = new ArrayList<HistoryStore.Entry>();
    private Adapter adapter;
    private TextView emptyView;
    private ListView listView;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new HistoryStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(getColor(R.color.header));
        header.setPadding(dp(12), dp(10), dp(12), dp(10));

        Button back = smallButton("返回");
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(64), dp(32)));

        TextView title = new TextView(this);
        title.setText("解析记录");
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(16f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleParams);

        Button clear = smallButton("清空");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                store.clear();
                reload();
            }
        });
        header.addView(clear, new LinearLayout.LayoutParams(dp(64), dp(32)));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyView = new TextView(this);
        emptyView.setText("还没有记录。回主页面粘一条链接试试。");
        emptyView.setTextColor(getColor(R.color.muted));
        emptyView.setTextSize(12f);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(24), dp(40), dp(24), 0);
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(dp(12), dp(10), dp(12), dp(12));
        listView.setClipToPadding(false);
        adapter = new Adapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        reload();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Button smallButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(11.5f);
        button.setTextColor(getColor(R.color.text));
        button.setBackgroundResource(R.drawable.btn_ghost);
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        return button;
    }

    private void reload() {
        entries.clear();
        entries.addAll(store.load());
        adapter.notifyDataSetChanged();
        emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void copy(String text, String label) {
        try {
            ClipboardManager manager =
                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText("text", Valid.nn(text)));
                Toast.makeText(this, label, Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {
        }
    }

    private void reuse(HistoryStore.Entry entry) {
        Intent result = new Intent();
        result.putExtra("share", entry.text);
        setResult(RESULT_OK, result);
        finish();
    }

    private String stamp(long time) {
        if (time <= 0L) {
            return "";
        }
        SimpleDateFormat format =
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
        return format.format(new Date(time));
    }

    /** 列表适配器：标题 + 时间 + 四个操作。 */
    final class Adapter extends BaseAdapter {

        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public Object getItem(int position) {
            return entries.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            LinearLayout card = new LinearLayout(HistoryActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.card_soft);
            card.setPadding(dp(14), dp(12), dp(14), dp(10));
            card.setElevation(dp(2));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            cardParams.bottomMargin = dp(10);
            card.setLayoutParams(cardParams);

            final HistoryStore.Entry entry = entries.get(position);
            TextView text = new TextView(HistoryActivity.this);
            text.setText(entry.title == null || entry.title.isEmpty()
                    ? entry.text : entry.title);
            text.setTextColor(getColor(R.color.text));
            text.setTextSize(13f);
            text.setMaxLines(3);
            card.addView(text);

            TextView meta = new TextView(HistoryActivity.this);
            meta.setText("解析时间：" + stamp(entry.time));
            meta.setTextColor(getColor(R.color.faint));
            meta.setTextSize(10.5f);
            meta.setPadding(0, dp(6), 0, 0);
            card.addView(meta);

            LinearLayout actions = new LinearLayout(HistoryActivity.this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, dp(8), 0, 0);

            Button again = smallButton("去水印");
            again.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    reuse(entry);
                }
            });
            actions.addView(again, new LinearLayout.LayoutParams(0, dp(32), 1f));

            Button copyTitle = smallButton("文案提取");
            copyTitle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    copy(entry.title == null || entry.title.isEmpty()
                            ? entry.text : entry.title, "已复制文案");
                }
            });
            actions.addView(copyTitle, new LinearLayout.LayoutParams(0, dp(32), 1f));

            Button copyText = smallButton("复制");
            copyText.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    copy(entry.text, "已复制链接");
                }
            });
            actions.addView(copyText, new LinearLayout.LayoutParams(0, dp(32), 1f));

            Button remove = smallButton("删除");
            remove.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    store.remove(position);
                    reload();
                }
            });
            actions.addView(remove, new LinearLayout.LayoutParams(0, dp(32), 1f));

            card.addView(actions);
            return card;
        }
    }
}
