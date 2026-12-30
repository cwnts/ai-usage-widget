"use strict";

const fs = require("fs");
const path = require("path");
const { app, BrowserWindow, Menu, Tray, ipcMain, nativeImage, nativeTheme, screen } = require("electron");
const { collectAllUsage } = require("./collectors");
const { effectiveUsedPercent, formatUsd } = require("./format");

const DEFAULT_CONFIG = {
  bridgeUrl: "",
  bridgeFallbackUrl: "",
  bridgeToken: "",
  openRouterKey: "",
  anthropicAdminKey: "",
  openAiAdminKey: "",
  customJsonUrl: "",
  customJsonToken: "",
  enableLocalT3: true,
  enableLocalCodex: true,
  enableLocalClaude: true,
  theme: "crimson", // "crimson" | "bloodglass" | "glass" | "oled" | "cyber" | "emerald" | "amber" | "light" | "auto"
  showRemaining: false,
  showSpend: true,
  expanded: false,
  alwaysOnTop: true,
  lockPosition: false,
  skipTaskbar: true,
  opacity: 0.96,
  refreshSeconds: 60,
  launchAtLogin: false,
  bounds: null,
};

let mainWindow = null;
let tray = null;
let refreshTimer = null;
let latestSnapshot = null;
let isQuitting = false;

function userFile(name) {
  return path.join(app.getPath("userData"), name);
}

function loadConfig() {
  try {
    const raw = fs.readFileSync(userFile("config.json"), "utf8");
    return { ...DEFAULT_CONFIG, ...JSON.parse(raw) };
  } catch {
    return { ...DEFAULT_CONFIG };
  }
}

function saveConfig(cfg) {
  const merged = { ...DEFAULT_CONFIG, ...cfg };
  fs.mkdirSync(app.getPath("userData"), { recursive: true });
  fs.writeFileSync(userFile("config.json"), JSON.stringify(merged, null, 2), { mode: 0o600 });
  applyAutostart(Boolean(merged.launchAtLogin));
  return merged;
}

function loadCache() {
  try {
    return JSON.parse(fs.readFileSync(userFile("cache.json"), "utf8"));
  } catch {
    return null;
  }
}

function saveCache(snap) {
  try {
    fs.mkdirSync(app.getPath("userData"), { recursive: true });
    fs.writeFileSync(userFile("cache.json"), JSON.stringify(snap), { mode: 0o600 });
  } catch {
    // ignore cache write error
  }
}

function applyAutostart(enabled) {
  if (process.platform === "win32" || process.platform === "darwin") {
    try {
      app.setLoginItemSettings({ openAtLogin: enabled });
    } catch {
      // ignore on unsupported builds
    }
    return;
  }
  if (process.platform === "linux") {
    const autostartFile = path.join(app.getPath("home"), ".config", "autostart", "ai-usage-widget.desktop");
    try {
      if (enabled) {
        fs.mkdirSync(path.dirname(autostartFile), { recursive: true });
        const execPath = process.env.APPIMAGE || process.execPath;
        const quotedExec = /\s/.test(execPath) ? `"${execPath}"` : execPath;
        const args = (!process.env.APPIMAGE && !app.isPackaged) ? ` ${JSON.stringify(app.getAppPath())}` : "";
        const desktop = [
          "[Desktop Entry]",
          "Type=Application",
          "Name=AI Usage Widget",
          "Comment=Desktop widget for AI quotas and spend",
          `Exec=${quotedExec}${args}`,
          "Terminal=false",
          "X-GNOME-Autostart-enabled=true",
          "",
        ].join("\n");
        fs.writeFileSync(autostartFile, desktop);
      } else if (fs.existsSync(autostartFile)) {
        fs.unlinkSync(autostartFile);
      }
    } catch {
      // ignore autostart error
    }
  }
}

function computeDefaultBounds(expanded) {
  const display = screen.getPrimaryDisplay();
  const wa = display.workArea;
  const width = 396;
  const height = expanded ? 510 : 300;
  return {
    width,
    height,
    x: Math.round(wa.x + wa.width - width - 20),
    y: Math.round(wa.y + 20),
  };
}

