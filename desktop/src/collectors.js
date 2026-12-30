"use strict";

const fs = require("fs");
const os = require("os");
const path = require("path");
const { execFile } = require("child_process");

const PROVIDER_META = {
  codex: { name: "Codex", accent: "#10B981" },
  claudeAgent: { name: "Claude", accent: "#E87A54" },
  claude: { name: "Claude", accent: "#E87A54" },
  antigravity: { name: "Antigravity", accent: "#60A5FA" },
  openrouter: { name: "OpenRouter", accent: "#A855F7" },
  anthropic_api: { name: "Anthropic API", accent: "#F97316" },
  openai_api: { name: "OpenAI API", accent: "#14B8A6" },
};

const WINDOW_LABELS = {
  primary: "5h Session",
  secondary: "Weekly",
  five_hour: "5h Session",
  seven_day: "Weekly",
  "gemini-5h": "Gemini 5h",
  "gemini-weekly": "Gemini Weekly",
  "3p-5h": "3P (Claude/GPT) 5h",
  "3p-weekly": "3P (Claude/GPT) Wk",
};

// Approximate API-equivalent USD per 1M tokens for standalone Claude/Codex JSONL scans when T3 isn't present.
const FALLBACK_RATES_PER_M = {
  opus: { input: 15, cacheRead: 1.5, cacheWrite: 18.75, output: 75 },
  sonnet: { input: 3, cacheRead: 0.3, cacheWrite: 3.75, output: 15 },
  haiku: { input: 0.8, cacheRead: 0.08, cacheWrite: 1.0, output: 4 },
  gpt: { input: 2.5, cacheRead: 0.625, cacheWrite: 2.5, output: 10 },
};

function estimateUsd(model, uncachedIn, cachedIn, cacheWrite, out) {
  const m = String(model || "").toLowerCase();
  let r = FALLBACK_RATES_PER_M.sonnet;
  if (m.includes("opus")) r = FALLBACK_RATES_PER_M.opus;
  else if (m.includes("haiku")) r = FALLBACK_RATES_PER_M.haiku;
  else if (m.includes("gpt") || m.includes("o3") || m.includes("o4") || m.includes("codex")) r = FALLBACK_RATES_PER_M.gpt;
  return (
    (uncachedIn * r.input + cachedIn * r.cacheRead + cacheWrite * r.cacheWrite + out * r.output) /
    1_000_000
  );
}

function execFileAsync(bin, args, timeoutMs = 10000) {
  return new Promise((resolve, reject) => {
    execFile(bin, args, { timeout: timeoutMs, maxBuffer: 8 * 1024 * 1024 }, (err, stdout, stderr) => {
      if (err) {
        reject(new Error((stderr || err.message || "").trim() || `${bin} failed`));
        return;
      }
      resolve(stdout);
    });
  });
}

function findT3Binary(customPath) {
  const candidates = [];
  if (customPath) candidates.push(customPath);
  if (process.env.T3_BIN) candidates.push(process.env.T3_BIN);
  const home = os.homedir();
  if (process.platform === "win32") {
    candidates.push(path.join(home, ".t3", "bin", "t3.exe"));
    candidates.push(path.join(process.env.LOCALAPPDATA || "", "Programs", "t3", "t3.exe"));
  } else {
    candidates.push(path.join(home, ".t3", "bin", "t3"));
    candidates.push("/usr/local/bin/t3", "/opt/homebrew/bin/t3");
  }
  for (const c of candidates) {
    if (c && fs.existsSync(c)) return c;
  }
  return "t3";
}

function utcDayOffset(daysBack, now = new Date()) {
  const d = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()));
  d.setUTCDate(d.getUTCDate() - daysBack);
  return d.toISOString().slice(0, 10);
}

