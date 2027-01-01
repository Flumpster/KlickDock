"use strict";
// ---- start-up ----
function seedDemo(){
  const f = (name, parent) => ({ id: uid(), name, parent: parent || null });
  const dev = f("Dev"), read = f("Reading"), home = f("Home lab"), tools = f("Tools", dev.id);
  const t = Date.now(), day = 864e5;
  const L = (url, title, o) => Object.assign({ id: uid(), url, title, added: t - (o.age || 1) * day, tags: [], desc: "" }, o);
  db.folders = [dev, read, home, tools];
  db.links = [
    L("https://github.com/", "GitHub", { folder: dev.id, tags: ["code"], pin: true, age: 40, n: 31, opened: t - 2 * 36e5 }),
    L("https://developer.mozilla.org/", "MDN Web Docs", { folder: dev.id, tags: ["code", "reference"], pin: true, age: 38, n: 17, opened: t - day }),
    L("https://f-droid.org/", "F-Droid, free and open source Android apps", { folder: tools.id, tags: ["android", "apps"], pin: true, age: 30, n: 8 }),
    L("https://www.wikipedia.org/", "Wikipedia", { folder: read.id, tags: ["reference"], pin: true, age: 28, n: 12, opened: t - 3 * day }),
    L("https://news.ycombinator.com/", "Hacker News", { folder: read.id, tags: ["news"], age: 20, n: 44, opened: t - 4 * 36e5 }),
    L("https://developer.android.com/", "Android Developers", { folder: dev.id, tags: ["android", "code"], age: 18, later: true, note: "Look at the WebView docs before the next release.", st: { ok: true, c: 200, t: t - day, to: "", e: "" } }),
    L("https://www.openstreetmap.org/", "OpenStreetMap", { folder: read.id, tags: ["maps"], age: 15, st: { ok: true, c: 200, t: t - day, to: "https://www.openstreetmap.org/#map=6/54.0/-2.0", e: "" } }),
    L("http://192.168.0.1:8080/", "Router admin", { folder: home.id, tags: ["network"], age: 12, openIn: "external", note: "Admin login is on the back of the router." }),
    L("https://www.debian.org/", "Debian, the universal operating system", { folder: tools.id, tags: ["linux"], age: 9, later: true, read: true }),
    L("https://old-blog.example.net/post/12", "A tutorial that has vanished", { tags: ["tutorial"], age: 6, st: { ok: false, c: 404, t: t - 3600e3, to: "", e: "Answered 404" } }),
    L("https://archlinux.org/", "Arch Linux", { folder: tools.id, tags: ["linux"], age: 4, later: true }),
    L("https://www.rust-lang.org/", "Rust Programming Language", { folder: dev.id, tags: ["code"], age: 2, later: true }),
    L("https://caniuse.com/", "Can I use", { folder: dev.id, tags: ["web", "reference"], age: 1 })
  ];
  db.links = db.links.map(fixLink);
}
// Back (and Escape) undoes one thing at a time: whatever is on top goes first, then the mode, then the search, then the section.
function onBack(){
  if (closePops()) return true;
  if (overIs && !modals.length) { overLook(); return true; }   // the library behind a web page is left as it is
  if (modals.length) { closeTopModal(); return true; }
  const ved = document.querySelector(".vedit"); if (ved) {
    ved.querySelector("#edX").click();   // the cross itself asks when there is something to lose
    return true;
  }
  const vb = view.t === "vault" && document.querySelector("#content [data-v=back]"); if (vb) { vb.click(); return true; }
  if (folderReordering) {
    const seen = $("side").getBoundingClientRect().right >= 8;   // with the drawer shut there is nothing on screen to leave
    toggleFolderReorder();
    if (seen) return true;
  }
  if (document.body.classList.contains("drawer")) { closeDrawer(); return true; }
  if (selecting) { clearSel(); render(); return true; }
  if (reordering) { toggleReorder(); return true; }
  if (query) { endSearch(); return true; }
  // the generator is a tab of the password pages without a back button of its own, so Back returns to My vault
  if (view.t === "vault" && VAULT.open && VAULT.page === "gen" && !VAULT.genOnly) { VAULT.page = "home"; vaultDraw(); return true; }
  if (view.t !== "all") { setView("all"); return true; }
  return false;
}
// the small bubbles: a note, hidden tags or badges, "Also in"
function closePops(){
  const open = document.querySelectorAll(".notepop, .tagpop, .flagpop, .fxpop");
  open.forEach(p => p.remove());
  notePopCard = tagPopCard = null; vChipPop = false;
  return open.length > 0;
}
window.__onBack = onBack;
let tabsN = 0;
window.__tabs = n => {
  tabsN = n;
  const b = $("tabsBtn"), t = n > 99 ? "99+" : n;
  b.hidden = !SHOW_NAT; b.innerHTML = IC.tabs + '<span>' + t + '</span>';
};
// ---- a tap on the tabs button opens the browser, a hold opens a menu with every open tab ----
function bindTabsBtn(){ tapOrHold($("tabsBtn"), () => nat("showBrowser"), openTabMenu); }
function tapOrHold(b, tap, hold){
  let t = 0, x = 0, y = 0, held = false;
  const stop = () => { clearTimeout(t); t = 0; };
  b.addEventListener("pointerdown", e => {
    held = false; x = e.clientX; y = e.clientY; stop();
    if (e.button === 0) t = setTimeout(() => { held = true; hold(); try { navigator.vibrate && navigator.vibrate(12); } catch (err) {} }, 340);
  });
  b.addEventListener("pointermove", e => { if (t && Math.hypot(e.clientX - x, e.clientY - y) > 10) stop(); });
  ["pointerup", "pointercancel", "pointerleave"].forEach(n => b.addEventListener(n, stop));
  b.addEventListener("contextmenu", e => { e.preventDefault(); stop(); if (!held) { held = true; hold(); } });
  b.onclick = () => { if (held) { held = false; return; } tap(); };
}
// the browser answers with its open tabs through __tabList. Private tabs are never in the list
function openTabMenu(){ nat("tabMenu"); }
window.__tabList = list => {
  if (modals.length) return;
  const n = list.length;
  const m = menuSheet("Tabs", [
    { icon: IC.plus, label: "New tab", fn: () => nat("newTab", false) },
    { icon: IC.lock, label: "New private tab", fn: () => nat("newTab", true) },
    n ? { icon: IC.x, label: "Close all tabs", danger: true, fn: () => { nat("calmTabs", true); confirmBox("Close all tabs?", n === 1 ? "1 tab will be closed." : n + " tabs will be closed.", "Close all", true).then(ok => { if (ok) setTimeout(() => nat("closeAllTabs"), 230); else nat("calmTabs", false); }); } } : null,
    n ? "-" : null
  ], "", $("tabsBtn"));
  if (!n) return;
  const box = document.createElement("div"); box.className = "tm-list";
  list.forEach(tab => {
    const saved = tab.url ? findByUrl(tab.url) : null;
    // the same icon the tab itself shows: a chosen one, else what the browser has, else the saved link's.
    // A letter stands for a site, so a new tab gets the window picture instead
    const src = (saved && saved.ico) || tab.icon || (saved && saved.icon) || "";
    const name = tab.title || (saved && saved.title) || (tab.url ? domain(tab.url) : "New tab");
    const row = document.createElement("div"); row.className = "tm-row" + (tab.cur ? " on" : "");
    row.innerHTML = '<button class="mi tm-go"><span class="tm-ic">' + (src ? '<img src="' + esc(src) + '" alt="">' : /^https?:/i.test(tab.url || "") ? esc(name.charAt(0).toUpperCase()) : IC.tabs) + '</span><span class="tm-nm">' + esc(name) + '</span></button><button class="tm-x" aria-label="Close tab">' + IC.x + '</button>';
    row.querySelector(".tm-go").onclick = () => { m.close(); nat("showTab", tab.id); };
    row.querySelector(".tm-x").onclick = () => { nat("closeTab", tab.id); row.remove(); if (!box.children.length) m.close(); };
    box.appendChild(row);
  });
  m.body.querySelector(".menu-list").appendChild(box);
  const cur = box.querySelector(".tm-row.on"); if (cur) box.scrollTop = cur.offsetTop - box.clientHeight / 2 + cur.offsetHeight / 2;
};
window.__resumed = () => { setTimeout(checkClipboard, 250); syncSoon(1500); };
window.__note = () => ntFromAlarm();
window.__shared = () => {
  let s = null;
  try { if (NATIVE && typeof Android.pendingShare === "function") s = JSON.parse(String(Android.pendingShare() || "null")); } catch (e) {}
  if (s && !s.url && s.text) { ntNew({ t: s.title || "", x: ntFromText(s.text) }, true); return; }   // words without a link become a note
  if (!s || !s.url) return;
  const u = cleanUrl(pullUrl(" " + s.url + " .")); if (!u) { toast("That isn’t a web address"); return; }
  const ex = findByUrl(u);
  if (ex) { toast("Already in your library"); openEditor(ex); return; }
  const lf = db.settings.lastFolder && folderById(db.settings.lastFolder) ? db.settings.lastFolder : null;
  openEditor(null, { url: u, title: s.title || "", folder: lf });
};
// KlickDock's own browser tells the page when a link was opened from the library, so it can count it.
window.addEventListener("keydown", e => {
  if (e.key === "Escape") { if (!onBack()) $("q").blur(); }
  else if (e.key === "/" && !/INPUT|TEXTAREA|SELECT/.test(document.activeElement.tagName) && !modals.length) { e.preventDefault(); $("q").focus(); }
});

