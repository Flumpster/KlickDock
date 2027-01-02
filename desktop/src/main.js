"use strict";
// KlickDock on a computer. One window: the bar along the top is the window's own page, the library and the browser's pages are laid on it.
const { app, BrowserWindow, WebContentsView, session, net, safeStorage, shell, ipcMain, Menu, powerMonitor, screen, clipboard, nativeTheme } = require("electron");
const path = require("path"), fs = require("fs"), os = require("os");
const scheme = require("./scheme"), { layout, roomFor, dockShown, dockWidth, TABS_H } = require("./layout"), { Store } = require("./store"), { Box } = require("./box"), { makeNet } = require("./net");
const { makeBridge } = require("./bridge"), { Tabs } = require("./tabs"), { Shield } = require("./shield"), { Drive } = require("./drive"), { appMenu } = require("./keys"), { webUrl, hostOf, toUrl } = require("./address");

if (process.env.KD_HOME) app.setPath("userData", process.env.KD_HOME);   // for tests, so they never touch the real library
scheme.PRIVILEGES && require("electron").protocol.registerSchemesAsPrivileged(scheme.PRIVILEGES);
// sites see an ordinary Chrome, which is what this is
app.userAgentFallback = app.userAgentFallback.replace(/ (KlickDock|klickdock|Electron)\/\S+/g, "").replace(/Chrome\/(\d+)[\d.]*/, "Chrome/$1.0.0.0");
if (!app.requestSingleInstanceLock()) app.quit(); else app.whenReady().then(start);

const UI_PREFS = { sandbox: true, contextIsolation: true, nodeIntegration: false, preload: path.join(__dirname, "preload-ui.js") };
const LOOKS = { dark: { bg: "#0f1115", surface: "#171a21", surface2: "#1e222b", surface3: "#272c37", line: "#2a2f3a", edge: "#495061", ink: "#eef1f6", muted: "#98a1b3", accent: "#ffb224", "accent-ink": "#1b1204", bad: "#ff6b6b" },
  light: { bg: "#e8e4da", surface: "#f7f5f0", surface2: "#f1eee7", surface3: "#e0dbcf", line: "#bdb5a2", edge: "#bdb5a2", ink: "#101218", muted: "#454b5a", accent: "#c77d00", "accent-ink": "#1b1204", bad: "#d63c3c" } };

