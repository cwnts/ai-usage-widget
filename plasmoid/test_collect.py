import json
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "com.cwnts.aiusage/contents/code"))
import collect  # noqa: E402


class PlasmoidCollectTests(unittest.TestCase):
    def test_scan_codex_and_claude_schemas(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            codex_dir = root / "codex"
            codex_dir.mkdir()
            (codex_dir / "rollout.jsonl").write_text(
                json.dumps({
                    "timestamp": "2026-12-30T15:00:00Z",
                    "type": "event_msg",
                    "payload": {
                        "type": "token_count",
                        "info": {"last_token_usage": {"input_tokens": 10000, "cached_input_tokens": 8000, "output_tokens": 500, "total_tokens": 10500}},
                        "rate_limits": {
                            "plan_type": "plus",
                            "primary": {"used_percent": 12, "resets_at": 1798661128},
                            "secondary": {"used_percent": 33, "resets_at": 1799208589},
                        },
                    },
                }) + "\n",
                encoding="utf-8",
            )

            claude_dir = root / "claude"
            claude_dir.mkdir()
            line = json.dumps({
                "timestamp": "2026-12-30T14:00:00Z",
                "requestId": "req_1",
                "message": {
                    "id": "msg_1",
                    "model": "claude-sonnet-5-5",
                    "usage": {"input_tokens": 1000, "cache_read_input_tokens": 4000, "cache_creation_input_tokens": 500, "output_tokens": 200},
                },
            })
            (claude_dir / "sess.jsonl").write_text(line + "\n" + line + "\n", encoding="utf-8")

            now = datetime(2026, 12, 30, 16, 0, 0, tzinfo=timezone.utc)
            c_prov, _ = collect.scan_codex_sessions(codex_dir, now)  # type: ignore[misc]
            self.assertEqual(c_prov["windows"][0]["usedPercent"], 12.0)
            self.assertEqual(c_prov["todayTokens"], 10500)

            cl_prov, _, _ = collect.scan_claude_sessions(claude_dir, now)  # type: ignore[misc]
            self.assertEqual(cl_prov["todayTokens"], 5700)


if __name__ == "__main__":
    unittest.main()