function walkJsonlFiles(dirPath, minMtimeMs, maxDepth = 4) {
  const out = [];
  if (!dirPath || !fs.existsSync(dirPath)) return out;
  function walk(cur, depth) {
    if (depth > maxDepth) return;
    let entries;
    try {
      entries = fs.readdirSync(cur, { withFileTypes: true });
    } catch {
      return;
    }
    for (const ent of entries) {
      const full = path.join(cur, ent.name);
      if (ent.isDirectory()) {
        walk(full, depth + 1);
      } else if (ent.isFile() && ent.name.endsWith(".jsonl")) {
        try {
          const st = fs.statSync(full);
          if (st.mtimeMs >= minMtimeMs) out.push({ path: full, mtimeMs: st.mtimeMs });
        } catch {
          // skip unreadable file
        }
      }
    }
  }
  walk(dirPath, 0);
  out.sort((a, b) => a.mtimeMs - b.mtimeMs);
  return out;
}

function buildDailySeries(dailyMap, todayLabel) {
  const base = Date.parse(`${todayLabel}T00:00:00Z`);
  const anchor = Number.isFinite(base) ? new Date(base) : new Date();
  const series = [];
  for (let offset = 6; offset >= 0; offset--) {
    const dayStr = utcDayOffset(offset, anchor);
    const entry = dailyMap.get(dayStr) || {
      day: dayStr,
      costUsd: 0,
      cacheSavingsUsd: 0,
      totalTokens: 0,
      byProvider: {},
    };
    series.push({
      day: entry.day,
      costUsd: Number(entry.costUsd.toFixed(4)),
      cacheSavingsUsd: Number(entry.cacheSavingsUsd.toFixed(4)),
      totalTokens: entry.totalTokens,
      byProvider: Object.fromEntries(
        Object.entries(entry.byProvider).map(([k, v]) => [k, Number(v.toFixed(4))])
      ),
    });
  }
  return series;
}

function normalizeDriver(id) {
  return id === "claudeAgent" ? "claude" : id;
}

