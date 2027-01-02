"use strict";
// For the app's own small pages only: the bar, the menus over a page and the new tab page
const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("UI", {
  os: process.platform,
  send: (what, ...a) => ipcRenderer.send("ui:" + what, ...a),
  on: (what, f) => { ipcRenderer.on("ui:" + what, (e, ...a) => f(...a)); }
});