function createWindow() {
  const cfg = loadConfig();
  const fallback = computeDefaultBounds(cfg.expanded);
  const b = cfg.bounds && cfg.bounds.width ? cfg.bounds : fallback;
  const targetH = cfg.expanded ? Math.max(460, b.height) : Math.min(340, Math.max(250, b.height));

  mainWindow = new BrowserWindow({
    width: b.width || 396,
    height: targetH,
    x: Number.isFinite(b.x) ? b.x : fallback.x,
    y: Number.isFinite(b.y) ? b.y : fallback.y,
    minWidth: 320,
    minHeight: 220,
    maxWidth: 720,
    maxHeight: 820,
    frame: false,
    transparent: true,
    backgroundColor: "#00000000",
    hasShadow: false,
    resizable: true,
    alwaysOnTop: Boolean(cfg.alwaysOnTop),
    skipTaskbar: Boolean(cfg.skipTaskbar),
    icon: path.join(__dirname, "..", "assets", "icon.png"),
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  mainWindow.setOpacity(Math.max(0.55, Math.min(1, Number(cfg.opacity) || 0.96)));
  mainWindow.loadFile(path.join(__dirname, "renderer", "index.html"));

  const persistBounds = () => {
    if (!mainWindow || mainWindow.isDestroyed()) return;
    const cur = loadConfig();
    cur.bounds = mainWindow.getBounds();
    saveConfig(cur);
  };
  mainWindow.on("moved", persistBounds);
  mainWindow.on("resized", persistBounds);

  mainWindow.on("close", (e) => {
    if (!isQuitting) {
      e.preventDefault();
      mainWindow.hide();
    }
  });
}

function updateTrayUi(snap) {
  if (!tray) return;
  const cfg = loadConfig();
  const providers = (snap && snap.providers) || [];
  const summaryParts = providers.slice(0, 3).map((p) => {
    const w = (p.windows || [])[0];
    if (!w) return `${p.name} ${formatUsd(p.todayCostUsd)}`;
    const used = effectiveUsedPercent(w);
    const val = cfg.showRemaining ? Math.max(0, 100 - used) : used;
    return `${p.name} ${Math.round(val)}%`;
  });
  const spend = snap && snap.summary ? formatUsd(snap.summary.todayCostUsd) : "";
  const tip = summaryParts.length
    ? `AI Usage — ${summaryParts.join(" · ")}${spend ? ` (${spend})` : ""}`
    : "AI Usage Widget";
  tray.setToolTip(tip);

  if (process.platform === "darwin" && providers.length > 0) {
    const short = providers
      .slice(0, 2)
      .map((p) => {
        const w = (p.windows || [])[0];
        return w ? `${p.name[0]}:${Math.round(effectiveUsedPercent(w))}%` : "";
      })
      .filter(Boolean)
      .join(" ");
    tray.setTitle(short || spend);
  }
  rebuildTrayMenu();
}

function rebuildTrayMenu() {
  if (!tray) return;
  const cfg = loadConfig();
  const visible = mainWindow && !mainWindow.isDestroyed() && mainWindow.isVisible();
  const themes = [
    ["crimson", "Crimson Noir (Black & Red)"],
    ["bloodglass", "Black & Red Glass"],
    ["oled", "OLED Void"],
    ["glass", "Obsidian Glass"],
    ["cyber", "Cyber Neon"],
    ["emerald", "Matrix Emerald"],
    ["amber", "Terminal Amber"],
    ["light", "Paper Light"],
    ["auto", "Auto System"],
  ];
  const menu = Menu.buildFromTemplate([
    {
      label: visible ? "Hide Widget" : "Show Widget",
      click: () => {
        if (!mainWindow || mainWindow.isDestroyed()) return;
        if (mainWindow.isVisible()) mainWindow.hide();
        else {
          mainWindow.show();
          mainWindow.focus();
        }
        rebuildTrayMenu();
      },
    },
    {
      label: "Theme",
      submenu: themes.map(([key, label]) => ({
        label,
        type: "radio",
        checked: (cfg.theme || "crimson") === key,
        click: () => {
          saveConfig({ ...loadConfig(), theme: key });
          rebuildTrayMenu();
          broadcastCurrent();
        },
      })),
    },
    {
      label: "Always on Top",
      type: "checkbox",
      checked: Boolean(cfg.alwaysOnTop),
      click: (item) => {
        const next = saveConfig({ ...loadConfig(), alwaysOnTop: item.checked });
        if (mainWindow && !mainWindow.isDestroyed()) mainWindow.setAlwaysOnTop(next.alwaysOnTop);
        broadcastCurrent();
      },
    },
    {
      label: "Expanded View (7d Chart)",
      type: "checkbox",
      checked: Boolean(cfg.expanded),
      click: (item) => {
        applyWindowResize(item.checked);
      },
    },
    {
      label: "Lock Position",
      type: "checkbox",
      checked: Boolean(cfg.lockPosition),
      click: (item) => {
        saveConfig({ ...loadConfig(), lockPosition: item.checked });
        broadcastCurrent();
      },
    },
    { type: "separator" },
    { label: "Refresh Now", click: () => refreshUsage(true) },
    {
      label: "Settings & Sources...",
      click: () => {
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.show();
          mainWindow.focus();
          mainWindow.webContents.send("ui:open-settings");
        }
      },
    },
    { type: "separator" },
    {
      label: "Quit",
      click: () => {
        isQuitting = true;
        app.quit();
      },
    },
  ]);
  tray.setContextMenu(menu);
}

function createTray() {
  const iconFile =
    process.platform === "darwin"
      ? path.join(__dirname, "..", "assets", "trayTemplate.png")
      : path.join(__dirname, "..", "assets", "tray-icon.png");
  const img = nativeImage.createFromPath(iconFile);
  if (process.platform === "darwin") img.setTemplateImage(true);
  tray = new Tray(img);
  tray.on("click", () => {
    if (!mainWindow || mainWindow.isDestroyed()) return;
    if (mainWindow.isVisible()) mainWindow.hide();
    else {
      mainWindow.show();
      mainWindow.focus();
    }
    rebuildTrayMenu();
  });
  rebuildTrayMenu();
}

function applyWindowResize(expanded) {
  const cfg = saveConfig({ ...loadConfig(), expanded: Boolean(expanded) });
  if (mainWindow && !mainWindow.isDestroyed()) {
    const cur = mainWindow.getBounds();
    const targetH = cfg.expanded ? Math.max(490, cur.height) : 296;
    mainWindow.setSize(cur.width, targetH);
  }
  rebuildTrayMenu();
  broadcastCurrent();
}

function broadcastCurrent() {
  if (mainWindow && !mainWindow.isDestroyed() && latestSnapshot) {
    mainWindow.webContents.send("usage:updated", { snapshot: latestSnapshot, config: loadConfig() });
  }
}

async function refreshUsage(force = false) {
  const cfg = loadConfig();
  try {
    const snap = await collectAllUsage(cfg, new Date());
    if (snap.providers.length > 0) {
      latestSnapshot = snap;
      saveCache(snap);
    } else {
      const cached = loadCache();
      if (cached && cached.providers && cached.providers.length > 0) {
        latestSnapshot = { ...cached, stale: true, sourceStatus: "cached", errors: snap.errors };
      } else {
        latestSnapshot = snap;
      }
    }
  } catch (err) {
    const cached = loadCache();
    if (cached) {
      latestSnapshot = { ...cached, stale: true, sourceStatus: "cached", errors: [err.message] };
    }
  }
  updateTrayUi(latestSnapshot);
  broadcastCurrent();
  return { snapshot: latestSnapshot, config: loadConfig(), forced: force };
}

function scheduleRefreshTimer() {
  if (refreshTimer) clearInterval(refreshTimer);
  const sec = Math.max(15, Number(loadConfig().refreshSeconds) || 60);
  refreshTimer = setInterval(() => refreshUsage(false), sec * 1000);
}

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on("second-instance", () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.show();
      mainWindow.focus();
    }
  });

  app.whenReady().then(() => {
    latestSnapshot = loadCache();
    createWindow();
    createTray();
    scheduleRefreshTimer();
    refreshUsage(false);

    nativeTheme.on("updated", () => broadcastCurrent());
  });
}

