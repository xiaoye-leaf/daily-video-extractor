package com.leaf.videoextract;

import android.content.Context;
import android.content.res.Configuration;

/** 主题：0 跟随系统 / 1 浅色 / 2 深色，通过覆写 uiMode 让 values-night 生效。 */
final class ThemeKit {

    static final int FOLLOW = 0;
    static final int LIGHT = 1;
    static final int DARK = 2;

    private ThemeKit() {
    }

    static Context wrap(Context base) {
        int mode;
        try {
            mode = new Store(base).themeMode();
        } catch (Exception error) {
            return base;
        }
        if (mode == FOLLOW) {
            return base;
        }
        Configuration config = new Configuration(
                base.getResources().getConfiguration());
        config.uiMode &= ~Configuration.UI_MODE_NIGHT_MASK;
        config.uiMode |= mode == DARK
                ? Configuration.UI_MODE_NIGHT_YES
                : Configuration.UI_MODE_NIGHT_NO;
        return base.createConfigurationContext(config);
    }

    static String label(int mode) {
        if (mode == DARK) {
            return "夜间";
        }
        if (mode == LIGHT) {
            return "日间";
        }
        return "跟随";
    }
}