package com.dillon.aiusage.widget;

import android.content.Context;
import android.content.res.Configuration;

import com.dillon.aiusage.R;
import com.dillon.aiusage.data.PrefsStore;

public final class WidgetTheme {
    private WidgetTheme() {}

    public static final class Palette {
        public int rootBgRes;
        public int pillBgRes;
        public int textPrimary;
        public int textMuted;
        public int accent;
        public int barTrack;
        public int refreshTint;
    }

    public static Palette resolve(Context ctx, String themeName) {
        Palette p = new Palette();
        boolean isNight = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (PrefsStore.THEME_OLED.equals(themeName)) {
            p.rootBgRes = R.drawable.widget_bg_oled;
            p.pillBgRes = R.drawable.pill_bg_oled;
            p.textPrimary = 0xFFF1F5F9;
            p.textMuted = 0xFF94A3B8;
            p.accent = 0xFF60A5FA;
            p.barTrack = 0xFF232A3B;
            p.refreshTint = 0xFFCBD5E1;
            return p;
        }
        if (PrefsStore.THEME_GLASS.equals(themeName)) {
            p.rootBgRes = R.drawable.widget_bg_glass;
            p.pillBgRes = R.drawable.pill_bg_glass;
            p.textPrimary = 0xFFF8FAFC;
            p.textMuted = 0xFFCBD5E1;
            p.accent = 0xFF93C5FD;
            p.barTrack = 0x4DFFFFFF;
            p.refreshTint = 0xFFF8FAFC;
            return p;
        }
        if (PrefsStore.THEME_LIGHT.equals(themeName)) {
            p.rootBgRes = R.drawable.widget_bg_light;
            p.pillBgRes = R.drawable.pill_bg_light;
            p.textPrimary = 0xFF0F172A;
            p.textMuted = 0xFF64748B;
            p.accent = 0xFF2563EB;
            p.barTrack = 0xFFCBD5E1;
            p.refreshTint = 0xFF475569;
            return p;
        }

        // Material You (Dynamic system colors on Android 12+)
        p.rootBgRes = R.drawable.widget_bg_you;
        p.pillBgRes = R.drawable.pill_bg_you;
        p.textPrimary = ctx.getColor(R.color.you_text);
        p.textMuted = ctx.getColor(R.color.you_muted);
        p.accent = ctx.getColor(R.color.you_accent);
        p.barTrack = isNight ? 0xFF334155 : 0xFFCBD5E1;
        p.refreshTint = p.textMuted;
        return p;
    }
}
