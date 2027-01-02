"use strict";
// The browser's tabs. A tab is only a small record until it is looked at, then it gets a page (a WebContentsView) of its own.
// Which pages are on screen, and where, is worked out by layout.js. This file only says which tabs they are.
const { WebContentsView, dialog, shell, app } = require("electron"), fs = require("fs"), path = require("path");
const { toUrl, webUrl, hostOf } = require("./address");

const PAGE_PREFS = { sandbox: true, contextIsolation: true, nodeIntegration: false, nodeIntegrationInSubFrames: true, preload: path.join(__dirname, "preload-page.js"), spellcheck: true };
const ASKS = { media: "use your camera or microphone", geolocation: "know where you are", notifications: "show notifications", midi: "use your MIDI devices", "display-capture": "share your screen", "idle-detection": "know when you are away", hid: "", serial: "", usb: "" };
const FREE = ["fullscreen", "clipboard-sanitized-write", "pointerLock", "keyboardLock"];

class Tabs {
  constructor(K, sessions){ this.K = K; this.ses = sessions; this.all = []; this.panes = []; this.shares = []; this.active = 0; this.view = "library"; this.full = 0; this.next = 1; this.shut = []; this.visited = K.store.get("visited", []) || []; Object.values(sessions).forEach(s => this.rules(s)); }
  get cur(){ return this.by(this.active); }
  by(id){ return this.all.find(t => t.id === id); }
  byWc(wc){ return this.all.find(t => t.v && t.v.webContents.id === wc); }
  pageOf(wc){ const t = this.byWc(wc); return t ? t.url : ""; }

  make(url, o = {}){
    const t = { id: this.next++, url: url || "", title: o.title || "", icon: o.icon || "", priv: !!o.priv, v: null, busy: false, loud: false, bad: null };
    const at = o.after ? this.all.findIndex(x => x.id === o.after) + 1 : this.all.length;
    this.all.splice(at || this.all.length, 0, t);
    return t;
  }
  // ---- from the library and the bar ----
  open(url, o = {}){ const t = this.make(url, o); if (o.quiet) this.changed(); else this.pick(t.id); return t; }
  openMany(urls, priv){ const L = urls.map(u => this.make(u, { priv })); if (L.length) this.pick(L[0].id); }
  blank(priv){ this.pick(this.make("", { priv }).id); this.K.bar("focus"); }
  show(){ if (!this.cur) { if (this.all.length) this.active = this.all[this.all.length - 1].id; else return this.blank(false); } this.pick(this.active); }
  pick(id){
    const t = this.by(id); if (!t) return;
    // beside each other, a tab that isn't on screen takes the place of the page in use
    if (!this.panes.includes(id)) { const i = this.panes.indexOf(this.active); if (i < 0) { this.panes = [id]; this.shares = [1]; } else this.panes[i] = id; }
    this.active = id; this.view = "pages"; this.wake(t);
    this.changed(); if (t.v) t.v.webContents.focus();
  }
  // Another page beside the one in use: the next tab along, or a new one
  split(id){
    if (!this.cur || this.panes.length >= this.K.room()) return;
    const at = this.all.indexOf(this.cur), t = this.by(id) || this.all.slice(at + 1).concat(this.all.slice(0, at)).find(x => !this.panes.includes(x.id)) || this.make("", { after: this.active, priv: this.cur.priv });
    if (this.panes.includes(t.id)) return;
    const i = this.panes.indexOf(this.active); this.panes.splice(i + 1, 0, t.id); this.shares.splice(i + 1, 0, this.shares[i] || 1);
    this.pick(t.id);
  }
  unsplit(id){
    if (this.panes.length < 2) return;
    const i = this.panes.indexOf(id || this.active); if (i < 0) return;
    this.panes.splice(i, 1); this.shares.splice(i, 1);
    if (!this.panes.includes(this.active)) this.active = this.panes[Math.max(0, i - 1)];
    this.changed();
  }
  close(id){
    const i = this.all.findIndex(t => t.id === id); if (i < 0) return;
    const t = this.all[i], p = this.panes.indexOf(id);
    this.all.splice(i, 1);
    if (t.url && !t.priv) { this.shut.push({ url: t.url, title: t.title, icon: t.icon, at: i }); this.shut = this.shut.slice(-25); }
    if (this.full === id) this.full = 0;
    if (p >= 0) {
      const free = this.all.filter(x => !this.panes.includes(x.id)), near = free.length ? free.reduce((a, b) => Math.abs(this.all.indexOf(b) - i + .1) < Math.abs(this.all.indexOf(a) - i + .1) ? b : a) : null;
      if (this.panes.length > 1 || !near) { this.panes.splice(p, 1); this.shares.splice(p, 1); } else this.panes[p] = near.id;
      if (this.active === id) { this.active = this.panes[Math.min(p, this.panes.length - 1)] || 0; if (this.cur) this.wake(this.cur); }
    }
    if (!this.all.length) this.view = "library";
    this.drop(t); this.changed();
    if (t.priv && !this.all.some(x => x.priv)) this.ses.priv.clearStorageData().then(() => this.ses.priv.clearCache()).catch(() => {});
  }
  closeAll(){ this.all.filter(t => !t.priv).forEach(t => this.close(t.id)); }
  again(){ const s = this.shut.pop(); if (!s) return; const t = this.make(s.url, s); this.all.splice(this.all.indexOf(t), 1); this.all.splice(s.at, 0, t); this.pick(t.id); }
  move(id, to){ const t = this.by(id); if (!t) return; this.all.splice(this.all.indexOf(t), 1); this.all.splice(Math.max(0, Math.min(this.all.length, to)), 0, t); this.changed(); }
  step(d){ if (!this.all.length) return; const i = this.all.indexOf(this.cur); this.pick(this.all[(i + d + this.all.length) % this.all.length].id); }
  list(){ return this.all.filter(t => !t.priv).map(t => ({ id: t.id, url: t.url, title: t.title, icon: t.icon, cur: t.id === this.active })); }