// With no launch animation to cover it, the cards would be seen being drawn one picture at a time. They are held back until the pictures on
// the first screen are ready (0.9s at most) and then fade in together. The bars and the side menu show at once.
function softStart(){
  const root = document.documentElement, end = now() + 900;
  root.classList.add("kq-wait");
  // a picture that takes longer than that fades in on its own card instead of popping up
  const late = () => document.querySelectorAll("#content img").forEach(i => {
    if (i.complete) return;
    i.classList.add("kq-late");
    const done = () => { i.classList.remove("kq-late"); i.classList.add("kq-lit"); setTimeout(() => i.classList.remove("kq-lit"), 400); };
    i.addEventListener("load", () => i.decode().then(done, done), { once: true });
    i.addEventListener("error", done, { once: true });
  });
  const show = () => { if (!root.classList.contains("kq-wait")) return; late(); root.classList.replace("kq-wait", "kq-in"); setTimeout(() => root.classList.remove("kq-in"), 260); };
  setTimeout(show, 900);
  requestAnimationFrame(async () => {
    for (let calm = 0; calm < 2 && now() < end; ) {   // looked at twice, as the list can be drawn again just after the start
      const waiting = [...document.querySelectorAll("#content img")].filter(i => { const r = i.getBoundingClientRect(); return r.width && r.top < innerHeight && r.bottom > 0 && !i.dataset.kq; });
      waiting.forEach(i => { i.dataset.kq = 1; });
      calm = waiting.length ? 0 : calm + 1;
      await Promise.all(waiting.map(async i => { if (!i.complete) await new Promise(r => { i.addEventListener("load", r, { once: true }); i.addEventListener("error", r, { once: true }); }); await i.decode().catch(() => {}); }));
      await sleep(40);
    }
    show();
  });
}
function boot(){
  loadDb();
  dbLoaded = true;
  lockPrivStore();
  sySeed();
  if (window.__DEMO && !db.links.length) { seedDemo(); ntDemo(); }
  $("brand").innerHTML = LOGO + '<span>Klick<b>Dock</b></span>';
  $("menuBtn").innerHTML = IC.menu;
  $("searchIc").innerHTML = IC.search;
  $("qClear").innerHTML = IC.x;
  $("toolsBtn").innerHTML = IC.dots;
  bindTabsBtn();
  tapOrHold($("syncBtn"), syTopTap, syTopHold);
  $("laterBtn").onclick = () => { if (!folderReordering) setView("later"); };
  syTop();
  window.__tabs(tabsN);
  ntFab();
  applyTheme(); pushEngine(); pushHues(); nat("setLock", lockSpec()); nat("setPhoneUnlock", !db.settings.vaultPhoneOff);
  bindList();
  checkSafety();
  // the very first start has the welcome slides, so it plays the launch sound on its own without the animation
  if (!window.__DEMO) { if (window.__quick) { } else if (db.settings.introDone || db.links.length) { if (splashWanted()) showSplash(); } else if (splashWanted() && db.settings.splashSound !== false) splashLoadSound().then(s => { if (s) splashPlay(s); }); maybeIntro(); }
  document.documentElement.classList.remove("pre");   // a first run goes straight to the welcome slides, with no flash of the empty library
  if (db.links.length && !window.__DEMO && (window.__quick || !splashWanted())) softStart();
  render();
  setTimeout(warmPictures, 600); setTimeout(badAgain, 6000);
  syncStart(); picTidySoon(20000);
  getAppVersion().then(v => { appVersion = v; setTimeout(atStart, 1000); });
  setTimeout(() => { window.__shared(); window.__note(); checkClipboard(); }, 400);
  nat("pageReady"); ntAlarms();
}
boot();
