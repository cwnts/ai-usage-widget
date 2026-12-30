#!/usr/bin/env python3
"""Self-contained collector for the KDE Plasma 6 AI Usage plasmoid."""
from __future__ import annotations

import base64
import json
import os
import shutil
import socket
import subprocess
import sys
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

CACHE_PATH = Path.home() / ".cache/com.cwnts.aiusage/snapshot.json"

PROVIDER_META = {
    "codex": {"name": "Codex", "accent": "#10B981"},
    "claudeAgent": {"name": "Claude", "accent": "#E87A54"},
    "claude": {"name": "Claude", "accent": "#E87A54"},
    "antigravity": {"name": "Antigravity", "accent": "#60A5FA"},
    "openrouter": {"name": "OpenRouter", "accent": "#A855F7"},
    "anthropic_api": {"name": "Anthropic API", "accent": "#F97316"},
    "openai_api": {"name": "OpenAI API", "accent": "#14B8A6"},
}

WINDOW_LABELS = {
    "primary": "5h Session",
    "secondary": "Weekly",
    "five_hour": "5h Session",
    "seven_day": "Weekly",
    "gemini-5h": "Gemini 5h",
    "gemini-weekly": "Gemini Weekly",
    "3p-5h": "3P (Claude/GPT) 5h",
    "3p-weekly": "3P (Claude/GPT) Wk",
}

RATES_PER_M = {
    "opus": (15.0, 1.5, 18.75, 75.0),
    "sonnet": (3.0, 0.3, 3.75, 15.0),
    "haiku": (0.8, 0.08, 1.0, 4.0),
    "gpt": (2.5, 0.625, 2.5, 10.0),
}


def estimate_usd(model: str, uncached: int, cached: int, write: int, out: int) -> float:
    m = model.lower()
    r = RATES_PER_M["sonnet"]
    if "opus" in m:
        r = RATES_PER_M["opus"]
    elif "haiku" in m:
        r = RATES_PER_M["haiku"]
    elif any(k in m for k in ("gpt", "o3", "o4", "codex")):
        r = RATES_PER_M["gpt"]
    return (uncached * r[0] + cached * r[1] + write * r[2] + out * r[3]) / 1_000_000.0


def find_t3() -> str:
    found = os.environ.get("T3_BIN") or shutil.which("t3")
    if found:
        return found
    for cand in (Path.home() / ".t3/bin/t3", Path("/usr/local/bin/t3")):
        if cand.is_file():
            return str(cand)
    return "t3"


