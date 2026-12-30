"use strict";

const $ = (id) => document.getElementById(id);

let currentSnap = null;
let currentConfig = null;
let inSettings = false;

function fmtUsd(usd) {
  const n = Number(usd) || 0;
  if (n >= 1000) return `$${(n / 1000).toFixed(2)}k`;
  if (n >= 100) return `$${Math.round(n)}`;
  return `$${n.toFixed(2)}`;
}

function fmtTokens(t) {
  const n = Number(t) || 0;
  if (n >= 1e9) return `${(n / 1e9).toFixed(2)}B`;
  if (n >= 1e6) return `${(n / 1e6).toFixed(1)}M`;
  if (n >= 1e3) return `${Math.round(n / 1e3)}K`;
  return String(Math.round(n));
}

function fmtCountdown(iso) {
  if (!iso) return "";
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms)) return "";
  const diff = ms - Date.now();
  if (diff <= 0) return "Reset";
  const mins = Math.floor(diff / 60_000);
  if (mins < 1) return "<1m";
  if (mins < 60) return `${mins}m`;
  const hrs = Math.floor(mins / 60);
  const rm = mins % 60;
  if (hrs < 24) return rm > 0 ? `${hrs}h ${rm}m` : `${hrs}h`;
  const days = Math.floor(hrs / 24);
  const rh = hrs % 24;
  return rh > 0 ? `${days}d ${rh}h` : `${days}d`;
}