  // ---- what was typed, back, forward ----
  go(text, id){
    const t = this.by(id) || this.cur, u = toUrl(text, this.K.set.engine); if (!u) return;
    if (!t) return this.open(u);
    if (hostOf(u) !== hostOf(t.url)) t.icon = "";   // a page on the same site doesn't name its icon again
    t.url = u; t.title = ""; t.bad = null;
    if (t.v) t.v.webContents.loadURL(u).catch(() => {}); else this.wake(t);
    this.pick(t.id);
  }
  act(what){
    const t = this.cur, w = t && t.v && t.v.webContents; if (!w) return;
    const h = w.navigationHistory, z = d => w.setZoomLevel(d ? Math.max(-4, Math.min(5, w.getZoomLevel() + d)) : 0);
    ({ back: () => h.canGoBack() && h.goBack(), forward: () => h.canGoForward() && h.goForward(), reload: () => t.bad ? w.loadURL(t.url).catch(() => {}) : w.reload(), hard: () => w.reloadIgnoringCache(), stop: () => w.stop(),
      in: () => z(.5), out: () => z(-.5), same: () => z(0), print: () => w.print(), tools: () => w.toggleDevTools(), mute: () => { w.setAudioMuted(!w.isAudioMuted()); this.changed(); } }[what] || (() => {}))();
  }

