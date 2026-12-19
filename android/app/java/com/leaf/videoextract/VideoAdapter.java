package com.leaf.videoextract;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 批量列表：直接渲染进 LinearLayout（外层是 ScrollView，不用 ListView）。 */
final class VideoAdapter {

    private final Context context;
    private final LinearLayout container;
    private final List<VideoMeta> items = new ArrayList<VideoMeta>();
    private final Map<String, TextView> statusViews = new HashMap<String, TextView>();
    private final Map<String, CheckBox> boxes = new HashMap<String, CheckBox>();
    private final float density;

    VideoAdapter(Context context, LinearLayout container) {
        this.context = context;
        this.container = container;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }

    void setItems(List<VideoMeta> next) {
        items.clear();
        items.addAll(next);
        container.removeAllViews();
        statusViews.clear();
        boxes.clear();
        for (final VideoMeta video : items) {
            container.addView(buildRow(video));
        }
    }

    void notifyDataSetChanged() {
        for (VideoMeta video : items) {
            CheckBox box = boxes.get(video.key());
            if (box != null) {
                box.setOnCheckedChangeListener(null);
                box.setChecked(video.selected);
                attachToggle(box, video);
            }
            TextView status = statusViews.get(video.key());
            if (status != null) {
                status.setText(video.platformLabel() + "  " + video.dateStr()
                        + "  " + video.durationText() + "  ·  " + video.status);
                status.setTextColor(statusColor(video.status));
            }
        }
    }

    private void attachToggle(final CheckBox box, final VideoMeta video) {
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                video.selected = checked;
            }
        });
    }

    private View buildRow(final VideoMeta video) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(2), dp(8), dp(2), dp(8));

        final CheckBox box = new CheckBox(context);
        box.setPadding(dp(4), 0, dp(4), 0);
        box.setButtonTintList(android.content.res.ColorStateList.valueOf(
                context.getColor(R.color.accent)));
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        boxParams.gravity = Gravity.CENTER_VERTICAL;
        row.addView(box, boxParams);
        box.setChecked(video.selected);
        attachToggle(box, video);
        boxes.put(video.key(), box);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText(video.safeTitle());
        title.setTextColor(context.getColor(R.color.text));
        title.setTextSize(14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setMaxLines(2);
        TextView meta = new TextView(context);
        meta.setText(video.platformLabel() + "  " + video.dateStr()
                + "  " + video.durationText() + "  ·  " + video.status);
        meta.setTextColor(statusColor(video.status));
        meta.setTextSize(11f);
        meta.setPadding(0, dp(3), 0, 0);
        texts.addView(title);
        texts.addView(meta);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusViews.put(video.key(), meta);

        View line = new View(context);
        line.setBackgroundColor(context.getColor(R.color.border));
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(row);
        wrapper.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return wrapper;
    }

    private int statusColor(String status) {
        if (status == null) {
            return context.getColor(R.color.muted);
        }
        if (status.startsWith("已完成")) {
            return context.getColor(R.color.green);
        }
        if (status.startsWith("失败")) {
            return context.getColor(R.color.red);
        }
        if (status.startsWith("下载中") || status.startsWith("解析中")
                || status.startsWith("等待中")) {
            return context.getColor(R.color.amber);
        }
        if (status.startsWith("已跳过") || status.startsWith("已取消")) {
            return context.getColor(R.color.faint);
        }
        return context.getColor(R.color.muted);
    }
}