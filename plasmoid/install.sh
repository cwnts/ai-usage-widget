#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
"$ROOT/build.sh"

PKG="$ROOT/build/ai-usage-plasma6.plasmoid"
if kpackagetool6 -t Plasma/Applet -s com.cwnts.aiusage >/dev/null 2>&1; then
  kpackagetool6 -t Plasma/Applet -u "$PKG"
else
  kpackagetool6 -t Plasma/Applet -i "$PKG"
fi
echo "Installed KDE Plasma 6 widget: com.cwnts.aiusage"
echo "Right-click Desktop or Panel -> Add Widgets... -> AI Usage"