function buildPayloadFromT3(limitsData, tokensData, now = new Date()) {
  const todayLabel = (tokensData && tokensData.untilDay) || utcDayOffset(0, now);
  const buckets = (tokensData && tokensData.buckets) || [];

  const dailyMap = new Map();
  const todayByProv = new Map();
  const weekByProv = new Map();
  const modelsTodayMap = new Map();
  const modelsWeekMap = new Map();

  const summary = {
    todayLabel,
    todayTimeZone: (tokensData && tokensData.timeZone) || "UTC",
    todayCostUsd: 0,
    todayCacheSavingsUsd: 0,
    todayInputTokens: 0,
    todayCachedTokens: 0,
    todayCacheCreationTokens: 0,
    todayOutputTokens: 0,
    todayReasoningTokens: 0,
    todayTotalTokens: 0,
    weekCostUsd: 0,
    weekCacheSavingsUsd: 0,
    weekTotalTokens: 0,
  };

  for (const b of buckets) {
    const day = String(b.day || "");
    const prov = normalizeDriver(String(b.provider || "unknown"));
    const model = String(b.model || "unknown");
    const t = b.totals || {};
    const cost = Number(b.costUsd || 0);
    const savings = Number(b.cacheSavingsUsd || 0);
    const toks =
      Number(t.uncachedInputTokens || 0) +
      Number(t.cachedInputTokens || 0) +
      Number(t.cacheCreationTokens || 0) +
      Number(t.outputTokens || 0);

    if (!dailyMap.has(day)) {
      dailyMap.set(day, { day, costUsd: 0, cacheSavingsUsd: 0, totalTokens: 0, byProvider: {} });
    }
    const d = dailyMap.get(day);
    d.costUsd += cost;
    d.cacheSavingsUsd += savings;
    d.totalTokens += toks;
    d.byProvider[prov] = (d.byProvider[prov] || 0) + cost;

    const wp = weekByProv.get(prov) || { costUsd: 0, totalTokens: 0 };
    wp.costUsd += cost;
    wp.totalTokens += toks;
    weekByProv.set(prov, wp);

    summary.weekCostUsd += cost;
    summary.weekCacheSavingsUsd += savings;
    summary.weekTotalTokens += toks;

    const mwKey = `${prov}:${model}`;
    const mw = modelsWeekMap.get(mwKey) || { provider: prov, model, costUsd: 0, totalTokens: 0, sessions: 0 };
    mw.costUsd += cost;
    mw.totalTokens += toks;
    mw.sessions += Number(b.sessions || 0);
    modelsWeekMap.set(mwKey, mw);

    if (day === todayLabel) {
      summary.todayCostUsd += cost;
      summary.todayCacheSavingsUsd += savings;
      summary.todayInputTokens += Number(t.uncachedInputTokens || 0);
      summary.todayCachedTokens += Number(t.cachedInputTokens || 0);
      summary.todayCacheCreationTokens += Number(t.cacheCreationTokens || 0);
      summary.todayOutputTokens += Number(t.outputTokens || 0);
      summary.todayReasoningTokens += Number(t.reasoningTokens || 0);
      summary.todayTotalTokens += toks;

      const tp = todayByProv.get(prov) || { costUsd: 0, totalTokens: 0 };
      tp.costUsd += cost;
      tp.totalTokens += toks;
      todayByProv.set(prov, tp);

      const mt = modelsTodayMap.get(mwKey) || { provider: prov, model, costUsd: 0, totalTokens: 0, sessions: 0 };
      mt.costUsd += cost;
      mt.totalTokens += toks;
      mt.sessions += Number(b.sessions || 0);
      modelsTodayMap.set(mwKey, mt);
    }
  }

  const providers = [];
  const seen = new Set();

  for (const acc of (limitsData && limitsData.accounts) || []) {
    const driver = String(acc.driver || acc.id || "unknown");
    const norm = normalizeDriver(driver);
    seen.add(norm);
    const meta = PROVIDER_META[driver] || PROVIDER_META[norm] || { name: acc.displayName || norm, accent: "#94A3B8" };
    const windows = ((acc.limits && acc.limits.windows) || []).map((w) => {
      const used = Math.round(Number(w.usedPercent || 0) * 10) / 10;
      const rem = w.remainingPercent != null ? Math.round(Number(w.remainingPercent) * 10) / 10 : Math.max(0, 100 - used);
      return {
        id: String(w.id || ""),
        kind: String(w.kind || "session"),
        label: WINDOW_LABELS[w.id] || String(w.label || w.id),
        usedPercent: used,
        remainingPercent: rem,
        resetsAt: w.resetsAt || null,
        windowDurationMins: Number(w.windowDurationMins || 0),
      };
    });
    const tp = todayByProv.get(norm) || { costUsd: 0, totalTokens: 0 };
    const wp = weekByProv.get(norm) || { costUsd: 0, totalTokens: 0 };
    providers.push({
      id: norm,
      name: String(acc.displayName || meta.name),
      subtitle: String(acc.plan || ""),
      accent: meta.accent,
      windows,
      todayCostUsd: Number(tp.costUsd.toFixed(4)),
      todayTokens: tp.totalTokens,
      weekCostUsd: Number(wp.costUsd.toFixed(4)),
      weekTokens: wp.totalTokens,
    });
  }

  for (const [prov, wp] of weekByProv.entries()) {
    if (seen.has(prov)) continue;
    const meta = PROVIDER_META[prov] || { name: prov, accent: "#94A3B8" };
    const tp = todayByProv.get(prov) || { costUsd: 0, totalTokens: 0 };
    providers.push({
      id: prov,
      name: meta.name,
      subtitle: "Local Telemetry",
      accent: meta.accent,
      windows: [],
      todayCostUsd: Number(tp.costUsd.toFixed(4)),
      todayTokens: tp.totalTokens,
      weekCostUsd: Number(wp.costUsd.toFixed(4)),
      weekTokens: wp.totalTokens,
    });
  }

  const sortModels = (m) =>
    Array.from(m.values())
      .map((x) => ({ ...x, costUsd: Number(x.costUsd.toFixed(4)) }))
      .sort((a, b) => b.costUsd - a.costUsd || b.totalTokens - a.totalTokens);

  return {
    schemaVersion: 1,
    generatedAt: now.toISOString(),
    hostName: os.hostname(),
    stale: false,
    sourceStatus: "live",
    summary: {
      ...summary,
      todayCostUsd: Number(summary.todayCostUsd.toFixed(4)),
      todayCacheSavingsUsd: Number(summary.todayCacheSavingsUsd.toFixed(4)),
      weekCostUsd: Number(summary.weekCostUsd.toFixed(4)),
      weekCacheSavingsUsd: Number(summary.weekCacheSavingsUsd.toFixed(4)),
    },
    providers,
    daily: buildDailySeries(dailyMap, todayLabel),
    modelsToday: sortModels(modelsTodayMap).slice(0, 8),
    modelsWeek: sortModels(modelsWeekMap).slice(0, 12),
  };
}

