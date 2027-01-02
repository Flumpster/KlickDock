"use strict";
// Gives the library the same window.Android it has on the phone. Every function the desktop has is named by bridge.js, and the
// library already leaves out what isn't there, so a function can be added to bridge.js without touching anything else.
const { contextBridge, ipcRenderer } = require("electron");
const names = ipcRenderer.sendSync("lib:names"), A = {};
names.says.forEach(n => { A[n] = (...a) => ipcRenderer.sendSync("lib:say", n, a); });              // answers at once
names.does.forEach(n => { A[n] = (...a) => { ipcRenderer.send("lib:do", n, a); }; });              // no answer
names.asks.forEach(n => { A[n] = (id, ...a) => { ipcRenderer.send("lib:ask", n, String(id), a); }; });   // answered through __kdReply
contextBridge.exposeInMainWorld("Android", A);
contextBridge.exposeInMainWorld("DESK", { os: process.platform, onTabs: f => { ipcRenderer.on("desk:tabs", (e, list) => f(list)); }, onMode: f => { ipcRenderer.on("desk:mode", (e, m) => f(m)); } });
