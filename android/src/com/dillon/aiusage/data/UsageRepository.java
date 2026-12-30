package com.dillon.aiusage.data;

import android.content.Context;

import com.dillon.aiusage.model.UsageModels;
import com.dillon.aiusage.model.UsageModels.DailyUsage;
import com.dillon.aiusage.model.UsageModels.ProviderUsage;
import com.dillon.aiusage.model.UsageModels.QuotaWindow;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

public final class UsageRepository {
    private UsageRepository() {}

    public static UsageSnapshot loadCachedOrPlaceholder(Context ctx) {
        PrefsStore prefs = new PrefsStore(ctx);
        String raw = prefs.getCachedJson();
        if (!raw.isEmpty()) {
            try {
                UsageSnapshot snap = UsageSnapshot.fromBridgeJson(raw, prefs.getLastSuccessMs());
                snap.stale = true;
                snap.sourceStatus = "cached";
                snap.errorMessage = prefs.getLastError();
                return snap;
            } catch (Exception ignored) {
            }
        }
        UsageSnapshot empty = new UsageSnapshot();
        empty.sourceStatus = prefs.hasAnySourceConfigured() ? "offline" : "unconfigured";
        empty.hostName = "Not connected";
        empty.errorMessage = prefs.getLastError();
        return empty;
    }

    public static UsageSnapshot refresh(Context ctx, boolean forceBridgeScan) {
        PrefsStore prefs = new PrefsStore(ctx);
        long nowMs = System.currentTimeMillis();
        UsageSnapshot merged = null;
        List<String> errors = new ArrayList<>();

        // 1. Primary source: PC Bridge ("from here") or Custom JSON URL
        String primary = prefs.getPrimaryUrl();
        String fallback = prefs.getFallbackUrl();
        String token = prefs.getBridgeToken();

        if (!primary.isEmpty() || !fallback.isEmpty()) {
            String suffix = forceBridgeScan ? "/api/v1/usage?refresh=1" : "/api/v1/usage";
            String[] candidates = (!primary.isEmpty() && !fallback.isEmpty())
                    ? new String[]{primary + suffix, fallback + suffix}
                    : new String[]{(primary.isEmpty() ? fallback : primary) + suffix};
            for (String endpoint : candidates) {
                try {
                    String body = httpGet(endpoint, token.isEmpty() ? null : ("Bearer " + token), null, null, 3500, 12000);
                    merged = UsageSnapshot.fromBridgeJson(body, nowMs);
                    break;
                } catch (Exception exc) {
                    errors.add("PC Bridge: " + exc.getMessage());
                }
            }
        }

        if (merged == null && !prefs.getCustomJsonUrl().isEmpty()) {
            try {
                String tok = prefs.getCustomJsonToken();
                String body = httpGet(prefs.getCustomJsonUrl(), tok.isEmpty() ? null : ("Bearer " + tok), null, null, 4500, 12000);
                merged = UsageSnapshot.fromBridgeJson(body, nowMs);
            } catch (Exception exc) {
                errors.add("Custom URL: " + exc.getMessage());
            }
        }

        // 2. Direct Cloud APIs ("or wherever")
        List<ProviderUsage> extraProviders = new ArrayList<>();
        if (!prefs.getOpenRouterKey().isEmpty()) {
            try {
                extraProviders.add(fetchOpenRouter(prefs.getOpenRouterKey()));
            } catch (Exception exc) {
                errors.add("OpenRouter: " + exc.getMessage());
            }
        }
        if (!prefs.getAnthropicAdminKey().isEmpty()) {
            try {
                extraProviders.add(fetchAnthropicAdmin(prefs.getAnthropicAdminKey()));
            } catch (Exception exc) {
                errors.add("Anthropic API: " + exc.getMessage());
            }
        }
        if (!prefs.getOpenAiAdminKey().isEmpty()) {
            try {
                extraProviders.add(fetchOpenAiAdmin(prefs.getOpenAiAdminKey()));
            } catch (Exception exc) {
                errors.add("OpenAI API: " + exc.getMessage());
            }
        }

        if (merged == null && !extraProviders.isEmpty()) {
            merged = buildStandaloneFromExtras(extraProviders, nowMs);
        } else if (merged != null && !extraProviders.isEmpty()) {
            for (ProviderUsage extra : extraProviders) {
                merged.providers.add(extra);
                merged.todayCostUsd += extra.todayCostUsd;
                merged.weekCostUsd += extra.weekCostUsd;
            }
        }

        if (merged != null) {
            merged.errorMessage = errors.isEmpty() ? "" : String.join(" | ", errors);
            try {
                prefs.saveCache(merged.toBridgeJson(), nowMs);
            } catch (Exception ignored) {
            }
            return merged;
        }

        String errSummary = errors.isEmpty() ? "No data source configured" : String.join(" | ", errors);
        prefs.saveError(errSummary);
        UsageSnapshot cached = loadCachedOrPlaceholder(ctx);
        cached.errorMessage = errSummary;
        return cached;
    }

