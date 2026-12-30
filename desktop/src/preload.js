"use strict";

const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("aiUsageApi", {
  getUsage: (force) => ipcRenderer.invoke("usage:get", Boolean(force)),
  getConfig: () => ipcRenderer.invoke("config:get"),
  saveConfig: (cfg) => ipcRenderer.invoke("config:save", cfg),
  testBridge: (url) => ipcRenderer.invoke("bridge:test", url),
  setWindowPrefs: (opts) => ipcRenderer.invoke("window:prefs", opts),
  hideWidget: () => ipcRenderer.invoke("window:hide"),
  quitApp: () => ipcRenderer.invoke("app:quit"),
  onUsageUpdate: (cb) => {
    const fn = (_ev, data) => cb(data);
    ipcRenderer.on("usage:updated", fn);
    return () => ipcRenderer.removeListener("usage:updated", fn);
  },
  onOpenSettings: (cb) => {
    const fn = () => cb();
    ipcRenderer.on("ui:open-settings", fn);
    return () => ipcRenderer.removeListener("ui:open-settings", fn);
  },
});
