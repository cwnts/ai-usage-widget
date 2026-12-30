import http.client
import json
import tempfile
import threading
import unittest
from datetime import datetime, timezone
from http.server import ThreadingHTTPServer
from pathlib import Path

import ai_usage_bridge as bridge


SAMPLE_LIMITS = {
    "readAt": "2026-12-30T00:53:31.845Z",
    "accounts": [
        {
            "id": "env:codex",
            "driver": "codex",
            "displayName": "Codex",
            "plan": "ChatGPT Plus Subscription",
            "limits": {
                "checkedAt": "2026-12-30T00:20:51.298Z",
                "windows": [
                    {
                        "id": "primary",
                        "kind": "session",
                        "label": "Session",
                        "usedPercent": 100,
                        "remainingPercent": 0,
                        "resetsAt": "2026-12-30T04:59:33.000Z",
                        "windowDurationMins": 300,
                    },
                    {
                        "id": "secondary",
                        "kind": "weekly",
                        "label": "Weekly",
                        "usedPercent": 16,
                        "remainingPercent": 84,
                        "resetsAt": "2027-01-05T23:59:33.000Z",
                        "windowDurationMins": 10080,
                    },
                ],
            },
        },
        {
            "id": "env:antigravity",
            "driver": "antigravity",
            "displayName": "Antigravity",
            "plan": "Google account",
            "limits": {
                "checkedAt": "2026-12-30T00:53:23.172Z",
                "windows": [
                    {
                        "id": "gemini-5h",
                        "kind": "session",
                        "label": "Session",
                        "usedPercent": 40.27,
                        "remainingPercent": 60,
                        "resetsAt": "2026-12-30T04:17:33.000Z",
                        "windowDurationMins": 300,
                    }
                ],
            },
        },
    ],
}

SAMPLE_TOKENS = {
    "timeZone": "UTC",
    "sinceDay": "2026-12-23",
    "untilDay": "2026-12-30",
    "buckets": [
        {
            "day": "2026-12-29",
            "provider": "claude",
            "model": "claude-opus-5-6",
            "totals": {
                "uncachedInputTokens": 100,
                "cachedInputTokens": 900,
                "cacheCreationTokens": 50,
                "outputTokens": 200,
                "reasoningTokens": 80,
            },
            "costUsd": 12.5,
            "cacheSavingsUsd": 45.0,
            "sessions": 2,
        },
        {
            "day": "2026-12-30",
            "provider": "codex",
            "model": "gpt-6.3-astra",
            "totals": {
                "uncachedInputTokens": 500,
                "cachedInputTokens": 2000,
                "cacheCreationTokens": 0,
                "outputTokens": 300,
                "reasoningTokens": 100,
            },
            "costUsd": 4.25,
            "cacheSavingsUsd": 19.5,
            "sessions": 3,
        },
    ],
}


class BridgeTests(unittest.TestCase):
    def test_build_payload_aggregates_and_preserves_providers(self):
        now = datetime(2026, 12, 30, 1, 0, 0, tzinfo=timezone.utc)
        payload = bridge.build_usage_payload(SAMPLE_LIMITS, SAMPLE_TOKENS, now=now)

        self.assertEqual(payload["schemaVersion"], 1)
        self.assertFalse(payload["stale"])
        self.assertEqual(payload["sourceStatus"], "live")
        self.assertEqual(payload["summary"]["todayLabel"], "2026-12-30")
        self.assertAlmostEqual(payload["summary"]["todayCostUsd"], 4.25)
        self.assertAlmostEqual(payload["summary"]["weekCostUsd"], 16.75)
        self.assertEqual(payload["summary"]["todayTotalTokens"], 2800)
        self.assertEqual(len(payload["daily"]), 7)
        self.assertEqual(payload["daily"][-1]["day"], "2026-12-30")
        self.assertEqual(payload["daily"][-2]["byProvider"]["claude"], 12.5)
        # claude added even though not in SAMPLE_LIMITS
        ids = [p["id"] for p in payload["providers"]]
        self.assertEqual(ids, ["codex", "antigravity", "claude"])
        self.assertEqual(payload["modelsToday"][0]["model"], "gpt-6.3-astra")

    def test_http_auth_and_usage_endpoint(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            tok = bridge.load_or_create_token(tmp_path)

            class FakeCollector:
                def collect(self, force_refresh=False):
                    return bridge.build_usage_payload(SAMPLE_LIMITS, SAMPLE_TOKENS)

            bridge.BridgeHandler.token = tok
            bridge.BridgeHandler.collector = FakeCollector()  # type: ignore[assignment]
            bridge.BridgeHandler.port = 0
            srv = ThreadingHTTPServer(("127.0.0.1", 0), bridge.BridgeHandler)
            port = srv.server_address[1]
            thread = threading.Thread(target=srv.serve_forever, daemon=True)
            thread.start()
            try:
                conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
                conn.request("GET", "/health")
                res = conn.getresponse()
                self.assertEqual(res.status, 200)
                res.read()

                conn.request("GET", "/api/v1/usage")
                res = conn.getresponse()
                self.assertEqual(res.status, 401)
                res.read()

                conn.request("GET", "/api/v1/usage", headers={"Authorization": f"Bearer {tok}"})
                res = conn.getresponse()
                self.assertEqual(res.status, 200)
                body = json.loads(res.read().decode())
                self.assertEqual(body["summary"]["todayCostUsd"], 4.25)
                conn.close()
            finally:
                srv.shutdown()
                srv.server_close()


if __name__ == "__main__":
    unittest.main()
