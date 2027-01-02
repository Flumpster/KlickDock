"use strict";
document.documentElement.dataset.os = UI.os;
let S = { tabs: [], panes: [], grips: [], pages: [] }, typing = false, hints = [], at = -1, typed = "";
[["home", LOGO], ["new", ico("plus")], ["split", ico("split")], ["dock", ico("dock")], ["menu", DOTS], ["back", ico("back")], ["fwd", ico("fwd")], ["load", ico("reload")], ["star", ico("star")], ["shield", ico("shield")], ["fu", ico("up")], ["fd", ico("dn")], ["fx", ico("x")]].forEach(([id, h]) => { $(id).innerHTML = h; });
const url = $("url"), box = $("box");

// ---- the tabs ----
function icon(t){
  const i = el("span", "ti");
  if (t.busy) i.classList.add("spin");
  else if (/^https?:|^data:image\//.test(t.icon)) { const m = el("img"); m.alt = ""; m.onerror = () => { m.remove(); i.classList.remove("img"); i.textContent = letter(t); }; m.src = t.icon; i.classList.add("img"); i.append(m); }
  else i.textContent = letter(t);
  return i;
}
const letter = t => t.title.trim().charAt(0).toUpperCase() || "N";
function drawTabs(){
  const strip = $("strip"), old = new Map([...strip.children].map(e => [+e.dataset.id, e]));
  S.tabs.forEach((t, i) => {
    let e = old.get(t.id); old.delete(t.id);
    if (!e) { e = el("div", "tab"); e.dataset.id = t.id; e.setAttribute("role", "tab"); e.append(el("span", "ti"), el("span", "tn")); }
    const sig = JSON.stringify([t.title, t.icon, t.busy, t.loud, t.muted]);
    if (e._s !== sig) {
      e._s = sig; e.replaceChildren(icon(t), el("span", "tn")); e.children[1].textContent = t.title; e.title = t.title;
      if (t.loud || t.muted) { const l = el("button", "tl", ico(t.muted ? "mute" : "sound")); l.title = t.muted ? "Sound on" : "Sound off"; l.dataset.mute = 1; l.tabIndex = -1; e.append(l); }
      const x = el("button", "tx", ico("x")); x.title = "Close tab"; x.tabIndex = -1; e.append(x);
    }
    const on = S.view === "pages";
    e.className = "tab" + (t.priv ? " priv" : "") + (on && t.id === S.active ? " cur" : on && S.panes.includes(t.id) ? " side" : "") + (held && held.id === t.id && held.on ? " moving" : "");
    e.setAttribute("aria-selected", on && t.id === S.active);
    if (strip.children[i] !== e) strip.insertBefore(e, strip.children[i] || null);
  });
  old.forEach(e => e.remove());
}
let held = null;
$("strip").addEventListener("pointerdown", e => {
  const t = e.target.closest(".tab"); if (!t || e.button !== 0 || e.target.closest("button")) return;
  UI.send("pick", +t.dataset.id);
  held = { id: +t.dataset.id, e: t, x: e.clientX, off: e.clientX - t.getBoundingClientRect().left, on: false }; $("strip").setPointerCapture(e.pointerId);
});
$("strip").addEventListener("pointermove", e => {
  if (!held) return;
  if (!held.on) { if (Math.abs(e.clientX - held.x) < 6) return; held.on = true; held.e.classList.add("moving"); }
  const all = [...$("strip").children], i = all.indexOf(held.e), w = held.e.offsetWidth, left = held.e.offsetLeft; if (i < 0) { held = null; return; }
  let d = e.clientX - held.off - left;
  const to = d > w / 2 && i < all.length - 1 ? i + 1 : d < -w / 2 && i > 0 ? i - 1 : i;
  if (to !== i) { $("strip").insertBefore(held.e, to > i ? all[to].nextSibling : all[to]); d = e.clientX - held.off - held.e.offsetLeft; const a = S.tabs.splice(i, 1)[0]; S.tabs.splice(to, 0, a); held.to = to; }
  const lo = -held.e.offsetLeft + all[0].offsetLeft; held.e.style.transform = "translateX(" + Math.max(Math.min(lo, 0), Math.min(d, $("strip").offsetWidth)) + "px)";
});
const drop = () => { if (!held) return; held.e.style.transform = ""; held.e.classList.remove("moving"); if (held.to !== undefined) UI.send("move", held.id, held.to); held = null; };
["pointerup", "pointercancel"].forEach(n => $("strip").addEventListener(n, drop));
$("strip").addEventListener("click", e => { const t = e.target.closest(".tab"), b = e.target.closest("button"); if (!t || !b) return; if (b.dataset.mute) { UI.send("pick", +t.dataset.id); UI.send("act", "mute"); } else UI.send("close", +t.dataset.id); });
$("strip").addEventListener("auxclick", e => { const t = e.target.closest(".tab"); if (t && e.button === 1) UI.send("close", +t.dataset.id); });
$("strip").addEventListener("contextmenu", e => { const t = e.target.closest(".tab"); if (t) { e.preventDefault(); UI.send("tabmenu", +t.dataset.id, { x: e.clientX, y: 42 }); } });

// ---- the address row ----
const own = u => /^http:\/\/(localhost|127\.|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|[^./:]+[:/]|[^/]+\.(local|lan)[:/])/.test(u + "/");   // at home there is no certificate to have
const short = u => u.replace(/^https:\/\//, "").replace(/^(www\.)/, "").replace(/\/$/, "");
function draw(s){
  const was = S.cur && S.cur.id; S = s; const c = s.cur, R = document.documentElement.classList;
  R.toggle("lib", s.view !== "pages"); R.toggle("full", s.full);
  if (!held || !held.on) drawTabs();
  $("home").classList.toggle("on", s.view !== "pages"); $("home").title = s.view === "pages" ? "Library" : "Back to the browser";
  $("menu").hidden = s.view !== "pages";   // the library has a menu of its own right below
  $("split").hidden = s.view !== "pages"; $("split").disabled = !s.canSplit; $("split").classList.toggle("on", s.pages.length > 1);
  $("dock").hidden = s.view !== "pages"; $("dock").disabled = !s.canDock; $("dock").classList.toggle("on", s.docked);
  if (c) {
    const open = !!c.url && !c.url.startsWith("https:") && !own(c.url);
    $("back").disabled = !c.back; $("fwd").disabled = !c.fwd; $("load").innerHTML = ico(c.busy ? "x" : "reload"); $("load").title = c.busy ? "Stop" : "Reload";
    if (was !== c.id) { typing = false; closeFind(); }
    if (!typing) url.value = document.activeElement === url ? c.url : short(c.url);
    box.classList.toggle("priv", c.priv); $("lock").innerHTML = ico(c.priv ? "mask" : !c.url ? "find" : !open ? "globe" : "warn"); $("lock").className = open ? "warn" : ""; $("lock").title = open ? "This connection isn’t locked" : "";
    $("star").hidden = !c.url; $("shield").classList.toggle("on", c.shield); $("shield").title = c.shield ? c.blocked + " blocked on this page" : "Shield is off here"; $("shield").innerHTML = ico("shield") + (c.shield && c.blocked ? "<i>" + (c.blocked > 99 ? "99+" : c.blocked) + "</i>" : "");
  }
  const m = $("marks"); if (dragging) { s.grips.forEach((g, i) => { if (m.querySelectorAll(".gr")[i]) m.querySelectorAll(".gr")[i].style.left = g.x + "px"; }); }
  else { m.replaceChildren(...s.grips.map(g => { const e = el("div", "gr"); e.style.cssText = "left:" + g.x + "px;width:" + g.w + "px"; e._g = g; return e; })); }
  m.querySelectorAll(".mk").forEach(e => e.remove());
  if (s.pages.length > 1) s.pages.forEach(p => { const e = el("div", "mk" + (p.id === s.active ? " on" : "")); e.style.cssText = "left:" + p.x + "px;width:" + p.w + "px"; m.append(e); });
}
UI.on("state", draw);
let dragging = false;
$("marks").addEventListener("pointerdown", e => { const g = e.target.closest(".gr"); if (!g) return; dragging = g; g.classList.add("held"); $("marks").setPointerCapture(e.pointerId); dragging.off = e.clientX - g.offsetLeft; });
$("marks").addEventListener("pointermove", e => { if (dragging) UI.send("grip", dragging._g, Math.round(e.clientX - dragging.off)); });
["pointerup", "pointercancel"].forEach(n => $("marks").addEventListener(n, () => { if (!dragging) return; dragging.classList.remove("held"); dragging = false; UI.send("gripdone"); draw(S); }));

url.addEventListener("focus", () => { if (S.cur && !typing) url.value = S.cur.url; url.select(); fresh = true; });
let fresh = false;   // the press that brought the box to life would put the cursor in and lose the selection, unless some of it was marked by dragging
url.addEventListener("mouseup", () => { if (fresh && !typing && url.selectionStart === url.selectionEnd) url.select(); fresh = false; });
url.addEventListener("blur", () => { typing = false; if (S.cur) url.value = short(S.cur.url); hints = []; setTimeout(() => UI.send("nosuggest"), 120); });   // a moment, so a press on one still counts
const room = () => { const r = box.getBoundingClientRect(); return { x: Math.round(r.left), y: Math.round(r.bottom + 4), w: Math.round(r.width) }; };
url.addEventListener("input", () => { typing = true; typed = url.value; at = -1; UI.send("suggest", typed, room(), -1); });
UI.on("suggested", L => { hints = L; });
url.addEventListener("keydown", e => {
  if (e.key === "Enter") { const v = url.value; typing = false; if (v.trim()) { UI.send("go", v, S.cur && S.cur.id); url.blur(); } }
  else if (e.key === "Escape") { typing = false; url.value = S.cur ? S.cur.url : ""; url.select(); UI.send("nosuggest"); hints = []; }
  else if ((e.key === "ArrowDown" || e.key === "ArrowUp") && hints.length) { e.preventDefault(); at = (at + (e.key === "ArrowDown" ? 1 : -1) + hints.length + 2) % (hints.length + 1) - 0; if (at === hints.length) at = -1; url.value = at < 0 ? typed : hints[at]; UI.send("suggest", typed, room(), at); }
});
UI.on("focus", () => { url.focus(); url.select(); });
let noteT = 0;
UI.on("note", t => { $("said").textContent = t; $("said").classList.add("on"); clearTimeout(noteT); noteT = setTimeout(() => { $("said").classList.remove("on"); }, 2600); });
UI.on("saved", s => { $("star").classList.toggle("on", !!s); $("star").title = s ? "Edit this link" : "Save to your library"; });
UI.on("dostar", () => UI.send("star"));
["home", "new", "split", "dock", "star"].forEach(id => { $(id).onclick = () => UI.send(id); });
$("menu").onclick = e => { const r = $("menu").getBoundingClientRect(); UI.send("menu", { x: Math.round(r.right), y: 42, right: true }); };
$("back").onclick = () => UI.send("act", "back"); $("fwd").onclick = () => UI.send("act", "forward"); $("load").onclick = () => UI.send("act", S.cur && S.cur.busy ? "stop" : "reload");
$("shield").onclick = () => { const r = $("shield").getBoundingClientRect(); UI.send("menu", { x: Math.round(r.right), y: 86, right: true }); };

// ---- find in page ----
const ft = $("ft"); let found = "";
function closeFind(){ if ($("find").hidden) return; $("find").hidden = true; found = ""; UI.send("find", ""); }
const look = back => { UI.send("find", ft.value, back, ft.value === found); found = ft.value; if (!ft.value) $("fn").textContent = ""; };
UI.on("find", () => { $("find").hidden = false; ft.focus(); ft.select(); });
UI.on("found", (n, all) => { $("fn").textContent = all ? n + " of " + all : "None"; });
ft.addEventListener("input", () => look(false)); ft.addEventListener("keydown", e => { if (e.key === "Enter") look(e.shiftKey); else if (e.key === "Escape") closeFind(); });
$("fu").onclick = () => look(true); $("fd").onclick = () => look(false); $("fx").onclick = closeFind;

// ---- downloads ----
let gone = 0;
UI.on("download", d => {
  const g = $("got"); clearTimeout(gone); g.hidden = false; g.className = d.state === "failed" ? "bad" : ""; g.style.setProperty("--got", (d.state === "done" ? 100 : d.all ? Math.round(d.got / d.all * 100) : 0) + "%");
  g.textContent = d.state === "failed" ? "Couldn’t download " + d.name : d.name; g.title = d.state === "done" ? "Show in folder" : d.name; g.onclick = () => { if (d.state === "done") UI.send("show", d.file); };
  if (d.state !== "busy") gone = setTimeout(() => { g.hidden = true; }, 12000);
});
UI.send("hello");