function scanLocalCodexSessions(codexDir = path.join(os.homedir(), ".codex", "sessions"), now = new Date()) {
  const minMs = now.getTime() - 7 * 24 * 3600 * 1000;
  const files = walkJsonlFiles(codexDir, minMs, 5);
  if (files.length === 0) return null;

  let latestLimits = null;
  let latestLimitsTs = 0;
  const dailyMap = new Map();
  let totalWeekTokens = 0;
  let totalWeekCost = 0;

  for (const file of files) {
    let lines;
    try {
      lines = fs.readFileSync(file.path, "utf8").split("\n");
    } catch {
      continue;
    }
    for (const line of lines) {
      if (!line || !line.includes("token_count")) continue;
      let ev;
      try {
        ev = JSON.parse(line);
      } catch {
        continue;
      }
      if (ev.type !== "event_msg" || !ev.payload || ev.payload.type !== "token_count") continue;
      const tsMs = Date.parse(ev.timestamp || "");
      const day = (ev.timestamp || "").slice(0, 10);
      if (ev.payload.rate_limits && Number.isFinite(tsMs) && tsMs >= latestLimitsTs) {
        latestLimitsTs = tsMs;
        latestLimits = ev.payload.rate_limits;
      }
      const turn = ev.payload.info && ev.payload.info.last_token_usage;
      if (turn && day.length === 10) {
        const uncached = Math.max(0, Number(turn.input_tokens || 0) - Number(turn.cached_input_tokens || 0));
        const cached = Number(turn.cached_input_tokens || 0);
        const out = Number(turn.output_tokens || 0);
        const toks = Number(turn.total_tokens || uncached + cached + out);
        const usd = estimateUsd("gpt-6", uncached, cached, 0, out);

        const d = dailyMap.get(day) || { day, costUsd: 0, cacheSavingsUsd: 0, totalTokens: 0, byProvider: {} };
        d.costUsd += usd;
        d.totalTokens += toks;
        d.byProvider.codex = (d.byProvider.codex || 0) + usd;
        dailyMap.set(day, d);
        totalWeekTokens += toks;
        totalWeekCost += usd;
      }
    }
  }

  const today = utcDayOffset(0, now);
  const todayEntry = dailyMap.get(today) || { costUsd: 0, totalTokens: 0 };
  const windows = [];
  if (latestLimits) {
    for (const [key, label, kind] of [
      ["primary", "5h Session", "session"],
      ["secondary", "Weekly", "weekly"],
    ]) {
      const w = latestLimits[key];
      if (!w) continue;
      const used = Math.round(Number(w.used_percent || 0) * 10) / 10;
      const resetIso = w.resets_at ? new Date(Number(w.resets_at) * 1000).toISOString() : null;
      windows.push({
        id: key,
        kind,
        label,
        usedPercent: used,
        remainingPercent: Math.max(0, 100 - used),
        resetsAt: resetIso,
        windowDurationMins: Number(w.window_minutes || 0),
      });
    }
  }

  if (windows.length === 0 && totalWeekTokens === 0) return null;
  const plan = latestLimits && latestLimits.plan_type ? `ChatGPT ${latestLimits.plan_type}` : "Local Codex CLI";
  return {
    provider: {
      id: "codex",
      name: "Codex",
      subtitle: plan,
      accent: PROVIDER_META.codex.accent,
      windows,
      todayCostUsd: Number(todayEntry.costUsd.toFixed(4)),
      todayTokens: todayEntry.totalTokens,
      weekCostUsd: Number(totalWeekCost.toFixed(4)),
      weekTokens: totalWeekTokens,
    },
    dailyMap,
  };
}

