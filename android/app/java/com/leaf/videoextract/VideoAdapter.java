package com.leaf.videoextract;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** ListView adapter: checkbox + title + meta line. */
final class VideoAdapter extends BaseAdapter {

    private final Context context;
    private final List<VideoMeta> items = new ArrayList<VideoMeta>();
    private final float density;

    VideoAdapter(Context context) {
        this.context = context;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    void setItems(List<VideoMeta> next) {
        items.clear();
        items.addAll(next);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    private int dp(float value) {
        return (int) (value * density + 0.5f);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        final VideoMeta video = items.get(position);
        LinearLayout row;
        CheckBox box;
        TextView title;
        TextView meta;
        if (convertView instanceof LinearLayout) {
            row = (LinearLayout) convertView;
            box = (CheckBox) row.getChildAt(0);
            LinearLayout texts = (LinearLayout) row.getChildAt(1);
            title = (TextView) texts.getChildAt(0);
            meta = (TextView) texts.getChildAt(1);
        } else {
            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(2), dp(8), dp(8), dp(8));
            row.setBackgroundColor(context.getColor(R.color.card));
            box = new CheckBox(context);
            box.setPadding(dp(4), 0, dp(4), 0);
            box.setButtonTintList(android.content.res.ColorStateList.valueOf(
                    context.getColor(R.color.accent)));
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            boxParams.gravity = Gravity.CENTER_VERTICAL;
            row.addView(box, boxParams);
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            title = new TextView(context);
            title.setTextColor(context.getColor(R.color.text));
            title.setTextSize(14f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            meta = new TextView(context);
            meta.setTextColor(context.getColor(R.color.muted));
            meta.setTextSize(11f);
            meta.setPadding(0, dp(3), 0, 0);
            texts.addView(title);
            texts.addView(meta);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(texts, textParams);
        }
        title.setText(video.safeTitle());
        meta.setText(video.platformLabel() + "  " + video.dateStr()
                + "  " + video.durationText() + "  ·  " + video.status);
        meta.setTextColor(statusColor(video.status));
        box.setOnCheckedChangeListener(null);
        box.setChecked(video.selected);
        box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                video.selected = checked;
            }
        });
        return row;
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
        if (status.startsWith("下载中") || status.startsWith("解析中")) {
            return context.getColor(R.color.amber);
        }
        if (status.startsWith("已跳过") || status.startsWith("已取消")) {
            return context.getColor(R.color.faint);
        }
        return context.getColor(R.color.muted);
    }
}