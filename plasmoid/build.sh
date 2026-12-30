#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT_DIR="$ROOT/build"
OUT_FILE="$OUT_DIR/ai-usage-plasma6.plasmoid"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

python3 - "$ROOT/com.cwnts.aiusage" "$OUT_FILE" <<'PY'
import pathlib, sys, zipfile
src = pathlib.Path(sys.argv[1])
out = pathlib.Path(sys.argv[2])
with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED) as zf:
    for p in sorted(src.rglob("*")):
        if p.is_file() and "__pycache__" not in p.parts:
            zf.write(p, arcname=str(p.relative_to(src)))
PY

echo "Built plasmoid: $OUT_FILE ($(du -h "$OUT_FILE" | cut -f1))"