function scanLocalClaudeSessions(claudeDir = path.join(os.homedir(), ".claude", "projects"), now = new Date()) {
  const minMs = now.getTime() - 7 * 24 * 3600 * 1000;
  const files = walkJsonlFiles(claudeDir, minMs, 4);
  if (files.length === 0) return null;

  const seenRequests = new Set();
  const dailyMap = new Map();
  const modelsToday = new Map();
  let totalWeekTokens = 0;
  let totalWeekCost = 0;
  const today = utcDayOffset(0, now);

  for (const file of files) {
    let lines;
    try {
      lines = fs.readFileSync(file.path, "utf8").split("\n");
    } catch {
      continue;
    }
    for (const line of lines) {
      if (!line || !line.includes('"usage"')) continue;
      let ev;
      try {
        ev = JSON.parse(line);
      } catch {
        continue;
      }
      const msg = ev.message || {};
      const u = msg.usage;
      if (!u) continue;
      const dedupKey = `${msg.id || ev.uuid || ""}:${ev.requestId || ""}`;
      if (dedupKey !== ":" && seenRequests.has(dedupKey)) continue;
      seenRequests.add(dedupKey);

      const day = String(ev.timestamp || "").slice(0, 10);
      if (day.length !== 10) continue;
      const model = String(msg.model || ev.requestedModel || "claude");
      const inp = Number(u.input_tokens || 0);
      const cached = Number(u.cache_read_input_tokens || 0);
      const write = Number(u.cache_creation_input_tokens || 0);
      const out = Number(u.output_tokens || 0);
      const toks = inp + cached + write + out;
      const usd = estimateUsd(model, inp, cached, write, out);

      const d = dailyMap.get(day) || { day, costUsd: 0, cacheSavingsUsd: 0, totalTokens: 0, byProvider: {} };
      d.costUsd += usd;
      d.totalTokens += toks;
      d.byProvider.claude = (d.byProvider.claude || 0) + usd;
      dailyMap.set(day, d);
      totalWeekTokens += toks;
      totalWeekCost += usd;

      if (day === today) {
        const cur = modelsToday.get(model) || { provider: "claude", model, costUsd: 0, totalTokens: 0, sessions: 1 };
        cur.costUsd += usd;
        cur.totalTokens += toks;
        modelsToday.set(model, cur);
      }
    }
  }

  if (totalWeekTokens === 0) return null;
  const todayEntry = dailyMap.get(today) || { costUsd: 0, totalTokens: 0 };
  return {
    provider: {
      id: "claude",
      name: "Claude",
      subtitle: "Local Claude Code",
      accent: PROVIDER_META.claude.accent,
      windows: [],
      todayCostUsd: Number(todayEntry.costUsd.toFixed(4)),
      todayTokens: todayEntry.totalTokens,
      weekCostUsd: Number(totalWeekCost.toFixed(4)),
      weekTokens: totalWeekTokens,
    },
    dailyMap,
    modelsToday: Array.from(modelsToday.values()),
  };
}

