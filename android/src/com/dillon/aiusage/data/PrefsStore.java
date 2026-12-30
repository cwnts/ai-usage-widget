package com.dillon.aiusage.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

public final class PrefsStore {
    private static final String PREFS_NAME = "ai_usage_prefs";

    public static final String THEME_CRIMSON = "crimson";
    public static final String THEME_BLOODGLASS = "bloodglass";
    public static final String THEME_YOU = "you";
    public static final String THEME_OLED = "oled";
    public static final String THEME_GLASS = "glass";
    public static final String THEME_CYBER = "cyber";
    public static final String THEME_EMERALD = "emerald";
    public static final String THEME_AMBER = "amber";
    public static final String THEME_LIGHT = "light";

    private final SharedPreferences prefs;

    public PrefsStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getPrimaryUrl() { return prefs.getString("primary_url", ""); }
    public String getFallbackUrl() { return prefs.getString("fallback_url", ""); }
    public String getBridgeToken() { return prefs.getString("bridge_token", ""); }
    public String getOpenRouterKey() { return prefs.getString("openrouter_key", ""); }
    public String getAnthropicAdminKey() { return prefs.getString("anthropic_admin_key", ""); }
    public String getOpenAiAdminKey() { return prefs.getString("openai_admin_key", ""); }
    public String getCustomJsonUrl() { return prefs.getString("custom_json_url", ""); }
    public String getCustomJsonToken() { return prefs.getString("custom_json_token", ""); }

    public String getWidgetTheme() { return prefs.getString("widget_theme", THEME_CRIMSON); }
    public boolean isShowRemaining() { return prefs.getBoolean("show_remaining", false); }
    public boolean isShowSpendOnWidget() { return prefs.getBoolean("show_spend_widget", true); }
    public int getRefreshMinutes() { return prefs.getInt("refresh_minutes", 30); }

    public String getCachedJson() { return prefs.getString("cached_json", ""); }
    public long getLastSuccessMs() { return prefs.getLong("last_success_ms", 0L); }
    public String getLastError() { return prefs.getString("last_error", ""); }

    public void saveSources(
            String primaryUrl,
            String fallbackUrl,
            String bridgeToken,
            String openRouterKey,
            String anthropicAdminKey,
            String openAiAdminKey,
            String customJsonUrl,
            String customJsonToken
    ) {
        prefs.edit()
                .putString("primary_url", cleanUrl(primaryUrl))
                .putString("fallback_url", cleanUrl(fallbackUrl))
                .putString("bridge_token", bridgeToken == null ? "" : bridgeToken.trim())
                .putString("openrouter_key", openRouterKey == null ? "" : openRouterKey.trim())
                .putString("anthropic_admin_key", anthropicAdminKey == null ? "" : anthropicAdminKey.trim())
                .putString("openai_admin_key", openAiAdminKey == null ? "" : openAiAdminKey.trim())
                .putString("custom_json_url", cleanUrl(customJsonUrl))
                .putString("custom_json_token", customJsonToken == null ? "" : customJsonToken.trim())
                .apply();
    }

    public void saveAppearance(String theme, boolean showRemaining, boolean showSpend, int refreshMinutes) {
        prefs.edit()
                .putString("widget_theme", theme)
                .putBoolean("show_remaining", showRemaining)
                .putBoolean("show_spend_widget", showSpend)
                .putInt("refresh_minutes", refreshMinutes)
                .apply();
    }

    public void saveCache(String json, long successMs) {
        prefs.edit()
                .putString("cached_json", json)
                .putLong("last_success_ms", successMs)
                .putString("last_error", "")
                .apply();
    }

    public void saveError(String err) {
        prefs.edit().putString("last_error", err == null ? "" : err).apply();
    }

    public boolean hasAnySourceConfigured() {
        return !getPrimaryUrl().isEmpty()
                || !getFallbackUrl().isEmpty()
                || !getOpenRouterKey().isEmpty()
                || !getAnthropicAdminKey().isEmpty()
                || !getOpenAiAdminKey().isEmpty()
                || !getCustomJsonUrl().isEmpty();
    }

    public boolean applyPairingString(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return false;
        }
        try {
            Uri uri = Uri.parse(raw.trim());
            if ("aiusage".equalsIgnoreCase(uri.getScheme()) && "pair".equalsIgnoreCase(uri.getHost())) {
                String url = uri.getQueryParameter("url");
                String token = uri.getQueryParameter("token");
                String alt = uri.getQueryParameter("alt");
                if (url != null && !url.isEmpty() && token != null && !token.isEmpty()) {
                    prefs.edit()
                            .putString("primary_url", cleanUrl(url))
                            .putString("fallback_url", cleanUrl(alt))
                            .putString("bridge_token", token.trim())
                            .apply();
                    return true;
                }
            }
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && "/pair".equals(uri.getPath())) {
                String token = uri.getQueryParameter("t");
                if (token != null && !token.isEmpty()) {
                    String base = uri.getScheme() + "://" + uri.getAuthority();
                    prefs.edit()
                            .putString("primary_url", cleanUrl(base))
                            .putString("bridge_token", token.trim())
                            .apply();
                    return true;
                }
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    public static String cleanUrl(String url) {
        if (url == null) return "";
        String s = url.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
