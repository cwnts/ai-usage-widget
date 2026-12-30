package com.dillon.aiusage.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class UsageModels {
    private UsageModels() {}

    public static final class QuotaWindow {
        public String id;
        public String kind;
        public String label;
        public double usedPercent;
        public double remainingPercent;
        public String resetsAt;
        public long resetsAtMs;
        public int windowDurationMins;
    }

    public static final class ProviderUsage {
        public String id;
        public String name;
        public String subtitle;
        public String accentHex;
        public double todayCostUsd;
        public long todayTokens;
        public double weekCostUsd;
        public long weekTokens;
        public String extraFoot;
        public final List<QuotaWindow> windows = new ArrayList<>();
    }

    public static final class DailyUsage {
        public String day;
        public double costUsd;
        public double cacheSavingsUsd;
        public long totalTokens;
        public final Map<String, Double> byProvider = new LinkedHashMap<>();
    }

    public static final class ModelUsage {
        public String provider;
        public String model;
        public double costUsd;
        public long totalTokens;
        public int sessions;
    }

    public static final class UsageSnapshot {
        public String generatedAt;
        public long generatedAtMs;
        public String hostName;
        public boolean stale;
        public String sourceStatus; // "live", "cached", "partial_cache", "unconfigured"
        public String errorMessage;

        public String todayLabel;
        public String todayTimeZone;
        public double todayCostUsd;
        public double todayCacheSavingsUsd;
        public long todayInputTokens;
        public long todayCachedTokens;
        public long todayOutputTokens;
        public long todayReasoningTokens;
        public long todayTotalTokens;

        public double weekCostUsd;
        public double weekCacheSavingsUsd;
        public long weekTotalTokens;

        public final List<ProviderUsage> providers = new ArrayList<>();
        public final List<DailyUsage> daily = new ArrayList<>();
        public final List<ModelUsage> modelsToday = new ArrayList<>();
        public final List<ModelUsage> modelsWeek = new ArrayList<>();

        public static UsageSnapshot fromBridgeJson(String raw, long fetchedAtMs) throws JSONException {
            JSONObject obj = new JSONObject(raw);
            UsageSnapshot snap = new UsageSnapshot();
            snap.generatedAt = obj.optString("generatedAt", "");
            snap.generatedAtMs = com.dillon.aiusage.util.FormatUtil.parseIsoMillis(snap.generatedAt);
            if (snap.generatedAtMs <= 0) {
                snap.generatedAtMs = fetchedAtMs;
            }
            snap.hostName = obj.optString("hostName", "PC");
            snap.stale = obj.optBoolean("stale", false);
            snap.sourceStatus = obj.optString("sourceStatus", snap.stale ? "cached" : "live");

            JSONObject sum = obj.optJSONObject("summary");
            if (sum != null) {
                snap.todayLabel = sum.optString("todayLabel", "");
                snap.todayTimeZone = sum.optString("todayTimeZone", "UTC");
                snap.todayCostUsd = sum.optDouble("todayCostUsd", 0.0);
                snap.todayCacheSavingsUsd = sum.optDouble("todayCacheSavingsUsd", 0.0);
                snap.todayInputTokens = sum.optLong("todayInputTokens", 0L);
                snap.todayCachedTokens = sum.optLong("todayCachedTokens", 0L);
                snap.todayOutputTokens = sum.optLong("todayOutputTokens", 0L);
                snap.todayReasoningTokens = sum.optLong("todayReasoningTokens", 0L);
                snap.todayTotalTokens = sum.optLong("todayTotalTokens", 0L);
                snap.weekCostUsd = sum.optDouble("weekCostUsd", 0.0);
                snap.weekCacheSavingsUsd = sum.optDouble("weekCacheSavingsUsd", 0.0);
                snap.weekTotalTokens = sum.optLong("weekTotalTokens", 0L);
            }

            JSONArray provArr = obj.optJSONArray("providers");
            if (provArr != null) {
                for (int i = 0; i < provArr.length(); i++) {
                    JSONObject pObj = provArr.getJSONObject(i);
                    ProviderUsage p = new ProviderUsage();
                    p.id = pObj.optString("id", "p" + i);
                    p.name = pObj.optString("name", p.id);
                    p.subtitle = pObj.optString("subtitle", "");
                    p.accentHex = pObj.optString("accent", "#60A5FA");
                    p.todayCostUsd = pObj.optDouble("todayCostUsd", 0.0);
                    p.todayTokens = pObj.optLong("todayTokens", 0L);
                    p.weekCostUsd = pObj.optDouble("weekCostUsd", 0.0);
                    p.weekTokens = pObj.optLong("weekTokens", 0L);
                    p.extraFoot = pObj.optString("extraFoot", "");

                    JSONArray wins = pObj.optJSONArray("windows");
                    if (wins != null) {
                        for (int j = 0; j < wins.length(); j++) {
                            JSONObject wObj = wins.getJSONObject(j);
                            QuotaWindow w = new QuotaWindow();
                            w.id = wObj.optString("id", "w" + j);
                            w.kind = wObj.optString("kind", "session");
                            w.label = wObj.optString("label", w.id);
                            w.usedPercent = wObj.optDouble("usedPercent", 0.0);
                            w.remainingPercent = wObj.optDouble("remainingPercent", Math.max(0.0, 100.0 - w.usedPercent));
                            w.resetsAt = wObj.isNull("resetsAt") ? "" : wObj.optString("resetsAt", "");
                            w.resetsAtMs = com.dillon.aiusage.util.FormatUtil.parseIsoMillis(w.resetsAt);
                            w.windowDurationMins = wObj.optInt("windowDurationMins", 0);
                            p.windows.add(w);
                        }
                    }
                    snap.providers.add(p);
                }
            }

            JSONArray dailyArr = obj.optJSONArray("daily");
            if (dailyArr != null) {
                for (int i = 0; i < dailyArr.length(); i++) {
                    JSONObject dObj = dailyArr.getJSONObject(i);
                    DailyUsage d = new DailyUsage();
                    d.day = dObj.optString("day", "");
                    d.costUsd = dObj.optDouble("costUsd", 0.0);
                    d.cacheSavingsUsd = dObj.optDouble("cacheSavingsUsd", 0.0);
                    d.totalTokens = dObj.optLong("totalTokens", 0L);
                    JSONObject bp = dObj.optJSONObject("byProvider");
                    if (bp != null) {
                        JSONArray keys = bp.names();
                        if (keys != null) {
                            for (int k = 0; k < keys.length(); k++) {
                                String key = keys.getString(k);
                                d.byProvider.put(key, bp.optDouble(key, 0.0));
                            }
                        }
                    }
                    snap.daily.add(d);
                }
            }

            parseModelArray(obj.optJSONArray("modelsToday"), snap.modelsToday);
            parseModelArray(obj.optJSONArray("modelsWeek"), snap.modelsWeek);
            return snap;
        }

        private static void parseModelArray(JSONArray arr, List<ModelUsage> dest) throws JSONException {
            if (arr == null) return;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject mObj = arr.getJSONObject(i);
                ModelUsage m = new ModelUsage();
                m.provider = mObj.optString("provider", "");
                m.model = mObj.optString("model", "");
                m.costUsd = mObj.optDouble("costUsd", 0.0);
                m.totalTokens = mObj.optLong("totalTokens", 0L);
                m.sessions = mObj.optInt("sessions", 0);
                dest.add(m);
            }
        }

        public String toBridgeJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("schemaVersion", 1);
            obj.put("generatedAt", generatedAt);
            obj.put("hostName", hostName);
            obj.put("stale", stale);
            obj.put("sourceStatus", sourceStatus);

            JSONObject sum = new JSONObject();
            sum.put("todayLabel", todayLabel);
            sum.put("todayTimeZone", todayTimeZone);
            sum.put("todayCostUsd", todayCostUsd);
            sum.put("todayCacheSavingsUsd", todayCacheSavingsUsd);
            sum.put("todayInputTokens", todayInputTokens);
            sum.put("todayCachedTokens", todayCachedTokens);
            sum.put("todayOutputTokens", todayOutputTokens);
            sum.put("todayReasoningTokens", todayReasoningTokens);
            sum.put("todayTotalTokens", todayTotalTokens);
            sum.put("weekCostUsd", weekCostUsd);
            sum.put("weekCacheSavingsUsd", weekCacheSavingsUsd);
            sum.put("weekTotalTokens", weekTotalTokens);
            obj.put("summary", sum);

            JSONArray provArr = new JSONArray();
            for (ProviderUsage p : providers) {
                JSONObject pObj = new JSONObject();
                pObj.put("id", p.id);
                pObj.put("name", p.name);
                pObj.put("subtitle", p.subtitle);
                pObj.put("accent", p.accentHex);
                pObj.put("todayCostUsd", p.todayCostUsd);
                pObj.put("todayTokens", p.todayTokens);
                pObj.put("weekCostUsd", p.weekCostUsd);
                pObj.put("weekTokens", p.weekTokens);
                pObj.put("extraFoot", p.extraFoot == null ? "" : p.extraFoot);
                JSONArray wins = new JSONArray();
                for (QuotaWindow w : p.windows) {
                    JSONObject wObj = new JSONObject();
                    wObj.put("id", w.id);
                    wObj.put("kind", w.kind);
                    wObj.put("label", w.label);
                    wObj.put("usedPercent", w.usedPercent);
                    wObj.put("remainingPercent", w.remainingPercent);
                    wObj.put("resetsAt", w.resetsAt == null || w.resetsAt.isEmpty() ? JSONObject.NULL : w.resetsAt);
                    wObj.put("windowDurationMins", w.windowDurationMins);
                    wins.put(wObj);
                }
                pObj.put("windows", wins);
                provArr.put(pObj);
            }
            obj.put("providers", provArr);

            JSONArray dailyArr = new JSONArray();
            for (DailyUsage d : daily) {
                JSONObject dObj = new JSONObject();
                dObj.put("day", d.day);
                dObj.put("costUsd", d.costUsd);
                dObj.put("cacheSavingsUsd", d.cacheSavingsUsd);
                dObj.put("totalTokens", d.totalTokens);
                JSONObject bp = new JSONObject();
                for (Map.Entry<String, Double> e : d.byProvider.entrySet()) {
                    bp.put(e.getKey(), e.getValue());
                }
                dObj.put("byProvider", bp);
                dailyArr.put(dObj);
            }
            obj.put("daily", dailyArr);

            obj.put("modelsToday", serializeModels(modelsToday));
            obj.put("modelsWeek", serializeModels(modelsWeek));
            return obj.toString();
        }

        private static JSONArray serializeModels(List<ModelUsage> list) throws JSONException {
            JSONArray arr = new JSONArray();
            for (ModelUsage m : list) {
                JSONObject o = new JSONObject();
                o.put("provider", m.provider);
                o.put("model", m.model);
                o.put("costUsd", m.costUsd);
                o.put("totalTokens", m.totalTokens);
                o.put("sessions", m.sessions);
                arr.put(o);
            }
            return arr;
        }
    }
}
