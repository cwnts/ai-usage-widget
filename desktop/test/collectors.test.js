"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");

const { buildPayloadFromT3, scanLocalCodexSessions, scanLocalClaudeSessions } = require("../src/collectors");
const { formatUsd, formatTokens, formatCountdown, effectiveUsedPercent } = require("../src/format");

test("format helpers handle currency, tokens, and countdowns", () => {
  assert.equal(formatUsd(4.5), "$4.50");
  assert.equal(formatUsd(21.9), "$21.90");
  assert.equal(formatUsd(877.4), "$877");
  assert.equal(formatUsd(5183.1), "$5.18k");

  assert.equal(formatTokens(1_504_000_000), "1.50B");
  assert.equal(formatTokens(34_400_000), "34.4M");
  assert.equal(formatTokens(523_000), "523K");

  const now = Date.parse("2026-12-30T01:00:00Z");
  assert.equal(formatCountdown("2026-12-30T04:59:33Z", now), "3h 59m");
  assert.equal(formatCountdown("2026-12-30T00:59:00Z", now), "Reset");
  assert.equal(effectiveUsedPercent({ usedPercent: 100, resetsAt: "2026-12-30T00:59:00Z" }, now), 0);
});

test("buildPayloadFromT3 normalizes limits, tokens, and 7-day chart", () => {
  const now = new Date("2026-12-30T01:00:00Z");
  const limits = {
    accounts: [
      {
        driver: "codex",
        displayName: "Codex",
        plan: "ChatGPT Plus",
        limits: {
          windows: [
            { id: "primary", kind: "session", label: "Session", usedPercent: 100, resetsAt: "2026-12-30T04:59:33Z" },
            { id: "secondary", kind: "weekly", label: "Weekly", usedPercent: 16, resetsAt: "2027-01-05T23:59:33Z" },
          ],
        },
      },
    ],
  };
  const tokens = {
    timeZone: "UTC",
    untilDay: "2026-12-30",
    buckets: [
      {
        day: "2026-12-29",
        provider: "claude",
        model: "claude-opus-5-6",
        totals: { uncachedInputTokens: 100, cachedInputTokens: 900, cacheCreationTokens: 0, outputTokens: 200 },
        costUsd: 12.5,
        cacheSavingsUsd: 40,
        sessions: 1,
      },
      {
        day: "2026-12-30",
        provider: "codex",
        model: "gpt-6.3-astra",
        totals: { uncachedInputTokens: 500, cachedInputTokens: 1500, cacheCreationTokens: 0, outputTokens: 300 },
        costUsd: 4.25,
        cacheSavingsUsd: 18,
        sessions: 2,
      },
    ],
  };

  const payload = buildPayloadFromT3(limits, tokens, now);
  assert.equal(payload.summary.todayCostUsd, 4.25);
  assert.equal(payload.summary.weekCostUsd, 16.75);
  assert.equal(payload.daily.length, 7);
  assert.equal(payload.providers.map((p) => p.id).join(","), "codex,claude");
  assert.equal(payload.modelsToday[0].model, "gpt-6.3-astra");
});

test("standalone local Codex & Claude JSONL scanners parse real event schemas", () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "aiusage-test-"));
  try {
    const codexDir = path.join(tmp, "codex");
    fs.mkdirSync(codexDir, { recursive: true });
    fs.writeFileSync(
      path.join(codexDir, "rollout.jsonl"),
      JSON.stringify({
        timestamp: "2026-12-30T15:00:00Z",
        type: "event_msg",
        payload: {
          type: "token_count",
          info: { last_token_usage: { input_tokens: 10000, cached_input_tokens: 8000, output_tokens: 500, total_tokens: 10500 } },
          rate_limits: {
            plan_type: "plus",
            primary: { used_percent: 12, window_minutes: 300, resets_at: 1798661128 },
            secondary: { used_percent: 33, window_minutes: 10080, resets_at: 1799208589 },
          },
        },
      }) + "\n"
    );

    const claudeDir = path.join(tmp, "claude");
    fs.mkdirSync(claudeDir, { recursive: true });
    const claudeLine = JSON.stringify({
      timestamp: "2026-12-30T14:00:00Z",
      requestId: "req_1",
      message: {
        id: "msg_1",
        model: "claude-sonnet-5-5",
        usage: { input_tokens: 1000, cache_read_input_tokens: 4000, cache_creation_input_tokens: 500, output_tokens: 200 },
      },
    });
    // Include duplicate request line to verify deduplication
    fs.writeFileSync(path.join(claudeDir, "sess.jsonl"), `${claudeLine}\n${claudeLine}\n`);

    const now = new Date("2026-12-30T16:00:00Z");
    const codexRes = scanLocalCodexSessions(codexDir, now);
    assert.ok(codexRes);
    assert.equal(codexRes.provider.windows[0].usedPercent, 12);
    assert.equal(codexRes.provider.todayTokens, 10500);

    const claudeRes = scanLocalClaudeSessions(claudeDir, now);
    assert.ok(claudeRes);
    assert.equal(claudeRes.provider.todayTokens, 5700);
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});