function fmtAge(iso) {
  const ts = Date.parse(iso || "");
  if (!Number.isFinite(ts) || ts <= 0) return "";
  const mins = Math.max(0, Math.floor((Date.now() - ts) / 60_000));
  if (mins < 1) return "now";
  if (mins < 60) return `${mins}m`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h`;
  return `${Math.floor(hrs / 24)}d`;
}

function effectiveUsed(w) {
  if (w.resetsAt) {
    const ms = Date.parse(w.resetsAt);
    if (Number.isFinite(ms) && Date.now() >= ms) return 0;
  }
  return Math.max(0, Math.min(100, Number(w.usedPercent) || 0));
}

const THEMES = [
  ["crimson", "Crimson Noir"],
  ["bloodglass", "Black & Red Glass"],
  ["oled", "OLED Void"],
  ["glass", "Obsidian Glass"],
  ["cyber", "Cyber Neon"],
  ["emerald", "Matrix Emerald"],
  ["amber", "Terminal Amber"],
  ["light", "Paper Light"],
  ["auto", "Auto System"],
];

function themeMonoPalette(theme) {
  if (theme === "crimson" || theme === "bloodglass") {
    return { codex: "#EF233C", claude: "#FB7185", antigravity: "#DC2626", other: "#F43F5E", dot: "#EF233C" };
  }
  if (theme === "emerald") {
    return { codex: "#10B981", claude: "#34D399", antigravity: "#059669", other: "#6EE7B7", dot: "#10B981" };
  }
  if (theme === "amber") {
    return { codex: "#F59E0B", claude: "#FBBF24", antigravity: "#D97706", other: "#FCD34D", dot: "#F59E0B" };
  }
  if (theme === "cyber") {
    return { codex: "#22D3EE", claude: "#E879F9", antigravity: "#818CF8", other: "#38BDF8", dot: "#22D3EE" };
  }
  return null;
}

function barColor(used, accent, theme) {
  const mono = themeMonoPalette(theme);
  if (used >= 95) return mono ? "#FF1E38" : "#EF4444";
  if (used >= 75) return mono ? "#F97316" : "#F59E0B";
  return mono ? mono.codex : (accent || "#60A5FA");
}

function providerColor(id, theme) {
  const mono = themeMonoPalette(theme);
  if (mono) {
    if (id === "codex") return mono.codex;
    if (id === "claude" || id === "claudeAgent") return mono.claude;
    if (id === "antigravity") return mono.antigravity;
    return mono.other;
  }
  if (id === "codex") return "#10B981";
  if (id === "claude" || id === "claudeAgent") return "#E87A54";
  if (id === "antigravity") return "#60A5FA";
  if (id === "openrouter") return "#A855F7";
  if (id === "anthropic_api") return "#F97316";
  if (id === "openai_api") return "#14B8A6";
  return "#60A5FA";
}

function shortWinLabel(w) {
  if (w.id === "gemini-5h") return "Gem 5h";
  if (w.id === "gemini-weekly") return "Gem Wk";
  if (w.id === "3p-5h") return "3P 5h";
  if (w.id === "3p-weekly") return "3P Wk";
  if (w.kind === "session") return "5h";
  if (w.kind === "weekly") return "Wk";
  return w.label || w.id;
}

function pickCardWindows(p, expanded) {
  const wins = p.windows || [];
  if (expanded || wins.length <= 2) return wins;
  const out = [wins[0]];
  let best = wins[1];
  for (let i = 1; i < wins.length; i++) {
    if (effectiveUsed(wins[i]) > effectiveUsed(best)) best = wins[i];
  }
  out.push(best);
  return out;
}

function applyThemeAndFlags(cfg) {
  if (!cfg) return;
  document.body.className = `theme-${cfg.theme || "crimson"}${cfg.lockPosition ? " locked" : ""}`;
  $("btn-pin").classList.toggle("active", Boolean(cfg.alwaysOnTop));
  $("btn-lock").classList.toggle("active", Boolean(cfg.lockPosition));
  $("btn-expand").classList.toggle("active", Boolean(cfg.expanded));
  $("expanded-section").classList.toggle("hidden", !cfg.expanded);
}

function render() {
  if (!currentSnap || !currentConfig) return;
  applyThemeAndFlags(currentConfig);

  const dot = $("status-dot");
  dot.className = "status-dot";
  if (currentSnap.sourceStatus === "offline" || currentSnap.sourceStatus === "unconfigured") {
    dot.classList.add(currentSnap.sourceStatus === "unconfigured" ? "cached" : "offline");
  } else if (currentSnap.stale || currentSnap.sourceStatus === "cached") {
    dot.classList.add("cached");
  }

  const age = fmtAge(currentSnap.generatedAt);
  const src = currentSnap.sourcesLabel || currentSnap.hostName || "";
  if (currentSnap.sourceStatus === "unconfigured") {
    $("status-sub").textContent = "Setup needed";
  } else if (currentSnap.stale) {
    $("status-sub").textContent = `Cached${age ? ` · ${age}` : ""}`;
  } else {
    $("status-sub").textContent = `${src}${age && age !== "now" ? ` · ${age}` : ""}`;
  }

  const spendPill = $("spend-pill");
  const hasProvs = (currentSnap.providers || []).length > 0;
  if (currentConfig.showSpend && hasProvs && currentSnap.summary) {
    spendPill.classList.remove("hidden");
    spendPill.textContent = `${fmtUsd(currentSnap.summary.todayCostUsd)} · ${fmtUsd(currentSnap.summary.weekCostUsd)} 7d`;
  } else {
    spendPill.classList.add("hidden");
  }

  const notice = $("notice-banner");
  if (currentSnap.errors && currentSnap.errors.length > 0 && currentSnap.providers.length === 0) {
    notice.textContent = currentSnap.errors[0];
    notice.classList.remove("hidden");
  } else {
    notice.classList.add("hidden");
  }

  const grid = $("providers-grid");
  grid.innerHTML = "";

  if (!hasProvs) {
    const empty = document.createElement("div");
    empty.className = "empty-card";
    empty.innerHTML = `
      <strong>No AI usage detected yet</strong>
      <p>Works automatically with T3 Code, Codex CLI, or Claude Code on this machine—or open Setup to connect a remote PC Bridge, OpenRouter, Anthropic, or OpenAI key.</p>
      <div><button id="btn-empty-setup" class="btn primary">Open Setup</button></div>
    `;
    grid.appendChild(empty);
    $("btn-empty-setup").addEventListener("click", openSettings);
    return;
  }

  const theme = currentConfig.theme || "crimson";
  const showRem = Boolean(currentConfig.showRemaining);
  for (const p of currentSnap.providers) {
    const card = document.createElement("div");
    card.className = "card";
    const pCol = providerColor(p.id, theme);

    const head = document.createElement("div");
    head.className = "card-head";
    const pDot = document.createElement("span");
    pDot.className = "prov-dot";
    pDot.style.background = pCol;
    const pName = document.createElement("span");
    pName.className = "prov-name";
    pName.textContent = p.name;
    head.append(pDot, pName);
    card.appendChild(head);

    if (currentConfig.expanded && p.subtitle) {
      const sub = document.createElement("div");
      sub.className = "prov-sub";
      sub.textContent = p.subtitle;
      card.appendChild(sub);
    }

    const wins = pickCardWindows(p, currentConfig.expanded);
    if (wins.length > 0) {
      for (const w of wins) {
        const used = effectiveUsed(w);
        const disp = showRem ? Math.max(0, 100 - used) : used;
        const row = document.createElement("div");
        row.className = "win-row";

        const meta = document.createElement("div");
        meta.className = "win-meta";
        const lbl = document.createElement("span");
        lbl.className = `win-lbl${used >= 95 ? " danger" : used >= 75 ? " warn" : ""}`;
        lbl.textContent = `${shortWinLabel(w)} ${Math.round(disp)}%`;
        const rst = document.createElement("span");
        rst.className = "win-rst";
        rst.textContent = fmtCountdown(w.resetsAt);
        meta.append(lbl, rst);

        const track = document.createElement("div");
        track.className = "bar-track";
        const fill = document.createElement("div");
        fill.className = "bar-fill";
        fill.style.width = `${showRem ? Math.max(0, 100 - used) : used}%`;
        fill.style.background = barColor(used, pCol, theme);
        track.appendChild(fill);

        row.append(meta, track);
        card.appendChild(row);
      }
    } else {
      const row = document.createElement("div");
      row.className = "win-row";
      row.innerHTML = `<div class="win-meta"><span class="win-lbl">Telemetry</span><span class="win-rst">${fmtUsd(p.todayCostUsd)}</span></div>`;
      const track = document.createElement("div");
      track.className = "bar-track";
      const fill = document.createElement("div");
      fill.className = "bar-fill";
      fill.style.width = "100%";
      fill.style.background = pCol;
      track.appendChild(fill);
      row.appendChild(track);
      card.appendChild(row);
    }

    const foot = document.createElement("div");
    foot.className = "card-foot";
    if (p.extraFoot) {
      foot.textContent = p.extraFoot;
    } else if (p.todayCostUsd > 0.005) {
      foot.textContent = `${fmtUsd(p.todayCostUsd)} today${p.todayTokens ? ` · ${fmtTokens(p.todayTokens)}` : ""}`;
    } else if (p.weekCostUsd > 0.005) {
      foot.textContent = `${fmtUsd(p.weekCostUsd)} 7d`;
    } else {
      foot.textContent = "No usage today";
    }
    card.appendChild(foot);
    grid.appendChild(card);
  }

  if (currentConfig.expanded && currentSnap.daily && currentSnap.daily.length > 0) {
    renderExpandedChart();
  }
}

function renderExpandedChart() {
  const s = currentSnap.summary || {};
  const saved = s.weekCacheSavingsUsd > 1 ? ` · ${fmtUsd(s.weekCacheSavingsUsd)} saved` : "";
  $("chart-summary").textContent = `${fmtUsd(s.weekCostUsd)} · ${fmtTokens(s.weekTotalTokens)} tok${saved}`;

  const bars = $("chart-bars");
  bars.innerHTML = "";
  const daily = currentSnap.daily || [];
  let maxUsd = 1;
  for (const d of daily) {
    if (d.costUsd > maxUsd) maxUsd = d.costUsd;
  }

  for (const d of daily) {
    const col = document.createElement("div");
    col.className = "day-col";
    col.title = `${d.day}: ${fmtUsd(d.costUsd)} (${fmtTokens(d.totalTokens)} tokens)`;

    const stack = document.createElement("div");
    stack.className = "day-stack";
    const byProv = Object.entries(d.byProvider || {}).filter(([, v]) => v > 0);
    if (byProv.length > 0) {
      for (const [prov, val] of byProv) {
        const seg = document.createElement("div");
        seg.className = "day-seg";
        seg.style.height = `${Math.max(4, (val / maxUsd) * 100)}%`;
        seg.style.background = providerColor(prov, currentConfig.theme || "crimson");
        stack.appendChild(seg);
      }
    } else if (d.costUsd > 0.005) {
      const seg = document.createElement("div");
      seg.className = "day-seg";
      seg.style.height = `${Math.max(4, (d.costUsd / maxUsd) * 100)}%`;
      seg.style.background = "var(--accent)";
      stack.appendChild(seg);
    }

    const lbl = document.createElement("span");
    lbl.className = "day-lbl";
    try {
      lbl.textContent = new Date(`${d.day}T12:00:00Z`).toLocaleDateString("en-US", { weekday: "narrow", timeZone: "UTC" });
    } catch {
      lbl.textContent = d.day.slice(-2);
    }
    col.append(stack, lbl);
    bars.appendChild(col);
  }

  const models = (currentSnap.modelsToday && currentSnap.modelsToday.length > 0)
    ? currentSnap.modelsToday
    : (currentSnap.modelsWeek || []);
  const mPrefix = (currentSnap.modelsToday && currentSnap.modelsToday.length > 0) ? "Today: " : "Top 7d: ";
  $("models-row").textContent = models.length > 0
    ? mPrefix + models.slice(0, 3).map((m) => `${m.model} (${fmtUsd(m.costUsd)})`).join(" · ")
    : "";
}

async function openSettings() {
  inSettings = true;
  currentConfig = await window.aiUsageApi.getConfig();
  $("in-pair-link").value = "";
  $("ck-local-t3").checked = currentConfig.enableLocalT3 !== false;
  $("ck-local-codex").checked = currentConfig.enableLocalCodex !== false;
  $("ck-local-claude").checked = currentConfig.enableLocalClaude !== false;
  $("in-bridge-url").value = currentConfig.bridgeUrl || "";
  $("in-bridge-fallback").value = currentConfig.bridgeFallbackUrl || "";
  $("in-bridge-token").value = currentConfig.bridgeToken || "";
  $("in-openrouter").value = currentConfig.openRouterKey || "";
  $("in-anthropic").value = currentConfig.anthropicAdminKey || "";
  $("in-openai").value = currentConfig.openAiAdminKey || "";
  $("in-custom-url").value = currentConfig.customJsonUrl || "";
  $("in-custom-token").value = currentConfig.customJsonToken || "";
  $("sel-theme").value = currentConfig.theme || "crimson";
  $("sel-refresh").value = String(currentConfig.refreshSeconds || 60);
  const op = Math.round((Number(currentConfig.opacity) || 0.96) * 100);
  $("in-opacity").value = String(op);
  $("opacity-val").textContent = `${op}%`;
  $("ck-remaining").checked = Boolean(currentConfig.showRemaining);
  $("ck-spend").checked = currentConfig.showSpend !== false;
  $("ck-taskbar").checked = currentConfig.skipTaskbar !== false;
  $("ck-autostart").checked = Boolean(currentConfig.launchAtLogin);
  $("bridge-test-msg").textContent = "";

  $("dashboard-view").classList.add("hidden");
  $("settings-view").classList.remove("hidden");
  if (!currentConfig.expanded) {
    await window.aiUsageApi.setWindowPrefs({ expanded: true });
  }
}

async function closeSettings(restoreCompactIfNeeded = false) {
  inSettings = false;
  $("settings-view").classList.add("hidden");
  $("dashboard-view").classList.remove("hidden");
  if (restoreCompactIfNeeded && currentConfig && !currentConfig.expanded) {
    await window.aiUsageApi.setWindowPrefs({ expanded: false });
  }
  render();
}

$("btn-theme").addEventListener("click", async () => {
  const cur = (currentConfig && currentConfig.theme) || "crimson";
  const idx = THEMES.findIndex(([k]) => k === cur);
  const [nextKey, nextLabel] = THEMES[(idx + 1) % THEMES.length];
  currentConfig = await window.aiUsageApi.setWindowPrefs({ theme: nextKey });
  render();
  $("status-sub").textContent = nextLabel;
});

$("btn-expand").addEventListener("click", async () => {
  const next = !Boolean(currentConfig && currentConfig.expanded);
  currentConfig = await window.aiUsageApi.setWindowPrefs({ expanded: next });
  render();
});

$("btn-pin").addEventListener("click", async () => {
  const next = !Boolean(currentConfig && currentConfig.alwaysOnTop);
  currentConfig = await window.aiUsageApi.setWindowPrefs({ alwaysOnTop: next });
  render();
});

$("btn-lock").addEventListener("click", async () => {
  const next = !Boolean(currentConfig && currentConfig.lockPosition);
  currentConfig = await window.aiUsageApi.setWindowPrefs({ lockPosition: next });
  render();
});

$("btn-refresh").addEventListener("click", async () => {
  const btn = $("btn-refresh");
  btn.classList.add("spinning");
  try {
    const res = await window.aiUsageApi.getUsage(true);
    currentSnap = res.snapshot;
    currentConfig = res.config;
    render();
  } finally {
    btn.classList.remove("spinning");
  }
});

$("btn-settings").addEventListener("click", () => {
  if (inSettings) closeSettings(true);
  else openSettings();
});

$("btn-hide").addEventListener("click", () => window.aiUsageApi.hideWidget());
$("btn-quit").addEventListener("click", () => window.aiUsageApi.quitApp());
$("btn-cancel-settings").addEventListener("click", () => closeSettings(true));

$("in-opacity").addEventListener("input", (e) => {
  $("opacity-val").textContent = `${e.target.value}%`;
});

$("btn-apply-pair").addEventListener("click", () => {
  const raw = $("in-pair-link").value.trim();
  try {
    const u = new URL(raw);
    if (u.protocol === "aiusage:") {
      const url = u.searchParams.get("url");
      const token = u.searchParams.get("token");
      const alt = u.searchParams.get("alt");
      if (url) $("in-bridge-url").value = url;
      if (alt) $("in-bridge-fallback").value = alt;
      if (token) $("in-bridge-token").value = token;
      $("bridge-test-msg").textContent = "Pairing details filled. Click Save.";
      $("bridge-test-msg").style.color = "#10B981";
      return;
    }
    if ((u.protocol === "http:" || u.protocol === "https:") && u.pathname === "/pair") {
      const tok = u.searchParams.get("t");
      if (tok) {
        $("in-bridge-url").value = u.origin;
        $("in-bridge-token").value = tok;
        $("bridge-test-msg").textContent = "Pairing details filled. Click Save.";
        $("bridge-test-msg").style.color = "#10B981";
        return;
      }
    }
  } catch {
    // invalid URL
  }
  $("bridge-test-msg").textContent = "Invalid pairing link.";
  $("bridge-test-msg").style.color = "#EF4444";
});

$("btn-test-bridge").addEventListener("click", async () => {
  const msg = $("bridge-test-msg");
  msg.textContent = "Testing...";
  msg.style.color = "var(--text-muted)";
  try {
    const res = await window.aiUsageApi.testBridge($("in-bridge-url").value);
    msg.textContent = `Connected: ${res.hostName || "ok"}`;
    msg.style.color = "#10B981";
  } catch (err) {
    msg.textContent = `Failed: ${err.message}`;
    msg.style.color = "#EF4444";
  }
});

$("btn-save-settings").addEventListener("click", async () => {
  const next = {
    ...currentConfig,
    enableLocalT3: $("ck-local-t3").checked,
    enableLocalCodex: $("ck-local-codex").checked,
    enableLocalClaude: $("ck-local-claude").checked,
    bridgeUrl: $("in-bridge-url").value.trim(),
    bridgeFallbackUrl: $("in-bridge-fallback").value.trim(),
    bridgeToken: $("in-bridge-token").value.trim(),
    openRouterKey: $("in-openrouter").value.trim(),
    anthropicAdminKey: $("in-anthropic").value.trim(),
    openAiAdminKey: $("in-openai").value.trim(),
    customJsonUrl: $("in-custom-url").value.trim(),
    customJsonToken: $("in-custom-token").value.trim(),
    theme: $("sel-theme").value,
    refreshSeconds: Number($("sel-refresh").value) || 60,
    opacity: Number($("in-opacity").value) / 100,
    showRemaining: $("ck-remaining").checked,
    showSpend: $("ck-spend").checked,
    skipTaskbar: $("ck-taskbar").checked,
    launchAtLogin: $("ck-autostart").checked,
  };
  const res = await window.aiUsageApi.saveConfig(next);
  currentSnap = res.snapshot;
  currentConfig = res.config;
  await closeSettings(false);
});

window.aiUsageApi.onUsageUpdate(({ snapshot, config }) => {
  currentSnap = snapshot;
  currentConfig = config;
  if (!inSettings) render();
});

window.aiUsageApi.onOpenSettings(() => openSettings());

(async () => {
  const res = await window.aiUsageApi.getUsage(false);
  currentSnap = res.snapshot;
  currentConfig = res.config;
  render();
  setInterval(() => {
    if (!inSettings) render();
  }, 30_000);
})();
