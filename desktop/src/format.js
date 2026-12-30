"use strict";

function formatUsd(usd) {
  const n = Number(usd) || 0;
  if (n >= 1000) return `$${(n / 1000).toFixed(2)}k`;
  if (n >= 100) return `$${Math.round(n)}`;
  return `$${n.toFixed(2)}`;
}

function formatUsdExact(usd) {
  const n = Number(usd) || 0;
  return `$${n.toFixed(2)}`;
}

function formatTokens(tokens) {
  const n = Number(tokens) || 0;
  if (n >= 1_000_000_000) return `${(n / 1_000_000_000).toFixed(2)}B`;
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`;
  if (n >= 1_000) return `${Math.round(n / 1_000)}K`;
  return String(Math.round(n));
}

function formatCountdown(resetsAtIso, nowMs = Date.now()) {
  if (!resetsAtIso) return "";
  const resetMs = Date.parse(resetsAtIso);
  if (!Number.isFinite(resetMs)) return "";
  const diffMs = resetMs - nowMs;
  if (diffMs <= 0) return "Reset";
  const mins = Math.floor(diffMs / 60_000);
  if (mins < 1) return "<1m";
  if (mins < 60) return `${mins}m`;
  const hrs = Math.floor(mins / 60);
  const remMins = mins % 60;
  if (hrs < 24) return remMins > 0 ? `${hrs}h ${remMins}m` : `${hrs}h`;
  const days = Math.floor(hrs / 24);
  const remHrs = hrs % 24;
  return remHrs > 0 ? `${days}d ${remHrs}h` : `${days}d`;
}

function formatAge(isoOrMs, nowMs = Date.now()) {
  const ts = typeof isoOrMs === "number" ? isoOrMs : Date.parse(isoOrMs || "");
  if (!Number.isFinite(ts) || ts <= 0) return "";
  const mins = Math.max(0, Math.floor((nowMs - ts) / 60_000));
  if (mins < 1) return "now";
  if (mins < 60) return `${mins}m ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  return `${Math.floor(hrs / 24)}d ago`;
}

function effectiveUsedPercent(win, nowMs = Date.now()) {
  if (!win) return 0;
  if (win.resetsAt) {
    const resetMs = Date.parse(win.resetsAt);
    if (Number.isFinite(resetMs) && nowMs >= resetMs) return 0;
  }
  return Math.max(0, Math.min(100, Number(win.usedPercent) || 0));
}

function quotaTone(usedPercent) {
  if (usedPercent >= 95) return "danger";
  if (usedPercent >= 75) return "warn";
  return "ok";
}

module.exports = {
  formatUsd,
  formatUsdExact,
  formatTokens,
  formatCountdown,
  formatAge,
  effectiveUsedPercent,
  quotaTone,
};