  // ---- a tab's page ----
  wake(t){
    if (t.v || !t.url) return;
    this.adopt(t, new WebContentsView({ webPreferences: { ...PAGE_PREFS, session: t.priv ? this.ses.priv : this.ses.web } }));
    t.v.webContents.loadURL(t.url).catch(() => {});
  }
  adopt(t, v){
    t.v = v; const w = v.webContents, id = w.id, K = this.K;
    v.setBackgroundColor("#ffffff");
    const say = () => this.changed();
    w.on("did-start-loading", () => { t.busy = true; say(); });
    w.on("did-stop-loading", () => { t.busy = false; say(); });
    w.on("page-title-updated", (e, title) => { if (t.bad) return; t.title = title; this.remember(t); say(); });
    w.on("page-favicon-updated", (e, L) => { t.icon = L.find(u => /^https?:|^data:image\//.test(u)) || ""; this.remember(t); say(); });
    w.on("did-start-navigation", d => { if (d.isMainFrame && !d.isSameDocument && webUrl(d.url)) { K.shield.clear(id); if (hostOf(d.url) !== hostOf(t.url)) t.icon = ""; t.url = d.url; t.bad = null; say(); } });
    w.on("did-navigate", (e, u) => { if (webUrl(u)) { t.url = u; t.title = w.getTitle(); this.remember(t, true); say(); } });
    w.on("did-navigate-in-page", (e, u, main) => { if (main && webUrl(u)) { t.url = u; this.remember(t, true); say(); } });
    w.on("did-fail-load", (e, code, why, u, main) => { if (main && code !== -3) { t.bad = { code, why, url: u }; t.url = webUrl(u) ? u : t.url; t.title = hostOf(u); this.K.place(); say(); } });
    w.on("render-process-gone", (e, d) => { if (d.reason !== "clean-exit") { t.bad = { code: 0, why: "crash", url: t.url }; this.K.place(); say(); } });
    w.on("audio-state-changed", e => { t.loud = e.audible; say(); });
    w.on("focus", () => { if (this.panes.includes(t.id) && this.active !== t.id) { this.active = t.id; say(); } K.menu(null); });
    w.on("enter-html-full-screen", () => { this.full = t.id; if (this.panes.includes(t.id)) this.active = t.id; K.place(); });
    w.on("leave-html-full-screen", () => { if (this.full === t.id) this.full = 0; K.place(); });
    w.on("found-in-page", (e, r) => K.bar("found", r.activeMatchOrdinal, r.matches));
    w.on("context-menu", (e, p) => K.pageMenu(t, p));
    w.on("will-navigate", e => { if (!webUrl(e.url)) { e.preventDefault(); this.outside(t, e.url); } });
    w.on("will-prevent-unload", e => { if (dialog.showMessageBoxSync(K.win, { type: "question", buttons: ["Leave", "Stay"], defaultId: 1, cancelId: 1, message: "Leave this page?", detail: "What you typed on it may not be saved." }) === 0) e.preventDefault(); });
    w.on("destroyed", () => { if (this.all.includes(t) && t.v === v) { t.v = null; this.close(t.id); } });   // the page closed itself
    // A page that opens another keeps its link to it, which is how many sites sign you in
    w.setWindowOpenHandler(d => {
      if (!webUrl(d.url) && d.url !== "about:blank" && d.url !== "") { this.outside(t, d.url); return { action: "deny" }; }
      return { action: "allow", outlivesOpener: true, createWindow: o => {
        const n = this.make(webUrl(d.url) ? d.url : "", { priv: t.priv, after: t.id }), nv = new WebContentsView({ ...o, webPreferences: { ...(o.webPreferences || {}), ...PAGE_PREFS, session: t.priv ? this.ses.priv : this.ses.web } });
        this.adopt(n, nv);
        if (!o.webContents) nv.webContents.loadURL(d.url || "about:blank").catch(() => {});
        if (d.disposition === "background-tab") this.changed(); else this.pick(n.id);
        return nv.webContents;
      } };
    });
  }
  drop(t){ const v = t.v; t.v = null; if (!v) return; this.K.unhang(v); if (!v.webContents.isDestroyed()) v.webContents.close(); }
  // mailto:, tel:, zoommtg: and the like. Never without asking, and never a file on this computer
  outside(t, url){
    const m = /^([a-z][a-z0-9+.-]*):/i.exec(url); if (!m || /^(file|javascript|data|blob|about|chrome|devtools|klickdock|view-source|ms-msdt|search-ms|search|shell|vbscript)$/i.test(m[1])) return;
    dialog.showMessageBox(this.K.win, { type: "question", buttons: ["Open", "Cancel"], defaultId: 1, cancelId: 1, message: "Open this in another app?", detail: hostOf(t.url) + " wants to open a “" + m[1] + "” link." }).then(r => { if (r.response === 0) shell.openExternal(url).catch(() => {}); });
  }

  // ---- what pages may do, and what they hand over ----
  rules(s){
    const key = (o, p) => o + " " + p, said = s === this.ses.priv ? {} : (this.K.set.sites = this.K.set.sites || {});
    const origin = u => { try { return new URL(u).origin; } catch (e) { return ""; } };
    s.setPermissionCheckHandler((w, p, o) => FREE.includes(p) || said[key(origin(o), p)] === true);
    s.setPermissionRequestHandler(async (w, p, done, d) => {
      if (FREE.includes(p)) return done(true);
      const o = origin(d.requestingUrl || w.getURL()), k = key(o, p);
      if (!ASKS[p] || !o.startsWith("https:")) return done(false);
      if (typeof said[k] === "boolean") return done(said[k]);
      const r = await dialog.showMessageBox(this.K.win, { type: "question", buttons: ["Allow", "Block"], defaultId: 1, cancelId: 1, message: "Let " + hostOf(o) + " " + ASKS[p] + "?" });
      said[k] = r.response === 0; this.K.keep(); done(said[k]);
    });
    s.on("will-download", (e, item) => {
      const dir = app.getPath("downloads"), { safeName, freeName } = require("./bridge"), file = freeName(dir, safeName(item.getFilename()));
      item.setSavePath(file);
      const say = state => this.K.bar("download", { name: path.basename(file), file, state, got: item.getReceivedBytes(), all: item.getTotalBytes() });
      say("busy"); item.on("updated", () => say("busy")); item.once("done", (x, state) => { if (state === "completed") this.K.saved.add(file); say(state === "completed" ? "done" : "failed"); });
    });
  }

  // ---- what is remembered ----
  remember(t, fresh){
    if (t.priv || !webUrl(t.url)) return;
    let v = this.visited.find(x => x.u === t.url);
    if (!v) { if (!fresh) return; v = { u: t.url, n: 0 }; this.visited.push(v); }
    if (fresh) { v.n++; v.at = Date.now(); }
    if (t.title) v.t = t.title.slice(0, 160); if (/^https?:/.test(t.icon)) v.i = t.icon;
    if (this.visited.length > 2200) this.visited = this.visited.sort((a, b) => b.at - a.at).slice(0, 2000);
    clearTimeout(this.vs); this.vs = setTimeout(() => this.K.store.set("visited", this.visited), 1500);
  }
  suggest(text, lib){
    const q = text.trim().toLowerCase().split(/\s+/).filter(Boolean); if (!q.length) return [];
    const fits = (u, t) => { const s = (u.replace(/^https?:\/\/(www\.)?/, "") + " " + (t || "")).toLowerCase(); return q.every(w => s.includes(w)) ? (s.startsWith(q[0]) ? 2 : 1) : 0; }, out = new Map();
    lib.forEach(([u, t]) => { const f = fits(u, t); if (f) out.set(u, { url: u, title: t, saved: true, r: f * 10 + 5 }); });
    this.visited.forEach(v => { const f = fits(v.u, v.t); if (f && !out.has(v.u)) out.set(v.u, { url: v.u, title: v.t || "", icon: v.i, r: f * 10 + Math.min(4, v.n) }); });
    return [...out.values()].sort((a, b) => b.r - a.r).slice(0, 7);
  }
  // Private tabs are never written down
  save(){ const L = this.all.filter(t => !t.priv && t.url), ids = L.map(t => t.id); return { tabs: L.map(t => ({ url: t.url, title: t.title, icon: /^https?:/.test(t.icon) ? t.icon : "" })), panes: this.panes.map(i => ids.indexOf(i)).filter(i => i >= 0), active: ids.indexOf(this.active), shares: this.panes.map((p, i) => ids.includes(p) ? this.shares[i] : 0).filter(Boolean) }; }
  restore(s){
    if (!s || !Array.isArray(s.tabs)) return;
    const L = s.tabs.filter(t => webUrl(t.url)).map(t => this.make(t.url, t)); if (L.length !== s.tabs.length || !L.length) return;
    this.panes = (s.panes || []).map(i => L[i] && L[i].id).filter(Boolean); this.shares = (s.shares || []).slice(0, this.panes.length);
    const a = L[s.active]; this.active = a ? a.id : this.panes[0] || L[L.length - 1].id;
    if (!this.panes.includes(this.active)) { this.panes = [this.active]; this.shares = [1]; }
  }
  changed(){ this.K.place(); this.K.tell(); }
}
module.exports = { Tabs };
