package com.dillon.aiusage.util;

import android.graphics.Color;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class FormatUtil {
    private static final DateTimeFormatter LOCAL_TIME_FMT =
            DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US).withZone(ZoneId.systemDefault());

    private FormatUtil() {}

    public static long parseIsoMillis(String iso) {
        if (iso == null || iso.isEmpty() || "null".equals(iso)) {
            return 0L;
        }
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    public static String formatCountdown(long resetEpochMs, long nowMs) {
        if (resetEpochMs <= 0L) {
            return "";
        }
        long diffMs = resetEpochMs - nowMs;
        if (diffMs <= 0L) {
            return "Reset";
        }
        long totalMins = diffMs / 60_000L;
        if (totalMins < 1L) {
            return "<1m";
        }
        if (totalMins < 60L) {
            return totalMins + "m";
        }
        long totalHours = totalMins / 60L;
        long remMins = totalMins % 60L;
        if (totalHours < 24L) {
            return totalHours + "h" + (remMins > 0 ? " " + remMins + "m" : "");
        }
        long days = totalHours / 24L;
        long remHours = totalHours % 24L;
        return days + "d" + (remHours > 0 ? " " + remHours + "h" : "");
    }

    public static String formatLocalReset(long resetEpochMs) {
        if (resetEpochMs <= 0L) {
            return "No active timer";
        }
        return LOCAL_TIME_FMT.format(Instant.ofEpochMilli(resetEpochMs));
    }

    public static String formatAge(long epochMs, long nowMs) {
        if (epochMs <= 0L) {
            return "";
        }
        long mins = Math.max(0L, (nowMs - epochMs) / 60_000L);
        if (mins < 1L) {
            return "now";
        }
        if (mins < 60L) {
            return mins + "m ago";
        }
        long hrs = mins / 60L;
        if (hrs < 24L) {
            return hrs + "h ago";
        }
        return (hrs / 24L) + "d ago";
    }

    public static String formatUsd(double usd) {
        if (usd >= 1000.0) {
            return String.format(Locale.US, "$%.2fk", usd / 1000.0);
        }
        if (usd >= 100.0) {
            return String.format(Locale.US, "$%.0f", usd);
        }
        return String.format(Locale.US, "$%.2f", usd);
    }

    public static String formatUsdExact(double usd) {
        return String.format(Locale.US, "$%.2f", usd);
    }

    public static String formatTokens(long tokens) {
        if (tokens >= 1_000_000_000L) {
            return String.format(Locale.US, "%.2fB", tokens / 1_000_000_000.0);
        }
        if (tokens >= 1_000_000L) {
            return String.format(Locale.US, "%.1fM", tokens / 1_000_000.0);
        }
        if (tokens >= 1_000L) {
            return String.format(Locale.US, "%.0fK", tokens / 1_000.0);
        }
        return String.valueOf(tokens);
    }

    public static int parseColorSafe(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) {
            return fallback;
        }
        try {
            return Color.parseColor(hex);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