async function fetchJson(url, headers = {}, timeoutMs = 8000) {
  const res = await fetch(url, {
    method: "GET",
    headers: { Accept: "application/json", ...headers },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}`);
  }
  return res.json();
}

async function fetchOpenRouter(key) {
  const credits = await fetchJson("https://openrouter.ai/api/v1/credits", {
    Authorization: `Bearer ${key}`,
  });
  const cData = credits.data || {};
  const totalCredits = Number(cData.total_credits || 0);
  const totalUsage = Number(cData.total_usage || 0);

  let daily = 0;
  let weekly = 0;
  try {
    const keyInfo = await fetchJson("https://openrouter.ai/api/v1/key", {
      Authorization: `Bearer ${key}`,
    });
    daily = Number((keyInfo.data && keyInfo.data.usage_daily) || 0);
    weekly = Number((keyInfo.data && keyInfo.data.usage_weekly) || 0);
  } catch {
    // optional key endpoint
  }

  const remaining = Math.max(0, totalCredits - totalUsage);
  const pct = totalCredits > 0 ? Math.min(100, Math.round((totalUsage / totalCredits) * 1000) / 10) : 0;
  return {
    id: "openrouter",
    name: "OpenRouter",
    subtitle: "Direct Credits",
    accent: PROVIDER_META.openrouter.accent,
    extraFoot: `$${remaining.toFixed(2)} left`,
    todayCostUsd: Number(daily.toFixed(4)),
    todayTokens: 0,
    weekCostUsd: Number(weekly.toFixed(4)),
    weekTokens: 0,
    windows: [
      {
        id: "credits",
        kind: "credit",
        label: "Credits Used",
        usedPercent: pct,
        remainingPercent: Math.max(0, 100 - pct),
        resetsAt: null,
        windowDurationMins: 0,
      },
    ],
  };
}

async function fetchAnthropicAdmin(adminKey, now = new Date()) {
  const end = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1)).toISOString();
  const start = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - 6)).toISOString();
  const url = `https://api.anthropic.com/v1/organizations/cost_report?starting_at=${encodeURIComponent(start)}&ending_at=${encodeURIComponent(end)}&bucket_width=1d`;
  const data = await fetchJson(url, { "x-api-key": adminKey, "anthropic-version": "2023-06-01" });
  const todayPrefix = utcDayOffset(0, now);
  let todayUsd = 0;
  let weekUsd = 0;
  for (const bucket of data.data || []) {
    let bSum = 0;
    for (const r of bucket.results || []) {
      bSum += Number(r.amount || 0) / 100;
    }
    weekUsd += bSum;
    if (String(bucket.starting_at || "").startsWith(todayPrefix)) todayUsd += bSum;
  }
  return {
    id: "anthropic_api",
    name: "Anthropic API",
    subtitle: "Org Billing",
    accent: PROVIDER_META.anthropic_api.accent,
    extraFoot: `$${weekUsd.toFixed(2)} 7d`,
    todayCostUsd: Number(todayUsd.toFixed(4)),
    todayTokens: 0,
    weekCostUsd: Number(weekUsd.toFixed(4)),
    weekTokens: 0,
    windows: [],
  };
}

async function fetchOpenAiAdmin(adminKey, now = new Date()) {
  const todayEpoch = Math.floor(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()) / 1000);
  const startEpoch = todayEpoch - 6 * 86400;
  const url = `https://api.openai.com/v1/organization/costs?start_time=${startEpoch}&limit=7`;
  const data = await fetchJson(url, { Authorization: `Bearer ${adminKey}` });
  let todayUsd = 0;
  let weekUsd = 0;
  for (const bucket of data.data || []) {
    let bSum = 0;
    for (const r of bucket.results || []) {
      bSum += Number((r.amount && r.amount.value) || 0);
    }
    weekUsd += bSum;
    if (Number(bucket.start_time || 0) >= todayEpoch) todayUsd += bSum;
  }
  return {
    id: "openai_api",
    name: "OpenAI API",
    subtitle: "Org Billing",
    accent: PROVIDER_META.openai_api.accent,
    extraFoot: `$${weekUsd.toFixed(2)} 7d`,
    todayCostUsd: Number(todayUsd.toFixed(4)),
    todayTokens: 0,
    weekCostUsd: Number(weekUsd.toFixed(4)),
    weekTokens: 0,
    windows: [],
  };
}

