# AI Usage Widget

Cross-platform **desktop widget** (Windows, macOS, Linux) and **Android home screen widget** for monitoring AI quotas, reset countdowns, token totals, and API-equivalent spend in one glanceable place.

## Features

- **Multi-Source Auto-Detection**
  - **T3 Code CLI (`t3 usage`)**: Reads live Codex (ChatGPT Plus), Claude Pro, and Antigravity (Gemini + 3P) 5-hour session limits, weekly limits, reset timestamps, and daily token/cost buckets without consuming quota resets.
  - **Codex CLI (`~/.codex/sessions`)**: Directly parses Codex session `rate_limits` and token counts even when T3 Code is not installed.
  - **Claude Code (`~/.claude/projects`)**: Directly scans local Claude Code JSONL transcripts with request deduplication.
  - **Direct Cloud APIs**: Optional built-in support for **OpenRouter** (`/api/v1/credits` + `/api/v1/key`), **Anthropic Admin** (`/v1/organizations/cost_report`), **OpenAI Admin** (`/v1/organization/costs`), and **Custom JSON endpoints**.
  - **Remote PC Bridge (`bridge/`)**: Lightweight HTTP/JSON bridge so your Android phone or secondary laptop/Mac/Windows PC can mirror your primary machine's live subscription quotas over LAN or Tailscale.
- **Desktop Widget (`desktop/`)**
  - Frameless translucent widget + system tray / macOS menu bar status summary.
  - Compact quota cards or expanded view with a **7-day stacked activity bar chart** and top models.
  - **Black & Red default theme (`Crimson Noir`)** plus **9 built-in themes** (`Crimson Noir`, `Black & Red Glass`, `OLED Void`, `Obsidian Glass`, `Cyber Neon`, `Matrix Emerald`, `Terminal Amber`, `Paper Light`, and `Auto System`) with a 1-click theme switcher in the header and tray menu.
  - Always-on-top toggle, position lock, adjustable opacity, `% used` / `% remaining` toggle, and Launch at Login.
- **Android Widget (`android/`)**
  - Native home screen widgets (`4×2` resizable dashboard + `4×1` compact strip) defaulting to **Black & Red (`Crimson Noir`)** with **9 selectable themes** including **Material You (Dynamic)**.
  - Live local reset countdowns and offline snapshot caching when away from home Wi-Fi.

---

## Downloads

Pre-built binaries are published on the [GitHub Releases](https://github.com/cwnts/ai-usage-widget/releases) page:

- **Windows (x64)**: `AI-Usage-Widget-Setup-win-x64.exe` (installer) or `AI-Usage-Widget-Portable-win-x64.exe`
- **macOS (Apple Silicon & Intel)**: `AI-Usage-Widget-macOS-arm64.dmg` / `AI-Usage-Widget-macOS-x64.dmg` (or `.zip`)
- **Linux**: `AI-Usage-Widget-linux-x86_64.AppImage`, `AI-Usage-Widget-linux-amd64.deb`, `AI-Usage-Widget-linux-x64.tar.gz`, `AI-Usage-Widget-linux-arm64.tar.gz`
- **Android (12+)**: `ai-usage-widget-android.apk`

---

## Building from Source

### Desktop Widget (`desktop/`)

Requires **Node.js 20+**.

```bash
cd desktop
npm install
npm test
npm start
```

Package installers for your current OS:

```bash
cd desktop
npm run dist
```

### Android Widget (`android/`)

Requires **JDK 17+** and the **Android SDK** (`build-tools` + `platforms`). Zero Gradle download required:

```bash
./android/build.sh
# Output: android/build/ai-usage-widget.apk
```

### PC Usage Bridge (`bridge/`)

Optional Python 3 service (standard library only) for sharing live `t3 usage` limits with your Android widget or other machines:

```bash
python3 bridge/ai_usage_bridge.py
```

Or install as a Linux `systemd --user` service:

```bash
mkdir -p ~/.local/share/ai-usage-bridge ~/.config/systemd/user
cp bridge/ai_usage_bridge.py ~/.local/share/ai-usage-bridge/
cp bridge/ai-usage-bridge.service ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now ai-usage-bridge.service
python3 ~/.local/share/ai-usage-bridge/ai_usage_bridge.py --print-pair
```

If using UFW on a home LAN:

```bash
sudo ufw allow from 192.168.1.0/24 to any port 8775 proto tcp
```

---

## License

[MIT](LICENSE)
