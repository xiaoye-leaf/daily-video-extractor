package com.leaf.videoextract;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 解析记录：最近 50 条粘贴/解析过的链接。 */
final class HistoryStore {

    static final class Entry {
        String text = "";
        String title = "";
        String url = "";
        long time = 0L;
    }

    private static final int LIMIT = 50;
    private final SharedPreferences prefs;

    HistoryStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences("video_extract", Context.MODE_PRIVATE);
    }

    List<Entry> load() {
        List<Entry> entries = new ArrayList<Entry>();
        String raw = prefs.getString("history", "");
        if (raw == null || raw.isEmpty()) {
            return entries;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.optJSONObject(index);
                if (item == null) {
                    continue;
                }
                Entry entry = new Entry();
                entry.text = item.optString("text", "");
                entry.title = item.optString("title", "");
                entry.url = item.optString("url", "");
                entry.time = item.optLong("time", 0L);
                entries.add(entry);
            }
        } catch (Exception ignored) {
        }
        return entries;
    }

    void add(String text, String title, String url) {
        List<Entry> entries = load();
        for (int index = entries.size() - 1; index >= 0; index--) {
            if (entries.get(index).text.equals(text)) {
                entries.remove(index);
            }
        }
        Entry entry = new Entry();
        entry.text = text;
        entry.title = title;
        entry.url = url;
        entry.time = System.currentTimeMillis();
        entries.add(0, entry);
        while (entries.size() > LIMIT) {
            entries.remove(entries.size() - 1);
        }
        save(entries);
    }

    void remove(int position) {
        List<Entry> entries = load();
        if (position >= 0 && position < entries.size()) {
            entries.remove(position);
            save(entries);
        }
    }

    void clear() {
        prefs.edit().remove("history").apply();
    }

    private void save(List<Entry> entries) {
        JSONArray array = new JSONArray();
        for (Entry entry : entries) {
            JSONObject item = new JSONObject();
            try {
                item.put("text", entry.text);
                item.put("title", entry.title);
                item.put("url", entry.url);
                item.put("time", entry.time);
            } catch (Exception ignored) {
            }
            array.put(item);
        }
        prefs.edit().putString("history", array.toString()).apply();
    }
}