#!/usr/bin/env python3
"""Lightweight HTTP bridge exposing T3 Code AI usage & limits to the Android widget."""
from __future__ import annotations

import hmac
import html
import json
import os
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, quote, urlparse

DEFAULT_PORT = int(os.environ.get("AI_USAGE_PORT", "8775"))
STATE_DIR = Path(os.environ.get("AI_USAGE_STATE_DIR", Path.home() / ".local/share/ai-usage-bridge"))
T3_USERDATA = Path(os.environ.get("T3_USERDATA_DIR", Path.home() / ".t3/userdata"))
T3_BIN = os.environ.get("T3_BIN") or shutil.which("t3") or str(Path.home() / ".t3/bin/t3")
CACHE_TTL_SECONDS = float(os.environ.get("AI_USAGE_CACHE_TTL", "20"))

PROVIDER_STYLE = {
    "codex": {"name": "Codex", "accent": "#10B981"},
    "claudeAgent": {"name": "Claude", "accent": "#E87A54"},
    "claude": {"name": "Claude", "accent": "#E87A54"},
    "antigravity": {"name": "Antigravity", "accent": "#60A5FA"},
}

WINDOW_SHORT_LABELS = {
    "primary": "5h Session",
    "secondary": "Weekly",
    "five_hour": "5h Session",
    "seven_day": "Weekly",
    "gemini-5h": "Gemini 5h",
    "gemini-weekly": "Gemini Weekly",
    "3p-5h": "3P (Claude/GPT) 5h",
    "3p-weekly": "3P (Claude/GPT) Wk",
}


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


