package com.dillon.aiusage.widget;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.dillon.aiusage.model.UsageModels.DailyUsage;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class WidgetGraphics {
    private WidgetGraphics() {}

    public static int quotaFillColor(double usedPercent, int providerAccent) {
        if (usedPercent >= 95.0) {
            return 0xFFEF4444; // coral red
        }
        if (usedPercent >= 75.0) {
            return 0xFFF59E0B; // amber warning
        }
        return providerAccent;
    }

    public static Bitmap drawDot(int color, int sizePx) {
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        float r = sizePx / 2f;
        c.drawCircle(r, r, r, p);
        return bmp;
    }

    public static Bitmap drawRefreshIcon(int color, int sizePx) {
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f, sizePx * 0.11f));

        float pad = sizePx * 0.2f;
        RectF oval = new RectF(pad, pad, sizePx - pad, sizePx - pad);
        c.drawArc(oval, -45f, 275f, false, p);

        // Arrowhead at -45 deg (top-right)
        p.setStyle(Paint.Style.FILL);
        float ax = sizePx * 0.78f;
        float ay = sizePx * 0.26f;
        float hs = sizePx * 0.15f;
        android.graphics.Path tri = new android.graphics.Path();
        tri.moveTo(ax, ay + hs * 0.35f);
        tri.lineTo(ax, ay - hs);
        tri.lineTo(ax - hs, ay + hs * 0.2f);
        tri.close();
        c.drawPath(tri, p);
        return bmp;
    }

    public static Bitmap drawProgressBar(double fillPercent, int fillColor, int trackColor, int widthPx, int heightPx) {
        Bitmap bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float radius = heightPx / 2f;

        p.setColor(trackColor);
        c.drawRoundRect(new RectF(0f, 0f, widthPx, heightPx), radius, radius, p);

        double clamped = Math.max(0.0, Math.min(100.0, fillPercent));
        if (clamped > 0.0) {
            float fillW = (float) (widthPx * (clamped / 100.0));
            if (fillW < heightPx) {
                fillW = heightPx;
            }
            p.setColor(fillColor);
            c.drawRoundRect(new RectF(0f, 0f, fillW, heightPx), radius, radius, p);
        }
        return bmp;
    }

    public static Bitmap drawSevenDayChart(List<DailyUsage> daily, WidgetTheme.Palette pal, int widthPx, int heightPx) {
        Bitmap bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        if (daily == null || daily.isEmpty()) {
            return bmp;
        }

        double maxUsd = 1.0;
        for (DailyUsage d : daily) {
            if (d.costUsd > maxUsd) {
                maxUsd = d.costUsd;
            }
        }

        Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        labelPaint.setColor(pal.textMuted);
        labelPaint.setTextSize(heightPx * 0.16f);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setColor(pal.barTrack);
        gridPaint.setStrokeWidth(Math.max(1f, heightPx * 0.015f));

        float topPad = heightPx * 0.08f;
        float bottomLabelH = heightPx * 0.24f;
        float chartH = heightPx - topPad - bottomLabelH;
        float baselineY = topPad + chartH;

        c.drawLine(0f, baselineY, widthPx, baselineY, gridPaint);

        int count = daily.size();
        float slotW = widthPx / (float) count;
        float barW = Math.min(slotW * 0.56f, widthPx * 0.11f);
        float radius = Math.max(3f, barW * 0.22f);

        for (int i = 0; i < count; i++) {
            DailyUsage d = daily.get(i);
            float cx = slotW * i + slotW / 2f;
            float left = cx - barW / 2f;
            float right = cx + barW / 2f;

            // Background ghost bar
            barPaint.setColor(pal.barTrack);
            barPaint.setAlpha(90);
            c.drawRoundRect(new RectF(left, topPad, right, baselineY - 2f), radius, radius, barPaint);
            barPaint.setAlpha(255);

            float curBottom = baselineY - 2f;
            double total = d.costUsd;
            if (total > 0.001) {
                if (d.byProvider.isEmpty()) {
                    float h = Math.max(4f, (float) ((total / maxUsd) * (chartH - 4f)));
                    barPaint.setColor(pal.accent);
                    c.drawRoundRect(new RectF(left, curBottom - h, right, curBottom), radius, radius, barPaint);
                } else {
                    for (Map.Entry<String, Double> entry : d.byProvider.entrySet()) {
                        double val = entry.getValue();
                        if (val <= 0.0) continue;
                        float segH = Math.max(2f, (float) ((val / maxUsd) * (chartH - 4f)));
                        barPaint.setColor(WidgetTheme.providerColor(pal, entry.getKey(), pal.accent));
                        float segTop = Math.max(topPad, curBottom - segH);
                        c.drawRoundRect(new RectF(left, segTop, right, curBottom), radius * 0.7f, radius * 0.7f, barPaint);
                        curBottom = segTop - 1.5f;
                    }
                }
            }

            String dayInitial = dayLabel(d.day);
            c.drawText(dayInitial, cx, heightPx - heightPx * 0.04f, labelPaint);
        }

        return bmp;
    }

    public static int colorForProvider(String providerId, int fallback) {
        if ("codex".equalsIgnoreCase(providerId)) return 0xFF10B981;
        if ("claude".equalsIgnoreCase(providerId) || "claudeAgent".equalsIgnoreCase(providerId)) return 0xFFE87A54;
        if ("antigravity".equalsIgnoreCase(providerId)) return 0xFF60A5FA;
        if ("openrouter".equalsIgnoreCase(providerId)) return 0xFFA855F7;
        if ("anthropic_api".equalsIgnoreCase(providerId)) return 0xFFF97316;
        if ("openai_api".equalsIgnoreCase(providerId)) return 0xFF14B8A6;
        return fallback;
    }

    private static String dayLabel(String isoDate) {
        try {
            LocalDate ld = LocalDate.parse(isoDate);
            return ld.getDayOfWeek().getDisplayName(TextStyle.NARROW, Locale.US);
        } catch (Exception ignored) {
            return "";
        }
    }
}