app.on("before-quit", () => {
  isQuitting = true;
});

ipcMain.handle("usage:get", async (_ev, force) => {
  if (force || !latestSnapshot) {
    return refreshUsage(force);
  }
  return { snapshot: latestSnapshot, config: loadConfig() };
});

ipcMain.handle("config:get", () => loadConfig());

ipcMain.handle("config:save", async (_ev, nextCfg) => {
  const saved = saveConfig(nextCfg);
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.setAlwaysOnTop(Boolean(saved.alwaysOnTop));
    mainWindow.setSkipTaskbar(Boolean(saved.skipTaskbar));
    mainWindow.setOpacity(Math.max(0.55, Math.min(1, Number(saved.opacity) || 0.96)));
  }
  scheduleRefreshTimer();
  return refreshUsage(true);
});

ipcMain.handle("window:prefs", (_ev, opts) => {
  const cur = loadConfig();
  const merged = saveConfig({ ...cur, ...opts });
  if (mainWindow && !mainWindow.isDestroyed()) {
    if ("expanded" in opts) {
      const b = mainWindow.getBounds();
      mainWindow.setSize(b.width, merged.expanded ? Math.max(490, b.height) : 296);
    }
    if ("alwaysOnTop" in opts) mainWindow.setAlwaysOnTop(Boolean(merged.alwaysOnTop));
    if ("opacity" in opts) mainWindow.setOpacity(Math.max(0.55, Math.min(1, Number(merged.opacity) || 0.96)));
  }
  rebuildTrayMenu();
  return merged;
});

ipcMain.handle("bridge:test", async (_ev, url) => {
  const clean = String(url || "").trim().replace(/\/+$/, "");
  if (!clean) throw new Error("Empty URL");
  const res = await fetch(`${clean}/health`, { signal: AbortSignal.timeout(4000) });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return res.json();
});

ipcMain.handle("window:hide", () => {
  if (mainWindow && !mainWindow.isDestroyed()) mainWindow.hide();
  rebuildTrayMenu();
});

ipcMain.handle("app:quit", () => {
  isQuitting = true;
  app.quit();
});
