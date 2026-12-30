package com.dillon.aiusage.widget;

import android.content.Context;
import android.content.res.Configuration;

import com.dillon.aiusage.R;
import com.dillon.aiusage.data.PrefsStore;

public final class WidgetTheme {
    private WidgetTheme() {}

    public static final class Palette {
        public String name;
        public int rootBgRes;
        public int pillBgRes;
        public int appBg;
        public int appCard;
        public int appInner;
        public int textPrimary;
        public int textMuted;
        public int accent;
        public int barTrack;
        public int refreshTint;
        public boolean useMonoAccent;
    }

    public static Palette resolve(Context ctx, String themeName) {
        Palette p = new Palette();
        p.name = themeName != null ? themeName : PrefsStore.THEME_CRIMSON;
        boolean isNight = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (PrefsStore.THEME_BLOODGLASS.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_bloodglass;
            p.pillBgRes = R.drawable.pill_bg_bloodglass;
            p.appBg = 0xFF080609;
            p.appCard = 0xFF140B0F;
            p.appInner = 0xFF1F1117;
            p.textPrimary = 0xFFFFF1F2;
            p.textMuted = 0xFFFDA4AF;
            p.accent = 0xFFFF2E4C;
            p.barTrack = 0x33FFFFFF;
            p.refreshTint = 0xFFFDA4AF;
            p.useMonoAccent = true;
            return p;
        }
        if (PrefsStore.THEME_OLED.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_oled;
            p.pillBgRes = R.drawable.pill_bg_oled;
            p.appBg = 0xFF0A0C11;
            p.appCard = 0xFF131722;
            p.appInner = 0xFF1D2434;
            p.textPrimary = 0xFFF1F5F9;
            p.textMuted = 0xFF94A3B8;
            p.accent = 0xFF60A5FA;
            p.barTrack = 0xFF232A3B;
            p.refreshTint = 0xFFCBD5E1;
            return p;
        }
        if (PrefsStore.THEME_GLASS.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_glass;
            p.pillBgRes = R.drawable.pill_bg_glass;
            p.appBg = 0xFF0D111A;
            p.appCard = 0xFF171E2E;
            p.appInner = 0xFF222B40;
            p.textPrimary = 0xFFF8FAFC;
            p.textMuted = 0xFFCBD5E1;
            p.accent = 0xFF93C5FD;
            p.barTrack = 0x4DFFFFFF;
            p.refreshTint = 0xFFF8FAFC;
            return p;
        }
        if (PrefsStore.THEME_CYBER.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_cyber;
            p.pillBgRes = R.drawable.pill_bg_cyber;
            p.appBg = 0xFF090914;
            p.appCard = 0xFF121428;
            p.appInner = 0xFF1C203D;
            p.textPrimary = 0xFFECFEFF;
            p.textMuted = 0xFFA5B4FC;
            p.accent = 0xFF22D3EE;
            p.barTrack = 0xFF242847;
            p.refreshTint = 0xFF22D3EE;
            p.useMonoAccent = true;
            return p;
        }
        if (PrefsStore.THEME_EMERALD.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_emerald;
            p.pillBgRes = R.drawable.pill_bg_emerald;
            p.appBg = 0xFF060B08;
            p.appCard = 0xFF0C1611;
            p.appInner = 0xFF13241C;
            p.textPrimary = 0xFFECFDF5;
            p.textMuted = 0xFF6EE7B7;
            p.accent = 0xFF10B981;
            p.barTrack = 0xFF193226;
            p.refreshTint = 0xFF6EE7B7;
            p.useMonoAccent = true;
            return p;
        }
        if (PrefsStore.THEME_AMBER.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_amber;
            p.pillBgRes = R.drawable.pill_bg_amber;
            p.appBg = 0xFF0B0905;
            p.appCard = 0xFF141008;
            p.appInner = 0xFF221A0C;
            p.textPrimary = 0xFFFFFBEB;
            p.textMuted = 0xFFFCD34D;
            p.accent = 0xFFF59E0B;
            p.barTrack = 0xFF332610;
            p.refreshTint = 0xFFFCD34D;
            p.useMonoAccent = true;
            return p;
        }
        if (PrefsStore.THEME_LIGHT.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_light;
            p.pillBgRes = R.drawable.pill_bg_light;
            p.appBg = 0xFFF8FAFC;
            p.appCard = 0xFFFFFFFF;
            p.appInner = 0xFFE2E8F0;
            p.textPrimary = 0xFF0F172A;
            p.textMuted = 0xFF64748B;
            p.accent = 0xFF2563EB;
            p.barTrack = 0xFFCBD5E1;
            p.refreshTint = 0xFF475569;
            return p;
        }
        if (PrefsStore.THEME_YOU.equals(p.name)) {
            p.rootBgRes = R.drawable.widget_bg_you;
            p.pillBgRes = R.drawable.pill_bg_you;
            p.appBg = isNight ? ctx.getColor(android.R.color.system_neutral1_900) : ctx.getColor(android.R.color.system_neutral1_50);
            p.appCard = isNight ? ctx.getColor(android.R.color.system_neutral2_800) : 0xFFFFFFFF;
            p.appInner = isNight ? ctx.getColor(android.R.color.system_neutral2_700) : ctx.getColor(android.R.color.system_neutral2_100);
            p.textPrimary = ctx.getColor(R.color.you_text);
            p.textMuted = ctx.getColor(R.color.you_muted);
            p.accent = ctx.getColor(R.color.you_accent);
            p.barTrack = isNight ? 0xFF334155 : 0xFFCBD5E1;
            p.refreshTint = p.textMuted;
            return p;
        }

        // Default: Crimson Noir (Black & Red)
        p.rootBgRes = R.drawable.widget_bg_crimson;
        p.pillBgRes = R.drawable.pill_bg_crimson;
        p.appBg = 0xFF060608;
        p.appCard = 0xFF100C10;
        p.appInner = 0xFF1B1216;
        p.textPrimary = 0xFFFFF1F2;
        p.textMuted = 0xFFFDA4AF;
        p.accent = 0xFFEF233C;
        p.barTrack = 0xFF2A141A;
        p.refreshTint = 0xFFFDA4AF;
        p.useMonoAccent = true;
        return p;
    }