def fetch_json(url: str, headers: dict[str, str] | None = None, timeout: float = 6.0) -> dict[str, Any]:
    req = urllib.request.Request(url, headers={"Accept": "application/json", **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def normalize_driver(name: str) -> str:
    return "claude" if name == "claudeAgent" else name


def build_from_t3(limits_data: dict[str, Any], tokens_data: dict[str, Any], now: datetime) -> dict[str, Any]:
    today_label = str(tokens_data.get("untilDay") or now.date().isoformat())
    buckets = list(tokens_data.get("buckets") or [])

    daily_map: dict[str, dict[str, Any]] = {}
    today_prov: dict[str, dict[str, Any]] = {}
    week_prov: dict[str, dict[str, Any]] = {}
    models_today: dict[tuple[str, str], dict[str, Any]] = {}
    models_week: dict[tuple[str, str], dict[str, Any]] = {}

    today_cost = week_cost = today_saved = week_saved = 0.0
    today_tokens = week_tokens = 0

    for b in buckets:
        day = str(b.get("day") or "")
        prov = normalize_driver(str(b.get("provider") or "unknown"))
        model = str(b.get("model") or "unknown")
        tot = b.get("totals") or {}
        cost = float(b.get("costUsd") or 0.0)
        saved = float(b.get("cacheSavingsUsd") or 0.0)
        toks = int(
            (tot.get("uncachedInputTokens") or 0)
            + (tot.get("cachedInputTokens") or 0)
            + (tot.get("cacheCreationTokens") or 0)
            + (tot.get("outputTokens") or 0)
        )

        d = daily_map.setdefault(day, {"day": day, "costUsd": 0.0, "cacheSavingsUsd": 0.0, "totalTokens": 0, "byProvider": {}})
        d["costUsd"] += cost
        d["cacheSavingsUsd"] += saved
        d["totalTokens"] += toks
        d["byProvider"][prov] = d["byProvider"].get(prov, 0.0) + cost

        wp = week_prov.setdefault(prov, {"costUsd": 0.0, "totalTokens": 0})
        wp["costUsd"] += cost
        wp["totalTokens"] += toks
        week_cost += cost
        week_saved += saved
        week_tokens += toks

        mw = models_week.setdefault((prov, model), {"provider": prov, "model": model, "costUsd": 0.0, "totalTokens": 0})
        mw["costUsd"] += cost
        mw["totalTokens"] += toks

        if day == today_label:
            today_cost += cost
            today_saved += saved
            today_tokens += toks
            tp = today_prov.setdefault(prov, {"costUsd": 0.0, "totalTokens": 0})
            tp["costUsd"] += cost
            tp["totalTokens"] += toks
            mt = models_today.setdefault((prov, model), {"provider": prov, "model": model, "costUsd": 0.0, "totalTokens": 0})
            mt["costUsd"] += cost
            mt["totalTokens"] += toks

    anchor = datetime.strptime(today_label, "%Y-%m-%d").date()
    daily_series = []
    for off in range(6, -1, -1):
        ds = (anchor - timedelta(days=off)).isoformat()
        e = daily_map.get(ds, {"day": ds, "costUsd": 0.0, "cacheSavingsUsd": 0.0, "totalTokens": 0, "byProvider": {}})
        e["costUsd"] = round(e["costUsd"], 4)
        e["byProvider"] = {k: round(v, 4) for k, v in e["byProvider"].items()}
        daily_series.append(e)

    providers = []
    seen = set()
    for acc in limits_data.get("accounts") or []:
        drv = str(acc.get("driver") or acc.get("id") or "unknown")
        norm = normalize_driver(drv)
        seen.add(norm)
        meta = PROVIDER_META.get(drv) or PROVIDER_META.get(norm) or {"name": acc.get("displayName", norm), "accent": "#60A5FA"}
        windows = []
        for w in (acc.get("limits") or {}).get("windows") or []:
            wid = str(w.get("id") or "")
            used = round(float(w.get("usedPercent") or 0.0), 1)
            rem = w.get("remainingPercent")
            windows.append({
                "id": wid,
                "kind": str(w.get("kind") or "session"),
                "label": WINDOW_LABELS.get(wid, str(w.get("label") or wid)),
                "usedPercent": used,
                "remainingPercent": round(float(rem), 1) if rem is not None else round(max(0.0, 100.0 - used), 1),
                "resetsAt": w.get("resetsAt"),
            })
        tp = today_prov.get(norm, {"costUsd": 0.0, "totalTokens": 0})
        wp = week_prov.get(norm, {"costUsd": 0.0, "totalTokens": 0})
        providers.append({
            "id": norm,
            "name": str(acc.get("displayName") or meta["name"]),
            "subtitle": str(acc.get("plan") or ""),
            "accent": meta["accent"],
            "windows": windows,
            "todayCostUsd": round(tp["costUsd"], 4),
            "todayTokens": tp["totalTokens"],
            "weekCostUsd": round(wp["costUsd"], 4),
            "weekTokens": wp["totalTokens"],
        })

    for prov, wp in week_prov.items():
        if prov in seen:
            continue
        meta = PROVIDER_META.get(prov, {"name": prov.title(), "accent": "#60A5FA"})
        tp = today_prov.get(prov, {"costUsd": 0.0, "totalTokens": 0})
        providers.append({
            "id": prov,
            "name": meta["name"],
            "subtitle": "Local Telemetry",
            "accent": meta["accent"],
            "windows": [],
            "todayCostUsd": round(tp["costUsd"], 4),
            "todayTokens": tp["totalTokens"],
            "weekCostUsd": round(wp["costUsd"], 4),
            "weekTokens": wp["totalTokens"],
        })

    sort_m = lambda m: sorted(({**v, "costUsd": round(v["costUsd"], 4)} for v in m.values()), key=lambda x: x["costUsd"], reverse=True)
    return {
        "schemaVersion": 1,
        "generatedAt": now.isoformat().replace("+00:00", "Z"),
        "hostName": socket.gethostname(),
        "stale": False,
        "sourceStatus": "live",
        "summary": {
            "todayLabel": today_label,
            "todayCostUsd": round(today_cost, 4),
            "todayCacheSavingsUsd": round(today_saved, 4),
            "todayTotalTokens": today_tokens,
            "weekCostUsd": round(week_cost, 4),
            "weekCacheSavingsUsd": round(week_saved, 4),
            "weekTotalTokens": week_tokens,
        },
        "providers": providers,
        "daily": daily_series,
        "modelsToday": sort_m(models_today)[:6],
        "modelsWeek": sort_m(models_week)[:8],
    }


def scan_codex_sessions(codex_dir: Path | None = None, now: datetime | None = None) -> tuple[dict[str, Any], dict[str, Any]] | None:
    now = now or datetime.now(timezone.utc)
    root = codex_dir or (Path.home() / ".codex/sessions")
    if not root.is_dir():
        return None
    cutoff = now.timestamp() - 7 * 86400
    latest_limits = None
    latest_ts = ""
    daily_map: dict[str, dict[str, Any]] = {}
    week_cost = 0.0
    week_tokens = 0

    for p in sorted(root.rglob("*.jsonl")):
        try:
            if p.stat().st_mtime < cutoff:
                continue
            with p.open("r", encoding="utf-8", errors="ignore") as fh:
                for line in fh:
                    if "token_count" not in line:
                        continue
                    ev = json.loads(line)
                    if ev.get("type") != "event_msg":
                        continue
                    pl = ev.get("payload") or {}
                    if pl.get("type") != "token_count":
                        continue
                    ts = str(ev.get("timestamp") or "")
                    if pl.get("rate_limits") and ts >= latest_ts:
                        latest_ts = ts
                        latest_limits = pl["rate_limits"]
                    turn = (pl.get("info") or {}).get("last_token_usage")
                    if turn and len(ts) >= 10:
                        day = ts[:10]
                        cached = int(turn.get("cached_input_tokens") or 0)
                        uncached = max(0, int(turn.get("input_tokens") or 0) - cached)
                        out = int(turn.get("output_tokens") or 0)
                        toks = int(turn.get("total_tokens") or (uncached + cached + out))
                        usd = estimate_usd("gpt-6", uncached, cached, 0, out)
                        d = daily_map.setdefault(day, {"day": day, "costUsd": 0.0, "totalTokens": 0, "byProvider": {}})
                        d["costUsd"] += usd
                        d["totalTokens"] += toks
                        d["byProvider"]["codex"] = d["byProvider"].get("codex", 0.0) + usd
                        week_cost += usd
                        week_tokens += toks
        except Exception:
            continue

    windows = []
    if latest_limits:
        for key, label, kind in (("primary", "5h Session", "session"), ("secondary", "Weekly", "weekly")):
            w = latest_limits.get(key)
            if not w:
                continue
            used = round(float(w.get("used_percent") or 0.0), 1)
            ra = w.get("resets_at")
            reset_iso = datetime.fromtimestamp(float(ra), tz=timezone.utc).isoformat().replace("+00:00", "Z") if ra else None
            windows.append({
                "id": key,
                "kind": kind,
                "label": label,
                "usedPercent": used,
                "remainingPercent": max(0.0, 100.0 - used),
                "resetsAt": reset_iso,
            })

    if not windows and week_tokens == 0:
        return None
    today = now.date().isoformat()
    td = daily_map.get(today, {"costUsd": 0.0, "totalTokens": 0})
    plan = f"ChatGPT {latest_limits.get('plan_type')}" if latest_limits and latest_limits.get("plan_type") else "Local Codex CLI"
    return {
        "id": "codex",
        "name": "Codex",
        "subtitle": plan,
        "accent": PROVIDER_META["codex"]["accent"],
        "windows": windows,
        "todayCostUsd": round(td["costUsd"], 4),
        "todayTokens": td["totalTokens"],
        "weekCostUsd": round(week_cost, 4),
        "weekTokens": week_tokens,
    }, daily_map


def scan_claude_sessions(claude_dir: Path | None = None, now: datetime | None = None) -> tuple[dict[str, Any], dict[str, Any], list[dict[str, Any]]] | None:
    now = now or datetime.now(timezone.utc)
    root = claude_dir or (Path.home() / ".claude/projects")
    if not root.is_dir():
        return None
    cutoff = now.timestamp() - 7 * 86400
    seen_req: set[str] = set()
    daily_map: dict[str, dict[str, Any]] = {}
    models_today: dict[str, dict[str, Any]] = {}
    week_cost = 0.0
    week_tokens = 0
    today = now.date().isoformat()

    for p in sorted(root.rglob("*.jsonl")):
        try:
            if p.stat().st_mtime < cutoff:
                continue
            with p.open("r", encoding="utf-8", errors="ignore") as fh:
                for line in fh:
                    if '"usage"' not in line:
                        continue
                    ev = json.loads(line)
                    msg = ev.get("message") or {}
                    u = msg.get("usage")
                    if not u:
                        continue
                    dedup = f"{msg.get('id') or ev.get('uuid') or ''}:{ev.get('requestId') or ''}"
                    if dedup != ":" and dedup in seen_req:
                        continue
                    seen_req.add(dedup)
                    ts = str(ev.get("timestamp") or "")
                    if len(ts) < 10:
                        continue
                    day = ts[:10]
                    model = str(msg.get("model") or ev.get("requestedModel") or "claude")
                    inp = int(u.get("input_tokens") or 0)
                    cached = int(u.get("cache_read_input_tokens") or 0)
                    write = int(u.get("cache_creation_input_tokens") or 0)
                    out = int(u.get("output_tokens") or 0)
                    toks = inp + cached + write + out
                    usd = estimate_usd(model, inp, cached, write, out)
                    d = daily_map.setdefault(day, {"day": day, "costUsd": 0.0, "totalTokens": 0, "byProvider": {}})
                    d["costUsd"] += usd
                    d["totalTokens"] += toks
                    d["byProvider"]["claude"] = d["byProvider"].get("claude", 0.0) + usd
                    week_cost += usd
                    week_tokens += toks
                    if day == today:
                        m = models_today.setdefault(model, {"provider": "claude", "model": model, "costUsd": 0.0, "totalTokens": 0})
                        m["costUsd"] += usd
                        m["totalTokens"] += toks
        except Exception:
            continue

    if week_tokens == 0:
        return None
    td = daily_map.get(today, {"costUsd": 0.0, "totalTokens": 0})
    return {
        "id": "claude",
        "name": "Claude",
        "subtitle": "Local Claude Code",
        "accent": PROVIDER_META["claude"]["accent"],
        "windows": [],
        "todayCostUsd": round(td["costUsd"], 4),
        "todayTokens": td["totalTokens"],
        "weekCostUsd": round(week_cost, 4),
        "weekTokens": week_tokens,
    }, daily_map, list(models_today.values())


def collect(cfg: dict[str, Any]) -> dict[str, Any]:
    now = datetime.now(timezone.utc)
    errors: list[str] = []
    sources: list[str] = []
    base: dict[str, Any] | None = None

    b_url = str(cfg.get("bridgeUrl") or "").strip().rstrip("/")
    if b_url:
        try:
            tok = str(cfg.get("bridgeToken") or "").strip()
            headers = {"Authorization": f"Bearer {tok}"} if tok else {}
            base = fetch_json(f"{b_url}/api/v1/usage", headers=headers, timeout=4.5)
            sources.append(f"Bridge ({base.get('hostName') or 'remote'})")
        except Exception as exc:
            errors.append(f"Bridge: {exc}")

    if base is None and cfg.get("enableLocalT3", True):
        try:
            t3 = find_t3()
            since = (now.date() - timedelta(days=6)).isoformat()
            until = now.date().isoformat()
            lim_p = subprocess.run([t3, "usage", "limits"], capture_output=True, text=True, timeout=8, check=True)
            tok_p = subprocess.run([t3, "usage", "tokens", "--since", since, "--until", until], capture_output=True, text=True, timeout=10, check=True)
            base = build_from_t3(json.loads(lim_p.stdout), json.loads(tok_p.stdout), now)
            sources.append(f"T3 Code ({socket.gethostname()})")
        except Exception as exc:
            if b_url:
                errors.append(f"T3: {exc}")

    if base is None:
        today_str = now.date().isoformat()
        base = {
            "schemaVersion": 1,
            "generatedAt": now.isoformat().replace("+00:00", "Z"),
            "hostName": socket.gethostname(),
            "stale": False,
            "sourceStatus": "live",
            "summary": {
                "todayLabel": today_str,
                "todayCostUsd": 0.0,
                "todayCacheSavingsUsd": 0.0,
                "todayTotalTokens": 0,
                "weekCostUsd": 0.0,
                "weekCacheSavingsUsd": 0.0,
                "weekTotalTokens": 0,
            },
            "providers": [],
            "daily": [{"day": (now.date() - timedelta(days=o)).isoformat(), "costUsd": 0.0, "totalTokens": 0, "byProvider": {}} for o in range(6, -1, -1)],
            "modelsToday": [],
            "modelsWeek": [],
        }

    existing = {p["id"] for p in base["providers"]}

    def merge_daily(extra: dict[str, dict[str, Any]]) -> None:
        by_day = {d["day"]: d for d in base["daily"]}
        for day, ex in extra.items():
            if day in by_day:
                by_day[day]["costUsd"] = round(by_day[day]["costUsd"] + ex["costUsd"], 4)
                by_day[day]["totalTokens"] += ex["totalTokens"]
                for pk, pv in ex.get("byProvider", {}).items():
                    by_day[day]["byProvider"][pk] = round(by_day[day]["byProvider"].get(pk, 0.0) + pv, 4)

    if cfg.get("enableLocalCodex", True) and "codex" not in existing:
        res = scan_codex_sessions(now=now)
        if res:
            prov, dmap = res
            base["providers"].append(prov)
            base["summary"]["todayCostUsd"] += prov["todayCostUsd"]
            base["summary"]["todayTotalTokens"] += prov["todayTokens"]
            base["summary"]["weekCostUsd"] += prov["weekCostUsd"]
            base["summary"]["weekTotalTokens"] += prov["weekTokens"]
            merge_daily(dmap)
            sources.append("Codex CLI")

    if cfg.get("enableLocalClaude", True) and "claude" not in existing:
        res = scan_claude_sessions(now=now)
        if res:
            prov, dmap, mt = res
            base["providers"].append(prov)
            base["summary"]["todayCostUsd"] += prov["todayCostUsd"]
            base["summary"]["todayTotalTokens"] += prov["todayTokens"]
            base["summary"]["weekCostUsd"] += prov["weekCostUsd"]
            base["summary"]["weekTotalTokens"] += prov["weekTokens"]
            merge_daily(dmap)
            base["modelsToday"].extend(mt)
            sources.append("Claude Code")

    or_key = str(cfg.get("openRouterKey") or "").strip()
    if or_key:
        try:
            cr = fetch_json("https://openrouter.ai/api/v1/credits", {"Authorization": f"Bearer {or_key}"}).get("data") or {}
            total_cr = float(cr.get("total_credits") or 0.0)
            total_us = float(cr.get("total_usage") or 0.0)
            daily_u = weekly_u = 0.0
            try:
                ki = fetch_json("https://openrouter.ai/api/v1/key", {"Authorization": f"Bearer {or_key}"}).get("data") or {}
                daily_u = float(ki.get("usage_daily") or 0.0)
                weekly_u = float(ki.get("usage_weekly") or 0.0)
            except Exception:
                pass
            pct = round(min(100.0, (total_us / total_cr) * 100.0), 1) if total_cr > 0 else 0.0
            base["providers"].append({
                "id": "openrouter",
                "name": "OpenRouter",
                "subtitle": "Direct Credits",
                "accent": PROVIDER_META["openrouter"]["accent"],
                "extraFoot": f"${max(0.0, total_cr - total_us):.2f} left",
                "todayCostUsd": round(daily_u, 4),
                "todayTokens": 0,
                "weekCostUsd": round(weekly_u, 4),
                "weekTokens": 0,
                "windows": [{"id": "credits", "kind": "credit", "label": "Credits", "usedPercent": pct, "remainingPercent": max(0.0, 100.0 - pct), "resetsAt": None}],
            })
            base["summary"]["todayCostUsd"] += daily_u
            base["summary"]["weekCostUsd"] += weekly_u
            sources.append("OpenRouter")
        except Exception as exc:
            errors.append(f"OpenRouter: {exc}")

    ant_key = str(cfg.get("anthropicAdminKey") or "").strip()
    if ant_key:
        try:
            start = (now - timedelta(days=6)).replace(hour=0, minute=0, second=0, microsecond=0).isoformat().replace("+00:00", "Z")
            end = (now + timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0).isoformat().replace("+00:00", "Z")
            data = fetch_json(
                f"https://api.anthropic.com/v1/organizations/cost_report?starting_at={start}&ending_at={end}&bucket_width=1d",
                {"x-api-key": ant_key, "anthropic-version": "2023-06-01"},
            )
            today_u = week_u = 0.0
            today_pfx = now.date().isoformat()
            for b in data.get("data") or []:
                bs = sum(float(r.get("amount") or 0) / 100.0 for r in (b.get("results") or []))
                week_u += bs
                if str(b.get("starting_at") or "").startswith(today_pfx):
                    today_u += bs
            base["providers"].append({
                "id": "anthropic_api",
                "name": "Anthropic API",
                "subtitle": "Org Billing",
                "accent": PROVIDER_META["anthropic_api"]["accent"],
                "extraFoot": f"${week_u:.2f} 7d",
                "todayCostUsd": round(today_u, 4),
                "todayTokens": 0,
                "weekCostUsd": round(week_u, 4),
                "weekTokens": 0,
                "windows": [],
            })
            base["summary"]["todayCostUsd"] += today_u
            base["summary"]["weekCostUsd"] += week_u
            sources.append("Anthropic API")
        except Exception as exc:
            errors.append(f"Anthropic API: {exc}")

    oai_key = str(cfg.get("openAiAdminKey") or "").strip()
    if oai_key:
        try:
            t_epoch = int(datetime(now.year, now.month, now.day, tzinfo=timezone.utc).timestamp())
            s_epoch = t_epoch - 6 * 86400
            data = fetch_json(f"https://api.openai.com/v1/organization/costs?start_time={s_epoch}&limit=7", {"Authorization": f"Bearer {oai_key}"})
            today_u = week_u = 0.0
            for b in data.get("data") or []:
                bs = sum(float((r.get("amount") or {}).get("value") or 0.0) for r in (b.get("results") or []))
                week_u += bs
                if int(b.get("start_time") or 0) >= t_epoch:
                    today_u += bs
            base["providers"].append({
                "id": "openai_api",
                "name": "OpenAI API",
                "subtitle": "Org Billing",
                "accent": PROVIDER_META["openai_api"]["accent"],
                "extraFoot": f"${week_u:.2f} 7d",
                "todayCostUsd": round(today_u, 4),
                "todayTokens": 0,
                "weekCostUsd": round(week_u, 4),
                "weekTokens": 0,
                "windows": [],
            })
            base["summary"]["todayCostUsd"] += today_u
            base["summary"]["weekCostUsd"] += week_u
            sources.append("OpenAI API")
        except Exception as exc:
            errors.append(f"OpenAI API: {exc}")

    c_url = str(cfg.get("customJsonUrl") or "").strip()
    if c_url:
        try:
            c_tok = str(cfg.get("customJsonToken") or "").strip()
            custom = fetch_json(c_url, {"Authorization": f"Bearer {c_tok}"} if c_tok else None)
            for p in custom.get("providers") or []:
                base["providers"].append(p)
                base["summary"]["todayCostUsd"] += float(p.get("todayCostUsd") or 0.0)
                base["summary"]["weekCostUsd"] += float(p.get("weekCostUsd") or 0.0)
            sources.append("Custom JSON")
        except Exception as exc:
            errors.append(f"Custom JSON: {exc}")

    base["summary"]["todayCostUsd"] = round(base["summary"]["todayCostUsd"], 4)
    base["summary"]["weekCostUsd"] = round(base["summary"]["weekCostUsd"], 4)
    base["sourcesLabel"] = " + ".join(sources) if sources else "No sources"
    base["errors"] = errors

    if base["providers"]:
        try:
            CACHE_PATH.parent.mkdir(parents=True, exist_ok=True)
            CACHE_PATH.write_text(json.dumps(base), encoding="utf-8")
            os.chmod(CACHE_PATH, 0o600)
        except OSError:
            pass
    elif CACHE_PATH.is_file():
        try:
            cached = json.loads(CACHE_PATH.read_text(encoding="utf-8"))
            if cached.get("providers"):
                cached["stale"] = True
                cached["sourceStatus"] = "cached"
                cached["errors"] = errors
                return cached
        except Exception:
            pass
    else:
        base["sourceStatus"] = "offline" if errors else "unconfigured"

    return base


def main() -> None:
    cfg: dict[str, Any] = {}
    for arg in sys.argv[1:]:
        if arg.startswith("--config-b64="):
            raw = base64.b64decode(arg.split("=", 1)[1]).decode("utf-8")
            cfg = json.loads(raw)
        elif arg.startswith("--config-hex="):
            raw = bytes.fromhex(arg.split("=", 1)[1]).decode("utf-8")
            cfg = json.loads(raw)
    print(json.dumps(collect(cfg)))


if __name__ == "__main__":
    main()
