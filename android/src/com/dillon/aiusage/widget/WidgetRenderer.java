package com.dillon.aiusage.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import com.dillon.aiusage.R;
import com.dillon.aiusage.data.PrefsStore;
import com.dillon.aiusage.model.UsageModels.ModelUsage;
import com.dillon.aiusage.model.UsageModels.ProviderUsage;
import com.dillon.aiusage.model.UsageModels.QuotaWindow;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.ui.MainActivity;
import com.dillon.aiusage.util.FormatUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class WidgetRenderer {
    private static final int[] CARD_IDS = {R.id.card_0, R.id.card_1, R.id.card_2, R.id.card_3};
    private static final int[] CARD_NAMES = {R.id.c0_name, R.id.c1_name, R.id.c2_name, R.id.c3_name};
    private static final int[] CARD_W1_LBL = {R.id.c0_w1_lbl, R.id.c1_w1_lbl, R.id.c2_w1_lbl, R.id.c3_w1_lbl};
    private static final int[] CARD_W1_RST = {R.id.c0_w1_rst, R.id.c1_w1_rst, R.id.c2_w1_rst, R.id.c3_w1_rst};
    private static final int[] CARD_BAR1 = {R.id.c0_bar1, R.id.c1_bar1, R.id.c2_bar1, R.id.c3_bar1};
    private static final int[] CARD_W2_ROW = {R.id.c0_w2_row, R.id.c1_w2_row, R.id.c2_w2_row, R.id.c3_w2_row};
    private static final int[] CARD_W2_LBL = {R.id.c0_w2_lbl, R.id.c1_w2_lbl, R.id.c2_w2_lbl, R.id.c3_w2_lbl};
    private static final int[] CARD_W2_RST = {R.id.c0_w2_rst, R.id.c1_w2_rst, R.id.c2_w2_rst, R.id.c3_w2_rst};
    private static final int[] CARD_BAR2 = {R.id.c0_bar2, R.id.c1_bar2, R.id.c2_bar2, R.id.c3_bar2};
    private static final int[] CARD_FOOT = {R.id.c0_foot, R.id.c1_foot, R.id.c2_foot, R.id.c3_foot};

    private static final int[] ROW_IDS = {R.id.row_0, R.id.row_1, R.id.row_2, R.id.row_3};
    private static final int[] ROW_NAMES = {R.id.r0_name, R.id.r1_name, R.id.r2_name, R.id.r3_name};
    private static final int[] ROW_VALS = {R.id.r0_val, R.id.r1_val, R.id.r2_val, R.id.r3_val};
    private static final int[] ROW_BARS = {R.id.r0_bar, R.id.r1_bar, R.id.r2_bar, R.id.r3_bar};

    private static final int[] STRIP_IDS = {R.id.s0, R.id.s1, R.id.s2, R.id.s3};
    private static final int[] STRIP_NAMES = {R.id.s0_name, R.id.s1_name, R.id.s2_name, R.id.s3_name};
    private static final int[] STRIP_PCTS = {R.id.s0_pct, R.id.s1_pct, R.id.s2_pct, R.id.s3_pct};
    private static final int[] STRIP_BARS = {R.id.s0_bar, R.id.s1_bar, R.id.s2_bar, R.id.s3_bar};

    private WidgetRenderer() {}

    public static RemoteViews renderDashboard(
            Context ctx,
            AppWidgetManager mgr,
            int widgetId,
            UsageSnapshot snap,
            boolean isRefreshing
    ) {
        PrefsStore prefs = new PrefsStore(ctx);
        WidgetTheme.Palette pal = WidgetTheme.resolve(ctx, prefs.getWidgetTheme());
        Bundle opts = mgr.getAppWidgetOptions(widgetId);
        int minW = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280) : 280;
        int minH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130) : 130;

        boolean compact = minW < 230 || minH < 110;
        boolean expanded = !compact && minH >= 205;

        int layoutRes = compact
                ? R.layout.widget_dashboard_compact
                : (expanded ? R.layout.widget_dashboard_expanded : R.layout.widget_dashboard);

        RemoteViews views = new RemoteViews(ctx.getPackageName(), layoutRes);
        applyHeaderAndChrome(ctx, views, pal, prefs, snap, isRefreshing, compact);

        if (compact) {
            bindCompactRows(views, pal, prefs, snap);
        } else {
            bindProviderCards(views, pal, prefs, snap);
            if (expanded) {
                bindExpandedSection(views, pal, prefs, snap);
            }
        }
        return views;
    }

    public static RemoteViews renderStrip(Context ctx, UsageSnapshot snap, boolean isRefreshing) {
        PrefsStore prefs = new PrefsStore(ctx);
        WidgetTheme.Palette pal = WidgetTheme.resolve(ctx, prefs.getWidgetTheme());
        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_strip);

        views.setInt(R.id.widget_root, "setBackgroundResource", pal.rootBgRes);
        views.setTextColor(R.id.tv_spend, pal.accent);
        views.setImageViewBitmap(R.id.btn_refresh, WidgetGraphics.drawRefreshIcon(pal.refreshTint, 56));

        wireClickIntents(ctx, views);

        if (prefs.isShowSpendOnWidget() && !snap.providers.isEmpty()) {
            views.setViewVisibility(R.id.tv_spend, View.VISIBLE);
            views.setTextViewText(R.id.tv_spend, isRefreshing ? "..." : FormatUtil.formatUsd(snap.todayCostUsd));
        } else {
            views.setViewVisibility(R.id.tv_spend, View.GONE);
        }

        long nowMs = System.currentTimeMillis();
        boolean showRem = prefs.isShowRemaining();
        int count = Math.min(4, snap.providers.size());

        if (count == 0) {
            for (int i = 0; i < 4; i++) {
                views.setViewVisibility(STRIP_IDS[i], i == 0 ? View.VISIBLE : View.GONE);
            }
            views.setInt(STRIP_IDS[0], "setBackgroundResource", pal.pillBgRes);
            views.setTextViewText(STRIP_NAMES[0], "AI Usage");
            views.setTextColor(STRIP_NAMES[0], pal.textPrimary);
            views.setTextViewText(STRIP_PCTS[0], "Tap to setup");
            views.setTextColor(STRIP_PCTS[0], pal.textMuted);
            views.setImageViewBitmap(STRIP_BARS[0], WidgetGraphics.drawProgressBar(0, pal.accent, pal.barTrack, 200, 10));
            return views;
        }

        for (int i = 0; i < 4; i++) {
            if (i >= count) {
                views.setViewVisibility(STRIP_IDS[i], View.GONE);
                continue;
            }
            views.setViewVisibility(STRIP_IDS[i], View.VISIBLE);
            views.setInt(STRIP_IDS[i], "setBackgroundResource", pal.pillBgRes);
            ProviderUsage p = snap.providers.get(i);
            int pColor = WidgetTheme.providerColor(pal, p.id, FormatUtil.parseColorSafe(p.accentHex, pal.accent));
            views.setTextViewText(STRIP_NAMES[i], shortProviderName(p.name));
            views.setTextColor(STRIP_NAMES[i], pal.textPrimary);

            QuotaWindow primary = pickHighlightWindow(p, nowMs);
            if (primary != null) {
                double used = effectiveUsedPercent(primary, nowMs);
                double disp = showRem ? Math.max(0.0, 100.0 - used) : used;
                String prefix = "weekly".equals(primary.kind) ? "W " : "";
                views.setTextViewText(STRIP_PCTS[i], prefix + Math.round(disp) + "%");
                views.setTextColor(STRIP_PCTS[i], used >= 95.0 ? 0xFFEF4444 : pal.textMuted);
                int barColor = WidgetGraphics.quotaFillColor(used, pColor);
                double barPct = showRem ? Math.max(0.0, 100.0 - used) : used;
                views.setImageViewBitmap(STRIP_BARS[i], WidgetGraphics.drawProgressBar(barPct, barColor, pal.barTrack, 180, 10));
            } else {
                views.setTextViewText(STRIP_PCTS[i], FormatUtil.formatUsd(p.todayCostUsd));
                views.setTextColor(STRIP_PCTS[i], pal.textMuted);
                views.setImageViewBitmap(STRIP_BARS[i], WidgetGraphics.drawProgressBar(100, pColor, pal.barTrack, 180, 10));
            }
        }
        return views;
    }

    private static void applyHeaderAndChrome(
            Context ctx,
            RemoteViews views,
            WidgetTheme.Palette pal,
            PrefsStore prefs,
            UsageSnapshot snap,
            boolean isRefreshing,
            boolean compact
    ) {
        views.setInt(R.id.widget_root, "setBackgroundResource", pal.rootBgRes);
        views.setTextColor(R.id.tv_title, pal.textPrimary);
        views.setTextColor(R.id.tv_status, pal.textMuted);
        views.setTextColor(R.id.tv_spend, pal.accent);
        views.setImageViewBitmap(R.id.btn_refresh, WidgetGraphics.drawRefreshIcon(pal.refreshTint, 56));

        wireClickIntents(ctx, views);

        long nowMs = System.currentTimeMillis();
        int dotColor;
        String statusText;
        if (isRefreshing) {
            dotColor = pal.accent;
            statusText = "Refreshing...";
        } else if ("unconfigured".equals(snap.sourceStatus)) {
            dotColor = 0xFFF59E0B;
            statusText = "Tap to pair";
        } else if ("offline".equals(snap.sourceStatus)) {
            dotColor = 0xFFEF4444;
            statusText = "Offline";
        } else if (snap.stale || "cached".equals(snap.sourceStatus)) {
            dotColor = 0xFFF59E0B;
            String age = FormatUtil.formatAge(snap.generatedAtMs, nowMs);
            statusText = age.isEmpty() ? "Cached" : "Cached · " + age;
        } else {
            dotColor = 0xFF10B981;
            String age = FormatUtil.formatAge(snap.generatedAtMs, nowMs);
            statusText = (age.isEmpty() || "now".equals(age)) ? "Live" : age;
        }

        views.setImageViewBitmap(R.id.iv_status_dot, WidgetGraphics.drawDot(dotColor, 18));
        views.setTextViewText(R.id.tv_status, statusText);

        if (prefs.isShowSpendOnWidget() && !snap.providers.isEmpty()) {
            views.setViewVisibility(R.id.tv_spend, View.VISIBLE);
            String spend = compact
                    ? FormatUtil.formatUsd(snap.todayCostUsd)
                    : (FormatUtil.formatUsd(snap.todayCostUsd) + " · " + FormatUtil.formatUsd(snap.weekCostUsd) + " 7d");
            views.setTextViewText(R.id.tv_spend, spend);
        } else {
            views.setViewVisibility(R.id.tv_spend, View.GONE);
        }
    }

    private static void bindCompactRows(
            RemoteViews views,
            WidgetTheme.Palette pal,
            PrefsStore prefs,
            UsageSnapshot snap
    ) {
        long nowMs = System.currentTimeMillis();
        boolean showRem = prefs.isShowRemaining();

        if (snap.providers.isEmpty()) {
            for (int i = 0; i < 4; i++) {
                views.setViewVisibility(ROW_IDS[i], i == 0 ? View.VISIBLE : View.GONE);
            }
            views.setTextViewText(ROW_NAMES[0], "Tap to connect");
            views.setTextColor(ROW_NAMES[0], pal.textPrimary);
            views.setTextViewText(ROW_VALS[0], "PC or API key");
            views.setTextColor(ROW_VALS[0], pal.textMuted);
            views.setImageViewBitmap(ROW_BARS[0], WidgetGraphics.drawProgressBar(0, pal.accent, pal.barTrack, 240, 12));
            return;
        }

        int count = Math.min(4, snap.providers.size());
        for (int i = 0; i < 4; i++) {
            if (i >= count) {
                views.setViewVisibility(ROW_IDS[i], View.GONE);
                continue;
            }
            views.setViewVisibility(ROW_IDS[i], View.VISIBLE);
            ProviderUsage p = snap.providers.get(i);
            int pColor = WidgetTheme.providerColor(pal, p.id, FormatUtil.parseColorSafe(p.accentHex, pal.accent));
            views.setTextViewText(ROW_NAMES[i], shortProviderName(p.name));
            views.setTextColor(ROW_NAMES[i], pal.textPrimary);

            QuotaWindow w = pickHighlightWindow(p, nowMs);
            if (w != null) {
                double used = effectiveUsedPercent(w, nowMs);
                double disp = showRem ? Math.max(0.0, 100.0 - used) : used;
                String rst = FormatUtil.formatCountdown(w.resetsAtMs, nowMs);
                String val = shortWindowLabel(w) + " " + Math.round(disp) + "%" + (rst.isEmpty() ? "" : " · " + rst);
                views.setTextViewText(ROW_VALS[i], val);
                views.setTextColor(ROW_VALS[i], used >= 95.0 ? 0xFFEF4444 : pal.textMuted);
                double barPct = showRem ? Math.max(0.0, 100.0 - used) : used;
                views.setImageViewBitmap(ROW_BARS[i],
                        WidgetGraphics.drawProgressBar(barPct, WidgetGraphics.quotaFillColor(used, pColor), pal.barTrack, 260, 12));
            } else {
                String txt = p.extraFoot != null && !p.extraFoot.isEmpty()
                        ? p.extraFoot
                        : FormatUtil.formatUsd(p.todayCostUsd) + " today";
                views.setTextViewText(ROW_VALS[i], txt);
                views.setTextColor(ROW_VALS[i], pal.textMuted);
                views.setImageViewBitmap(ROW_BARS[i], WidgetGraphics.drawProgressBar(100, pColor, pal.barTrack, 260, 12));
            }
        }
    }

    private static void bindProviderCards(
            RemoteViews views,
            WidgetTheme.Palette pal,
            PrefsStore prefs,
            UsageSnapshot snap
    ) {
        long nowMs = System.currentTimeMillis();
        boolean showRem = prefs.isShowRemaining();

        if (snap.providers.isEmpty()) {
            for (int i = 0; i < 4; i++) {
                views.setViewVisibility(CARD_IDS[i], i == 0 ? View.VISIBLE : View.GONE);
            }
            views.setInt(CARD_IDS[0], "setBackgroundResource", pal.pillBgRes);
            views.setTextViewText(CARD_NAMES[0], "Setup Required");
            views.setTextColor(CARD_NAMES[0], pal.textPrimary);
            views.setTextViewText(CARD_W1_LBL[0], "Tap widget to pair with PC or add OpenRouter / Anthropic / OpenAI keys");
            views.setTextColor(CARD_W1_LBL[0], pal.textMuted);
            views.setTextViewText(CARD_W1_RST[0], "");
            views.setImageViewBitmap(CARD_BAR1[0], WidgetGraphics.drawProgressBar(0, pal.accent, pal.barTrack, 280, 12));
            views.setViewVisibility(CARD_W2_ROW[0], View.GONE);
            views.setViewVisibility(CARD_BAR2[0], View.GONE);
            views.setTextViewText(CARD_FOOT[0], "No data yet");
            views.setTextColor(CARD_FOOT[0], pal.textMuted);
            return;
        }

        int count = Math.min(4, snap.providers.size());
        for (int i = 0; i < 4; i++) {
            if (i >= count) {
                views.setViewVisibility(CARD_IDS[i], View.GONE);
                continue;
            }
            views.setViewVisibility(CARD_IDS[i], View.VISIBLE);
            views.setInt(CARD_IDS[i], "setBackgroundResource", pal.pillBgRes);

            ProviderUsage p = snap.providers.get(i);
            int pColor = WidgetTheme.providerColor(pal, p.id, FormatUtil.parseColorSafe(p.accentHex, pal.accent));
            views.setTextViewText(CARD_NAMES[i], shortProviderName(p.name));
            views.setTextColor(CARD_NAMES[i], pal.textPrimary);

            List<QuotaWindow> pair = pickTopTwoWindows(p);
            if (!pair.isEmpty()) {
                QuotaWindow w1 = pair.get(0);
                double u1 = effectiveUsedPercent(w1, nowMs);
                double d1 = showRem ? Math.max(0.0, 100.0 - u1) : u1;
                views.setTextViewText(CARD_W1_LBL[i], shortWindowLabel(w1) + " " + Math.round(d1) + "%");
                views.setTextColor(CARD_W1_LBL[i], u1 >= 95.0 ? 0xFFEF4444 : pal.textPrimary);
                views.setTextViewText(CARD_W1_RST[i], FormatUtil.formatCountdown(w1.resetsAtMs, nowMs));
                views.setTextColor(CARD_W1_RST[i], pal.textMuted);
                double bar1 = showRem ? Math.max(0.0, 100.0 - u1) : u1;
                views.setImageViewBitmap(CARD_BAR1[i],
                        WidgetGraphics.drawProgressBar(bar1, WidgetGraphics.quotaFillColor(u1, pColor), pal.barTrack, 240, 14));
            } else {
                views.setTextViewText(CARD_W1_LBL[i], "API Spend");
                views.setTextColor(CARD_W1_LBL[i], pal.textPrimary);
                views.setTextViewText(CARD_W1_RST[i], FormatUtil.formatUsd(p.todayCostUsd));
                views.setTextColor(CARD_W1_RST[i], pal.textMuted);
                views.setImageViewBitmap(CARD_BAR1[i], WidgetGraphics.drawProgressBar(100, pColor, pal.barTrack, 240, 14));
            }

            if (pair.size() >= 2) {
                views.setViewVisibility(CARD_W2_ROW[i], View.VISIBLE);
                views.setViewVisibility(CARD_BAR2[i], View.VISIBLE);
                QuotaWindow w2 = pair.get(1);
                double u2 = effectiveUsedPercent(w2, nowMs);
                double d2 = showRem ? Math.max(0.0, 100.0 - u2) : u2;
                views.setTextViewText(CARD_W2_LBL[i], shortWindowLabel(w2) + " " + Math.round(d2) + "%");
                views.setTextColor(CARD_W2_LBL[i], u2 >= 95.0 ? 0xFFEF4444 : pal.textPrimary);
                views.setTextViewText(CARD_W2_RST[i], FormatUtil.formatCountdown(w2.resetsAtMs, nowMs));
                views.setTextColor(CARD_W2_RST[i], pal.textMuted);
                double bar2 = showRem ? Math.max(0.0, 100.0 - u2) : u2;
                views.setImageViewBitmap(CARD_BAR2[i],
                        WidgetGraphics.drawProgressBar(bar2, WidgetGraphics.quotaFillColor(u2, pColor), pal.barTrack, 240, 14));
            } else {
                views.setViewVisibility(CARD_W2_ROW[i], View.GONE);
                views.setViewVisibility(CARD_BAR2[i], View.GONE);
            }

            String foot;
            if (p.extraFoot != null && !p.extraFoot.isEmpty()) {
                foot = p.extraFoot;
            } else if (p.todayCostUsd > 0.005) {
                foot = FormatUtil.formatUsd(p.todayCostUsd) + " today";
            } else if (p.weekCostUsd > 0.005) {
                foot = FormatUtil.formatUsd(p.weekCostUsd) + " 7d";
            } else {
                foot = "No usage today";
            }
            views.setTextViewText(CARD_FOOT[i], foot);
            views.setTextColor(CARD_FOOT[i], pal.textMuted);
        }
    }

    private static void bindExpandedSection(
            RemoteViews views,
            WidgetTheme.Palette pal,
            PrefsStore prefs,
            UsageSnapshot snap
    ) {
        views.setInt(R.id.chart_box, "setBackgroundResource", pal.pillBgRes);
        views.setTextColor(R.id.tv_chart_title, pal.textPrimary);
        views.setTextColor(R.id.tv_chart_summary, pal.textMuted);
        views.setTextColor(R.id.tv_models, pal.textMuted);

        if (snap.daily.isEmpty()) {
            views.setViewVisibility(R.id.chart_box, View.GONE);
            return;
        }
        views.setViewVisibility(R.id.chart_box, View.VISIBLE);

        String sum = FormatUtil.formatUsd(snap.weekCostUsd) + " 7d · "
                + FormatUtil.formatTokens(snap.weekTotalTokens) + " tok"
                + (snap.weekCacheSavingsUsd > 1.0 ? (" · " + FormatUtil.formatUsd(snap.weekCacheSavingsUsd) + " saved") : "");
        views.setTextViewText(R.id.tv_chart_summary, sum);
        views.setImageViewBitmap(R.id.iv_chart, WidgetGraphics.drawSevenDayChart(snap.daily, pal, 480, 130));

        List<ModelUsage> models = snap.modelsToday.isEmpty() ? snap.modelsWeek : snap.modelsToday;
        if (models.isEmpty()) {
            views.setViewVisibility(R.id.tv_models, View.GONE);
        } else {
            views.setViewVisibility(R.id.tv_models, View.VISIBLE);
            StringBuilder sb = new StringBuilder(snap.modelsToday.isEmpty() ? "Top 7d: " : "Today: ");
            int limit = Math.min(3, models.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append(" · ");
                ModelUsage m = models.get(i);
                sb.append(m.model).append(" (").append(FormatUtil.formatUsd(m.costUsd)).append(")");
            }
            views.setTextViewText(R.id.tv_models, sb.toString());
        }
    }

    private static void wireClickIntents(Context ctx, RemoteViews views) {
        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                ctx, 100, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, openPi);

        Intent refreshIntent = new Intent(ctx, WidgetActionReceiver.class);
        refreshIntent.setAction(WidgetActionReceiver.ACTION_REFRESH);
        PendingIntent refreshPi = PendingIntent.getBroadcast(
                ctx, 101, refreshIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.btn_refresh, refreshPi);
    }

    private static QuotaWindow pickHighlightWindow(ProviderUsage p, long nowMs) {
        if (p.windows.isEmpty()) return null;
        // Prefer the highest active usage window, or first session window
        QuotaWindow best = p.windows.get(0);
        double bestScore = -1.0;
        for (QuotaWindow w : p.windows) {
            double used = effectiveUsedPercent(w, nowMs);
            if (used > bestScore) {
                bestScore = used;
                best = w;
            }
        }
        return best;
    }

    private static List<QuotaWindow> pickTopTwoWindows(ProviderUsage p) {
        List<QuotaWindow> out = new ArrayList<>();
        if (p.windows.isEmpty()) return out;
        if (p.windows.size() <= 2) {
            out.addAll(p.windows);
            return out;
        }
        // For Antigravity (4 windows: gemini-5h, gemini-weekly, 3p-5h, 3p-weekly), show Gem 5h + whichever other has highest usage
        out.add(p.windows.get(0));
        QuotaWindow bestOther = p.windows.get(1);
        for (int i = 1; i < p.windows.size(); i++) {
            QuotaWindow cand = p.windows.get(i);
            if (cand.usedPercent > bestOther.usedPercent) {
                bestOther = cand;
            }
        }
        out.add(bestOther);
        return out;
    }

    private static double effectiveUsedPercent(QuotaWindow w, long nowMs) {
        if (w.resetsAtMs > 0L && nowMs >= w.resetsAtMs) {
            return 0.0;
        }
        return w.usedPercent;
    }

    private static String shortProviderName(String name) {
        if ("Antigravity".equalsIgnoreCase(name)) return "Gemini/AG";
        return name;
    }

    private static String shortWindowLabel(QuotaWindow w) {
        if (w.id != null) {
            if ("gemini-5h".equals(w.id)) return "Gem 5h";
            if ("gemini-weekly".equals(w.id)) return "Gem Wk";
            if ("3p-5h".equals(w.id)) return "3P 5h";
            if ("3p-weekly".equals(w.id)) return "3P Wk";
            if ("credits".equals(w.id)) return "Used";
        }
        if ("session".equalsIgnoreCase(w.kind)) return "5h";
        if ("weekly".equalsIgnoreCase(w.kind)) return "Wk";
        return w.label;
    }
}
