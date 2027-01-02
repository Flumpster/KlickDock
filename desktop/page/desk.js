"use strict";
// The library on a computer. Loaded after web/'s own scripts and sharing their scope, only by the desktop app (see scheme.js).
// On a wide window the room at the right is used: what is open, what was opened last, the reading list and, on very wide ones, the notes.
(() => {
  const R = document.documentElement, ONE = 1600, TWO = 2400, KEY = "kddesk";   // kept for this computer only, never synced
  R.classList.add("dkp");
  let on = true, tabs = [], soon = 0, last = {};
  try { on = JSON.parse(localStorage.getItem(KEY) || "{}").panels !== false; } catch (e) {}
  const col = (id, label) => { const a = document.createElement("aside"); a.id = id; a.className = "dkp-col"; a.setAttribute("aria-label", label); $("layout").append(a); return a; };
  const notes = col("dkpNotes", "Notes"), side = col("dkpView", "Overview");
  const btn = document.createElement("button"); btn.id = "dkpBtn"; btn.className = "icon-btn"; btn.innerHTML = svg('<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M15 5v14"/>'); $("themeBtn").before(btn);
  btn.onclick = () => { on = !on; try { localStorage.setItem(KEY, JSON.stringify({ panels: on })); } catch (e) {} fit(); };

  // how many panels there is room for
  function fit(){
    const n = innerWidth >= TWO ? 2 : innerWidth >= ONE ? 1 : 0;
    R.classList.toggle("dkp-fits", n > 0); R.classList.toggle("dkp-1", on && n === 1); R.classList.toggle("dkp-2", on && n === 2);
    btn.classList.toggle("on", on); btn.setAttribute("aria-pressed", on); btn.setAttribute("aria-label", on ? "Hide the side panel" : "Show the side panel"); btn.title = btn.getAttribute("aria-label");
    draw();
  }
  const head = (icon, name, go) => '<div class="dkp-h">' + icon + "<span>" + name + "</span>" + (go ? '<button type="button" data-go="' + go + '">See all</button>' : "") + "</div>";
  const ic = (src, big, mark) => '<span class="dkp-i">' + esc(mark) + (src ? '<img class="' + (big ? "" : "sm") + '" src="' + esc(src) + '" alt="" referrerpolicy="no-referrer">' : "") + "</span>";
  const mark = s => (String(s).trim().charAt(0) || "?").toUpperCase();
  const row = (data, i, title, sub, more, cls) => '<div class="dkp-r' + (cls || "") + '"><button type="button" class="dkp-go" ' + data + ">" + i + '<span class="dkp-t"><b>' + esc(title) + "</b><i>" + esc(sub) + "</i></span></button>" + (more || "") + "</div>";
  const linkRow = (l, sub) => row('data-l="' + esc(l.id) + '"', ic(l.ico || l.icon, !!l.ico, mark(l.title || domain(l.url))), l.title || domain(l.url), domain(l.url) + (sub ? " · " + sub : ""));
  // only drawn again when something in it changed, so nothing flickers and a menu stays by its row
  const put = (box, html) => {
    if (last[box.id] === html) return; last[box.id] = html;
    const at = box.scrollTop; box.innerHTML = html; box.scrollTop = at;
    box.querySelectorAll(".dkp-i img").forEach(i => { const ok = () => i.classList.add("ok"); if (i.complete && i.naturalWidth) ok(); else i.onload = ok; i.onerror = () => i.remove(); });
  };
  function draw(){
    soon = 0;
    const two = R.classList.contains("dkp-2"); if (!two && !R.classList.contains("dkp-1")) return;
    // nothing private is ever shown here, also while the private folder is open
    const L = db.links.filter(l => !isPrivLink(l)), N = db.notes.filter(n => !n.priv).sort((a, b) => (b.pin ? 1 : 0) - (a.pin ? 1 : 0) || (b.upd || 0) - (a.upd || 0));
    let h = "";
    if (tabs.length) h += head(IC.tabs, "Open tabs") + tabs.slice(0, 12).map(t => row('data-t="' + (+t.id) + '"', ic(t.icon, false, mark(t.title || domain(t.url) || "N")), t.title || domain(t.url) || "New tab", domain(t.url) || "Nothing opened yet", '<button type="button" class="dkp-x" data-c="' + (+t.id) + '" aria-label="Close tab">' + IC.x + "</button>", t.cur ? " on" : "")).join("") + (tabs.length > 12 ? '<p class="dkp-none">' + (tabs.length - 12) + " more</p>" : "");
    const recent = L.filter(l => l.opened).sort((a, b) => b.opened - a.opened).slice(0, 6);
    h += head(IC.clock, "Recently opened", recent.length && "recent") + (recent.map(l => linkRow(l, ago(l.opened))).join("") || '<p class="dkp-none">Links you open show up here.</p>');
    const later = L.filter(l => l.later && !l.read).sort((a, b) => (b.rl || b.added) - (a.rl || a.added)).slice(0, 6);
    if (later.length) h += head(IC.later, "Reading list", "later") + later.map(l => linkRow(l)).join("");
    if (!two && N.length) h += head(IC.edit, "Notes", "notes") + N.slice(0, 4).map(n => row('data-n="' + esc(n.id) + '"', '<span class="dkp-i">' + IC.edit + "</span>", ntName(n), n.rem ? ntWhen(n) : ntPlain(n.x).replace(/\s+/g, " ").trim().slice(0, 90) || "No text")).join("");
    put(side, h);
    R.classList.toggle("dkp-nn", two && view.t === "notes");   // the notes are in the middle already
    if (two) put(notes, head(IC.edit, "Notes", "notes") + (N.slice(0, 14).map(n => ntCard(n)).join("") || '<p class="dkp-none">Your notes show up here.</p>'));
  }
  const later = () => { if (!soon) soon = requestAnimationFrame(draw); };
  // the library has one place where it draws itself and one where it saves
  // The computer's own lock (Windows Hello, Touch ID) can't open the passwords yet, so it is never offered. The setting is this device's own, sync leaves it alone
  const noLock = () => { db.settings.vaultPhoneOff = true; }; noLock();
  const r0 = render, p0 = persist; window.render = function(){ const r = r0.apply(this, arguments); later(); return r; }; window.persist = function(){ noLock(); const r = p0.apply(this, arguments); later(); return r; };

  const click = e => {
    const b = e.target.closest("[data-go],[data-t],[data-c],[data-l],[data-n],.nte-c"); if (!b) return;
    const d = b.dataset;
    if (d.go) setView(d.go); else if (d.t) nat("showTab", +d.t); else if (d.c) nat("closeTab", +d.c);
    else if (d.l) { const l = byId(d.l); if (l) openLink(l); } else { const n = ntById(d.n || d.id); if (n) ntOpen(n); }
  };
  const menu = e => { e.preventDefault(); const b = e.target.closest("[data-l]"), l = b && byId(b.dataset.l); if (l) linkMenu(l, b); };
  [side, notes].forEach(c => { c.addEventListener("click", click); c.addEventListener("contextmenu", menu); });
  DESK.onTabs(L => { tabs = L; later(); });
  addEventListener("resize", fit);
  setInterval(() => { if (!document.hidden) later(); }, 60000);   // "5 min ago"

  // a release without a file for this kind of computer is nothing to offer here
  const FILE = { win32: /\.exe$/i, darwin: /\.dmg$/i }[DESK.os] || /\.(AppImage|deb)$/i;
  window.newestRel = async () => { const r = await fetchLatest(); return !r.none && isNewer(r.version, appVersion) && r.assets.some(a => FILE.test(a.name)) ? r : null; };
  fit();
})();
