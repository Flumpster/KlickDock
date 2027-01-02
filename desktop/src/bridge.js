"use strict";
// What the library can ask for: the desktop's side of window.Android. The names, answers and rules are those of the Bridge class in
// MainActivity.kt. A function that isn't here yet is simply missing in the library too, and the library copes with that.
const { ipcMain, clipboard, shell, dialog, app, nativeTheme, Notification } = require("electron");
const fs = require("fs"), path = require("path");
const { webUrl } = require("./address");
const { Alarms } = require("./alarms");

const safeName = n => String(n).replace(/[\\/:*?"<>|\x00-\x1f]/g, "_").replace(/^\.+|[. ]+$/g, "").slice(0, 180) || "file";
// a name that isn't taken: "backup.json", "backup (2).json"
function freeName(dir, name){ const p = path.parse(name); let f = path.join(dir, name); for (let i = 2; fs.existsSync(f); i++) f = path.join(dir, p.name + " (" + i + ")" + p.ext); return f; }
const bytesOf = (text, mime) => text.startsWith("b64,") ? Buffer.from(text.slice(4), "base64") : mime === "application/zip" ? Buffer.from(text, "base64") : Buffer.from(text, "utf8");
// files that would run if they were opened are only shown in their folder
const RUNS = /\.(exe|msi|msix|appx|bat|cmd|com|scr|pif|cpl|hta|jse?|vbs?|vbe|wsf|wsh|ps1|psm1|reg|lnk|url|jar|sh|bash|run|desktop|appimage|deb|rpm|flatpak|app|command|dmg|pkg|scpt|workflow|terminal)$/i;

function makeBridge(K){   // K: the parts in main.js
  const { store, box, net, drive } = K;
  const alarms = new Alarms(store, n => {
    if (!Notification.isSupported()) return;
    const t = new Notification({ title: n.title || "Reminder", body: n.text || "" });
    t.on("click", () => { K.note = n.id; K.showLibrary(); K.run("window.__note&&window.__note()"); });
    t.show();
  });
  let note = "";
  Object.defineProperty(K, "note", { get: () => note, set: v => { note = v; } });

  const says = {
    saveMirror: (json, empty) => store.saveMirror(json, empty), saveMirrorNow: json => store.saveMirrorNow(json), loadMirror: () => store.loadMirror(),
    keptCopy: () => store.keptCopy(), picSave: (n, t) => store.picSave(n, t), picLoad: n => store.picLoad(n), picHas: n => store.picHas(n),
    privLoad: () => store.privLoad(), privSeal: t => box.seal(t), privOpen: t => box.open(t),
    vaultLoad: () => store.vaultLoad(),
    clipboard: async () => String(await clipboard.readText()).slice(0, 4000), pendingShare: () => { const s = K.shared; K.shared = null; return s ? JSON.stringify(s) : ""; },
    pendingNote: () => { const n = note; note = ""; return n; },
    awayMark: () => 0, lookLimit: () => 10, canSaveDirect: () => true,
    adblockOn: () => K.shield.on, tabsSide: () => false,
    devMode: () => !!K.set.dev, appVersion: () => app.getVersion(), deviceDetails: () => K.details(),
    quickStart: () => { const q = K.quick; K.quick = false; return q; },
    factoryReset: () => { setImmediate(() => K.wipe()); return true; }
  };
  const does = {
    keepCopy: j => store.keepCopy(j), picTidy: k => store.picTidy(k), privMirror: s => store.privMirror(s), vaultMirror: j => store.vaultMirror(j),
    openInternal: u => { if (webUrl(u)) K.tabs.open(u); },
    openInternalMany: j => K.tabs.openMany(urls(j).slice(0, 40), false), openPrivateMany: j => K.tabs.openMany(urls(j).slice(0, 40), true),
    openExternal: u => { if (webUrl(u) || /^mailto:/i.test(u)) shell.openExternal(u); },
    openExternalMany: j => urls(j).slice(0, 10).forEach((u, i) => setTimeout(() => shell.openExternal(u), i * 600)),
    showBrowser: () => K.tabs.show(), showTab: id => K.tabs.pick(+id), closeTab: id => K.tabs.close(+id), closeAllTabs: () => K.tabs.closeAll(), newTab: p => K.tabs.blank(!!p),
    tabMenu: () => K.run("window.__tabList&&window.__tabList(" + JSON.stringify(K.tabs.list()) + ")"), hideBrowser: () => K.showLibrary(),
    copyText: t => clipboard.writeText(String(t)), copySecret: t => clipboard.writeText(String(t)), clearSecret: async t => { if (await clipboard.readText() === String(t)) clipboard.clear(); },
    shareText: u => { clipboard.writeText(String(u)); K.run("toast('Link copied')"); },
    noteAlarms: (kind, j) => alarms.set(String(kind), j),
    setLock: p => { K.lock.policy = String(p); }, privForget: () => { K.lock.at = 0; },
    vaultResult: (id, ok) => { const f = K.lock.waits.get(id); K.lock.waits.delete(id); if (f) f(!!ok); },
    driveClearToken: t => drive.clear(t),
    setThemeMode: m => { nativeTheme.themeSource = ["dark", "light"].includes(m) ? m : "system"; }, setSkin: j => { K.look.skin = parse(j, null); }, setTheme: t => { K.look.light = t === "light"; K.paint(); },
    setStart: j => K.setStart(parse(j, null)), setSuggest: j => { K.library = (parse(j, []) || []).filter(Array.isArray); },
    setAdblock: on => K.shield.turn(!!on), setDevMode: on => { K.set.dev = !!on; K.keep(); },
    setEngine: t => { if (/^https:\/\/.+%s/.test(t)) { K.set.engine = t; K.keep(); } },
    pageReady: () => K.ready()
  };
  const asks = {
    fetchMeta: u => net.fetchMeta(u), fetchImage: u => net.fetchImage(u), fetchPictures: u => net.fetchPictures(u), checkLink: u => net.checkLink(u), pwnedRange: p => net.pwnedRange(String(p)),
    driveToken: on => drive.token(!!on), noteAsk: async () => ({ ok: Notification.isSupported() }),
    unlock: () => K.unlock(),
    saveFile: async (name, mime, text, how) => {
      const dir = path.join(app.getPath("downloads"), "KlickDock"); let file;
      if (how === "folder") { const r = await dialog.showSaveDialog(K.win, { defaultPath: path.join(app.getPath("downloads"), safeName(name)) }); if (r.canceled) return { cancelled: true }; file = r.filePath; }
      else { fs.mkdirSync(dir, { recursive: true }); file = freeName(dir, safeName(name)); }
      await fs.promises.writeFile(file, bytesOf(String(text), mime));
      return { ok: true, name: path.basename(file) };
    },
    // a computer has no share list, so the file is saved and shown in its folder, ready to be dragged somewhere
    shareFile: async (name, mime, text) => { const r = await asks.saveFile(name, mime, text, "downloads"); shell.showItemInFolder(path.join(app.getPath("downloads"), "KlickDock", r.name)); return { ok: true }; },
    noteFile: async (how, name, mime, b64) => {
      const dir = path.join(app.getPath("temp"), "KlickDock"); fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
      const f = path.join(dir, safeName(name)); await fs.promises.writeFile(f, Buffer.from(String(b64), "base64"));
      if (how === "share" || RUNS.test(f)) { shell.showItemInFolder(f); return { ok: true }; }
      return await shell.openPath(f) ? { err: "none" } : { ok: true };
    }
  };
  const parse = (j, other) => { try { return j ? JSON.parse(j) : other; } catch (e) { return other; } };
  const urls = j => (parse(j, []) || []).map(x => typeof x === "string" ? x : x && x.url).filter(webUrl);

  // only the library itself may ask, never a page inside it or anything else in the window
  const mine = e => !!K.lib && e.sender === K.lib.webContents && !!e.senderFrame && e.senderFrame.parent === null && e.senderFrame.url.startsWith("klickdock://app/");
  const has = (o, n) => Object.prototype.hasOwnProperty.call(o, n);
  ipcMain.on("lib:names", e => { e.returnValue = { says: Object.keys(says), does: Object.keys(does), asks: Object.keys(asks) }; });
  // the library stands still until it has its answer, so these must be quick
  const answer = (e, r) => { e.returnValue = r === undefined ? null : r; };
  ipcMain.on("lib:say", (e, n, a) => { let r = null; try { if (mine(e) && has(says, n)) r = says[n](...a); } catch (x) { console.error(n, x.message); } if (r && r.then) r.then(v => answer(e, v), () => answer(e, null)); else answer(e, r); });
  ipcMain.on("lib:do", (e, n, a) => { try { const r = mine(e) && has(does, n) ? does[n](...a) : null; if (r && r.catch) r.catch(x => console.error(n, x.message)); } catch (x) { console.error(n, x.message); } });
  ipcMain.on("lib:ask", async (e, n, id, a) => {
    if (!mine(e) || !has(asks, n)) return;
    let r; try { r = await asks[n](...a); } catch (x) { r = { err: String(x.message).slice(0, 80) }; }
    K.run("window.__kdReply(" + JSON.stringify(id) + "," + JSON.stringify(JSON.stringify(r || {})) + ")");
  });
  return { alarms };
}
module.exports = { makeBridge, safeName, freeName, RUNS };