    public static String testHealth(String baseUrl) throws Exception {
        String clean = PrefsStore.cleanUrl(baseUrl);
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Empty URL");
        }
        return httpGet(clean + "/health", null, null, null, 3000, 4000);
    }

    private static UsageSnapshot buildStandaloneFromExtras(List<ProviderUsage> extras, long nowMs) {
        UsageSnapshot snap = new UsageSnapshot();
        snap.generatedAt = Instant.ofEpochMilli(nowMs).toString();
        snap.generatedAtMs = nowMs;
        snap.hostName = "Cloud APIs";
        snap.sourceStatus = "live";
        snap.stale = false;
        snap.todayLabel = LocalDate.now(ZoneOffset.UTC).toString();
        snap.todayTimeZone = "UTC";
        for (ProviderUsage p : extras) {
            snap.providers.add(p);
            snap.todayCostUsd += p.todayCostUsd;
            snap.weekCostUsd += p.weekCostUsd;
        }
        DailyUsage today = new DailyUsage();
        today.day = snap.todayLabel;
        today.costUsd = snap.todayCostUsd;
        for (ProviderUsage p : extras) {
            today.byProvider.put(p.id, p.todayCostUsd);
        }
        snap.daily.add(today);
        return snap;
    }

    private static ProviderUsage fetchOpenRouter(String key) throws Exception {
        String creditsRaw = httpGet("https://openrouter.ai/api/v1/credits", "Bearer " + key, null, null, 5000, 8000);
        JSONObject creditsData = new JSONObject(creditsRaw).optJSONObject("data");
        double totalCredits = creditsData != null ? creditsData.optDouble("total_credits", 0.0) : 0.0;
        double totalUsage = creditsData != null ? creditsData.optDouble("total_usage", 0.0) : 0.0;

        double usageDaily = 0.0;
        double usageWeekly = 0.0;
        try {
            String keyRaw = httpGet("https://openrouter.ai/api/v1/key", "Bearer " + key, null, null, 5000, 8000);
            JSONObject kData = new JSONObject(keyRaw).optJSONObject("data");
            if (kData != null) {
                usageDaily = kData.optDouble("usage_daily", 0.0);
                usageWeekly = kData.optDouble("usage_weekly", 0.0);
            }
        } catch (Exception ignored) {
        }

        ProviderUsage p = new ProviderUsage();
        p.id = "openrouter";
        p.name = "OpenRouter";
        p.subtitle = "Direct Credits";
        p.accentHex = "#A855F7";
        p.todayCostUsd = usageDaily;
        p.weekCostUsd = usageWeekly;

        double remaining = Math.max(0.0, totalCredits - totalUsage);
        double pctUsed = totalCredits > 0 ? Math.min(100.0, (totalUsage / totalCredits) * 100.0) : 0.0;

        QuotaWindow w = new QuotaWindow();
        w.id = "credits";
        w.kind = "credit";
        w.label = "Credits";
        w.usedPercent = Math.round(pctUsed * 10.0) / 10.0;
        w.remainingPercent = Math.max(0.0, 100.0 - w.usedPercent);
        p.windows.add(w);
        p.extraFoot = String.format(java.util.Locale.US, "$%.2f left", remaining);
        return p;
    }

    private static ProviderUsage fetchAnthropicAdmin(String adminKey) throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String start = today.minusDays(6).atStartOfDay(ZoneOffset.UTC).toInstant().toString();
        String end = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toString();
        String url = "https://api.anthropic.com/v1/organizations/cost_report?starting_at=" + start + "&ending_at=" + end + "&bucket_width=1d";
        String raw = httpGet(url, null, "x-api-key", adminKey, 5000, 10000);
        JSONObject root = new JSONObject(raw);
        JSONArray data = root.optJSONArray("data");

        double todayUsd = 0.0;
        double weekUsd = 0.0;
        String todayStr = today.toString();
        if (data != null) {
            for (int i = 0; i < data.length(); i++) {
                JSONObject bucket = data.getJSONObject(i);
                String starting = bucket.optString("starting_at", "");
                double bucketUsd = 0.0;
                JSONArray results = bucket.optJSONArray("results");
                if (results != null) {
                    for (int j = 0; j < results.length(); j++) {
                        // Anthropic cost_report amount is in cents as a decimal string
                        String amtStr = results.getJSONObject(j).optString("amount", "0");
                        bucketUsd += Double.parseDouble(amtStr) / 100.0;
                    }
                }
                weekUsd += bucketUsd;
                if (starting.startsWith(todayStr)) {
                    todayUsd += bucketUsd;
                }
            }
        }
        ProviderUsage p = new ProviderUsage();
        p.id = "anthropic_api";
        p.name = "Anthropic API";
        p.subtitle = "Org Billing";
        p.accentHex = "#F97316";
        p.todayCostUsd = todayUsd;
        p.weekCostUsd = weekUsd;
        p.extraFoot = String.format(java.util.Locale.US, "$%.2f 7d", weekUsd);
        return p;
    }

    private static ProviderUsage fetchOpenAiAdmin(String adminKey) throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        long startSec = today.minusDays(6).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        String url = "https://api.openai.com/v1/organization/costs?start_time=" + startSec + "&limit=7";
        String raw = httpGet(url, "Bearer " + adminKey, null, null, 5000, 10000);
        JSONObject root = new JSONObject(raw);
        JSONArray data = root.optJSONArray("data");

        double todayUsd = 0.0;
        double weekUsd = 0.0;
        long todayStartSec = today.atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        if (data != null) {
            for (int i = 0; i < data.length(); i++) {
                JSONObject bucket = data.getJSONObject(i);
                long bStart = bucket.optLong("start_time", 0L);
                double bucketUsd = 0.0;
                JSONArray results = bucket.optJSONArray("results");
                if (results != null) {
                    for (int j = 0; j < results.length(); j++) {
                        JSONObject amt = results.getJSONObject(j).optJSONObject("amount");
                        if (amt != null) {
                            bucketUsd += amt.optDouble("value", 0.0);
                        }
                    }
                }
                weekUsd += bucketUsd;
                if (bStart >= todayStartSec) {
                    todayUsd += bucketUsd;
                }
            }
        }
        ProviderUsage p = new ProviderUsage();
        p.id = "openai_api";
        p.name = "OpenAI API";
        p.subtitle = "Org Billing";
        p.accentHex = "#14B8A6";
        p.todayCostUsd = todayUsd;
        p.weekCostUsd = weekUsd;
        p.extraFoot = String.format(java.util.Locale.US, "$%.2f 7d", weekUsd);
        return p;
    }

    private static String httpGet(
            String urlStr,
            String authHeader,
            String extraHeaderName,
            String extraHeaderVal,
            int connectMs,
            int readMs
    ) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setRequestProperty("Accept", "application/json");
        if (authHeader != null && !authHeader.isEmpty()) {
            conn.setRequestProperty("Authorization", authHeader);
        }
        if (extraHeaderName != null && extraHeaderVal != null) {
            conn.setRequestProperty(extraHeaderName, extraHeaderVal);
            if ("x-api-key".equalsIgnoreCase(extraHeaderName)) {
                conn.setRequestProperty("anthropic-version", "2023-06-01");
            }
        }
        int code = conn.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream(),
                StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) {
            sb.append(line);
        }
        br.close();
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code);
        }
        return sb.toString();
    }
}