def load_or_create_token(state_dir: Path = STATE_DIR) -> str:
    state_dir.mkdir(parents=True, exist_ok=True)
    token_path = state_dir / ".token"
    if token_path.exists():
        tok = token_path.read_text(encoding="utf-8").strip()
        if tok:
            return tok
    tok = secrets.token_urlsafe(24)
    fd = os.open(token_path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as fh:
        fh.write(tok + "\n")
    return tok


def run_t3_json(args: list[str], timeout: int = 12) -> dict[str, Any]:
    proc = subprocess.run(
        [T3_BIN, *args],
        capture_output=True,
        text=True,
        timeout=timeout,
        check=False,
    )
    if proc.returncode != 0:
        err = (proc.stderr or proc.stdout or f"exit {proc.returncode}").strip()
        raise RuntimeError(f"{T3_BIN} {' '.join(args)} failed: {err}")
    return json.loads(proc.stdout)


def read_json_if_exists(path: Path) -> dict[str, Any] | None:
    try:
        if path.is_file():
            return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return None
    return None


def write_json_atomic(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(payload), encoding="utf-8")
    tmp.replace(path)


def normalize_driver_key(provider_or_driver: str) -> str:
    if provider_or_driver == "claudeAgent":
        return "claude"
    return provider_or_driver


def sum_bucket_tokens(totals: dict[str, Any]) -> int:
    return int(
        (totals.get("uncachedInputTokens") or 0)
        + (totals.get("cachedInputTokens") or 0)
        + (totals.get("cacheCreationTokens") or 0)
        + (totals.get("outputTokens") or 0)
    )


def fallback_tokens_from_summary_cache(userdata_dir: Path = T3_USERDATA) -> dict[str, Any] | None:
    data = read_json_if_exists(userdata_dir / "usage-summary-cache-v1.json")
    if not data or not isinstance(data.get("entries"), list):
        return None
    best: dict[str, Any] | None = None
    best_read = ""
    for entry in data["entries"]:
        summary = entry.get("summary") if isinstance(entry, dict) else None
        if not isinstance(summary, dict) or not summary.get("buckets"):
            continue
        read_at = str(summary.get("readAt") or "")
        if read_at >= best_read:
            best_read = read_at
            best = summary
    return best


def build_usage_payload(
    limits_data: dict[str, Any] | None,
    tokens_data: dict[str, Any] | None,
    limits_stale: bool = False,
    tokens_stale: bool = False,
    host_name: str | None = None,
    now: datetime | None = None,
) -> dict[str, Any]:
    now_dt = now or utc_now()
    today_utc = now_dt.date().isoformat()
    buckets = list((tokens_data or {}).get("buckets") or [])

    if tokens_data and tokens_data.get("untilDay"):
        today_label = str(tokens_data["untilDay"])
    else:
        today_label = today_utc

    tz_label = str((tokens_data or {}).get("timeZone") or "UTC")

    # Aggregate daily totals (last 7 days sorted ascending)
    daily_map: dict[str, dict[str, Any]] = {}
    today_by_provider: dict[str, dict[str, Any]] = {}
    week_by_provider: dict[str, dict[str, Any]] = {}
    models_today_map: dict[tuple[str, str], dict[str, Any]] = {}
    models_week_map: dict[tuple[str, str], dict[str, Any]] = {}

    today_totals = {
        "costUsd": 0.0,
        "cacheSavingsUsd": 0.0,
        "inputTokens": 0,
        "cachedTokens": 0,
        "cacheCreationTokens": 0,
        "outputTokens": 0,
        "reasoningTokens": 0,
        "totalTokens": 0,
    }
    week_totals = {
        "costUsd": 0.0,
        "cacheSavingsUsd": 0.0,
        "totalTokens": 0,
    }

    for b in buckets:
        day = str(b.get("day") or "")
        prov = normalize_driver_key(str(b.get("provider") or "unknown"))
        model = str(b.get("model") or "unknown")
        totals = b.get("totals") or {}
        cost = float(b.get("costUsd") or 0.0)
        savings = float(b.get("cacheSavingsUsd") or 0.0)
        toks = sum_bucket_tokens(totals)

        d_entry = daily_map.setdefault(
            day,
            {"day": day, "costUsd": 0.0, "cacheSavingsUsd": 0.0, "totalTokens": 0, "byProvider": {}},
        )
        d_entry["costUsd"] += cost
        d_entry["cacheSavingsUsd"] += savings
        d_entry["totalTokens"] += toks
        d_entry["byProvider"][prov] = d_entry["byProvider"].get(prov, 0.0) + cost

        wp = week_by_provider.setdefault(prov, {"costUsd": 0.0, "totalTokens": 0})
        wp["costUsd"] += cost
        wp["totalTokens"] += toks

        week_totals["costUsd"] += cost
        week_totals["cacheSavingsUsd"] += savings
        week_totals["totalTokens"] += toks

        mw = models_week_map.setdefault(
            (prov, model),
            {"provider": prov, "model": model, "costUsd": 0.0, "totalTokens": 0, "sessions": 0},
        )
        mw["costUsd"] += cost
        mw["totalTokens"] += toks
        mw["sessions"] += int(b.get("sessions") or 0)

        if day == today_label:
            today_totals["costUsd"] += cost
            today_totals["cacheSavingsUsd"] += savings
            today_totals["inputTokens"] += int(totals.get("uncachedInputTokens") or 0)
            today_totals["cachedTokens"] += int(totals.get("cachedInputTokens") or 0)
            today_totals["cacheCreationTokens"] += int(totals.get("cacheCreationTokens") or 0)
            today_totals["outputTokens"] += int(totals.get("outputTokens") or 0)
            today_totals["reasoningTokens"] += int(totals.get("reasoningTokens") or 0)
            today_totals["totalTokens"] += toks

            tp = today_by_provider.setdefault(prov, {"costUsd": 0.0, "totalTokens": 0})
            tp["costUsd"] += cost
            tp["totalTokens"] += toks

            mt = models_today_map.setdefault(
                (prov, model),
                {"provider": prov, "model": model, "costUsd": 0.0, "totalTokens": 0, "sessions": 0},
            )
            mt["costUsd"] += cost
            mt["totalTokens"] += toks
            mt["sessions"] += int(b.get("sessions") or 0)

    # Ensure last 7 days exist on chart
    anchor_day = datetime.strptime(today_label, "%Y-%m-%d").date() if len(today_label) == 10 else now_dt.date()
    daily_series = []
    for offset in range(6, -1, -1):
        day_str = (anchor_day - timedelta(days=offset)).isoformat()
        entry = daily_map.get(
            day_str,
            {"day": day_str, "costUsd": 0.0, "cacheSavingsUsd": 0.0, "totalTokens": 0, "byProvider": {}},
        )
        entry["costUsd"] = round(entry["costUsd"], 4)
        entry["cacheSavingsUsd"] = round(entry["cacheSavingsUsd"], 4)
        entry["byProvider"] = {k: round(v, 4) for k, v in entry["byProvider"].items()}
        daily_series.append(entry)

    providers: list[dict[str, Any]] = []
    seen_providers: set[str] = set()
    latest_checked_at = ""

    for acc in (limits_data or {}).get("accounts") or []:
        driver = str(acc.get("driver") or acc.get("id") or "unknown")
        norm_key = normalize_driver_key(driver)
        seen_providers.add(norm_key)
        style = PROVIDER_STYLE.get(driver) or PROVIDER_STYLE.get(norm_key) or {"name": acc.get("displayName", driver), "accent": "#94A3B8"}
        limits = acc.get("limits") or {}
        checked_at = str(limits.get("checkedAt") or "")
        if checked_at > latest_checked_at:
            latest_checked_at = checked_at

        windows = []
        for w in limits.get("windows") or []:
            wid = str(w.get("id") or "")
            used = round(float(w.get("usedPercent") or 0.0), 1)
            rem = w.get("remainingPercent")
            remaining = round(float(rem), 1) if rem is not None else round(max(0.0, 100.0 - used), 1)
            windows.append(
                {
                    "id": wid,
                    "kind": str(w.get("kind") or "session"),
                    "label": WINDOW_SHORT_LABELS.get(wid, str(w.get("label") or wid)),
                    "usedPercent": used,
                    "remainingPercent": remaining,
                    "resetsAt": w.get("resetsAt"),
                    "windowDurationMins": w.get("windowDurationMins"),
                }
            )

        tp = today_by_provider.get(norm_key, {"costUsd": 0.0, "totalTokens": 0})
        wp = week_by_provider.get(norm_key, {"costUsd": 0.0, "totalTokens": 0})
        providers.append(
            {
                "id": norm_key,
                "driver": driver,
                "name": str(acc.get("displayName") or style["name"]),
                "subtitle": str(acc.get("plan") or ""),
                "accent": style["accent"],
                "checkedAt": checked_at or None,
                "windows": windows,
                "todayCostUsd": round(tp["costUsd"], 4),
                "todayTokens": int(tp["totalTokens"]),
                "weekCostUsd": round(wp["costUsd"], 4),
                "weekTokens": int(wp["totalTokens"]),
            }
        )

    # Include any provider with token usage that has no subscription limit entry
    for prov_key, wp in sorted(week_by_provider.items()):
        if prov_key in seen_providers:
            continue
        style = PROVIDER_STYLE.get(prov_key, {"name": prov_key.title(), "accent": "#94A3B8"})
        tp = today_by_provider.get(prov_key, {"costUsd": 0.0, "totalTokens": 0})
        providers.append(
            {
                "id": prov_key,
                "driver": prov_key,
                "name": style["name"],
                "subtitle": "Token telemetry",
                "accent": style["accent"],
                "checkedAt": None,
                "windows": [],
                "todayCostUsd": round(tp["costUsd"], 4),
                "todayTokens": int(tp["totalTokens"]),
                "weekCostUsd": round(wp["costUsd"], 4),
                "weekTokens": int(wp["totalTokens"]),
            }
        )

    models_today = sorted(
        ({**m, "costUsd": round(m["costUsd"], 4)} for m in models_today_map.values()),
        key=lambda x: (x["costUsd"], x["totalTokens"]),
        reverse=True,
    )
    models_week = sorted(
        ({**m, "costUsd": round(m["costUsd"], 4)} for m in models_week_map.values()),
        key=lambda x: (x["costUsd"], x["totalTokens"]),
        reverse=True,
    )

    if not limits_stale and not tokens_stale:
        source_status = "live"
    elif limits_stale and tokens_stale:
        source_status = "cached"
    else:
        source_status = "partial_cache"

    return {
        "schemaVersion": 1,
        "generatedAt": now_dt.isoformat().replace("+00:00", "Z"),
        "hostName": host_name or socket.gethostname(),
        "stale": bool(limits_stale or tokens_stale),
        "sourceStatus": source_status,
        "limitsCheckedAt": latest_checked_at or (limits_data or {}).get("readAt"),
        "summary": {
            "todayLabel": today_label,
            "todayTimeZone": tz_label,
            "todayCostUsd": round(today_totals["costUsd"], 4),
            "todayCacheSavingsUsd": round(today_totals["cacheSavingsUsd"], 4),
            "todayInputTokens": today_totals["inputTokens"],
            "todayCachedTokens": today_totals["cachedTokens"],
            "todayCacheCreationTokens": today_totals["cacheCreationTokens"],
            "todayOutputTokens": today_totals["outputTokens"],
            "todayReasoningTokens": today_totals["reasoningTokens"],
            "todayTotalTokens": today_totals["totalTokens"],
            "weekCostUsd": round(week_totals["costUsd"], 4),
            "weekCacheSavingsUsd": round(week_totals["cacheSavingsUsd"], 4),
            "weekTotalTokens": week_totals["totalTokens"],
        },
        "providers": providers,
        "daily": daily_series,
        "modelsToday": models_today[:8],
        "modelsWeek": models_week[:12],
    }


class UsageCollector:
    def __init__(self, state_dir: Path = STATE_DIR, userdata_dir: Path = T3_USERDATA) -> None:
        self.state_dir = state_dir
        self.userdata_dir = userdata_dir
        self.limits_cache_file = state_dir / "cache-limits.json"
        self.tokens_cache_file = state_dir / "cache-tokens.json"
        self._lock = threading.Lock()
        self._memo: dict[str, Any] | None = None
        self._memo_at: float = 0.0

    def collect(self, force_refresh: bool = False) -> dict[str, Any]:
        with self._lock:
            now_mono = time.monotonic()
            if not force_refresh and self._memo is not None and (now_mono - self._memo_at) < CACHE_TTL_SECONDS:
                return self._memo

            now_dt = utc_now()
            today_utc = now_dt.date()
            since_day = (today_utc - timedelta(days=6)).isoformat()
            until_day = today_utc.isoformat()

            limits_data: dict[str, Any] | None = None
            limits_stale = False
            try:
                limits_data = run_t3_json(["usage", "limits"])
                write_json_atomic(self.limits_cache_file, limits_data)
            except Exception:
                limits_data = read_json_if_exists(self.limits_cache_file)
                limits_stale = True

            tokens_data: dict[str, Any] | None = None
            tokens_stale = False
            try:
                tokens_data = run_t3_json(["usage", "tokens", "--since", since_day, "--until", until_day])
                write_json_atomic(self.tokens_cache_file, tokens_data)
            except Exception:
                tokens_data = read_json_if_exists(self.tokens_cache_file)
                if not tokens_data:
                    tokens_data = fallback_tokens_from_summary_cache(self.userdata_dir)
                tokens_stale = True

            payload = build_usage_payload(
                limits_data=limits_data,
                tokens_data=tokens_data,
                limits_stale=limits_stale,
                tokens_stale=tokens_stale,
                now=now_dt,
            )
            self._memo = payload
            self._memo_at = now_mono
            return payload


def all_lan_ips() -> list[str]:
    ips: list[str] = []
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
            probe.connect(("192.0.2.1", 9))
            primary = probe.getsockname()[0]
            if primary and not primary.startswith("127."):
                ips.append(primary)
    except OSError:
        pass
    try:
        out = subprocess.check_output(["ip", "-4", "-o", "addr", "show"], text=True, timeout=2)
        for line in out.splitlines():
            parts = line.split()
            if "inet" in parts:
                ip = parts[parts.index("inet") + 1].split("/")[0]
                if not ip.startswith("127.") and ip not in ips:
                    ips.append(ip)
    except Exception:
        pass
    return ips or ["127.0.0.1"]


def build_pair_links(token: str, port: int) -> tuple[str, str]:
    ips = all_lan_ips()
    primary = f"http://{ips[0]}:{port}"
    alt = f"http://{ips[1]}:{port}" if len(ips) > 1 else ""
    deep = f"aiusage://pair?url={quote(primary, safe='')}&token={quote(token, safe='')}"
    if alt:
        deep += f"&alt={quote(alt, safe='')}"
    http_pair = f"{primary}/pair?t={quote(token, safe='')}"
    return deep, http_pair


def render_dashboard_html(payload: dict[str, Any], deep_link: str, port: int) -> str:
    summary = payload["summary"]
    rows = []
    for p in payload["providers"]:
        win_html = " · ".join(
            f"{html.escape(w['label'])}: <b>{w['usedPercent']:.0f}%</b>" for w in p["windows"]
        ) or "No quota windows"
        rows.append(
            f"<div class='card'><div class='row'><span class='dot' style='background:{html.escape(p['accent'])}'></span>"
            f"<strong>{html.escape(p['name'])}</strong> <span class='sub'>{html.escape(p['subtitle'])}</span></div>"
            f"<div class='wins'>{win_html}</div>"
            f"<div class='sub'>Today: ${p['todayCostUsd']:.2f} · 7d: ${p['weekCostUsd']:.2f}</div></div>"
        )
    return f"""<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>AI Usage Bridge — {html.escape(payload['hostName'])}</title>
<style>
body{{font-family:system-ui,-apple-system,sans-serif;background:#060608;color:#fff1f2;max-width:620px;margin:24px auto;padding:0 16px}}
.card{{background:#100c10;border:1px solid rgba(239,35,60,.28);border-radius:16px;padding:16px;margin:12px 0}}
.row{{display:flex;align-items:center;gap:8px;margin-bottom:6px}}
.dot{{width:10px;height:10px;border-radius:50%;display:inline-block}}
.sub{{color:#fda4af;font-size:13px}}
.wins{{font-size:14px;margin:6px 0}}
.btn{{display:inline-block;background:#ef233c;color:#fff;text-decoration:none;padding:10px 16px;border-radius:10px;font-weight:600;margin-top:8px}}
code{{background:#0b0709;padding:3px 6px;border-radius:6px;font-size:12px;word-break:break-all}}
</style></head><body>
<h2>AI Usage Bridge ({html.escape(payload['hostName'])})</h2>
<p class="sub">Status: {html.escape(payload['sourceStatus'])} · Port {port} · Today ({html.escape(summary['todayTimeZone'])}): ${summary['todayCostUsd']:.2f} · 7d: ${summary['weekCostUsd']:.2f}</p>
<div class="card">
  <div><strong>Pair Android Widget</strong></div>
  <p class="sub">Tap the button on your Pixel 10 Pro XL after installing the app, or copy the link into Settings.</p>
  <a class="btn" href="{html.escape(deep_link)}">Open in AI Usage App</a>
  <p class="sub" style="margin-top:10px"><code>{html.escape(deep_link)}</code></p>
</div>
{''.join(rows)}
</body></html>"""


class BridgeHandler(BaseHTTPRequestHandler):
    token: str = ""
    collector: UsageCollector
    port: int = DEFAULT_PORT
    timeout = 15

    def log_message(self, *args: Any) -> None:
        pass  # avoid logging bearer tokens in URLs

    def reply(self, code: int, body: Any, ctype: str = "application/json", headers: tuple[tuple[str, str], ...] = ()) -> None:
        if ctype == "application/json" and not isinstance(body, (bytes, str)):
            body = json.dumps(body)
        raw = body.encode("utf-8") if isinstance(body, str) else body
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        for k, v in headers:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(raw)

    def is_valid_token(self, candidate: str) -> bool:
        return bool(candidate) and hmac.compare_digest(candidate.encode("utf-8"), self.token.encode("utf-8"))

    def is_authorized(self, query: dict[str, list[str]]) -> bool:
        auth = self.headers.get("Authorization", "")
        if auth.lower().startswith("bearer ") and self.is_valid_token(auth[7:].strip()):
            return True
        if self.is_valid_token(query.get("token", [""])[0]):
            return True
        for part in self.headers.get("Cookie", "").split(";"):
            part = part.strip()
            if part.startswith("aiusage=") and self.is_valid_token(part[8:]):
                return True
        return False

    def do_GET(self) -> None:
        try:
            url = urlparse(self.path)
            query = parse_qs(url.query)

            if url.path == "/health":
                return self.reply(200, {"ok": True, "service": "ai-usage-bridge", "hostName": socket.gethostname()})

            if url.path == "/pair":
                t = query.get("t", [""])[0]
                if not self.is_valid_token(t):
                    return self.reply(403, {"error": "Invalid pairing token"})
                cookie = ("Set-Cookie", f"aiusage={self.token}; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax")
                return self.reply(303, "", "text/plain", (("Location", "/"), cookie))

            if not self.is_authorized(query):
                return self.reply(401, {"error": "Unauthorized"})

            if url.path == "/api/v1/usage":
                refresh = query.get("refresh", ["0"])[0] in ("1", "true", "yes")
                payload = self.collector.collect(force_refresh=refresh)
                return self.reply(200, payload)

            if url.path == "/":
                payload = self.collector.collect(force_refresh=False)
                deep_link, _ = build_pair_links(self.token, self.port)
                return self.reply(200, render_dashboard_html(payload, deep_link, self.port), "text/html; charset=utf-8")

            self.reply(404, {"error": "Not found"})
        except (BrokenPipeError, ConnectionResetError, TimeoutError):
            pass
        except Exception as exc:
            self.reply(500, {"error": str(exc)})


def main() -> None:
    if "--print-pair" in sys.argv:
        token = load_or_create_token()
        deep, http_pair = build_pair_links(token, DEFAULT_PORT)
        print(json.dumps({"deepLink": deep, "httpPair": http_pair, "ips": all_lan_ips(), "port": DEFAULT_PORT}, indent=2))
        return

    token = load_or_create_token()
    collector = UsageCollector()
    BridgeHandler.token = token
    BridgeHandler.collector = collector
    BridgeHandler.port = DEFAULT_PORT

    # Warm cache once in background at startup so first mobile fetch is instant.
    threading.Thread(target=collector.collect, daemon=True).start()

    server = ThreadingHTTPServer(("0.0.0.0", DEFAULT_PORT), BridgeHandler)
    deep, http_pair = build_pair_links(token, DEFAULT_PORT)
    print(f"AI Usage Bridge listening on 0.0.0.0:{DEFAULT_PORT}", flush=True)
    print(f"Deep link: {deep}", flush=True)
    print(f"Web preview: {http_pair}", flush=True)
    try:
        subprocess.run(["qrencode", "-t", "ANSIUTF8", deep], check=False)
    except FileNotFoundError:
        pass
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