    public static int providerColor(Palette pal, String providerId, int fallback) {
        if (pal != null && pal.useMonoAccent) {
            if (PrefsStore.THEME_CRIMSON.equals(pal.name) || PrefsStore.THEME_BLOODGLASS.equals(pal.name)) {
                if ("codex".equalsIgnoreCase(providerId)) return 0xFFEF233C;
                if ("claude".equalsIgnoreCase(providerId) || "claudeAgent".equalsIgnoreCase(providerId)) return 0xFFFB7185;
                if ("antigravity".equalsIgnoreCase(providerId)) return 0xFFDC2626;
                return 0xFFF43F5E;
            }
            if (PrefsStore.THEME_EMERALD.equals(pal.name)) {
                if ("codex".equalsIgnoreCase(providerId)) return 0xFF10B981;
                if ("claude".equalsIgnoreCase(providerId) || "claudeAgent".equalsIgnoreCase(providerId)) return 0xFF34D399;
                if ("antigravity".equalsIgnoreCase(providerId)) return 0xFF059669;
                return 0xFF6EE7B7;
            }
            if (PrefsStore.THEME_AMBER.equals(pal.name)) {
                if ("codex".equalsIgnoreCase(providerId)) return 0xFFF59E0B;
                if ("claude".equalsIgnoreCase(providerId) || "claudeAgent".equalsIgnoreCase(providerId)) return 0xFFFBBF24;
                if ("antigravity".equalsIgnoreCase(providerId)) return 0xFFD97706;
                return 0xFFFCD34D;
            }
            if (PrefsStore.THEME_CYBER.equals(pal.name)) {
                if ("codex".equalsIgnoreCase(providerId)) return 0xFF22D3EE;
                if ("claude".equalsIgnoreCase(providerId) || "claudeAgent".equalsIgnoreCase(providerId)) return 0xFFE879F9;
                if ("antigravity".equalsIgnoreCase(providerId)) return 0xFF818CF8;
                return 0xFF38BDF8;
            }
        }
        return WidgetGraphics.colorForProvider(providerId, fallback);
    }
}