async function start(){
  const root = app.getPath("userData"), web = app.isPackaged ? path.join(process.resourcesPath, "web") : path.join(__dirname, "../../web");
  const own = session.fromPartition("persist:library"), ses = { web: session.fromPartition("persist:web"), priv: session.fromPartition("private") };
  scheme.serve(own, { app: web, ui: path.join(__dirname, "../ui"), desk: path.join(__dirname, "../page") });
  own.setPermissionRequestHandler((w, p, done) => done(["clipboard-sanitized-write", "clipboard-read", "fullscreen", "media"].includes(p)));
  ses.web.setSpellCheckerEnabled(true);

  const store = new Store(root), set = Object.assign({ engine: "https://duckduckgo.com/?q=%s", dock: null, dockW: 0 }, store.get("desk", {})), keep = () => store.set("desk", set);
  const box = new Box(root, safeStorage, process.platform === "linux");
  const K = { store, box, set, keep, library: [], saved: new Set(), quick: false, shared: null, start: null, look: { light: !nativeTheme.shouldUseDarkColors, skin: null }, lock: { policy: "away", at: 0, waits: new Map() } };
  K.net = makeNet(o => net.request({ ...o, session: session.fromPartition("fetch") }), () => app.userAgentFallback);
  K.drive = new Drive(root, box, u => shell.openExternal(u));
  K.shield = new Shield(root, set, keep);

  // ---- the window ----
  const was = set.win || {}, area = screen.getDisplayMatching({ x: was.x || 0, y: was.y || 0, width: was.width || 1, height: was.height || 1 }).workArea;
  const seen = was.width && was.x < area.x + area.width - 80 && was.x + was.width > area.x + 80 && was.y >= area.y - 10 && was.y < area.y + area.height - 60;   // not on a screen that has been unplugged
  const size = seen ? { x: was.x, y: was.y, width: was.width, height: was.height } : { width: Math.min(1440, Math.round(area.width * .85)), height: Math.min(920, Math.round(area.height * .88)) };
  const look = () => ({ ...LOOKS[K.look.light ? "light" : "dark"], ...(K.look.skin || {}) });
  const buttons = () => ({ color: look().bg, symbolColor: look().ink, height: TABS_H - 1 });
  const win = K.win = new BrowserWindow({ ...size, minWidth: 480, minHeight: 420, show: false, title: "KlickDock", backgroundColor: look().bg, icon: process.platform === "linux" ? path.join(__dirname, "../build/icon.png") : undefined,
    titleBarStyle: process.platform === "darwin" ? "hiddenInset" : "hidden", trafficLightPosition: { x: 14, y: 14 }, titleBarOverlay: process.platform === "darwin" ? true : buttons(), webPreferences: { ...UI_PREFS, session: own } });
  if (was.max) win.maximize();
  const view = (page, prefs) => { const v = new WebContentsView({ webPreferences: { ...UI_PREFS, session: own, ...prefs } }); v.webContents.loadURL(page); return v; };
  K.lib = view("klickdock://app/index.html", { preload: path.join(__dirname, "preload-library.js"), autoplayPolicy: "no-user-gesture-required", backgroundThrottling: false });
  const over = view("klickdock://ui/over.html", { transparent: true }), blanks = [0, 1, 2, 3].map(() => null);
  over.setBackgroundColor("#00000000"); K.lib.setBackgroundColor(look().bg);
  K.lib.webContents.setMaxListeners(0);   // every question asked while it loads waits for it with a listener of its own
  // the app's own pages never go anywhere else
  const stay = w => { w.on("will-navigate", e => { if (!e.url.startsWith("klickdock://")) e.preventDefault(); }); w.setWindowOpenHandler(d => { if (webUrl(d.url)) K.tabs.open(d.url); return { action: "deny" }; }); };
  [win.webContents, K.lib.webContents, over.webContents].forEach(stay);
  // a new tab, or a page that couldn't be opened. Made when first needed, one for each place on screen
  const blank = i => { if (!blanks[i]) { blanks[i] = view("klickdock://ui/start.html"); stay(blanks[i].webContents); blanks[i].setBackgroundColor(look().bg); } return blanks[i]; };
  win.loadURL("klickdock://ui/bar.html");

  const tabs = K.tabs = new Tabs(K, ses);
  K.shield.guard(ses.web, id => tabs.pageOf(id)); K.shield.guard(ses.priv, id => tabs.pageOf(id));
  K.shield.onCount = id => { const t = tabs.cur; if (t && t.v && t.v.webContents.id === id) K.tell(); };

  // ---- putting everything in its place ----
  const body = win.contentView, hung = new Set();
  const hang = (v, r) => { if (!hung.has(v)) { body.addChildView(v, 0); hung.add(v); } v.setBounds({ x: r.x, y: r.y, width: r.w, height: r.h }); };
  K.unhang = v => { if (hung.delete(v)) body.removeChildView(v); };
  const now = () => { const [w, h] = win.getContentSize(); return { w, h, o: { view: tabs.view, panes: tabs.panes, active: tabs.active, shares: tabs.shares, full: tabs.full, dock: set.dock, dockW: set.dockW } }; };
  let L = null;
  K.room = () => { const n = now(); return roomFor(n.w, n.o); };
  K.place = () => {
    if (win.isDestroyed()) return;
    const n = now(); L = layout(n.w, n.h, n.o);
    const want = new Map(), empty = [];
    if (L.library) want.set(K.lib, L.library);
    L.pages.forEach(p => { const t = tabs.by(p.id); tabs.wake(t); if (t.v && !t.bad) want.set(t.v, p); else { want.set(blank(empty.length), p); empty.push(t); } });
    [...hung].forEach(v => { if (!want.has(v)) K.unhang(v); });
    want.forEach((r, v) => hang(v, r));
    empty.forEach((t, i) => ui(blanks[i], "start", { pins: t.priv ? [] : (K.start && K.start.pins) || [], priv: t.priv, id: t.id, bad: t.bad, url: t.url }));
    K.lib.webContents.send("desk:mode", L.library ? (tabs.view === "pages" ? "dock" : "full") : "off");
  };
  const ui = (v, what, ...a) => { const w = v.webContents; if (!w.isDestroyed()) w.send("ui:" + what, ...a); };
  K.bar = (what, ...a) => { if (what === "focus") win.webContents.focus(); ui(win, what, ...a); };
  K.run = js => { if (!K.lib.webContents.isDestroyed()) K.lib.webContents.executeJavaScript(js).catch(() => {}); };
  K.showLibrary = () => { tabs.view = "library"; tabs.changed(); K.lib.webContents.focus(); };
  K.setStart = s => { K.start = s; K.place(); };
  K.paint = () => {
    const c = look();
    win.setBackgroundColor(c.bg); if (process.platform !== "darwin") win.setTitleBarOverlay(buttons());
    const mine = blanks.filter(Boolean); [win, over, ...mine].forEach(v => ui(v, "look", c, !!K.look.light)); [K.lib, ...mine].forEach(v => v.setBackgroundColor(c.bg));
  };
  // what the bar shows. Many things can change at once, so it is told once for all of them
  let telling = null;
  K.tell = () => { telling = telling || setTimeout(() => {
    telling = null; if (win.isDestroyed()) return;
    const t = tabs.cur, w = t && t.v && t.v.webContents, n = now();
    ui(win, "state", { view: tabs.view, active: tabs.active, panes: tabs.panes, tabs: tabs.all.map(x => ({ id: x.id, title: x.title || hostOf(x.url) || "New tab", icon: x.icon, priv: x.priv, busy: x.busy, loud: x.loud, muted: !!(x.v && x.v.webContents.isAudioMuted()) })),
      cur: t && { id: t.id, url: t.url, priv: t.priv, busy: t.busy, back: !!w && w.navigationHistory.canGoBack(), fwd: !!w && w.navigationHistory.canGoForward(), blocked: w ? K.shield.counts.get(w.id) || 0 : 0, shield: K.shield.on && !K.shield.off(hostOf(t.url)) },
      grips: L.grips, pages: L.pages.map(p => ({ id: p.id, x: p.x, w: p.w })), docked: dockShown(n.w, set.dock), canDock: dockShown(n.w, true), canSplit: tabs.view === "pages" && tabs.panes.length < L.room, full: win.isFullScreen() });
    K.lib.webContents.send("desk:tabs", tabs.list());
    clearTimeout(K.ts); K.ts = setTimeout(() => store.set("tabs", tabs.save()), 800);
  }, 16); };

  // ---- menus, drawn over everything ----
  let menu = null;
  K.menu = (items, at) => {
    if (!items) { if (menu) { menu = null; body.removeChildView(over); } return; }
    menu = items; const [w, h] = win.getContentSize();
    over.setBounds({ x: 0, y: 0, width: w, height: h }); body.addChildView(over);   // put on last, so it is on top
    ui(over, "menu", items.map(i => i === "-" ? null : { label: i.label, icon: i.icon, hint: i.hint, danger: i.danger, off: i.off, on: i.on }), at); over.webContents.focus();
  };
  // suggestions under the address box. The box keeps the keyboard, so this never takes the focus
  K.suggest = (list, at, sel) => {
    if (!list.length) { if (menu && menu.sug) K.menu(null); return; }
    menu = list.map(s => ({ label: s.title || s.url, fn: () => tabs.go(s.url) })); menu.sug = true;
    over.setBounds({ x: at.x, y: at.y, width: at.w, height: Math.min(list.length * 44 + 14, win.getContentSize()[1] - at.y) }); body.addChildView(over);
    ui(over, "suggest", list, sel);
  };
  const star = async () => {
    const t = tabs.cur; if (!t || !webUrl(t.url)) return;
    if (t.priv) { K.run("KD.savePrivate(" + JSON.stringify(t.url) + "," + JSON.stringify(t.title) + ")"); return K.bar("note", "Saved to your private folder"); }
    const r = String(await K.lib.webContents.executeJavaScript("KD.saveFromBrowser(" + JSON.stringify(t.url) + "," + JSON.stringify(t.title) + ")").catch(() => "bad")), id = r.slice(r.indexOf(":") + 1);
    if (r.startsWith("added")) { if (!L.library) K.bar("note", "Saved to your library"); starred(); }   // in sight, the library says so itself
    else if (r.startsWith("exists")) { if (!L.library) K.showLibrary(); K.run("KD.editLink(" + JSON.stringify(id) + ")"); }
  };
  let asked = "";
  const starred = async () => { const t = tabs.cur, u = t && webUrl(t.url) ? t.url : ""; asked = u; const s = u && !t.priv ? String(await K.lib.webContents.executeJavaScript("KD.saveInfo(" + JSON.stringify(u) + ")").catch(() => "none:")) : "none:"; if (asked === u) K.bar("saved", s.startsWith("none") ? "" : s.split(":")[0]); };
  K.dock = on => { const n = now(); set.dock = on === undefined ? !dockShown(n.w, set.dock) : on; keep(); tabs.changed(); };
  K.find = () => { if (tabs.view === "pages" && tabs.cur && tabs.cur.v) { win.webContents.focus(); K.bar("find"); } else K.run("document.getElementById('q').focus()"); };
  K.fullScreen = () => win.setFullScreen(!win.isFullScreen());
  const mainMenu = at => {
    const t = tabs.cur, here = tabs.view === "pages" && t && webUrl(t.url), h = here ? hostOf(t.url) : "";
    K.menu([{ label: "New tab", icon: "plus", hint: "Ctrl T", fn: () => tabs.blank(false) }, { label: "New private tab", icon: "mask", hint: "Ctrl Shift N", fn: () => tabs.blank(true) }, { label: "Open the last closed tab", icon: "undo", hint: "Ctrl Shift T", off: !tabs.shut.length, fn: () => tabs.again() }, "-",
      { label: "Another page beside this one", icon: "split", off: !(tabs.view === "pages" && tabs.panes.length < L.room), fn: () => tabs.split() }, { label: "Library beside the page", icon: "dock", on: dockShown(now().w, set.dock), off: !dockShown(now().w, true), fn: () => K.dock() }, "-",
      { label: "Find in page", icon: "find", hint: "Ctrl F", off: !here, fn: () => K.find() }, { label: "Print", icon: "print", hint: "Ctrl P", off: !here, fn: () => tabs.act("print") }, { label: h ? "Shield on " + h : "Shield", icon: "shield", on: here && K.shield.on && !K.shield.off(h), off: !here || !K.shield.on, fn: () => { K.shield.flip(h); tabs.act("reload"); } },
      { label: "Full screen", icon: "full", hint: "F11", fn: () => K.fullScreen() }], at);
  };
  const tabMenu = (id, at) => {
    const t = tabs.by(id); if (!t) return; const beside = tabs.panes.length > 1 && tabs.panes.includes(id);
    K.menu([{ label: "Reload", icon: "reload", off: !t.v, fn: () => t.v.webContents.reload() }, { label: "Copy of this tab", icon: "copy", off: !t.url, fn: () => tabs.open(t.url, { after: id, priv: t.priv, title: t.title, icon: t.icon }) },
      beside ? { label: "Stop showing it beside", icon: "split", fn: () => tabs.unsplit(id) } : { label: "Show beside the open page", icon: "split", off: tabs.panes.includes(id) || tabs.panes.length >= K.room() || !tabs.panes.length, fn: () => { tabs.view = "pages"; tabs.split(id); } },
      { label: t.v && t.v.webContents.isAudioMuted() ? "Sound on" : "Sound off", icon: "sound", off: !t.v, fn: () => { t.v.webContents.setAudioMuted(!t.v.webContents.isAudioMuted()); K.tell(); } }, "-",
      { label: "Close", icon: "x", hint: "Ctrl W", fn: () => tabs.close(id) }, { label: "Close the others", icon: "x", danger: true, off: tabs.all.length < 2, fn: () => tabs.all.filter(x => x.id !== id).forEach(x => tabs.close(x.id)) }], at);
  };
  K.pageMenu = (t, p) => {
    const w = t.v.webContents, r = L.pages.find(x => x.id === t.id) || { x: 0, y: 0 }, M = [], link = webUrl(p.linkURL) ? p.linkURL : "", pic = p.mediaType === "image" && /^https?:|^data:image/.test(p.srcURL) ? p.srcURL : "", q = p.selectionText.trim(), cut = q.length > 24 ? q.slice(0, 24) + "…" : q;
    if (link) M.push({ label: "Open in a new tab", icon: "plus", fn: () => tabs.open(link, { after: t.id, priv: t.priv, quiet: true }) }, { label: "Open beside this page", icon: "split", off: tabs.panes.length >= K.room(), fn: () => tabs.split(tabs.make(link, { after: t.id, priv: t.priv }).id) }, { label: "Open in a private tab", icon: "mask", fn: () => tabs.open(link, { after: t.id, priv: true }) },
      { label: "Save link to KlickDock", icon: "star", fn: () => { K.run((t.priv ? "KD.savePrivate(" : "KD.saveFromBrowser(") + JSON.stringify(link) + "," + JSON.stringify(p.linkText.trim().slice(0, 200)) + ")"); K.bar("note", "Saved to KlickDock"); } }, { label: "Copy link address", icon: "copy", fn: () => clipboard.writeText(link) }, "-");
    if (pic) M.push({ label: "Save picture", icon: "down", fn: () => w.downloadURL(pic) }, { label: "Copy picture", icon: "copy", fn: () => w.copyImageAt(p.x, p.y) }, "-");
    if (p.isEditable) { const f = p.editFlags; (p.dictionarySuggestions || []).slice(0, 4).forEach(s => M.push({ label: s, icon: "edit", fn: () => w.replaceMisspelling(s) })); if (p.misspelledWord) M.push("-"); M.push({ label: "Cut", icon: "cut", off: !f.canCut, fn: () => w.cut() }, { label: "Copy", icon: "copy", off: !f.canCopy, fn: () => w.copy() }, { label: "Paste", icon: "paste", off: !f.canPaste, fn: () => w.paste() }, { label: "Select all", icon: "all", fn: () => w.selectAll() }, "-"); }
    else if (q) M.push({ label: "Copy", icon: "copy", fn: () => w.copy() }, { label: "Search for “" + cut + "”", icon: "find", fn: () => tabs.open(set.engine.replace("%s", encodeURIComponent(q)), { after: t.id, priv: t.priv }) }, "-");
    if (!link && !pic && !q && !p.isEditable) { const h = w.navigationHistory; M.push({ label: "Back", icon: "back", off: !h.canGoBack(), fn: () => tabs.act("back") }, { label: "Forward", icon: "fwd", off: !h.canGoForward(), fn: () => tabs.act("forward") }, { label: "Reload", icon: "reload", fn: () => tabs.act("reload") }, "-", { label: "Save this page", icon: "star", fn: star }, { label: "Print", icon: "print", fn: () => tabs.act("print") }, "-"); }
    M.push({ label: "Inspect", icon: "code", fn: () => w.inspectElement(p.x, p.y) });
    tabs.active = t.id; K.menu(M, { x: r.x + p.x, y: r.y + p.y });
  };

  // ---- what the app's own small pages ask for ----
  const on = (what, f) => ipcMain.on("ui:" + what, (e, ...a) => { if (e.senderFrame && e.senderFrame.url.startsWith("klickdock://ui/")) f(...a); });
  on("hello", () => { K.paint(); K.tell(); K.place(); });
  on("home", () => tabs.view === "library" ? tabs.show() : K.showLibrary()); on("pick", id => tabs.pick(id)); on("close", id => tabs.close(id)); on("new", () => tabs.blank(false)); on("move", (id, to) => tabs.move(id, to));
  on("go", (t, id) => { K.menu(null); tabs.go(t, id); }); on("act", a => tabs.act(a)); on("split", () => tabs.split()); on("dock", () => K.dock()); on("star", star); on("menu", at => menu ? K.menu(null) : mainMenu(at)); on("tabmenu", tabMenu);
  on("grip", (g, x) => {   // dragging the line between two columns
    const w = now().w;
    if (g.kind === "dock") set.dockW = dockWidth(w, x);
    else {
      const a = L.pages.find(p => p.id === tabs.panes[g.at]), b = L.pages.find(p => p.id === tabs.panes[g.at + 1]); if (!a || !b) return;
      L.pages.forEach(p => { tabs.shares[tabs.panes.indexOf(p.id)] = p.w; });
      const both = a.w + b.w, left = Math.max(1, Math.min(both - 1, x - a.x)); tabs.shares[g.at] = left; tabs.shares[g.at + 1] = both - left;
    }
    K.place(); K.tell();
  }); on("gripdone", keep);
  on("suggest", (text, at, sel) => { const s = text ? tabs.suggest(text, K.library) : []; K.suggest(s, at, sel); K.bar("suggested", s.map(x => x.url)); }); on("nosuggest", () => { if (menu && menu.sug) K.menu(null); });
  on("find", (t, back, next) => { const w = tabs.cur && tabs.cur.v && tabs.cur.v.webContents; if (!w) return; if (t) w.findInPage(t, { forward: !back, findNext: !next }); else w.stopFindInPage("keepSelection"); });
  on("show", f => { if (K.saved.has(f)) shell.showItemInFolder(f); });
  on("choose", i => { const m = menu; K.menu(null); const it = m && m[i]; if (it && it !== "-" && !it.off) { if (it.fn) it.fn(); } else if (tabs.view === "pages" && tabs.cur && tabs.cur.v) tabs.cur.v.webContents.focus(); });
  on("continue", id => { const t = tabs.by(id); if (t) { t.bad = null; if (t.v) t.v.webContents.loadURL(t.url).catch(() => {}); K.place(); K.tell(); } });
  let told = ""; const tell0 = K.tell; K.tell = () => { tell0(); const u = tabs.cur ? tabs.cur.url : ""; if (u !== told) { told = u; setTimeout(starred, 200); } };

  // ---- the private areas ----
  K.lockNow = () => { K.lock.at = 0; K.run("window.__lock&&window.__lock()"); };
  K.unlock = () => {
    if (K.lock.at && K.lock.policy !== "always") return { ok: true };
    if (!store.vaultLoad()) return { cancelled: true };
    const id = "w" + Date.now() + Math.random();
    return new Promise(done => { K.lock.waits.set(id, ok => { if (ok) K.lock.at = Date.now(); done(ok ? { ok: true } : { cancelled: true }); }); K.run("window.KD&&KD.askPw(" + JSON.stringify(id) + ")"); });
  };
  let away = null;
  win.on("blur", () => { const p = K.lock.policy, m = p === "always" ? .5 : p === "away" ? 5 : p.startsWith("custom:") ? +p.slice(7) || 10 : 0; clearTimeout(away); if (m) away = setTimeout(K.lockNow, m * 6e4); });
  win.on("focus", () => { clearTimeout(away); K.run("window.__resumed&&window.__resumed()"); });
  ["lock-screen", "suspend"].forEach(e => powerMonitor.on(e, K.lockNow));

  // ---- the rest ----
  K.details = () => ["KlickDock " + app.getVersion(), os.type() + " " + os.release() + " " + process.arch, "Chromium " + process.versions.chrome, "Window " + win.getContentSize().join(" x "), "Screens " + screen.getAllDisplays().map(d => d.size.width + " x " + d.size.height + " at " + d.scaleFactor * 100 + "%, " + d.displayFrequency + " Hz").join(", "), "Key store " + (box.ready() ? "yes" : "no"), "Shield " + (K.shield.engine ? "ready" : "no lists yet")].join("\n");
  K.ready = () => { win.show(); tabs.changed(); };
  K.wipe = async () => {
    K.wiped = true; clearTimeout(K.ts); clearTimeout(tabs.vs); tabs.all.slice().forEach(t => tabs.drop(t)); K.unhang(K.lib); K.lib.webContents.close({ waitForBeforeUnload: false });
    await new Promise(r => setTimeout(r, 400));
    for (const s of [own, ses.web, ses.priv]) { await s.clearStorageData().catch(() => {}); await s.clearCache().catch(() => {}); }
    store.jobs = []; fs.rmSync(store.dir, { recursive: true, force: true }); ["box.key", "drive.txt", "desk.json", "tabs.json", "visited.json", "alarms.json"].forEach(n => fs.rmSync(path.join(root, n), { force: true }));
    app.relaunch(); app.exit(0);
  };
  makeBridge(K);
  Menu.setApplicationMenu(appMenu(K));
  win.on("resize", () => { K.menu(null); K.place(); K.tell(); }); win.on("enter-full-screen", K.tell); win.on("leave-full-screen", () => { tabs.full = 0; K.place(); K.tell(); });
  const shape = () => { if (!win.isFullScreen() && !K.wiped) { set.win = { ...(win.isMaximized() ? set.win : win.getNormalBounds()), max: win.isMaximized() }; keep(); } };
  let shaping = null; ["resize", "move", "maximize", "unmaximize"].forEach(e => win.on(e, () => { clearTimeout(shaping); shaping = setTimeout(shape, 500); }));
  win.on("close", () => { if (K.wiped) return; shape(); store.set("tabs", tabs.save()); store.set("visited", tabs.visited); });
  app.on("before-quit", () => { if (!K.wiped) store.drain(); });
  app.on("window-all-closed", () => { if (!K.wiped) store.drain(); app.quit(); });
  const given = args => { const u = args.slice(1).find(a => webUrl(a)); if (u) tabs.open(u); };
  app.on("second-instance", (e, args) => { if (win.isMinimized()) win.restore(); win.focus(); given(args); });
  app.on("open-url", (e, u) => { e.preventDefault(); if (webUrl(u)) tabs.open(u); });
  tabs.restore(store.get("tabs", null)); given(process.argv);
  setTimeout(() => { if (!win.isVisible()) win.show(); }, 6000);   // whatever goes wrong in the library, there is a window
  if (process.env.KD_TEST) global.KDT = K;
}