function mergeDailyMaps(targetSeries, extraDailyMap) {
  if (!extraDailyMap || extraDailyMap.size === 0) return targetSeries;
  const byDay = new Map(targetSeries.map((d) => [d.day, { ...d, byProvider: { ...(d.byProvider || {}) } }]));
  for (const [day, ex] of extraDailyMap.entries()) {
    const cur = byDay.get(day);
    if (!cur) continue;
    cur.costUsd = Number((cur.costUsd + ex.costUsd).toFixed(4));
    cur.totalTokens += ex.totalTokens;
    for (const [p, v] of Object.entries(ex.byProvider || {})) {
      cur.byProvider[p] = Number(((cur.byProvider[p] || 0) + v).toFixed(4));
    }
    byDay.set(day, cur);
  }
  return Array.from(byDay.values()).sort((a, b) => a.day.localeCompare(b.day));
}

async function collectAllUsage(config = {}, now = new Date()) {
  const errors = [];
  let base = null;
  const sources = [];

  // 1. Optional Remote / LAN PC Bridge
  const bridgeUrls = [config.bridgeUrl, config.bridgeFallbackUrl].filter((u) => u && u.trim());
  if (bridgeUrls.length > 0) {
    for (const rawUrl of bridgeUrls) {
      const clean = rawUrl.trim().replace(/\/+$/, "");
      try {
        const headers = config.bridgeToken ? { Authorization: `Bearer ${config.bridgeToken.trim()}` } : {};
        base = await fetchJson(`${clean}/api/v1/usage`, headers, 4500);
        sources.push(`Bridge (${base.hostName || clean})`);
        break;
      } catch (err) {
        errors.push(`Bridge ${clean}: ${err.message}`);
      }
    }
  }

  // 2. Local T3 Code CLI (when running on a machine with T3 Code)
  if (!base && config.enableLocalT3 !== false) {
    try {
      const t3 = findT3Binary(config.t3Path);
      const since = utcDayOffset(6, now);
      const until = utcDayOffset(0, now);
      const [limitsRaw, tokensRaw] = await Promise.all([
        execFileAsync(t3, ["usage", "limits"], 8000),
        execFileAsync(t3, ["usage", "tokens", "--since", since, "--until", until], 10000),
      ]);
      base = buildPayloadFromT3(JSON.parse(limitsRaw), JSON.parse(tokensRaw), now);
      sources.push(`T3 Code (${os.hostname()})`);
    } catch (err) {
      if (config.bridgeUrl) errors.push(`Local T3: ${err.message}`);
    }
  }

  // 3. Direct Local Codex & Claude CLI scanners (fallback or supplemental if T3 wasn't available)
  const existingIds = new Set((base ? base.providers : []).map((p) => p.id));
  const todayLabel = (base && base.summary && base.summary.todayLabel) || utcDayOffset(0, now);
  if (!base) {
    base = {
      schemaVersion: 1,
      generatedAt: now.toISOString(),
      hostName: os.hostname(),
      stale: false,
      sourceStatus: "live",
      summary: {
        todayLabel,
        todayTimeZone: "UTC",
        todayCostUsd: 0,
        todayCacheSavingsUsd: 0,
        todayInputTokens: 0,
        todayCachedTokens: 0,
        todayCacheCreationTokens: 0,
        todayOutputTokens: 0,
        todayReasoningTokens: 0,
        todayTotalTokens: 0,
        weekCostUsd: 0,
        weekCacheSavingsUsd: 0,
        weekTotalTokens: 0,
      },
      providers: [],
      daily: buildDailySeries(new Map(), todayLabel),
      modelsToday: [],
      modelsWeek: [],
    };
  }

  if (config.enableLocalCodex !== false && !existingIds.has("codex")) {
    const codex = scanLocalCodexSessions(undefined, now);
    if (codex) {
      base.providers.push(codex.provider);
      base.summary.todayCostUsd += codex.provider.todayCostUsd;
      base.summary.todayTotalTokens += codex.provider.todayTokens;
      base.summary.weekCostUsd += codex.provider.weekCostUsd;
      base.summary.weekTotalTokens += codex.provider.weekTokens;
      base.daily = mergeDailyMaps(base.daily, codex.dailyMap);
      sources.push("Codex CLI");
    }
  }

  if (config.enableLocalClaude !== false && !existingIds.has("claude")) {
    const claude = scanLocalClaudeSessions(undefined, now);
    if (claude) {
      base.providers.push(claude.provider);
      base.summary.todayCostUsd += claude.provider.todayCostUsd;
      base.summary.todayTotalTokens += claude.provider.todayTokens;
      base.summary.weekCostUsd += claude.provider.weekCostUsd;
      base.summary.weekTotalTokens += claude.provider.weekTokens;
      base.daily = mergeDailyMaps(base.daily, claude.dailyMap);
      base.modelsToday.push(...claude.modelsToday);
      sources.push("Claude Code");
    }
  }

  // 4. Optional Custom JSON Endpoint
  if (config.customJsonUrl && config.customJsonUrl.trim()) {
    try {
      const headers = config.customJsonToken ? { Authorization: `Bearer ${config.customJsonToken.trim()}` } : {};
      const custom = await fetchJson(config.customJsonUrl.trim(), headers, 7000);
      if (Array.isArray(custom.providers)) {
        for (const p of custom.providers) {
          base.providers.push(p);
          base.summary.todayCostUsd += Number(p.todayCostUsd || 0);
          base.summary.weekCostUsd += Number(p.weekCostUsd || 0);
        }
        sources.push("Custom JSON");
      }
    } catch (err) {
      errors.push(`Custom JSON: ${err.message}`);
    }
  }

  // 5. Optional Direct Cloud APIs
  if (config.openRouterKey && config.openRouterKey.trim()) {
    try {
      const or = await fetchOpenRouter(config.openRouterKey.trim());
      base.providers.push(or);
      base.summary.todayCostUsd += or.todayCostUsd;
      base.summary.weekCostUsd += or.weekCostUsd;
      sources.push("OpenRouter");
    } catch (err) {
      errors.push(`OpenRouter: ${err.message}`);
    }
  }

  if (config.anthropicAdminKey && config.anthropicAdminKey.trim()) {
    try {
      const ant = await fetchAnthropicAdmin(config.anthropicAdminKey.trim(), now);
      base.providers.push(ant);
      base.summary.todayCostUsd += ant.todayCostUsd;
      base.summary.weekCostUsd += ant.weekCostUsd;
      sources.push("Anthropic API");
    } catch (err) {
      errors.push(`Anthropic API: ${err.message}`);
    }
  }

  if (config.openAiAdminKey && config.openAiAdminKey.trim()) {
    try {
      const oai = await fetchOpenAiAdmin(config.openAiAdminKey.trim(), now);
      base.providers.push(oai);
      base.summary.todayCostUsd += oai.todayCostUsd;
      base.summary.weekCostUsd += oai.weekCostUsd;
      sources.push("OpenAI API");
    } catch (err) {
      errors.push(`OpenAI API: ${err.message}`);
    }
  }

  base.summary.todayCostUsd = Number(base.summary.todayCostUsd.toFixed(4));
  base.summary.weekCostUsd = Number(base.summary.weekCostUsd.toFixed(4));
  base.sourcesLabel = sources.join(" + ") || "No sources";
  base.errors = errors;

  if (base.providers.length === 0 && sources.length === 0) {
    base.sourceStatus = errors.length > 0 ? "offline" : "unconfigured";
  }

  return base;
}

module.exports = {
  buildPayloadFromT3,
  scanLocalCodexSessions,
  scanLocalClaudeSessions,
  collectAllUsage,
  estimateUsd,
  findT3Binary,
};
