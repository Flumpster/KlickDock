"use strict";
// ---- the library: sidebar, link list, selecting and opening ----
let view = { t: "all", id: "" };
let query = "";
let shown = 120;
const sel = new Set();
let selecting = false, selManual = false;

const VIEW_NAMES = { all: "All links", pinned: "Pinned", later: "Reading list", recent: "Recently opened", dead: "Dead links", moved: "Address changed", trash: "Trash", inbox: "No folder", notes: "Notes" };
const SORTS = { best: "Best match", new: "Newest first", old: "Oldest first", az: "A to Z", most: "Most opened", recent: "Last opened", mine: "My order" };
let reordering = false, folderReordering = false;
const SIDE_TAGS = 40;   // the rest are in the Tags window
const GRIP = '<svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><circle cx="9" cy="6" r="1.8"/><circle cx="15" cy="6" r="1.8"/><circle cx="9" cy="12" r="1.8"/><circle cx="15" cy="12" r="1.8"/><circle cx="9" cy="18" r="1.8"/><circle cx="15" cy="18" r="1.8"/></svg>';
const byName = new Intl.Collator(undefined, { sensitivity: "base", numeric: true });   // one sorter for the lot, far quicker than asking each time
const sortFns = {
  new: (a, b) => b.added - a.added,
  old: (a, b) => a.added - b.added,
  az: (a, b) => byName.compare(a.title || domain(a.url), b.title || domain(b.url)),
  most: (a, b) => (b.n - a.n) || (b.added - a.added),
  recent: (a, b) => (b.opened - a.opened) || (b.added - a.added),
  mine: () => 0,
  best: () => 0   // worked out while searching
};
// an address on your own network only answers while you are on it, so no answer there says nothing about the link
const isDead = l => !!(l.st && !l.st.ok && !homeOnly(l.url));
// it failed, but for a reason that is often over by tomorrow, so it isn't called dead yet
const isShaky = l => !!(l.st && l.st.ok && l.st.e && !homeOnly(l.url));
function homeOnly(url){
  try {
    const h = new URL(url).hostname.toLowerCase();
    return h === "localhost" || h === "[::1]" || !h.includes(".") && !h.includes(":") || /\.(local|lan|home|internal|home\.arpa)$/.test(h) || /^\[f[cde]/.test(h) ||
      /^(127|10|192\.168|169\.254|172\.(1[6-9]|2\d|3[01])|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7]))(\.\d+)+$/.test(h);
  } catch (e) { return false; }
}
const doors = new Map();
// only when the site itself says the move is for good (p). A temporary detour is not a new address
const isMoved = l => {
  if (!(l.st && l.st.ok && l.st.to && l.st.p)) return false;
  const k = l.url + "\n" + l.st.to;
  let same = doors.get(k);
  if (same === undefined) { if (doors.size > 5000) doors.clear(); doors.set(k, same = sameDoor(l.url, l.st.to)); }
  return !same;
};
// A sign-in, consent or error page is somewhere you get sent on the way, not a new address.
const DETOUR = /(^|[\/._?=&-])(log-?in|sign-?in|sign-?up|auth|oauth|authorize|consent|captcha|challenge|error|404|not-?found|unavailable|expired)([\/._?=&-]|$)/i;
// Some redirects are just how a site works and the saved address is still the one to keep: a phone version or plain view of the same file,
// a country or language added, a short youtu.be link, a download, a "latest" link that is meant to send you on, or a bounce to the front page.
function sameDoor(from, to){
  try {
    const a = new URL(from), b = new URL(to);
    if (/(^|\/)(latest|current)(\/|$)/i.test(a.pathname)) return true;
    const host = u => u.hostname.toLowerCase().replace(/^((www|m|mobile|amp)\.)+/, "");
    const path = u => u.pathname.replace(/\/+$/, "").replace(/\/index\.(html?|php)$/i, "").replace(/^\/(intl\/)?(en|[a-z]{2}[-_][a-z]{2})(?=\/|$)/i, "")
      .replace(/\/(mobile|u\/\d+)(?=\/|$)/gi, "").replace(/\/(htmlview|edit|view)$/i, "").replace(/\/home$/i, "");
    const signInSite = u => /^(log-?in|sign-?in|auth|accounts?|id|sso)\./i.test(u.hostname);
    if (signInSite(b) && !signInSite(a) || DETOUR.test(b.pathname) && !DETOUR.test(a.pathname)) return true;
    if (a.search && path(b) === path(a) + "/about") return true;   // what a signed out visitor is shown instead
    if (/\.(exe|msi|zip|7z|apk|dmg|pkg|iso|deb|appimage)$/i.test(b.pathname) && !/\.\w{2,8}$/.test(a.pathname)) return true;
    if (host(a) === "youtu.be" && host(b) === "youtube.com") return true;
    // a page of its own that now lands on the front page has not moved there
    if (path(b) === "" && (path(a) !== "" || a.search) && !/[?&](p|id|page)=/i.test(b.search)) return true;
    if (host(a) !== host(b)) return false;
    return path(a) === path(b) || b.search.startsWith("?p=" + a.pathname);
  } catch (e) { return false; }
}

function inView(l){
  if (isPrivLink(l) && !(view.t === "folder" && view.id === PRIV)) return false;
  switch (view.t) {
    case "notes": return false;
    case "pinned": return l.pin;
    case "later": return l.later && (!!query || !!l.read === (view.id === "read"));   // unread and read are two lists, a search looks in both
    case "recent": return l.opened > 0;
    case "dead": return isDead(l);
    case "moved": return isMoved(l);
    case "inbox": return !l.folder;
    case "folder": return inFolders(l, view.set);
    case "tag": return hasTag(l, view.id);
    default: return true;
  }
}
// ---- search ----
// While searching: true looks only in the section you are in, false everywhere. Null is where a search starts: everywhere, but the Private folder and Trash search themselves.
let searchHere = null;
const inPriv = () => view.t === "folder" && view.id === PRIV;
const hereOnly = () => view.t !== "all" && (searchHere === null ? view.t === "trash" || view.t === "notes" || inPriv() : searchHere);
// like fold, and the quote marks and joined letters keyboards and pages write in different ways are made the same too
const SEEK = { "\u2018": "'", "\u2019": "'", "\u00b4": "'", "\u02bc": "'", "\u201c": '"', "\u201d": '"', "\u201e": '"', "\u2010": "-", "\u2011": "-", "\u2013": "-", "\u2014": "-", "\u00df": "ss", "\u00f8": "o", "\u00e6": "ae", "\u0153": "oe", "\u0142": "l", "\u0111": "d", "\u0131": "i" };
const seek = s => { s = fold(s); return /[^\x00-\x7f]/.test(s) ? s.replace(/[\u2018\u2019\u00b4\u02bc\u201c-\u201e\u2010\u2011\u2013\u2014\u00df\u00f8\u00e6\u0153\u0142\u0111\u0131]/g, c => SEEK[c] || c) : s; };
// an address the way people type it: no http, no www, and %20 and the like written out
function plainUrl(u){ u = String(u).replace(/^https?:\/\//i, "").replace(/^www\./i, ""); try { u = decodeURIComponent(u); } catch (e) {} return seek(u); }
// "two words" in quotes stay together, #word looks at tags only, and a whole address is looked for as one
function searchTerms(text){
  const q = seek(text).trim();
  if (/^https?:\/\/\S+$/.test(q)) { const t = plainUrl(text.trim()).replace(/\/$/, ""); return t ? [{ t, key: normKey(text.trim()) }] : []; }
  return [...q.matchAll(/"([^"]+)"?|(\S+)/g)].map(m => {
    if (m[1]) return { t: m[1].trim() };
    let t = m[2];
    if (/^#./.test(t)) return { t: t.slice(1), tag: true };
    if (/^www\../.test(t)) t = t.slice(4);
    return { t: /\.\S*\/$/.test(t) ? t.slice(0, -1) : t };
  }).filter(x => x.t);
}
// what a link is searched by, kept until the link changes, so each letter typed only has to look
const seekWas = new WeakMap();
function seekText(l, paths){
  const f = fids(l).map(i => paths.get(i) || "").join("\n"), raw = [l.title, l.url, l.desc, noteTxt(l), l.tags.join("\n"), f].join("\u0001"), had = seekWas.get(l);
  if (had && had.raw === raw) return had;
  const url = plainUrl(l.url), at = url.search(/[\/?#]/);
  const x = { raw, title: seek(l.title || domain(l.url)), url, host: at < 0 ? url : url.slice(0, at), tags: l.tags.map(seek), folders: seek(f), note: seek(noteTxt(l)), desc: seek(l.desc) };
  seekWas.set(l, x);
  return x;
}
// where a word starts in a text: 2 at the start of a word, 1 inside one, 0 not there
function wordAt(text, t){
  let i = text.indexOf(t); if (i < 0) return 0;
  for (; i >= 0; i = text.indexOf(t, i + 1)) if (!i || !/[\p{L}\p{N}]/u.test(text[i - 1])) return 2;
  return 1;
}
// How well a link fits: every word has to be somewhere, and a name counts for more than a note. 0 is no match. unseen gets the words that are only in the note, the description or the address.
function fits(l, terms, paths, unseen){
  const x = seekText(l, paths);
  let sum = 0;
  for (const { t, tag, key } of terms) {
    if (key) { if (normKey(l.url) === key) { sum += 200; continue; } if (!x.url.includes(t)) return 0; sum += 40; continue; }
    const tg = x.tags.reduce((n, g) => Math.max(n, g === t ? 36 : g.startsWith(t) ? 28 : !tag && g.includes(t) ? 16 : 0), 0);
    if (tag) { if (!tg) return 0; sum += tg; continue; }
    const w = wordAt(x.title, t), h = wordAt(x.host, t), f = wordAt(x.folders, t);
    const n = Math.max(x.title === t ? 100 : x.title.startsWith(t) ? 60 : w === 2 ? 44 : w ? 24 : 0, h === 2 ? 34 : h ? 18 : 0, tg, f === 2 ? 20 : f ? 12 : 0);
    if (n) { sum += n; continue; }
    const p = wordAt(x.url, t), o = Math.max(wordAt(x.note, t), wordAt(x.desc, t));
    if (!p && !o) return 0;
    if (unseen) unseen.push(t);
    sum += p ? 6 + p : 2 + o;
  }
  if (terms.length > 1 && x.title.includes(terms.map(z => z.t).join(" "))) sum += 40;
  return sum;
}
const folderPaths = () => new Map(db.folders.map(f => [f.id, folderPath(f.id)]));   // worked out once, not once per link
// each section and folder has its own order, like its own layout. The one everything used to share is still the start for any not yet picked
const sortSection = () => query ? "search" : view.t === "folder" || view.t === "tag" ? view.t + ":" + view.id : view.t;
function sortNow(){ const k = sortSection(), v = (db.settings.sorts || {})[k]; return SORTS[v] ? v : k === "search" ? "best" : k === "recent" ? db.settings.recentSort || "recent" : db.settings.sort; }
function setSort(v){ db.settings.sorts = { ...(db.settings.sorts || {}), [sortSection()]: v }; }
const sortChoices = () => Object.keys(SORTS).filter(k => k === "best" ? query : k !== "mine" || !query && view.t !== "recent");
let found = { all: 0, here: 0 };   // how many the last search found, for the two buttons above the results
function visibleLinks(anyOrder){
  const terms = searchTerms(query);
  if (view.t === "folder") view.set = folderIds(view.id);
  const by = anyOrder === true ? sortFns.mine : sortFns[sortNow()] || sortFns.new;
  // on the reading list the newest is the one put there last, however long ago it was saved
  const at = l => l.rl || l.added;
  if (!terms.length) return db.links.filter(inView).sort(view.t === "later" && by === sortFns.new ? (a, b) => at(b) - at(a) : view.t === "later" && by === sortFns.old ? (a, b) => at(a) - at(b) : by);
  const paths = folderPaths(), score = new Map(), trash = view.t === "trash", priv = inPriv(), only = hereOnly();
  // the Private folder's links are only ever found from inside it
  const all = db.links.filter(l => { if (isPrivLink(l) && !priv) return false; const n = fits(l, terms, paths); if (n) score.set(l, n); return n; });
  const here = view.t === "all" ? all : trash ? [] : all.filter(inView);
  found = { all: all.length + (priv ? 0 : ntFind(false).length), here: trash ? trashFound().length : view.t === "notes" ? ntFind(true).length : here.length };
  return (only ? here : all).sort(by === sortFns.best ? (a, b) => score.get(b) - score.get(a) || b.n - a.n || b.added - a.added : by);
}
function trashFound(){
  const T = (db.trash || []).slice().sort((a, b) => b.at - a.at), terms = searchTerms(query);
  if (!terms.length) return T;
  const paths = folderPaths();
  return T.filter(x => fits(x.l, terms, paths));
}
// the searched words marked in a text, which comes back ready for the page
let lit = [];
function mark(text, only){
  text = String(text || "");
  const words = only || lit; if (!words.length || !text) return esc(text);
  let s = ""; const at = [];
  let i = 0; for (const c of text) { const k = seek(c); for (let n = 0; n < k.length; n++) at.push(i); s += k; i += c.length; }
  at.push(text.length);
  const on = new Uint8Array(text.length); let any = false;
  words.forEach(t => { for (let p = s.indexOf(t); p >= 0; p = s.indexOf(t, p + t.length)) { let z = p + t.length; while (z < s.length && at[z] === at[z - 1]) z++; on.fill(1, at[p], at[z]); any = true; } });
  if (!any) return esc(text);
  let h = "";
  for (let a = 0, b; a < text.length; a = b) { for (b = a + 1; b < text.length && on[b] === on[a]; b++); const e = esc(text.slice(a, b)); h += on[a] ? '<mark class="sq-m">' + e + '</mark>' : e; }
  return h;
}
// Found by something the card doesn't show: a line says what, with the words around it.
let whyPaths = null;
function whyHtml(l){
  if (!lit.length) return "";
  const un = [], x = seekText(l, whyPaths); fits(l, searchTerms(query), whyPaths, un);
  if (!un.length) return "";
  const t = un[0], [name, text] = x.note.includes(t) ? ["Note", noteTxt(l)] : x.desc.includes(t) ? ["About", l.desc] : ["Address", l.url.replace(/^https?:\/\/(www\.)?/i, "")];
  const flat = (() => { try { return name === "Address" ? decodeURIComponent(text) : text; } catch (e) { return text; } })().replace(/\s+/g, " "), p = Math.max(0, seek(flat).indexOf(t));
  let from = p > 24 ? p - 16 : 0; if (from) { const sp = flat.indexOf(" ", from); if (sp >= 0 && sp < p) from = sp + 1; }
  return '<div class="sq-why"><b>' + name + '</b> ' + (from ? "…" : "") + mark(flat.slice(from, from + 160)) + '</div>';
}
// Above the results: where to look, with how many are in each, then folders and tags with a name that fits.
function searchBar(){
  const terms = searchTerms(query), only = hereOnly(); let h = "";
  const pick = (v, ic, nm, n) => '<button type="button" class="tagpill sq-in' + (only === v ? " on" : "") + '" data-act="' + (v ? "searchHere" : "searchAll") + '" aria-pressed="' + (only === v) + '">' + ic + '<span>' + esc(nm) + '</span><i>' + n + '</i></button>';
  if (view.t !== "all" && (found.all || found.here)) h += pick(false, IC.layers, "Everywhere", found.all) + pick(true, view.t === "folder" ? inPriv() ? IC.lock : IC.folder : view.t === "tag" ? IC.tag : view.t === "trash" ? IC.trash : view.t === "notes" ? IC.note : IC.link, view.t === "folder" ? folderName(view.id) : view.t === "tag" ? view.id : VIEW_NAMES[view.t], found.here);
  const go = (t, id, ic, nm, n) => '<button type="button" class="tagpill sq-go" data-go="' + t + '" data-id="' + esc(id) + '">' + ic + '<span>' + esc(nm) + '</span><i>' + n + '</i></button>';
  if (terms.length && !terms[0].key && !only) {
    const fit = s => { s = seek(s); return terms.every(x => s.includes(x.t)); }, start = s => +seek(s).startsWith(terms[0].t);
    if (!terms.some(x => x.tag)) db.folders.filter(f => f.id !== PRIV && !(view.t === "folder" && view.id === f.id) && fit(f.name)).sort((a, b) => start(b.name) - start(a.name) || byName.compare(a.name, b.name)).slice(0, 6)
      .forEach(f => { const set = folderIds(f.id); h += go("folder", f.id, IC.folder, f.name, db.links.filter(l => !isPrivLink(l) && inFolders(l, set)).length); });
    allTags().filter(t => !(view.t === "tag" && view.id.toLowerCase() === t.name.toLowerCase()) && fit(t.name)).sort((a, b) => start(b.name) - start(a.name)).slice(0, 6).forEach(t => { h += go("tag", t.name, IC.tag, t.name, t.n); });
  }
  return h ? '<div class="sq-bar">' + h + '</div>' : "";
}
// Where the list was when a search began, to go back to when it ends.
let searchFrom = null;
function searchBegins(){ searchFrom = { shown, key: view.t + ":" + view.id, spot: $("content").scrollTop > 0 ? screenSpot() : [], top: $("content").scrollTop, tall: $("content").scrollTop > 0 ? heights() : null, mode: layoutMode() }; searchHere = null; }
const toTop = () => $("content").scrollTo({ top: 0, behavior: "instant" });
function endSearch(){
  const f = searchFrom, same = f && f.key === view.t + ":" + view.id; query = ""; searchHere = null; searchFrom = null;
  toTop();
  shown = same ? f.shown : 120;
  tallFrom = same && f.mode === layoutMode() ? f.tall : null;
  render();
  tallFrom = null;
  if (!same || !f.top) return;
  drawRest();
  $("content").scrollTo({ top: f.top, behavior: "instant" });
  // and again for a few frames, as the cards on screen get their real height
  const again = n => { backToSpot(f.spot); if (n) requestAnimationFrame(() => { if (!query) again(n - 1); }); };
  again(4);
}
function viewTitle(){
  if (query) return "Search";
  if (view.t === "folder") return folderName(view.id) || "Folder";
  if (view.t === "tag") return "#" + view.id;
  return VIEW_NAMES[view.t] || "All links";
}
// cards, list or launcher is remembered for each section and each folder. Recently opened starts as a list.
function layoutKey(){ return view.t === "vault" ? "vault:" + (VAULT.page === "codes" ? "codes" : query ? "search" : VAULT.tab) : query ? "search" : view.t === "folder" || view.t === "tag" ? view.t + ":" + view.id : view.t; }
// "vault" alone is the one choice all password lists used to share, still the start for any not yet picked
function layoutMode(){ const k = layoutKey(), v = db.settings.views || {}; return v[k] || (k.startsWith("vault:") && v.vault) || (k === "recent" ? "list" : db.settings.view); }
function setLayout(mode){ if (mode !== layoutMode()) kzForget(layoutKey()); db.settings.views = { ...(db.settings.views || {}), [layoutKey()]: mode }; }
let atTop = false;   // the list about to be drawn starts at its top, wherever the one before it was
function setView(t, id){
  if (overIs) { overOff(); nat("hideBrowser"); }   // another page of the library was asked for, so that is where it goes
  const came = view.t, moved = t !== came || (id || "") !== view.id || !!query;
  query = ""; searchHere = searchFrom = null;
  view = { t, id: id || "" };
  shown = 120; clearSel(); reordering = false; VAULT.forPriv = false;
  closeDrawer();
  atTop = moved; render(); atTop = false;   // the same section tapped again glides up instead
  $("content").scrollTop = 0;
  if (t === "vault" && came !== "vault" && !genShown()) askPhoneLock();
}

// ---- sidebar ----
const FC_CHEV = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg>';
function toggleShut(id, open){
  const s = { ...(db.settings.shut || {}) };
  if (open || s[id]) delete s[id]; else s[id] = 1;
  db.settings.shut = s; persist();
}
function sideItem(t, id, icon, name, count, extra){
  return '<button class="side-item' + (extra || "") + '" data-view="' + t + '" data-id="' + esc(id || "") + '">' + icon + '<span class="nm">' + esc(name) + '</span>' + (count != null ? '<span class="ct">' + count + '</span>' : "") + '</button>';
}
// While a card or folder is being carried the lists are not redrawn. A redraw under the finger (details arriving after a restore, say)
// left two copies of what was carried, and dropping it saved one copy over something else. The redraw happens after the drop instead.
let dragEnd = null, dragMissed = false;
const held = () => dragEnd ? (dragMissed = true) : false;
function dragOver(){ dragEnd = null; lastSide = ""; setTimeout(() => { if (dragMissed && !dragEnd) { dragMissed = false; render(); } }, 500); }
const searchKey = () => query ? "on" + hereOnly() : "";
let drawnSearch = "";
// What the side menu was last made from, without the mark on the section being looked at. The same again means it is left alone and only the mark moves.
let lastSide = "";
function sideMark(){
  const here = !query || hereOnly(), id = view.t === "tag" ? view.id.toLowerCase() : view.id;
  $("side").querySelectorAll("[data-view]").forEach(el => {
    const t = el.dataset.view, i = el.dataset.id;
    el.classList.toggle("on", here && view.t === t && (t === "folder" ? i === id : t === "tag" ? i.toLowerCase() === id : true));
  });
}
// the reading list in the top bar of wide screens, with how many are unread
function laterTop(n){
  const b = $("laterBtn"), t = n > 99 ? "99+" : n;
  b.classList.toggle("ktr-on", view.t === "later" && !query);
  b.setAttribute("aria-label", "Reading list" + (n ? ", " + n + " unread" : ""));
  b.innerHTML = IC.later + (n ? '<span class="ktr-n">' + t + '</span>' : "");
}
function renderSide(){
  if (held()) return;
  drawnSearch = searchKey();
  const L = db.links.filter(l => !isPrivLink(l));   // private links never count here, the lists don’t show them
  const unread = L.filter(l => l.later && !l.read).length;
  laterTop(unread);
  const dead = L.filter(isDead).length, moved = L.filter(isMoved).length;
  let h = '<div class="side-h"><span>Library</span></div>';
  h += sideItem("all", "", IC.layers, "All links", L.length);
  h += sideItem("pinned", "", IC.pin, "Pinned", L.filter(l => l.pin).length);
  h += sideItem("later", "", IC.later, "Reading list", unread).replace("Reading list</span>", "Reading list" + (unread ? '<span class="rl-new">New</span>' : "") + "</span>");
  h += sideItem("notes", "", IC.note, "Notes", db.notes.filter(n => !n.priv).length);
  h += sideItem("recent", "", IC.clock, "Recently opened", L.filter(l => l.opened).length);
  if (db.folders.length) h += sideItem("inbox", "", IC.inbox, "No folder", L.filter(l => !l.folder).length);
  if (dead) h += sideItem("dead", "", IC.alert, "Dead links", dead, " bad");
  if (moved) h += sideItem("moved", "", IC.link, "Address changed", moved);
  h += sideItem("trash", "", IC.trash, "Trash", (db.trash || []).length + db.nbin.length);
  h += '<div class="side-h"><span>Folders</span><span class="side-btns">' + (folderReordering ? '<button class="addbtn fdx-az" data-act="foldersAz"' + (db.settings.folderMine ? "" : " disabled") + '>A to Z</button>' : '<button class="addbtn" data-act="newFolder" aria-label="New folder">' + IC.folderPlus + '<span>New folder</span></button>') + (!folderReordering && db.folders.filter(f => f.id !== PRIV).length < 2 ? "" : '<button class="fre' + (folderReordering ? ' on' : '') + '" data-act="reorderFolders" aria-label="' + (folderReordering ? 'Done' : 'Reorder folders') + '">' + GRIP + (folderReordering ? '<span>Done</span>' : '') + '</button>') + '</span></div>';
  const tree = folderTree().filter(x => x.f.id !== PRIV);
  // The private folder is always last in the list and can't be moved.
  const showP = db.settings.showPriv !== false;
  const privHtml = () => {
    // while folders are being moved the Private folder does nothing when tapped, it just sits there greyed with a pin to show it is fixed
    if (folderReordering) return '<button class="side-item fixedrow" disabled data-id="' + PRIV + '">' + IC.lock + '<span class="nm">Private folder</span><span class="ct">' + (privOpen ? db.links.filter(isPrivLink).length : "Locked") + '</span><span class="fixed">' + IC.pin + '</span></button>';
    if (privOpen) return sideItem("folder", PRIV, IC.unlock, "Private folder", db.links.filter(isPrivLink).length).replace('<span class="ct">', '<span class="pvf-lock" data-act="lockPrivate" role="button" aria-label="Lock the private folder">' + IC.lock + '</span><span class="ct">');
    return '<button class="side-item" data-act="openPrivate">' + IC.lock + '<span class="nm">Private folder</span><span class="ct">Locked</span></button>';
  };
  if (!tree.length && !showP) h += '<div class="muted" style="padding:2px 12px 6px;font-size:13.5px">No folders yet</div>';
  const shut = db.settings.shut || {}, hidden = new Set();
  // every folder's count in one pass over the links: a link counts in its folders and everything above them
  const up = new Map(db.folders.map(f => [f.id, f.parent])), counts = new Map(), parents = new Set(tree.map(x => x.f.parent));
  L.forEach(l => {
    const seen = new Set();
    fids(l).forEach(i => { while (i && !seen.has(i)) { seen.add(i); i = up.get(i); } });
    seen.forEach(i => counts.set(i, (counts.get(i) || 0) + 1));
  });
  tree.forEach(({ f, depth }) => {
    if (f.parent && (hidden.has(f.parent) || shut[f.parent])) { hidden.add(f.id); return; }
    const kids = parents.has(f.id);
    const n = counts.get(f.id) || 0;
    h += sideItem("folder", f.id, IC.folder, f.name, n).replace('<span class="ct">', (kids ? '<span class="fc-tog' + (shut[f.id] ? ' shut' : '') + '" data-act="foldTog" role="button" aria-expanded="' + !shut[f.id] + '" aria-label="' + (shut[f.id] ? 'Show' : 'Hide') + ' subfolders">' + FC_CHEV + '</span>' : "") + '<span class="ct">').replace('class="side-item', 'data-depth="' + depth + '" data-par="' + esc(f.parent || "") + '" style="padding-left:' + folderPad(depth) + 'px" class="side-item').replace(/<\/button>$/, (folderReordering ? '<span class="grip fgrip" aria-label="Drag to move">' + GRIP + '</span>' : "") + '</button>');
  });
  if (showP) h += privHtml();
  const tags = allTags();
  if (tags.length) {
    h += '<div class="side-h"><span>Tags</span><span class="side-btns"><button class="addbtn" data-act="editTags" aria-label="Edit tags">' + IC.edit + '<span>Edit</span></button></span></div><div class="tagcloud">';
    // the one being looked at is always among them
    const mine = t => (!query || hereOnly()) && view.t === "tag" && view.id.toLowerCase() === t.name.toLowerCase();
    tags.filter((t, i) => i < SIDE_TAGS || mine(t)).forEach(t => { h += '<button class="tagpill" data-view="tag" data-id="' + esc(t.name) + '"><span>' + esc(t.name) + '</span> <i>' + t.n + '</i></button>'; });
    if (tags.length > SIDE_TAGS) h += '<button class="tagpill fdx-all" data-act="editTags">All ' + tags.length + '</button>';
    h += '</div>';
  }
  if (h !== lastSide) {
    const sideTop = $("side").scrollTop;
    $("side").innerHTML = h;
    $("side").scrollTop = sideTop;
    lastSide = h;
  }
  sideMark();
  document.body.classList.toggle("freordering", folderReordering);
}

// ---- tags ----
// The private folder's tags are never listed, counted or changed from here, open or not.
const tagLinks = t => db.links.filter(l => !isPrivLink(l) && hasTag(l, t));
// Changes tags on links and offers Undo. A page showing a tag that gets another name, or goes, moves along with it.
function tagChange(label, fn, was, to, after){
  const from = { ...view }, here = was && view.t === "tag" && view.id.toLowerCase() === was.toLowerCase();
  withUndo(label, () => { fn(); if (was) db.notes.forEach(n => { if (!n.priv && hasTag(n, was)) { swapTag(n, was, to); n.mt = now(); } }); if (here) view = to ? { t: "tag", id: to } : { t: "all", id: "" }; }, () => { if (here && view.t === (to ? "tag" : "all")) { view = from; render(); } if (after) after(); });
}
const swapTag = (l, was, to) => { const out = []; l.tags.forEach(x => { const y = x.toLowerCase() === was.toLowerCase() ? to : x; if (y && !out.some(z => z.toLowerCase() === y.toLowerCase())) out.push(y); }); l.tags = out; };
async function deleteTag(name, done){
  const L = tagLinks(name);
  if (!(await confirmBox("Delete tag?", "It comes off " + plural(L.length, "link") + ". " + (L.length === 1 ? "The link stays." : "The links stay."), "Delete", true, "“" + name + "”"))) return;
  tagChange("Tag deleted", () => L.forEach(l => swapTag(l, name, "")), name, "", done);
  if (done) done();
}
function tagMenu(name, held){
  const m = menuSheet("#" + name, [
    { icon: IC.edit, label: "Edit", fn: () => tagEdit(name) },
    "-",
    { icon: IC.trash, label: "Delete", danger: true, fn: () => deleteTag(name) }
  ]);
  m.el.querySelector(".kw-tile").innerHTML = IC.tag;
  litWhile(m, held);
}

// One window to make a tag and to change one: its name, and the links that have it.
function tagEdit(name, done){
  const all = db.links.filter(l => !isPrivLink(l)), had = new Set(name ? tagLinks(name).map(l => l.id) : []), on = new Set(had);
  if (!all.length) { toast("Save a link first, then tag it"); return; }
  // the ones that have it come first, and nothing changes place while ticking
  const list = all.filter(l => had.has(l.id)).concat(all.filter(l => !had.has(l.id)).sort(sortFns.new));
  let max = 100;
  const m = modal({ title: name ? "Edit tag" : "New tag", icon: IC.tag, body:
    '<div class="fld kw-fld"><label for="tgName">Name</label><input class="field" id="tgName" maxlength="60" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="done" value="' + esc(name || "") + '"></div>' +
    '<div class="fdx-line" id="tgLine"></div>' +
    '<div class="fdx-bar"><b id="tgCount"></b>' + (all.length > 8 ? '<input class="field" id="tgFind" type="search" placeholder="Search links" aria-label="Search links" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search">' : "") + '</div>' +
    '<div class="fchecks fdx-list" id="tgLinks"></div>',
    actions: [{ label: "Cancel", fn: () => { m.leave(); return false; } }, { id: "tgOk", label: "Save", cls: "pri", fn: save }] });
  const q = s => m.body.querySelector(s), box = q("#tgName"), rows = q("#tgLinks"), find = q("#tgFind");
  const typed = () => String(box.value).replace(/[,\s]+/g, " ").trim().replace(/^[#\s]+/, "");
  const other = () => { const k = typed().toLowerCase(); return k && k !== (name || "").toLowerCase() ? allTags().find(x => x.name.toLowerCase() === k) : null; };
  const changed = () => on.size !== had.size || [...on].some(i => !had.has(i));
  m.dirty = () => typed() !== (name || "") || changed();
  function draw(){
    const terms = fold(find ? find.value : "").split(/\s+/).filter(Boolean);
    const L = terms.length ? list.filter(l => { const h = fold(l.title + " " + l.url); return terms.every(t => h.includes(t)); }) : list;
    rows.innerHTML = L.slice(0, max).map(l => '<button type="button" class="fck' + (on.has(l.id) ? " on" : "") + '" data-l="' + esc(l.id) + '" role="checkbox" aria-checked="' + on.has(l.id) + '"><i>' + IC.check + '</i><span class="nm">' + esc(l.title || domain(l.url)) + '<small>' + esc(domain(l.url)) + '</small></span></button>').join("") +
      (L.length > max ? '<button type="button" class="btn ckd-more" data-more>Show ' + Math.min(100, L.length - max) + ' more</button>' : L.length ? "" : '<p class="muted fdx-none">No links found</p>');
  }
  function say(){
    const t = other();
    q("#tgLine").textContent = t ? "On " + plural(t.n, "link") + " already. " + (name ? "The two become one." : "These are added to it.") : "";
    q("#tgCount").textContent = on.size ? plural(on.size, "link") : "No links";
    m.foot.querySelector("#tgOk").disabled = !typed() || !on.size || !!name && !m.dirty();
  }
  function save(){
    const to = other() ? other().name : name && typed().toLowerCase() === name.toLowerCase() ? typed() : canonTag(typed()), merge = name && other();
    if (!to || !on.size) return false;
    tagChange(merge ? "Merged into " + to : name ? "Tag saved" : "Tagged " + plural(on.size, "link"), () => all.forEach(l => {
      if (!byId(l.id)) return;
      if (name && had.has(l.id)) swapTag(l, name, on.has(l.id) ? to : "");
      if (on.has(l.id) && !hasTag(l, to)) l.tags.push(to);
    }), name, to, done);
    if (done) done();
  }
  rows.addEventListener("click", e => {
    if (e.target.closest("[data-more]")) { max += 100; draw(); return; }
    const b = e.target.closest("[data-l]"); if (!b) return;
    const id = b.dataset.l, now1 = !on.has(id);
    if (now1) on.add(id); else on.delete(id);
    b.classList.toggle("on", now1); b.setAttribute("aria-checked", now1);
    say();
  });
  box.addEventListener("input", say);
  box.addEventListener("keydown", e => { if (e.key === "Enter") { e.preventDefault(); box.blur(); } });   // the links still have to be picked
  if (find) { find.addEventListener("input", () => { max = 100; draw(); rows.scrollTop = 0; }); find.addEventListener("keydown", e => { if (e.key === "Enter") find.blur(); }); }
  draw(); say(); kdsGrip(rows);
  requestAnimationFrame(() => { rows.style.minHeight = Math.min(rows.offsetHeight, innerHeight * .46) + "px"; });
}

// Every tag, to open, change or delete.
function tagsDialog(){
  const m = modal({ title: "Tags", icon: IC.tag, sub: " ", body: '<div class="fdx-bar"><div class="seg txt" id="tgSort"><button type="button" data-s="n">Most used</button><button type="button" data-s="az">A to Z</button></div><input class="field" id="tgFind" type="search" placeholder="Search tags" aria-label="Search tags" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search"></div><div class="tg-list"></div>',
    actions: [{ label: "New tag", icon: IC.plus, cls: "pri", keep: true, fn: () => tagEdit("", again) }] });
  const box = m.body.querySelector(".tg-list"), find = m.body.querySelector("#tgFind"), sort = m.body.querySelector("#tgSort");
  let az = lsGet("kd.tagsAz", "") === "1";   // on this device only, like the other sort orders
  function again(){ if (!m.closed) draw(); }
  const draw = () => {
    const all = allTags(), k = fold(find.value.replace(/^\s*#/, "")).trim();
    const tags = all.filter(t => !k || fold(t.name).includes(k));
    if (az) tags.sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: "base", numeric: true }));
    m.el.querySelector(".kw-sub").textContent = plural(all.length, "tag") + " on " + plural(db.links.filter(l => !isPrivLink(l) && l.tags.length).length, "link");
    sort.querySelectorAll("button").forEach(b => b.classList.toggle("on", (b.dataset.s === "az") === az));
    find.hidden = all.length < 9 && !find.value; sort.hidden = all.length < 2;
    const top = m.body.scrollTop;
    box.innerHTML = tags.map(t => '<div class="tg-row" data-t="' + esc(t.name) + '"><button type="button" class="tg-nm" data-tg="open"><span>' + esc(t.name) + '</span><i>' + t.n + '</i></button><button type="button" class="icon-btn" data-tg="ren" aria-label="Edit ' + esc(t.name) + '">' + IC.edit + '</button><button type="button" class="icon-btn" data-tg="del" aria-label="Delete ' + esc(t.name) + '">' + IC.trash + '</button></div>').join("") ||
      '<p class="muted fdx-none">' + (all.length ? "No tags found" : "No tags yet") + '</p>';
    holdSize(m); m.body.scrollTop = top;
  };
  sort.addEventListener("click", e => { const b = e.target.closest("[data-s]"); if (!b) return; az = b.dataset.s === "az"; lsSet("kd.tagsAz", az ? "1" : ""); draw(); });
  find.addEventListener("input", draw);
  find.addEventListener("keydown", e => { if (e.key === "Enter") find.blur(); });
  box.addEventListener("click", e => {
    const b = e.target.closest("[data-tg]"); if (!b) return;
    const t = b.closest("[data-t]").dataset.t;
    if (b.dataset.tg === "open") { m.close(); query = ""; $("q").value = ""; setView("tag", t); }
    else if (b.dataset.tg === "del") deleteTag(t, again);
    else tagEdit(t, again);
  });
  draw();
}

// ---- cards, rows and tiles ----
// A drawn cover for a link with no picture of its own. Each link keeps the one it is given (cv),
// and the next one handed out is always among the least used, so none repeats until all have been used.
const COVERS = ["city", "globe", "bridge", "chip", "device", "net", "planet", "rocket", "aurora", "pad", "mountain", "sunset",
  "forest", "desert", "lighthouse", "balloon", "moon", "boat", "books", "music", "camera", "terminal", "cloud", "coffee", "volcano", "train"];
const coverCache = {};
function coverFor(l, url){
  let k = l && COVERS.includes(l.cv) ? l.cv : "";
  if (!k) {
    const used = {};
    db.links.forEach(x => { if (x.cv) used[x.cv] = (used[x.cv] || 0) + 1; });
    const s = String((l && l.url) || url || ""); let n = 0;
    for (let i = 0; i < s.length; i++) n = (n * 31 + s.charCodeAt(i)) >>> 0;
    // the address picks where to start looking, so the order isn't the same in every library
    for (let i = 0; i < COVERS.length; i++) {
      const c = COVERS[(n + i) % COVERS.length];
      if (!k || (used[c] || 0) < (used[k] || 0)) k = c;
    }
    if (l) { l.cv = k; persist(); }
  }
  return coverCache[k] || (coverCache[k] = demoScene(k));
}
// Fetches the page pictures quietly after start-up, so opening a folder doesn't wait for them.
const warmed = new Map();
function warmPictures(){
  const todo = db.links.filter(l => !l.pic && /^https?:/i.test(l.img) && !warmed.has(l.img) && !badPics.has(l.img)).map(l => l.img).slice(0, 120);
  let i = 0;
  const next = () => {
    if (i >= todo.length) return;
    const src = todo[i++], im = new Image();
    warmed.set(src, im);
    im.referrerPolicy = "no-referrer"; im.decoding = "async";
    im.onload = next; im.onerror = () => { badPic(src, true); next(); };
    im.src = src;
  };
  for (let n = 0; n < 4; n++) next();
}
function flagsHtml(l){
  let f = "";
  if (l.pin) f += '<span class="flag pin" title="Pinned">' + IC.pin + '</span>';
  if (noteTxt(l)) f += '<span class="flag noteflag" role="button" title="Has a note">' + IC.note + '</span>';
  if (view.t === "later" && !query) {}   // the whole list is one or the other there
  else if (l.later && !l.read) f += '<span class="flag unread">' + IC.later + 'Unread</span>';
  else if (l.later) f += '<span class="flag" title="In the reading list">' + IC.later + 'Read</span>';
  if (isDead(l)) f += '<span class="flag dead">' + IC.linkoff + 'Dead</span>';
  else if (isMoved(l)) f += '<span class="flag moved">' + IC.link + 'New address</span>';
  return f;
}
// the main folder, and a +n button for the others
function foldHtml(l){
  if (!l.folder) return "";
  const n = (l.xf || []).length;
  return '<span class="dot"></span><span class="fold">' + (isPrivLink(l) ? IC.lock : IC.folder) + '<span class="fnm">' + mark(folderName(l.folder)) + '</span></span>' + (n ? '<span class="foldx" role="button" tabindex="0" data-fx="' + esc(l.id) + '" aria-label="' + n + ' more folders">+' + n + '</span>' : "");
}
function cardHtml(l, i){
  const d = domain(l.url), h = linkHue(l);
  const fold = foldHtml(l), why = whyHtml(l);
  const st = isDead(l) || isMoved(l) || isShaky(l) ? "" : (l.st ? '<span class="dotst ok" title="Working"></span>' : "");
  return '<article class="card' + (sel.has(l.id) ? " sel" : "") + '" data-id="' + l.id + '">' +
    '<div class="prev" style="--h:' + h + '"><div class="ph"><span>' + esc(letter(l)) + '</span></div>' +
    '<img class="pv fb' + picNew(l.pic || okPic(l.img)) + '"' + (i < 12 ? '' : ' loading="lazy"') + ' decoding="async" src="' + esc(l.pic || okPic(l.img) || coverFor(l)) + '" alt="" referrerpolicy="no-referrer">' +
    '<div class="flags">' + flagsHtml(l) + '</div>' +
    (st ? '<span class="cst">' + st + '</span>' : "") +
    '<div class="fav"><b>' + esc(letter(l)) + '</b>' + (okPic(l.icon) ? '<img class="fb' + picNew(l.icon) + '" decoding="sync" src="' + esc(l.icon) + '" alt="" referrerpolicy="no-referrer" style="position:absolute;background:#fff;width:100%;height:100%;padding:5px">' : "") + '</div>' +
    '<button class="more" data-act="menu" aria-label="More">' + IC.dots + '</button></div>' +
    '<div class="cbody"><div class="ttl">' + mark(l.title || d) + '</div>' +
    '<div class="meta"><span class="dm">' + mark(d) + '</span>' + fold + '</div>' +
    (l.tags.length ? '<div class="tags">' + l.tags.map(t => '<span class="tg">' + mark(t) + '</span>').join("") + '</div>' : "") +
    (why || (noteTxt(l) ? '<div class="note">' + mark(noteTxt(l).slice(0, 400)) + '</div>' : "")) + '</div></article>';
}
function rowHtml(l){
  const d = domain(l.url), h = linkHue(l);
  const st = isDead(l) ? '<span class="dotst bad" title="Offline"></span>' : isMoved(l) ? '<span class="dotst moved" title="New address"></span>' : isShaky(l) ? '<span class="dotst moved" title="Not sure"></span>' : (l.st ? '<span class="dotst ok" title="Working"></span>' : "");
  return '<div class="row' + (sel.has(l.id) ? " sel" : "") + '" data-id="' + l.id + '" style="--h:' + h + '">' +
    '<div class="ric"><b>' + esc(letter(l)) + '</b>' + (okPic(l.icon) ? '<img class="fb' + picNew(l.icon) + '" decoding="sync" src="' + esc(l.icon) + '" alt="" referrerpolicy="no-referrer" style="position:absolute">' : "") + '</div>' +
    '<div class="rb"><div class="ttl">' + (st || '<span class="dotst none" title="Not checked yet"></span>') + mark(l.title || d) + '</div><div class="meta"><span class="dm">' + mark(d) + '</span>' +
    foldHtml(l) +
    (l.tags.length ? '<span class="dot rtg"></span><span class="dm rtg">' + mark(l.tags.slice(0, 3).join(", ")) + '</span>' : "") + '</div>' + whyHtml(l) + '</div>' +
    '<div class="rt">' + (l.pin ? '<span style="color:var(--accent)">' + IC.pin.replace('<svg', '<svg width="17" height="17"') + '</span>' : "") + (l.later && !l.read && (view.t !== "later" || query) ? '<span style="color:var(--accent)">' + IC.later.replace('<svg', '<svg width="17" height="17"') + '</span>' : "") + '</div>' +
    '<button class="more" data-act="menu" aria-label="More">' + IC.dots + '</button></div>';
}
// a launcher tile is wider than its icon. A tap counts when it lands on the icon or name, or within a few pixels of them.
function nearTileContent(e, tile){
  const pad = 7;
  return [".ic", ".nm"].some(sel => {
    const el = tile.querySelector(sel); if (!el) return false;
    const r = el.getBoundingClientRect();
    return e.clientX >= r.left - pad && e.clientX <= r.right + pad && e.clientY >= r.top - pad && e.clientY <= r.bottom + pad;
  });
}
function tileHtml(l){
  const d = domain(l.url);
  return '<div class="tile' + (sel.has(l.id) ? " sel" : "") + '" data-id="' + l.id + '" style="--h:' + linkHue(l) + '" role="button" tabindex="0"><div class="ic' + ((l.ico || l.pic || okPic(l.img) || okPic(l.icon)) ? " hasimg" : "") + '"><span class="ltr">' + esc(letter(l)) + '</span>' +
    (l.ico ? '<img class="fb" decoding="sync" src="' + esc(l.ico) + '" alt="" style="position:absolute;inset:0;width:100%;height:100%;object-fit:cover;border-radius:0">' : (l.pic || okPic(l.img)) ? '<img class="fb' + picNew(l.pic || okPic(l.img)) + '" decoding="sync" src="' + esc(l.pic || okPic(l.img)) + '" alt="" referrerpolicy="no-referrer" style="position:absolute;inset:0;width:100%;height:100%;object-fit:cover;border-radius:0">' : okPic(l.icon) ? '<img class="fb' + picNew(l.icon) + '" decoding="sync" src="' + esc(l.icon) + '" alt="" referrerpolicy="no-referrer" style="position:absolute;background:var(--surface);width:100%;height:100%;padding:11px">' : "") + '</div><span class="nm">' + mark(l.title || d) + '</span><button class="more" data-act="menu" aria-label="More">' + IC.dots + '</button></div>';
}

// today, yesterday, or the date, with the year when it isn't this one
function dayLabel(t){
  try {
    const d = new Date(t), n = new Date(), ago = Math.round((new Date(n.getFullYear(), n.getMonth(), n.getDate()) - new Date(d.getFullYear(), d.getMonth(), d.getDate())) / 864e5);
    return ago === 0 ? "today" : ago === 1 ? "yesterday" : d.toLocaleDateString(undefined, { day: "numeric", month: "short", year: d.getFullYear() === n.getFullYear() ? undefined : "numeric" });
  } catch (e) { return ""; }
}
// ---- Trash ----
// Trash is what is on screen, not the library's own results of a search begun there.
const trashOn = () => view.t === "trash" && (!query || hereOnly());
const trashItem = id => (db.trash || []).find(x => x.l.id === id);
// the folder it goes back to: the one it was in, or one of the same name if that has gone
function trashPlace(x){ const id = fids(x.l)[0]; return folderById(id) ? folderName(id) : x.f && x.f[0] && x.f[0].length ? x.f[0][x.f[0].length - 1] : ""; }
function trashRow(x){
  const l = x.l, d = domain(l.url), to = trashPlace(x);
  return '<div class="row trow' + (sel.has(l.id) ? " sel" : "") + '" data-id="' + esc(l.id) + '" style="--h:' + linkHue(l) + '"><div class="ric"><b>' + esc(letter(l)) + '</b>' + (okPic(l.icon) ? '<img class="fb' + picNew(l.icon) + '" loading="lazy" decoding="async" src="' + esc(l.icon) + '" alt="" referrerpolicy="no-referrer" style="position:absolute">' : "") + '</div>' +
    '<div class="rb"><div class="ttl">' + mark(l.title || d) + '</div><div class="meta"><span class="dm">' + mark(d) + '</span><span class="dot"></span><span class="trs-at">' + esc(dayLabel(x.at)) + '</span>' + (to ? '<span class="dot"></span><span class="fold">' + IC.folder + '<span class="fnm">' + mark(to) + '</span></span>' : "") + '</div>' + whyHtml(l) + '</div>' +
    '<button class="btn sm trs-back" data-tact="restore" aria-label="Restore">' + IC.undo + '<span>Restore</span></button><button class="more" data-act="menu" aria-label="More">' + IC.dots + '</button></div>';
}
function renderTrash(){
  const T = trashFound(), NB = ntBinFound(), nb = db.nbin.length, all = (db.trash || []).length, away = selecting ? awayN(T.map(x => x.l)) : 0;
  if (query) visibleLinks();   // for the number beside Everywhere
  let h = '<div class="head thead"><div><h1>' + (query ? "Search" : "Trash") + '</h1><div class="sub">' + (query ? plural(T.length + NB.length, "result") + ' for “' + esc(query.trim()) + '”' : !all && !nb ? "Nothing deleted" : [all && plural(all, "link"), nb && plural(nb, "note")].filter(Boolean).join(" and ") + (all >= 1000 ? " · full, the oldest drop off" : " · the last 1,000 are kept")) + (away ? " · " + away + " selected out of view" : "") + '</div></div><div class="grow"></div>';
  if (T.length) h += '<button class="btn openall" data-act="select">' + IC.select + 'Select</button>';
  if ((T.length || nb) && !query) h += '<button class="btn openall" data-tact="restoreAll">' + IC.undo + 'Restore all</button><button class="btn openall danger" data-tact="emptyAll">' + IC.trash + 'Empty</button>';
  h += '</div>' + (query ? searchBar() : "") + '<div id="clipHost"></div>';
  if (!T.length && !NB.length && query) h += '<div class="empty">' + EMPTY_ART + '<h2>Nothing matches</h2><p>No deleted link fits this search.</p>' + noneActs() + '</div>';
  else if (!T.length && !NB.length) h += '<div class="empty">' + EMPTY_ART + '<h2>Trash is empty</h2><p>Links and notes you delete wait here until you restore them or delete them for good.</p></div>';
  else h += ntBinHtml(NB, T.length > 0) + (T.length ? '<div id="items" class="rows">' + T.map(trashRow).join("") + '</div>' : "");
  // like the other lists: the same place on screen after one has gone from it
  const top = $("content").scrollTop, drawing = "trash|" + query, spot = drawing === drawnAs && top > 0 ? screenSpot() : [], tall = spot.length ? heights() : new Map();
  $("content").innerHTML = h; lastPinSig = ""; drawnAs = drawing;
  tall.forEach((t, id) => { const el = t > 0 && document.querySelector('#items > [data-id="' + id + '"]'); if (el) el.style.containIntrinsicBlockSize = "auto " + t + "px"; });
  $("content").scrollTo({ top, behavior: "instant" });
  const again = n => { if (drawnAs !== drawing || view.t !== "trash") return; backToSpot(spot); if (n) requestAnimationFrame(() => again(n - 1)); };
  if (spot.length) again(3);   // and for a few frames, as the rows on screen get their real height
  document.body.classList.remove("reordering");
}
// Puts these back in the library, in the folders they were in. A folder that has gone since is made again.
async function trashBack(ids, many){
  const get = () => ids.map(trashItem).filter(Boolean);
  let T = get(); if (!T.length) return;
  // one that sync or an Undo has brought back already only leaves Trash, or the library would hold it twice
  const keys = new Set(db.links.filter(l => !isPrivLink(l)).map(l => normKey(l.url)));
  const back = T.filter(x => !byId(x.l.id)), dup = back.filter(x => keys.has(normKey(x.l.url))).length;
  if (many || dup) {
    const one = T.length === 1;
    const say = !dup ? "" : one ? "A link to this address is in your library already. This one comes back beside it." : (dup === back.length ? "All of them have" : dup === 1 ? "1 of them has" : dup + " of them have") + " an address that is in your library already. " + (dup === 1 ? "It comes back as a second copy." : "Those come back as second copies.");
    if (!(await confirmBox(one ? "Restore this link?" : "Restore " + plural(T.length, "link") + "?", say || "They go back to the folders they were in.", "Restore", false))) return;
    T = get(); if (!T.length) return;
  }
  clearSel();
  const names = new Set(); let n = 0, l0 = null;
  const doIt = () => {
    const out = new Set(T);
    T.forEach(x => {
      if (byId(x.l.id)) return;
      const l = x.l;
      setFolders(l, fids(l).map((id, i) => folderById(id) ? id : folderAgain(x.f && x.f[i])));
      names.add(l.folder ? folderName(l.folder) : ""); n++; l0 = l;
      db.links.push(l);
    });
    db.trash = db.trash.filter(x => !out.has(x));
  };
  // worked out first, as the message says where they went
  const before = libSnap();
  doIt();
  const undo = undoer(before);
  persist(); render();
  const where = names.size === 1 ? [...names][0] : "";
  toast(!n ? "Already back in your library" : (n === 1 ? "Restored" : "Restored " + plural(n, "link")) + (where ? " to " + where : ""), { action: "Undo", fn: () => { undo(); persist(); render(); } });
}
// the folder with these names, one inside the other, made where it is missing
function folderAgain(path){
  let up = null;
  (path || []).forEach(name => { let f = folderTwin(name, up); if (!f) { f = { id: uid(), name, parent: up }; db.folders.push(f); } up = f.id; });
  return up;
}
async function trashKill(ids, title, text, btn){
  if (!ids.length || !(await confirmBox(title, text, btn, true))) return;
  const out = new Set(ids);   // only what was asked about, not what sync put there meanwhile
  clearSel(); db.trash = (db.trash || []).filter(x => !out.has(x.l.id));
  persist(); render();
}
function trashAct(a, id){
  if (db.nbin.length && (a === "restoreAll" || a === "emptyAll")) return ntBinAll(a);
  const all = (db.trash || []).map(x => x.l.id), x = id && trashItem(id);
  if (a === "restore") return trashBack([id]);
  if (a === "restoreAll") return trashBack(all, true);
  if (a === "del" && x) return trashKill([id], "Delete this link for good?", "“" + (x.l.title || domain(x.l.url)) + "” can’t be brought back after this.", "Delete");
  if (a === "emptyAll") return trashKill(all, "Empty Trash?", (all.length === 1 ? "The link in it is" : "All " + all.length + " links in it are") + " deleted for good.", "Empty");
}
// a look at the page before restoring it, which counts as nothing
const trashPeek = l => (effectiveMode(l) === "external" ? openExternal(l.url) : openInternal(l.url, l.title));
function trashMenu(x, btn){
  const l = x.l, to = trashPlace(x);
  const m = menuSheet(l.title || domain(l.url), [
    { icon: IC.undo, label: "Restore", small: to || "No folder", fn: () => trashBack([l.id]) },
    { icon: IC.ext, label: "Open page", fn: () => trashPeek(l) },
    { icon: IC.copy, label: "Copy link", fn: () => copyText(l.url, "Link copied") },
    "-",
    { icon: IC.trash, label: "Delete for good", danger: true, fn: () => trashAct("del", l.id) }
  ], l.url, null, btn);
  m.el.classList.add("lt-menu");
  const pic = l.ico || okPic(l.icon);
  m.el.querySelector(".kw-tile").innerHTML = "<b>" + esc(letter(l)) + "</b>" + (pic ? '<img class="fb' + (l.ico ? " lt-own" : "") + '" src="' + esc(pic) + '" alt="" referrerpolicy="no-referrer">' : "");
}
// the bar while selecting in Trash
function trashBar(bar){
  const there = new Set((db.trash || []).map(x => x.l.id)), gone = [...sel].filter(id => !there.has(id));
  gone.forEach(id => sel.delete(id));
  if (gone.length && !sel.size && !selManual) selecting = false;
  document.body.classList.toggle("selecting", selecting);
  document.querySelectorAll('[data-act="select"]').forEach(b => b.classList.toggle("on", selecting));
  bar.hidden = !selecting; if (!selecting) return;
  const vis = trashFound(), all = vis.length > 0 && vis.every(x => sel.has(x.l.id));
  const b = (act, ic, nm) => '<button class="icon-btn" data-sel="' + act + '" aria-label="' + nm + '"' + (act !== "all" && !sel.size ? " disabled" : "") + '>' + ic + '<span>' + nm + '</span></button>';
  bar.innerHTML = '<button class="icon-btn" data-sel="cancel" aria-label="Cancel">' + IC.x + '</button><span class="cnt">' + sel.size + '<span class="w"> selected</span></span>' + b("all", IC.select, all ? "None" : "All") + b("back", IC.undo, "Restore") + b("kill", IC.trash, "Delete");
}
function trashSel(a){
  const vis = trashFound().map(x => x.l), ids = (db.trash || []).filter(x => sel.has(x.l.id)).map(x => x.l.id);
  if (a === "cancel") { clearSel(); render(); }
  else if (a === "all") { const on = !vis.every(l => sel.has(l.id)); vis.forEach(l => sel[on ? "add" : "delete"](l.id)); syncSel(); }
  else if (a === "back") return trashBack(ids, ids.length > 1);
  else if (a === "kill") { const away = awayN(vis); return trashKill(ids, "Delete " + plural(ids.length, "link") + " for good?", (ids.length === 1 ? "It" : "They") + " can’t be brought back after this." + (away ? " " + (away === 1 ? "1 of them isn’t" : away + " of them aren’t") + " in the list on screen." : ""), "Delete"); }
}

// Above the reading list: its two halves, and the one thing to do with all of what is shown.
function laterBar(L){
  const read = view.id === "read", n = L.filter(l => l.read).length, dis = on => on && !reordering ? "" : " disabled";
  const half = (id, nm, c) => '<button type="button" class="tagpill sq-in' + ((id === "read") === read ? " on" : "") + '" data-go="later" data-id="' + id + '" aria-pressed="' + ((id === "read") === read) + '"' + dis(true) + '><span>' + nm + '</span><i>' + c + '</i></button>';
  return '<div class="sq-bar rlb-bar">' + half("", "Unread", L.length - n) + half("read", "Read", n) + (read ? '<button type="button" class="btn sm rlb-all" data-act="laterClear"' + dis(n) + '>' + IC.x + 'Clear</button>' : '<button type="button" class="btn sm rlb-all" data-act="laterRead"' + dis(L.length - n) + '>' + IC.check + 'Mark all read</button>') + '</div>';
}
// Every change to the reading list from the library goes through here: only links that are still there and not private, with Undo.
function rlDo(list, label, fn){
  const L = list.map(l => byId(l.id)).filter(l => l && !isPrivLink(l)); if (!L.length) return;
  clearSel(); withUndo(label, () => L.forEach(fn));
}
// nothing found: the other place when it has some, and the ways on from here
function noneActs(){
  const u = /\./.test(query) && cleanUrl(query.trim()), only = hereOnly(), b = (act, ic, t, pri) => '<button class="btn' + (pri ? " pri" : "") + '" data-act="' + act + '">' + ic + t + '</button>';
  let h = "";
  if (only && found.all) h += b("searchAll", IC.layers, "Search everywhere", true);
  if (u && !inPriv() && !findByUrl(u)) h += b("searchSave", IC.plus, "Save this link", !h);
  if (!inPriv()) h += b("searchWeb", IC.search, "Search the web", !h);   // not from the Private folder, the browser would keep what was typed
  return h ? '<div class="acts">' + h + '</div>' : "";
}
let lastPinSig = "";
// Cards off screen are only given a guessed height, so the same scroll number after a redraw can show a different place.
// The links on screen are noted first and the list is moved until they sit where they were.
let drawnAs = "", spotKey = "";
function screenSpot(){
  const c = $("content"), top = c.getBoundingClientRect().top;
  return [...c.querySelectorAll("#items > [data-id]")].filter(el => el.getBoundingClientRect().bottom > top + 1).slice(0, 8).map(el => [el.dataset.id, el.getBoundingClientRect().top - top]);
}
let tallFrom = null;
function heights(){
  const old = [...document.querySelectorAll("#items > [data-id]")], m = new Map(); if (!old.length) return m;
  const cs = getComputedStyle(old[0]), pad = ["paddingTop", "paddingBottom", "borderTopWidth", "borderBottomWidth"].reduce((n, k) => n + parseFloat(cs[k]), 0);
  // to the fraction: rounded, the rows above add up to a few pixels and the list slips
  old.forEach(el => m.set(el.dataset.id, el.getBoundingClientRect().height - pad));
  return m;
}
function backToSpot(spot){
  const c = $("content"), top = c.getBoundingClientRect().top;
  for (const [id, was] of spot) {
    const el = c.querySelector('#items > [data-id="' + id + '"]'); if (!el) continue;
    const off = el.getBoundingClientRect().top - top - was;
    if (Math.abs(off) > 1) c.scrollTo({ top: c.scrollTop + off, behavior: "instant" });
    return;
  }
}
function renderMain(){
  if (held()) return;
  kzApply();   // each section has its own pinched size
  if (view.t === "vault") { restDrop(); drawnAs = ""; renderVaultMain(); return; }
  lit = searchTerms(query).map(x => x.t); whyPaths = lit.length ? folderPaths() : null;
  ntIndex();
  if (trashOn()) { renderTrash(); return; }
  if (notesOn()) { restDrop(); renderNotes(); return; }
  const list = visibleLinks();
  const total = db.links.filter(l => !isPrivLink(l)).length;
  const mode = layoutMode(), drawing = layoutKey() + (view.t === "later" ? view.id : "") + "|" + query + "|" + mode;
  let rest2 = null; restDrop();
  // a folder deleted on another device takes its page with it
  if (view.t === "folder" && view.id !== PRIV && !folderById(view.id)) { view = { t: "all", id: "" }; render(); return; }
  const own = !query && (view.t === "tag" || view.t === "folder" && view.id !== PRIV), up = own && view.t === "folder" ? folderById(folderById(view.id).parent) : null;
  const away = selecting ? awayN(list) : 0;
  // both halves of the reading list keep the same buttons, so nothing moves when going from one to the other
  const later = view.t === "later" && !query ? db.links.filter(l => l.later && !isPrivLink(l)) : null, many = later ? later.length : list.length, off = n => reordering || list.length < n ? " disabled" : "";
  let h = '<div class="head"><div' + (own || inPriv() && !query ? ' class="fdx-own' + (own ? "" : " pvf-own") + '"' : "") + '><h1>' + (own ? '<span>' + esc(viewTitle()) + '</span><button class="icon-btn fdx-more" data-act="viewMenu" aria-label="' + (view.t === "tag" ? "Tag" : "Folder") + ' menu">' + IC.dots + '</button>' : inPriv() && !query ? '<span>' + esc(viewTitle()) + '</span><button class="pvf-lock" data-act="lockPrivate" aria-label="Lock the private folder">Lock</button>' : esc(viewTitle())) + '</h1><div class="sub">' + (query ? plural(list.length + (hereOnly() || inPriv() ? 0 : ntFind(false).length), "result") + ' for “' + esc(query.trim()) + '”' : plural(many, "link") + (view.t === "tag" ? (n => n ? ", " + plural(n, "note") : "")(db.notes.filter(n => !n.priv && hasTag(n, view.id)).length) : "") + (up ? " · in " + esc(up.name) : "")) + (away ? " · " + away + " selected out of view" : "") + '</div></div><div class="grow"></div>';
  if (query || view.t === "recent" || list.length < 2) reordering = false;
  if (many > 1 && !query && view.t !== "recent") h += '<button class="btn openall reorderbtn' + (reordering ? ' on' : '') + '" data-act="reorder"' + (list.length < 2 ? ' disabled' : '') + '>' + GRIP + '<span class="rlbl">' + (reordering ? 'Done' : 'Reorder') + '</span></button>';
  if (many) h += '<button class="btn openall" data-act="select"' + off(1) + '>' + IC.select + 'Select</button>';
  if (view.t === "recent" && list.length && !query) h += '<button class="btn openall" data-act="clearRecent">' + IC.x + 'Clear</button>';
  if (view.t === "moved" && list.length && !query) h += '<button class="btn openall" data-act="updateAll"' + (reordering ? ' disabled' : '') + '>' + IC.refresh + 'Update all</button>';
  if (view.t === "folder" && list.length) h += '<button class="btn openall" data-act="openAll"' + (reordering ? ' disabled' : '') + '>' + IC.tabs + 'Open all</button>';
  if (many > 1) { const cur = sortNow(); h += '<select class="sortsel" id="sortSel" aria-label="Sort"' + off(2) + '>' + sortChoices().map(k => '<option value="' + k + '"' + (cur === k ? " selected" : "") + '>' + SORTS[k] + '</option>').join("") + '</select>'; }
  h += '<div class="seg" role="group" aria-label="Layout">' + [["cards", IC.cards, "Cards"], ["list", IC.list, "List"], ["grid", IC.grid, "Launcher"]].map(([k, ic, nm]) => '<button data-layout="' + k + '" class="' + (mode === k ? "on" : "") + '" aria-label="' + nm + '" title="' + nm + '">' + ic + '</button>').join("") + '</div></div>';
  h += (query ? searchBar() : later && many ? laterBar(later) : "") + '<div id="clipHost"></div>';
  const beside = ntBeside(list.length); h += beside;   // notes a search or a tag found too
  if (!list.length && beside) {} else if (!total && !query && !list.length) {
    h += '<div class="empty">' + EMPTY_ART + '<h2>Your library is empty</h2><p>Save links, sort them into folders and open them in the built-in browser or any browser on your device.</p><div class="acts"><button class="btn pri" data-act="add">' + IC.plus + 'Add a link</button><button class="btn" data-act="import">' + IC.upload + 'Import bookmarks</button>' + (SHOW_NAT && window.syncDialog && !syOn() ? '<button class="btn" data-act="gsRestore">' + IC.refresh + 'Restore from Google Drive</button>' : '') + '</div></div>';
  } else if (!list.length && inPriv() && !query) {
    h += '<div class="empty">' + EMPTY_ART + '<h2>Nothing private yet</h2><p>Links in here are encrypted and open in private tabs. They stay out of All links, search and the tags.</p><div class="acts"><button class="btn pri" data-act="add">' + IC.plus + 'Add a link</button></div></div>';
  } else if (!list.length) {
    h += '<div class="empty">' + EMPTY_ART + '<h2>' + (query ? "Nothing matches" : later && many ? view.id === "read" ? "Nothing read yet" : "All read" : view.t === "dead" ? "No dead links" : view.t === "moved" ? "No changed addresses" : "Nothing here yet") + '</h2><p>' +
      (query ? "Try fewer words, or a tag, a folder or part of the address." : view.t === "dead" ? "Run the link checker from the menu to look for links that no longer work." : view.t === "moved" ? "These are links that still work but now send you to a different address. Run the link checker to find them." : view.t === "later" ? !many ? "Add links to your reading list from the ⋯ menu on any link." : view.id === "read" ? "Links move here when you open them." : "Everything on your reading list has been opened." : view.t === "pinned" ? "Pin a link from its ⋯ menu to keep it at the top." : view.t === "tag" ? "No link has this tag now." : "Links you add or move here will show up in this list.") + '</p>' + (query ? noneActs() : "") + '</div>';
  } else {
    const canPin = !query && (view.t === "all" || view.t === "folder" || view.t === "inbox");
    const pinned = canPin ? list.filter(l => l.pin) : [];
    if (pinned.length || (reordering && canPin)) h += '<div class="sec-t">' + IC.pin + 'Pinned</div><div class="strip' + (db.settings.pinCards ? ' pcards' : '') + '" id="pinStrip">' + pinned.map(db.settings.pinCards ? cardHtml : tileHtml).join("") + '</div>' +
      // no heading over nothing, though while reordering it stays as somewhere to drop a card to unpin it
      (reordering || list.some(l => !l.pin) ? '<div class="sec-t">' + IC.layers + (view.t === "all" ? "Everything" : "Everything else") + '</div>' : "");
    const rest = (pinned.length || (reordering && canPin)) ? list.filter(l => !l.pin) : list;
    const all = rest.slice(0, shown), first = restFirst(mode);
    // A list just opened, at its top, gets its first screen now and the rest as soon as that has been painted. One drawn again is drawn whole, so nothing moves.
    const part = all.length > first + 12 && !reordering && !tallFrom && (atTop || !$("content").scrollTop) && drawing !== drawnAs ? all.slice(0, first) : all;
    if (part !== all) rest2 = { all, mode, more: rest.length - shown, drawing };
    h += '<div id="items" class="' + (mode === "list" ? "rows" : mode === "grid" ? "grid-tiles" : "cards") + '">' + part.map(mode === "list" ? rowHtml : mode === "grid" ? tileHtml : cardHtml).join("") + '</div>';
    if (rest.length > shown && part === all) h += '<button class="btn more-btn" data-act="showMore">Show ' + Math.min(120, rest.length - shown) + ' more</button>';
  }
  const top = atTop ? 0 : $("content").scrollTop;
  const spot = drawing === drawnAs && top > 0 ? screenSpot() : [];
  drawnAs = drawing;
  // a redraw of the same list keeps the heights already seen, so what is off screen doesn't fall back to a guess and move your place
  const tall = new Map();
  if (spot.length) heights().forEach((t, id) => tall.set(id, t));
  else if (tallFrom) tallFrom.forEach((t, id) => tall.set(id, t));   // back from a search
  // the Pinned row is kept as it is when nothing in it changed, so its icons don't flash when the layout is switched
  const oldStrip = $("pinStrip"), pm = h.match(/<div class="strip[^"]*" id="pinStrip">[\s\S]*?<\/div><div class="sec-t">/);
  const pinSig = pm ? pm[0] + "|" + reordering : "";
  const along = oldStrip && spotKey === layoutKey() ? oldStrip.scrollLeft : 0; spotKey = layoutKey();   // how far along the Pinned row was
  const keepStrip = oldStrip && pinSig && pinSig === lastPinSig ? oldStrip : null;
  $("content").innerHTML = h;
  if (keepStrip) { const ns = $("pinStrip"); if (ns) ns.replaceWith(keepStrip); }
  if (along) { const ns = $("pinStrip"); if (ns) ns.scrollTo({ left: along, behavior: "instant" }); }
  lastPinSig = pinSig;
  if (tall.size) document.querySelectorAll("#items > [data-id]").forEach(el => { const t = tall.get(el.dataset.id); if (t > 0) el.style.containIntrinsicBlockSize = "auto " + t + "px"; });
  $("content").scrollTo({ top, behavior: "instant" });
  if (spot.length) {
    backToSpot(spot);
    // again once the cards on screen have their real height, unless you have scrolled since
    const at = $("content").scrollTop;
    requestAnimationFrame(() => { if (drawnAs !== drawing || Math.abs($("content").scrollTop - at) >= 2) return; backToSpot(spot); const then = $("content").scrollTop; requestAnimationFrame(() => { if (drawnAs === drawing && Math.abs($("content").scrollTop - then) < 2) backToSpot(spot); }); });
  }
  document.body.classList.toggle("reordering", reordering);
  if (reordering) document.querySelectorAll("#items > [data-id], #pinStrip > [data-id]").forEach(el => el.insertAdjacentHTML("afterbegin", '<span class="grip" aria-label="Drag to move">' + GRIP + '</span>'));
  renderClip();
  if (rest2) restSoon(rest2); else watchMore();
}
// ---- the rest of a list whose first screen has just been drawn ----
// how many links fill the screen, learned for each layout and width, as pinched launcher icons can be tiny
const restN = new Map();
const restKey = mode => mode + innerWidth + "x" + innerHeight + "|" + JSON.stringify(kzSize[layoutKey()] || "");
const restFirst = mode => restN.get(restKey(mode)) || 24;
let restWait = null, restT = 0;
function restDrop(){ restWait = null; clearTimeout(restT); }
function restAdd(list, mode, from){
  $("items").insertAdjacentHTML("beforeend", list.map((l, i) => (mode === "list" ? rowHtml : mode === "grid" ? tileHtml : cardHtml)(l, i + from)).join(""));
}
function restSoon(w){
  restWait = w;
  const c = $("content").getBoundingClientRect(), el = $("items").firstElementChild, a = el.getBoundingClientRect(), box = $("items").getBoundingClientRect();
  const fit = Math.max(1, Math.round(box.width / Math.max(1, a.width))) * (Math.ceil((c.bottom - Math.max(c.top, Math.min(a.top, c.bottom))) / Math.max(1, a.height)) + 1);
  const had = $("items").children.length;
  if (fit > had) { restN.set(restKey(w.mode), fit); restAdd(w.all.slice(had, fit), w.mode, had); }
  requestAnimationFrame(() => { if (restWait === w) restT = setTimeout(() => { if (restWait === w) drawRest(); }, 40); });   // the first screen is out before the page gets busy again
}
function drawRest(){
  const w = restWait; if (!w) return;
  restDrop();
  const items = $("items"); if (!items || drawnAs !== w.drawing) return;
  const had = items.children.length;
  // the same links as were counted when it was drawn, without any that have gone since
  restAdd(w.all.slice(had), w.mode, had);
  if (w.more > 0) items.insertAdjacentHTML("afterend", '<button class="btn more-btn" data-act="showMore">Show ' + Math.min(120, w.more) + ' more</button>');
  watchMore();
}
// The next batch is added to the end as you near it, leaving what is already on screen alone.
function moreLinks(){
  const items = $("items"), btn = document.querySelector("#content .more-btn");
  if (!items || !btn) return;
  const list = visibleLinks(), mode = layoutMode();
  const canPin = !query && (view.t === "all" || view.t === "folder" || view.t === "inbox");
  const rest = canPin && (reordering || list.some(l => l.pin)) ? list.filter(l => !l.pin) : list;
  const have = new Set([...items.children].map(el => el.dataset.id));
  shown += 120;
  const add = rest.slice(0, shown).filter(l => !have.has(l.id));
  const old = items.children.length;
  items.insertAdjacentHTML("beforeend", add.map(mode === "list" ? rowHtml : mode === "grid" ? tileHtml : cardHtml).join(""));
  if (reordering) [...items.children].slice(old).forEach(el => el.insertAdjacentHTML("afterbegin", '<span class="grip" aria-label="Drag to move">' + GRIP + '</span>'));
  if (rest.length > shown) btn.textContent = "Show " + Math.min(120, rest.length - shown) + " more"; else btn.remove();
}
// the button is still there to tap, but it is pressed for you a good way before it comes into view
const moreWatch = window.IntersectionObserver ? new IntersectionObserver(es => {
  const e = es[es.length - 1]; if (!e.isIntersecting) return;
  moreWatch.disconnect(); moreLinks(); watchMore();
}, { root: $("content"), rootMargin: "0px 0px 900px 0px" }) : null;
function watchMore(){ if (!moreWatch) return; moreWatch.disconnect(); const b = document.querySelector("#content .more-btn"); if (b) moreWatch.observe(b); }
function renderSel(){
  // here rather than in syncSel only, because a redraw keeps the old Pinned row with whatever marks it had
  document.querySelectorAll("#content .tile[data-id], #content .card[data-id], #content .row[data-id], #content .nte-c[data-id]").forEach(el => el.classList.toggle("sel", sel.has(el.dataset.id)));
  $("selbar").classList.toggle("trs-bar", trashOn());
  if (trashOn()) { trashBar($("selbar")); return; }
  if (notesOn()) { ntBar($("selbar")); return; }
  const bar = $("selbar"), selL = db.links.filter(l => sel.has(l.id));
  // a ticked link that has gone since, deleted from its own menu say, no longer counts
  if (selL.length < sel.size) { const there = new Set(selL.map(l => l.id)); [...sel].forEach(id => there.has(id) || sel.delete(id)); if (!sel.size && !selManual) selecting = false; }
  document.body.classList.toggle("selecting", selecting);
  document.querySelectorAll('[data-act="select"]').forEach(b => b.classList.toggle("on", selecting));
  if (!selecting) { bar.hidden = true; return; }
  bar.hidden = false;
  const vis = visibleLinks(true), allSel = vis.length > 0 && vis.every(l => sel.has(l.id));
  const pinnedN = selL.filter(l => l.pin).length;
  const unpinMode = pinnedN * 2 > selL.length;   // mostly pinned: the button unpins, otherwise it pins
  const pinName = (unpinMode ? "Unpin" : "Pin") + (pinnedN > 0 && pinnedN < selL.length ? " " + (unpinMode ? pinnedN : selL.length - pinnedN) : "");
  const priv = selL.length ? selL.every(isPrivLink) : inPriv();   // private links can't go on the reading list
  bar.classList.toggle("slx-six", priv);
  const b = (act, ic, nm) => '<button class="icon-btn" data-sel="' + act + '" aria-label="' + nm + '" title="' + nm + '"' + (act !== "all" && !selL.length ? " disabled" : "") + '>' + ic + '<span>' + nm + '</span></button>';
  bar.innerHTML = '<button class="icon-btn" data-sel="cancel" aria-label="Cancel">' + IC.x + '</button><span class="cnt">' + sel.size + '<span class="w"> selected</span></span>' +
    b("all", IC.select, allSel ? "None" : "All") + b("open", IC.tabs, "Open") + b("move", IC.folder, "Move") + b("tag", IC.tag, "Tag") + (priv ? "" : b("read", IC.later, "Reading")) + b("pin", IC.pin, pinName) + b("del", IC.trash, "Delete");
}
function render(){
  const q = $("q"); if (q.value !== query) q.value = query;
  $("qClear").hidden = !query;
  if (!query) searchHere = null;
  $("q").placeholder = view.t === "vault" ? vSearchHint() : view.t === "trash" ? "Search Trash" : view.t === "notes" ? "Search notes" : inPriv() ? "Search Private" : innerWidth < 560 ? "Search links" : "Search links, tags and notes";
  document.body.classList.toggle("vaultview", view.t === "vault");
  ntFab();
  renderSide(); renderMain(); renderSel();
  if (resAgain) resAgain();
}

// ---- selecting ----
function clearSel(){ sel.clear(); selecting = false; selManual = false; }
// Changes the marks in place so the icons are not rebuilt (rebuilding them made some flicker)
function syncSel(){ renderSel(); }
function startSel(id){ if (reordering) toggleReorder(); selecting = true; selManual = !id; if (id) sel.add(id); syncSel(); try { navigator.vibrate && navigator.vibrate(12); } catch (e) {} }
function toggleSel(id){ if (sel.has(id)) sel.delete(id); else sel.add(id); if (!sel.size && !selManual) selecting = false; syncSel(); }
// ticked, but not in the list on screen, because of a search made since
function awayN(list){ const on = new Set(list.map(l => l.id)); return [...sel].filter(id => !on.has(id)).length; }
// in the order they are on screen, the ones out of view last
function selected(){
  const list = visibleLinks(), top = $("pinStrip") ? list.filter(l => l.pin).concat(list.filter(l => !l.pin)) : list;
  const at = new Map(top.map((l, i) => [l.id, i])), n = l => at.has(l.id) ? at.get(l.id) : at.size;
  return db.links.filter(l => sel.has(l.id)).sort((a, b) => n(a) - n(b));
}
async function selAction(a){
  if (notesOn()) return ntSel(a);
  if (trashOn()) return trashSel(a);
  const L = selected();
  if (a === "cancel") { clearSel(); render(); return; }
  if (a === "all") { const vis = visibleLinks(true); if (vis.length && vis.every(l => sel.has(l.id))) vis.forEach(l => sel.delete(l.id)); else vis.forEach(l => sel.add(l.id)); syncSel(); return; }
  if (!L.length) return;
  if (a === "open") {
    const went = await openMany(L, true); if (!went) return;
    went.forEach(l => sel.delete(l.id));
    if (sel.size) toast(went.length + " opened, " + sel.size + " still selected"); else clearSel();
    render();
  } else if (a === "move") {
    moveDialog(L);
  } else if (a === "tag") {
    selTags(L);
  } else if (a === "read") {
    selReading(L);
  } else if (a === "pin") {
    const on = !(L.filter(l => l.pin).length * 2 > L.length);   // same rule as the button label
    const ch = L.filter(l => !!l.pin !== on); clearSel(); withUndo((on ? "Pinned " : "Unpinned ") + plural(ch.length, "link"), () => ch.forEach(l => { l.pin = on; }));
  } else if (a === "del") {
    const away = awayN(visibleLinks(true)), noTrash = L.filter(isPrivLink).length;
    if (!(await confirmBox("Delete " + plural(L.length, "link") + "?", (noTrash === L.length ? "Private links don’t go to Trash." : (L.length === 1 ? "It goes" : "They go") + " to Trash" + (noTrash ? ", except the private ones." : ".")) + " You can undo right after." + (away ? " " + (away === 1 ? "1 of them isn’t" : away + " of them aren’t") + " in the list on screen." : ""), "Delete", true))) return;
    const out = new Set(sel); if (!out.size) return;   // the Private folder locked while it was asking
    clearSel(); withUndo("Deleted " + plural(L.length, "link"), () => { trashLinks(L); db.links = db.links.filter(l => !out.has(l.id)); });
  }
}

// The tags of the chosen links in one list: a tick for all of them, a line for some of them. New ones are typed at the top.
function selTags(L, done){   // links, or notes: then done is called after saving
  const low = t => t.toLowerCase(), names = new Map(), start = new Map();
  allTags().forEach(t => names.set(low(t.name), t.name));
  L.forEach(l => l.tags.forEach(t => { const k = low(t); if (!names.has(k)) names.set(k, t); start.set(k, (start.get(k) || 0) + 1); }));
  const now1 = new Map([...names.keys()].map(k => [k, start.get(k) === L.length ? "all" : start.get(k) ? "some" : ""])), was = new Map(now1);
  // the ones they have come first, and nothing changes place while ticking
  const order = [...names.keys()].sort((a, b) => !!start.get(b) - !!start.get(a));
  const m = modal({ title: "Tags", icon: IC.tag, sub: done ? L.length === 1 ? ntName(L[0]) : plural(L.length, "note") : L.length === 1 ? L[0].title || domain(L[0].url) : plural(L.length, "link"), body:
    '<div class="fdx-bar"><input class="field" id="stNew" maxlength="200" placeholder="' + (names.size ? "Find or add a tag" : "Add a tag") + '" aria-label="Find or add a tag" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="done"></div><div class="fchecks fdx-list"></div>',
    actions: [{ label: "Cancel", fn: () => { m.leave(); return false; } }, { id: "stOk", label: "Save", cls: "pri", fn: save }] });
  if (L.some(l => isPrivLink(l) || l.priv)) m.shows = () => true;
  const box = m.body.querySelector("#stNew"), rows = m.body.querySelector(".fdx-list");
  const fresh = () => [...new Map(box.value.split(",").map(canonTag).filter(Boolean).map(t => [low(t), t])).values()].filter(t => !names.has(low(t)));
  const diff = () => [...now1].filter(([k, v]) => v !== (was.get(k) || ""));
  m.dirty = () => diff().length > 0 || !!fresh().length;
  function draw(){
    const k = fold(box.value.split(",").pop().replace(/^\s*#/, "")).trim(), add = fresh();
    const list = order.filter(x => !k || fold(names.get(x)).includes(k));
    rows.innerHTML = (add.length ? '<button type="button" class="fck new" data-new><i>+</i><span class="nm">Add ' + esc(add.map(t => "“" + t + "”").join(", ")) + '</span></button>' : "") +
      list.map(x => { const v = now1.get(x), n = start.get(x) || 0; return '<button type="button" class="fck' + (v ? " on" : "") + (v === "some" ? " fdx-some" : "") + '" data-k="' + esc(x) + '" role="checkbox" aria-checked="' + (v === "all" ? "true" : v ? "mixed" : "false") + '"><i>' + (v === "some" ? '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round"><path d="M6 12h12"/></svg>' : IC.check) + '</i><span class="nm">' + esc(names.get(x)) + '</span>' + (v === "some" ? '<em>' + n + " of " + L.length + '</em>' : "") + '</button>'; }).join("") ||
      '<p class="muted fdx-none">No tags yet</p>';
    m.foot.querySelector("#stOk").disabled = !m.dirty();
  }
  function take(){
    fresh().forEach(t => { const k = low(t); names.set(k, t); order.unshift(k); now1.set(k, "all"); });
    // a tag typed in full that is there already is ticked
    box.value.split(",").map(canonTag).filter(Boolean).forEach(t => { if (now1.has(low(t))) now1.set(low(t), "all"); });
    box.value = ""; draw(); rows.scrollTop = 0;
  }
  function save(){
    if (fresh().length) take();
    const ch = diff(); if (!ch.length) return false;
    withUndo(L.length === 1 ? "Tags saved" : "Tags saved on " + plural(L.length, done ? "note" : "link"), () => L.forEach(l => { if (done) l.mt = now(); ch.forEach(([k, v]) => {
      if (!v) l.tags = l.tags.filter(x => low(x) !== k); else if (!hasTag(l, k)) l.tags.push(names.get(k));
    }); }));
    if (done) done();
    if (selecting) { clearSel(); render(); }
  }
  rows.addEventListener("click", e => {
    if (e.target.closest("[data-new]")) { take(); return; }
    const b = e.target.closest("[data-k]"); if (!b) return;
    const k = b.dataset.k, v = now1.get(k);
    // some, then all, then none, and back to how it was
    now1.set(k, v === "some" ? "all" : v === "all" ? "" : was.get(k) === "some" ? "some" : "all");
    draw();
  });
  box.addEventListener("input", draw);
  box.addEventListener("keydown", e => { if (e.key === "Enter") { e.preventDefault(); if (box.value.trim()) take(); else box.blur(); } });
  draw(); kdsGrip(rows);
  requestAnimationFrame(() => { rows.style.minHeight = Math.max(100, rows.offsetHeight) + "px"; });
}
function selReading(L){
  L = L.filter(l => !isPrivLink(l));
  const out = L.filter(l => !l.later), unread = L.filter(l => l.later && !l.read), read = L.filter(l => l.later && l.read), inl = L.filter(l => l.later);
  const go = (list, label, fn) => () => rlDo(list, label.replace("#", plural(list.length, "link")), fn);
  menuSheet("Reading list", [
    out.length ? { icon: IC.later, label: "Add to reading list", small: String(out.length), fn: go(out, "Added # to the reading list", l => rlSet(l, true)) } : null,
    unread.length ? { icon: IC.check, label: "Mark as read", small: String(unread.length), fn: go(unread, "Marked # as read", l => rlRead(l, true)) } : null,
    read.length ? { icon: IC.later, label: "Mark as unread", small: String(read.length), fn: go(read, "Marked # as unread", l => rlRead(l, false)) } : null,
    inl.length ? { icon: IC.x, label: "Remove from reading list", small: String(inl.length), fn: go(inl, "Removed # from the reading list", l => rlSet(l, false)) } : null
  ]);
}

// ---- opening ----
function chooseOpenHow(n, priv){
  return new Promise(res => {
    const m = menuSheet("Open " + plural(n, "link"), [
      { icon: IC.tabs, label: priv ? "In private tabs, one each" : "In KlickDock, one tab each", fn: () => res("internal") },
      { icon: IC.ext, label: "In external browser", fn: () => res("external") }
    ]);
    if (priv) m.shows = () => true;
  });
}
// gives back the ones it opened, or nothing when it was cancelled
async function openMany(L, ticked){
  if (!L.length) return;
  const m = db.settings.openMode;
  const how = m === "external" || m === "internal" ? m : await chooseOpenHow(L.length, L.every(isPrivLink));
  if (!how || !L.every(l => byId(l.id))) return;   // the Private folder locked while it was asking
  const cap = how === "external" ? 10 : 40, over = L.length > cap;
  if (how === "external" ? L.length > 3 : L.length > 12) {
    const ok = await confirmBox("Open " + (over ? "the first " + cap : "all " + L.length) + " links?", (how === "external" ? "Each one opens in your external browser." : L.every(isPrivLink) ? "They open as private tabs in the built-in browser." : "They open as tabs in the built-in browser.") + (over ? ticked ? " The rest stay selected, for another go." : " The rest are left out. Open them in another go." : ""), "Open", false);
    if (!ok) return;
  }
  const part = L.slice(0, cap);
  if (how !== "external" && part.every(isPrivLink)) openPrivTabs(part.map(l => l.url));
  else if (NATIVE) nat(how === "external" ? "openExternalMany" : "openInternalMany", JSON.stringify(part.map(l => ({ url: l.url, title: l.title }))));
  else part.slice(0, 8).forEach(l => window.open(l.url, "_blank", "noopener"));
  part.forEach(markOpened); persist();
  return part;
}
function markOpened(l){ l.opened = now(); l.n = (l.n || 0) + 1; rlRead(l, true); }
function effectiveMode(l){ return l.openIn !== "default" ? l.openIn : db.settings.openMode; }
function openLink(l, how){
  how = how || effectiveMode(l);
  if (how === "ask") { openAsk(l); return; }
  markOpened(l); persist(1500);   // only a counter, so the page being opened goes first
  if (how === "external") openExternal(l.url); else if (isPrivLink(l) && how !== "normal") openPrivTabs([l.url]); else openInternal(l.url, l.title);
  setTimeout(render, 250);
}
// A private link opens in a private tab. The normal tab is there for sites that need you signed in
const openRows = l => isPrivLink(l) ? [{ icon: IC.lock, label: "Open in a private tab", fn: () => openLink(l, "internal") }, { icon: IC.tabs, label: "Open in a normal tab", fn: () => openLink(l, "normal") }]
  : [{ icon: IC.tabs, label: "Open in KlickDock", fn: () => openLink(l, "internal") }];
function openAsk(l){
  const m = menuSheet(l.title || domain(l.url), [
    ...openRows(l),
    { icon: IC.ext, label: "Open in external browser", fn: () => openLink(l, "external") }
  ], l.url);
  if (isPrivLink(l)) m.shows = () => true;
}
// false too when the folder locked while it was asking
const askPrivDel = async l => await confirmBox("Delete this private link?", "Private links don’t go to Trash. You can undo right after.", "Delete", true) && !!byId(l.id);
function linkMenu(l, btn){
  const m = menuSheet(l.title || domain(l.url), [
    ...openRows(l),
    { icon: IC.ext, label: "Open in external browser", fn: () => openLink(l, "external") },
    "-",
    { icon: IC.edit, label: "Edit", fn: () => openEditor(l) },
    { icon: IC.pin, label: l.pin ? "Unpin" : "Pin", fn: () => { l.pin = !l.pin; persist(); render(); toast(l.pin ? "Pinned" : "Unpinned"); } },
    isPrivLink(l) ? null : { icon: IC.later, label: l.later ? "Remove from reading list" : "Add to reading list", fn: () => { const on = !l.later; rlDo([l], on ? "Added to the reading list" : "Removed from the reading list", x => rlSet(x, on)); } },
    l.later ? { icon: IC.check, label: l.read ? "Mark as unread" : "Mark as read", fn: () => { const r = !l.read; rlDo([l], r ? "Marked as read" : "Marked as unread", x => rlRead(x, r)); } } : null,
    { icon: IC.folder, label: "Folders", small: l.folder ? folderName(l.folder) + ((l.xf || []).length ? " +" + l.xf.length : "") : "", fn: async () => { const ids = await pickFolders("Folders", fids(l)); if (ids && ids.join() !== fids(l).join()) withUndo("Folders saved", () => setFolders(l, ids)); } },
    { icon: IC.tag, label: "Tags", small: l.tags.length ? l.tags[0].slice(0, 20) + (l.tags.length > 1 ? " +" + (l.tags.length - 1) : "") : "", fn: () => selTags([l]) },
    ntMenuRow(l),
    "-",
    { icon: IC.copy, label: "Copy link", fn: () => copyText(l.url, "Link copied") },
    { icon: IC.share, label: "Share", fn: () => shareLink(l) },
    { icon: IC.refresh, label: "Check this link", fn: () => checkOne(l) },
    isMoved(l) ? { icon: IC.link, label: sameAs(l, l.st.to) ? "Merge with the saved copy" : "Use the new address", fn: () => { moveLink(l, l.st.to); } } : null,
    "-",
    { icon: IC.trash, label: "Delete", danger: true, fn: async () => {
      if (isPrivLink(l) && !(await askPrivDel(l))) return;
      withUndo("Link deleted", () => { trashLinks([l]); db.links = db.links.filter(x => x.id !== l.id); });
    } }
  ], l.url, null, btn);
  if (isPrivLink(l)) m.shows = () => true;
  // the header shows the link's own icon (the chosen one first), its letter if there is none, and the rows get icon tiles
  m.el.classList.add("lt-menu");
  const pic = l.ico || okPic(l.icon);
  m.el.querySelector(".kw-tile").innerHTML = "<b>" + esc(letter(l)) + "</b>" + (pic ? '<img class="fb' + (l.ico ? " lt-own" : "") + '" src="' + esc(pic) + '" alt="" referrerpolicy="no-referrer">' : "");
}

function folderMenu(f, held){
  const m = menuSheet(f.name, [
    { icon: IC.edit, label: "Rename", fn: () => folderAct(f, "ren") },
    { icon: IC.folderPlus, label: "New subfolder", fn: () => folderAct(f, "sub") },
    { icon: IC.moveto, label: "Move", fn: () => folderAct(f, "mov") },
    "-",
    { icon: IC.trash, label: "Delete", danger: true, fn: () => folderAct(f, "del") }
  ]);
  litWhile(m, held);
}
// what was held stays lit while its menu is up, so it is clear which one is being changed
function litWhile(m, held){
  if (held) { held.classList.add("kf-held"); const shut = m.close; m.close = v => { held.classList.remove("kf-held"); shut(v); }; }
}

// ---- the clipboard offer ----
let clipSeen = lsGet("kd.clipSeen", "");
const inPrivate = u => { const k = normKey(u); return privateLinksNow().some(l => normKey(l.url) === k); };
function checkClipboard(){
  if (!NATIVE || !db.settings.clip || typeof Android.clipboard !== "function") return;
  let t = ""; try { t = String(Android.clipboard() || "").trim(); } catch (e) {}
  if (!/^https?:\/\/\S+$/i.test(t) || t === clipSeen) return;
  const u = cleanUrl(t); if (!u || findByUrl(u) || inPrivate(u)) return;   // one that is in the Private folder is not named on this page
  clipOffer = u; renderClip();
}
let clipOffer = "";
function renderClip(){
  const host = $("clipHost"); if (!host) return;
  if (!clipOffer || findByUrl(clipOffer) || inPriv()) { host.innerHTML = ""; return; }
  host.innerHTML = '<div class="banner">' + IC.clip + '<div class="bt"><b>' + esc(domain(clipOffer)) + '</b><span class="muted">' + (view.t === "later" ? "Link on your clipboard. Read it later?" : "Link on your clipboard. Save it?") + '</span></div><button class="btn sm pri" data-act="clipSave">Save</button><button class="icon-btn" data-act="clipNo" aria-label="Dismiss" style="width:36px;height:36px">' + IC.x + '</button></div>';
}
function clipDismiss(){ clipSeen = clipOffer; lsSet("kd.clipSeen", clipSeen); clipOffer = ""; renderClip(); }

// ---- events ----
let pressT = 0, pressId = "", pressX = 0, pressY = 0, swallow = false;
function bindList(){
  const c = $("content");
  initReorder(); initFolderReorder(); initPinch(); initSwipeSel();
  c.addEventListener("click", e => {
    if (swallow) { swallow = false; return; }
    const tb = e.target.closest("[data-tact]"); if (tb && !(selecting && tb.closest(".row"))) { const r = tb.closest("[data-id]"); trashAct(tb.dataset.tact, r && r.dataset.id); return; }
    if (ntTap(e)) return;
    const act = e.target.closest("[data-act]");
    const item = e.target.closest("[data-id]");
    if (act && act.dataset.act !== "menu") { listAct(act.dataset.act); return; }
    const go = e.target.closest("[data-go]"); if (go) { setView(go.dataset.go, go.dataset.id); return; }
    const lay = e.target.closest("[data-layout]");
    if (lay) { setLayout(lay.dataset.layout); persist(); render(); return; }
    if (!item || reordering) return;
    if (!selecting && e.target.closest(".flags")) return;   // a tap on the badges, or the space between them, doesn't open the link
    if (!selecting && item.classList.contains("tile") && e.target === item && !nearTileContent(e, item)) return;   // launcher tiles: only a little room around the icon and name counts
    if (trashOn()) { const x = trashItem(item.dataset.id); if (!x) return; if (selecting) toggleSel(x.l.id); else if (act) trashMenu(x, act); else trashPeek(x.l); return; }
    if (notesOn()) { if (selecting) toggleSel(item.dataset.id); else ntOpen(ntById(item.dataset.id)); return; }
    const l = byId(item.dataset.id); if (!l) return;
    if (act && act.dataset.act === "menu" && !selecting) { linkMenu(l, act); return; }   // while selecting the menu button is the tick
    if (selecting) toggleSel(l.id); else openLink(l);
  });
  c.addEventListener("change", e => { if (e.target.id === "ntSort") { db.settings.noteSort = e.target.value; toTop(); persist(); render(); return; }
    if (e.target.id === "sortSel") { setSort(e.target.value); toTop(); persist(); render(); } });
  c.addEventListener("contextmenu", e => { if (reordering) { e.preventDefault(); return; } const item = e.target.closest("[data-id]"); if (item) { e.preventDefault(); if (lastPointer === "touch" || swallow) return; if (trashOn()) { const x = trashItem(item.dataset.id); if (x) trashMenu(x); return; } if (notesOn()) { startSel(item.dataset.id); return; } const l = byId(item.dataset.id); if (l) linkMenu(l); } });
  let lastPointer = "";
  c.addEventListener("pointerdown", e => {
    lastPointer = e.pointerType;
    swallow = false;   // a new touch is never the tail of a long press, even when Android ended that one without lifting
    if (reordering) return;
    const item = e.target.closest("[data-id]"); if (!item || e.target.closest("[data-act], [data-tact]") || e.button > 0) return;
    if (item.classList.contains("tile") && e.target === item && !nearTileContent(e, item)) return;
    pressId = item.dataset.id; pressX = e.clientX; pressY = e.clientY;
    clearTimeout(pressT);
    pressT = setTimeout(() => { if (pressId) { swallow = true; if (!selecting) startSel(pressId); else toggleSel(pressId); dsHeld(pressId); pressId = ""; } }, 340);
  });
  const cancel = () => { clearTimeout(pressT); pressId = ""; };
  c.addEventListener("pointermove", e => { if (pressId && (Math.abs(e.clientX - pressX) > 8 || Math.abs(e.clientY - pressY) > 8)) cancel(); });
  c.addEventListener("pointerup", () => { cancel(); setTimeout(() => { swallow = false; }, 60); });
  c.addEventListener("pointercancel", cancel);
  c.addEventListener("scroll", cancel, { passive: true });
  c.addEventListener("keydown", e => { if (e.key === "Enter" && !reordering && e.target.classList.contains("tile")) { const l = byId(e.target.dataset.id); if (l) selecting ? toggleSel(l.id) : openLink(l); } });

  { let fT = 0, fId = "", fX = 0, fY = 0, fDone = false; const side = $("side");
    const fCancel = () => { clearTimeout(fT); fId = ""; };
    side.addEventListener("pointerdown", e => {
      const it = e.target.closest('[data-view="folder"], [data-view="tag"]'); if (!it || e.button > 0 || folderReordering || e.target.closest(".fc-tog")) return;
      fId = it.dataset.id; fX = e.clientX; fY = e.clientY; fDone = false; clearTimeout(fT);
      fT = setTimeout(() => { fId = ""; fDone = sideMenu(it); }, 480);
    });
    side.addEventListener("pointermove", e => { if (fId && (Math.abs(e.clientX - fX) > 8 || Math.abs(e.clientY - fY) > 8)) fCancel(); });
    side.addEventListener("pointerup", fCancel); side.addEventListener("pointercancel", fCancel); side.addEventListener("scroll", fCancel, { passive: true });
    const sideMenu = it => {
      if (it.dataset.view === "tag") { tagMenu(it.dataset.id, it); return true; }
      const f = folderById(it.dataset.id); if (f && f.id !== PRIV) folderMenu(f, it);
      return !!f;
    };
    // a finger held down is dealt with above, this is the right button of a mouse
    side.addEventListener("contextmenu", e => { const it = e.target.closest('[data-view="folder"], [data-view="tag"]'); if (!it) return; e.preventDefault(); if (e.pointerType === "mouse" && !folderReordering) sideMenu(it); });
    side.addEventListener("click", e => { if (fDone) { fDone = false; e.stopPropagation(); e.preventDefault(); } }, true);
  }
  $("side").addEventListener("click", e => {
    const ft = e.target.closest('[data-act="foldTog"]');
    if (ft) { toggleShut(ft.parentElement.dataset.id); renderSide(); return; }
    const pl = e.target.closest('[data-act="lockPrivate"]');
    if (pl) { lockNow(); return; }
    const po = e.target.closest('[data-act="openPrivate"]');
    if (po) { openPrivate(); return; }
    const v = e.target.closest("[data-view]");
    if (v && folderReordering) return;
    if (v) { query = ""; setView(v.dataset.view, v.dataset.id); return; }
    const a = e.target.closest("[data-act]"); if (a) listAct(a.dataset.act);
  });
  $("selbar").addEventListener("click", e => { const b = e.target.closest("[data-sel]"); if (b) selAction(b.dataset.sel); });
  // The side list only changes when a search starts or ends. While typing fast, letters that pile up are searched once.
  let typed = 0;
  $("q").addEventListener("input", e => {
    const text = e.target.value.trim() ? e.target.value : "";   // spaces alone are not a search
    cancelAnimationFrame(typed);
    if (!text) { if (query) endSearch(); return; }
    if (!query) searchBegins();
    query = text; shown = 120; $("qClear").hidden = false;
    typed = requestAnimationFrame(() => { if (drawnSearch !== searchKey()) renderSide(); toTop(); renderMain(); if (selecting) renderSel(); });
  });
  // the search key puts the keyboard away, so the results can be seen
  $("q").addEventListener("keydown", e => { if (e.key === "Enter" && !e.isComposing) { e.preventDefault(); if (query) $("q").blur(); } });
  $("qClear").addEventListener("click", () => { $("q").value = ""; endSearch(); });
  $("fab").addEventListener("click", () => view.t === "notes" ? ntNew() : openEditor(null));
  $("menuBtn").addEventListener("click", openDrawer);
  $("scrim").addEventListener("click", closeDrawer);
  $("toolsBtn").addEventListener("click", toolsMenu);
}
function applyOrder(ids){
  const set = new Set(ids), slots = [], byId = new Map(db.links.map(l => [l.id, l]));
  db.links.forEach((l, i) => { if (set.has(l.id)) slots.push(i); });
  ids = [...set].filter(id => byId.has(id));
  slots.forEach((slot, k) => { db.links[slot] = byId.get(ids[k]); });
}
// Going in to move links changes nothing by itself. The order on screen becomes My order once a card has really been moved.
let orderWas = null;
function ownOrder(){
  const sort = sortNow();
  if (!orderWas) orderWas = { ids: db.links.map(l => l.id), key: sortSection(), sort, set: (db.settings.sorts || {})[sortSection()], pins: new Map() };
  if (sort === "mine") return;
  applyOrder(visibleLinks().map(l => l.id)); setSort("mine");
  const s = $("sortSel"); if (s) s.value = "mine";
}
function toggleReorder(){
  if (dragEnd) dragEnd();
  if (!reordering) {
    clearSel();
    reordering = true; orderWas = null;
  } else {
    reordering = false;
    const was = orderWas; orderWas = null;
    if (was) toast(was.sort === "mine" ? "Order saved" : "Saved as My order", { action: "Undo", fn: () => {
      const at = new Map(was.ids.map((id, i) => [id, i])), n = l => at.has(l.id) ? at.get(l.id) : -1;
      db.links.sort((a, b) => n(a) - n(b)); db.settings.sorts = { ...(db.settings.sorts || {}), [was.key]: was.set || was.sort };
      was.pins.forEach((pin, id) => { const l = byId(id); if (l) l.pin = pin; });
      persist(); render();
    } });
  }
  render();
}
// Going in to move folders changes nothing by itself. The order only becomes your own once one has been moved.
function toggleFolderReorder(){
  if (dragEnd) dragEnd();
  folderReordering = !folderReordering;
  renderSide();
}
function ownFolderOrder(){ if (!db.settings.folderMine) { db.folders = folderTree().map(x => x.f); db.settings.folderMine = true; } }
function foldersAz(){
  const order = db.folders.map(f => f.id);
  db.settings.folderMine = false; folderReordering = false; persist(); render();
  toast("Folders sorted A to Z", { action: "Undo", fn: () => {
    db.folders = order.map(folderById).filter(Boolean).concat(db.folders.filter(f => !order.includes(f.id)));
    db.settings.folderMine = true; persist(); render();
  } });
}
function applyFolderOrder(parent, ids){
  const set = new Set(ids), slots = [], byId = new Map(db.folders.map(f => [f.id, f]));
  db.folders.forEach((f, i) => { if (set.has(f.id)) slots.push(i); });
  ids = [...set].filter(id => byId.has(id));   // never the same one twice, that would write it over another
  slots.forEach((slot, k) => { db.folders[slot] = byId.get(ids[k]); });
}
function initFolderReorder(){
  const side = $("side");
  side.addEventListener("pointerdown", e => {
    if (!folderReordering || e.button > 0 || !e.target.closest(".fgrip")) return;   // only the drag icon lifts a folder, so a swipe on the name scrolls
    const el = e.target.closest('[data-view="folder"][data-depth]'); if (!el) return;
    const box = side; e.preventDefault();
    if (dragEnd) dragEnd();
    // where the folder sits now. Both change as it is carried between levels.
    const depthOf = n => +n.dataset.depth; let par = el.dataset.par, dep = depthOf(el), moved = false;
    const items = () => [...box.querySelectorAll('[data-view="folder"]')];
    const blockEnd = n => { let last = n, k = n.nextElementSibling; while (k && k.dataset && k.dataset.view === "folder" && depthOf(k) > depthOf(n)) { last = k; k = k.nextElementSibling; } return last; };
    // the folder's own subfolders stay with it, tucked away while it is carried
    const carried = []; { let k = el.nextElementSibling; while (k && k.dataset && k.dataset.view === "folder" && depthOf(k) > dep) { carried.push(k); k = k.nextElementSibling; } }
    const r0 = el.getBoundingClientRect(), grab = { x: e.clientX - r0.left, y: e.clientY - r0.top };
    let x = e.clientX, y = e.clientY, raf = 0, lock = 0, into = null, dwellEl = null, dwellSince = 0, denyEl = null, over = false;
    carried.forEach(k => { k.style.display = "none"; });
    el.classList.add("dragging"); el.style.transition = "none"; el.style.pointerEvents = "none";
    const place = () => {
      el.style.transform = "none";
      const r = el.getBoundingClientRect();
      el.style.transform = "translate(" + (x - grab.x - r.left) + "px," + (y - grab.y - r.top) + "px) scale(1.03)";
    };
    // it takes the level of the folder it is moved next to
    const relevel = (np, nd) => {
      const shift = nd - dep;
      par = np; dep = nd; el.dataset.par = np; el.dataset.depth = nd; el.style.paddingLeft = folderPad(nd) + "px";
      carried.forEach(k => { k.dataset.depth = depthOf(k) + shift; k.style.paddingLeft = folderPad(depthOf(k)) + "px"; });
    };
    const reorder = (target, after) => {
      const kids = items().filter(k => k !== el && !carried.includes(k));
      const first = new Map(kids.map(k => [k, k.getBoundingClientRect()]));
      let np = target.dataset.par, nd = depthOf(target);
      if (np !== par) {
        // just under an open parent is the first place inside it
        const nx = target.nextElementSibling, open = after && nx && nx.dataset && nx.dataset.view === "folder" && depthOf(nx) > nd;
        if (open) { np = target.dataset.id; nd += 1; target.after(el); } else if (after) blockEnd(target).after(el); else target.before(el);
        relevel(np, nd);
      } else if (after) blockEnd(target).after(el); else target.before(el);
      moved = true;
      kids.forEach(k => { k.style.transition = "none"; k.style.transform = "none"; });
      const last = new Map(kids.map(k => [k, k.getBoundingClientRect()]));
      kids.forEach(k => { const a = first.get(k), b = last.get(k), dy = a.top - b.top; if (Math.abs(dy) > 1) k.style.transform = "translateY(" + dy + "px)"; });
      void box.offsetWidth;
      kids.forEach(k => { if (k.style.transform !== "none") { k.style.transition = "transform .18s ease"; k.style.transform = "none"; } });
      setTimeout(() => kids.forEach(k => { k.style.transition = ""; k.style.transform = ""; }), 220);
      lock = performance.now() + 140;
    };
    let lastT = 0;
    const again = () => { if (!raf && !over) raf = requestAnimationFrame(step); };
    const step = () => {
      raf = 0;
      if (over) return;
      const r = box.getBoundingClientRect(), Z = 80, edge = y < r.top + Z || y > r.bottom - Z;
      box.style.scrollBehavior = "auto";
      const nowT = performance.now(), dt = Math.min(48, nowT - (lastT || nowT - 16.7)); lastT = nowT;
      if (y < r.top + Z) box.scrollTop -= (4 + 12 * Math.min(1, (r.top + Z - y) / Z)) * dt / 16.7;
      else if (y > r.bottom - Z) box.scrollTop += (4 + 12 * Math.min(1, (y - (r.bottom - Z)) / Z)) * dt / 16.7;
      if (!edge) lastT = 0;
      place();
      if (performance.now() >= lock) {
        const under = document.elementFromPoint(x, y), t = under && under.closest('[data-view="folder"]');
        // Holding the finger over the middle of another folder for a moment puts this one inside it. Going past the top or bottom of a folder moves
        // this one there, at that folder's level. Folders on the same level only swap once the finger has gone past the middle, so there is time to hold.
        let want = null, swapT = null, after = false;
        const ok = t && t !== el && !carried.includes(t) && t.dataset.id !== PRIV;
        const sib = ok && t.dataset.par === par && depthOf(t) === dep;
        if (ok) {
          const tr = t.getBoundingClientRect(), fr = (y - tr.top) / tr.height, mid = fr > 0.25 && fr < 0.75;
          const down = !!(el.compareDocumentPosition(t) & Node.DOCUMENT_POSITION_FOLLOWING);
          if (mid && t.dataset.id !== par) {
            if (!sib) want = t;
            else {
              if (dwellEl !== t) { dwellEl = t; dwellSince = performance.now(); setTimeout(() => { again(); }, 300); }
              if (performance.now() - dwellSince >= 280) want = t;
            }
          } else if (!mid) {
            dwellEl = null;
            if (sib) { if (down ? fr >= 0.75 : fr <= 0.25) { swapT = t; after = down; } }
            else { swapT = t; after = fr >= 0.75; }
          }
        } else if (!t) {
          // past the last folder: top level, at the end
          const last = items().filter(k => k !== el && !carried.includes(k) && k.dataset.id !== PRIV).pop();
          if (par && last && y > last.getBoundingClientRect().bottom + 6 && x < box.getBoundingClientRect().right) { blockEnd(last).after(el); relevel("", 0); moved = true; place(); }
        }
        if (!sib) dwellEl = null;
        // the Private folder can't hold folders: say so while the finger is over its middle
        let deny = null;
        const pv = under && under.closest('[data-act="openPrivate"], [data-id="' + PRIV + '"]');
        if (pv && el.dataset.id !== PRIV) { const tr = pv.getBoundingClientRect(), fr = (y - tr.top) / tr.height; if (fr > 0.25 && fr < 0.75) deny = pv; }
        if (deny !== denyEl) { if (denyEl) denyEl.classList.remove("nodrop"); denyEl = deny; if (denyEl) denyEl.classList.add("nodrop"); }
        if (want !== into) { if (into) into.classList.remove("dropin"); into = want; if (into) into.classList.add("dropin"); el.style.opacity = into ? "0.5" : ""; }
        // nothing to do when it is already on that side
        const there = swapT && (after ? swapT.nextElementSibling === el : el.nextElementSibling === swapT) && swapT.dataset.par === par;
        if (!into && swapT && !there) { reorder(swapT, after); place(); }
      }
      // a finger held still right after a move is looked at again once the list has settled
      if (edge || performance.now() < lock) again();
    };
    const move = ev => { x = ev.clientX; y = ev.clientY; again(); };
    const done = () => {
      if (over) return;
      over = true; dragOver();
      window.removeEventListener("pointermove", move); window.removeEventListener("pointerup", done); window.removeEventListener("pointercancel", done);
      cancelAnimationFrame(raf); box.style.scrollBehavior = "";
      el.style.transition = "transform .16s ease"; el.style.transform = "none";
      if (denyEl) {
        // refused: nothing changes, the folder goes back to where it was picked up
        const d = denyEl; d.classList.remove("nodrop");
        toast("Folders can\u2019t go inside the Private folder", { at: d });
        renderSide();
        return;
      }
      const f = folderById(el.dataset.id), to = into ? into.dataset.id : par || null;
      if (into) into.classList.remove("dropin");
      if (!f || !into && !moved) { renderSide(); return; }
      const from = f.parent || null, away = to !== from;
      if (away && folderTwin(f.name, to, f.id)) { toast(folderClash(f.name, to)); renderSide(); return; }
      const before = libSnap(), mine = db.settings.folderMine;
      ownFolderOrder();
      f.parent = to;
      if (into) toggleShut(to, true);
      else applyFolderOrder(par, items().filter(k => k.dataset.par === par && depthOf(k) === dep).map(k => k.dataset.id).filter(i => i !== PRIV));
      persist();
      // the lists are drawn again once the folder has settled
      setTimeout(render, 170);
      if (away) offerFolderBack(before, mine, to ? "Moved into " + folderName(to) : "Moved to the top level");
    };
    window.addEventListener("pointermove", move); window.addEventListener("pointerup", done); window.addEventListener("pointercancel", done);
    dragEnd = done;
    place();
  });
}
// Pinching grows or shrinks the cards or launcher icons under your fingers, packed from the left. One that no longer fits fades in on the next line.
// Each section keeps the size it was left at, on this device. Picking another view puts it back to normal.
let kzSize = {};   // by layoutKey(): { cards, grid }
function kzStore(){ try { localStorage.setItem("kdzoom", JSON.stringify(kzSize)); } catch (e) {} }
function kzForget(key){ delete kzSize[key]; kzStore(); }
function kzApply(){
  const r = document.documentElement.style, set = (k, v) => v ? r.setProperty(k, v) : r.removeProperty(k);
  const own = kzSize[layoutKey()] || {};
  set("--kz-card", own.cards && own.cards + "px"); set("--kz-ck", own.cards && kzCk(own.cards));
  // a pinched launcher keeps that icon size, and its slots share out what is left of the line
  set("--kz-tile", own.grid && kzSlot(own.grid) + "px"); set("--kz-tk", own.grid && kzTk(own.grid));
  // the pinned row is pinched on its own, as cards or as icons
  set("--kz-pin", own.pins && own.pins + "px");
  set("--kz-pinw", own.pinTiles && own.pinTiles + "px"); set("--kz-pk", own.pinTiles && (own.pinTiles / 92).toFixed(3));
}
function kzTk(width){ return Math.min(1.75, Math.max(0.78, width / 98)).toFixed(3); }
// how much a card's menu button gives way on a small card. Half as much as the card does, and it never grows
function kzCk(width){ return Math.min(1, 0.5 + 0.5 * width / (innerWidth > 560 ? 236 : 160)).toFixed(3); }
// the least room an icon of this size needs. Bigger icons need less spare space round them, so more fit on a line
function kzSlot(size){ return Math.round(size > 98 ? 98 + (size - 98) * 0.65 : size); }
function kzGrid(){ return document.querySelector("#content #items.cards, #content #items.grid-tiles") || document.querySelector("#content .cards"); }
// a pinch that starts on the pinned row sizes the pins, which stay in their one line
function kzPins(){
  const strip = $("pinStrip"), first = strip && strip.firstElementChild; if (!first) return null;
  const tiles = !strip.classList.contains("pcards"), w = strip.getBoundingClientRect().width;
  const start = first.getBoundingClientRect().width;
  return { key: layoutKey(), grid: strip, pins: true, tiles, start, size: start, narrowest: tiles ? 76 : 100, widest: tiles ? 150 : Math.max(100, Math.min(320, Math.floor(w - 30))) };
}
function kzPinSize(k, size){
  k.size = size;
  const r = document.documentElement.style;
  if (k.tiles) { r.setProperty("--kz-pinw", size + "px"); r.setProperty("--kz-pk", (size / 92).toFixed(3)); }
  else r.setProperty("--kz-pin", size + "px");
}
// what a pinch is working on: the grid, how wide a card is now, and the narrowest and widest it can go
function kzBegin(){
  const grid = kzGrid(); if (!grid) return null;
  const tiles = grid.classList.contains("grid-tiles"), cs = getComputedStyle(grid), gap = parseFloat(cs.columnGap) || 0;
  const w = grid.getBoundingClientRect().width;   // to the fraction. clientWidth rounds up, and a hair too wide drops a whole column
  const cols = cs.gridTemplateColumns.split(" ");
  // an icon's slot is stretched to fill the line, so a pinch on icons starts from their size, not the slot's width
  const start = tiles ? (kzSize[layoutKey()] || {}).grid || 98 : parseFloat(cols[0]) || 100;
  // the limits are sizes that fill a line exactly, so letting go at either end leaves them where they are
  const fill = n => Math.floor((w - gap * (n - 1)) / n) - 1;
  const most = Math.max(1, Math.floor((w + gap) / ((tiles ? 76 : 130) + gap)));
  const least = Math.min(most, tiles ? Math.ceil((w + gap) / (200 + gap)) : (w > 500 ? 2 : 1));
  const narrowest = tiles ? 76 : fill(most), widest = tiles ? 170 : fill(least);   // icons stay at whatever size they are left at
  return { key: layoutKey(), grid, tiles, gap, w, start, widest, narrowest, size: start, row: cols.length };
}
// at the smallest or largest size the cards are laid out just as they will be left, filling the line
const kzEnd = (k, size) => size <= k.narrowest + 0.5 || size >= k.widest - 0.5;
const kzRow = (k, size) => Math.max(1, Math.floor((k.w + k.gap) / ((k.tiles ? kzSlot(size) : size) + k.gap)));
// gives every card this width. When that changes how many fit on a line, the ones staying on their line glide over
// and the ones changing line fade in where they land, so nothing flies across the other cards
function kzResize(k, size){
  const row = kzRow(k, size), moved = row !== k.row, box = $("content").getBoundingClientRect();
  const seen = el => { const r = el.getBoundingClientRect(); return r.bottom > box.top && r.top < box.bottom ? r : null; };
  // the card at the top stays at the top, so the list doesn't run away while things above it grow
  const all = [...document.querySelectorAll("#content [data-id]")];
  const held = all.find(el => { const r = seen(el); return r && r.top >= box.top - 4; }), top = held && held.getBoundingClientRect().top;
  const was = new Map(), perRow = k.row;
  if (moved) [...k.grid.children].forEach((el, i) => { const r = seen(el); if (r) was.set(el, { r, i }); });
  k.size = size; k.row = row;
  k.grid.style.gridTemplateColumns = k.tiles ? "repeat(auto-fill, minmax(" + kzSlot(size) + "px, 1fr))"
    : kzEnd(k, size) ? "repeat(auto-fill, minmax(" + size + "px, 1fr))" : "repeat(auto-fill, " + size + "px)";
  if (k.tiles) k.grid.style.setProperty("--kz-tk", kzTk(size));   // pinned keeps its own size
  else k.grid.style.setProperty("--kz-ck", kzCk(size));
  if (held && $("content").scrollTop > 0) $("content").scrollBy({ top: held.getBoundingClientRect().top - top, behavior: "instant" });
  if (!was.size || !document.body.animate || matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  was.forEach(({ r: from, i }, el) => {
    el.getAnimations().forEach(a => { if (a.id === "kz") a.cancel(); });
    const to = el.getBoundingClientRect(), dx = from.left - to.left, dy = from.top - to.top;
    if (Math.abs(dx) <= 8 && Math.abs(dy) <= 8) return;
    const same = Math.floor(i / perRow) === Math.floor(i / row);
    el.animate(same ? [{ transform: "translate(" + dx + "px," + dy + "px)" }, { transform: "none" }] : [{ opacity: 0, transform: "scale(.94)" }, { opacity: 1, transform: "none" }], { duration: 230, easing: "cubic-bezier(.25,.8,.25,1)", id: "kz" });
  });
}
// the fingers are up: cards ease to the size that fills the line, and that is what is kept.
// Icon slots already fill the line all through the pinch, so their size is just kept
function kzSettle(k, done){
  const keep = end => {
    (kzSize[k.key] = kzSize[k.key] || {})[k.tiles ? "grid" : "cards"] = end;
    k.grid.style.gridTemplateColumns = "";
    k.grid.style.removeProperty("--kz-tk");
    k.grid.style.removeProperty("--kz-ck");
    kzApply();
    kzStore();
    done();
  };
  if (k.tiles) { keep(Math.floor(k.size)); return; }
  if (kzEnd(k, k.size)) { keep(Math.round(k.size <= k.narrowest + 0.5 ? k.narrowest : k.widest)); return; }
  const most = kzRow(k, k.narrowest), least = Math.min(most, kzRow(k, k.widest));
  const n = Math.min(most, Math.max(least, Math.round((k.w + k.gap) / (k.size + k.gap))));
  const from = k.size, full = (k.w - k.gap * (n - 1)) / n, end = Math.floor(full) - 1, began = performance.now();
  const step = now => {
    const t = Math.min(1, Math.max(0, (now - began) / 180)), size = from + (full - 0.5 - from) * (1 - Math.pow(1 - t, 3));
    if (!k.grid.isConnected) { done(); return; }
    kzResize(k, size);
    if (t < 1) { requestAnimationFrame(step); return; }
    keep(end);
  };
  requestAnimationFrame(step);
}
function initPinch(){
  try { kzSize = JSON.parse(localStorage.getItem("kdzoom")) || {}; } catch (e) {}
  kzApply();
  const c = $("content");
  let pin = null, two = false, settling = false, ended = 0;
  const apart = t => Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY);
  // at the smallest or largest size nothing is touched, so nothing can shift
  const draw = () => { if (!pin) return; pin.raf = 0;
    const off = Math.abs(pin.want - pin.k.size);
    if (pin.k.pins) { if (off >= 1) { pin.changed = true; kzPinSize(pin.k, pin.want); } return; }
    if (pin.k.grid.isConnected && (off >= 2.5 || pin.changed && off && kzEnd(pin.k, pin.want))) { pin.changed = true; kzResize(pin.k, pin.want); } };
  const lift = e => {
    // only the lift that ends a pinch holds taps back. An ordinary tap must go through
    if (two) { ended = Date.now(); if (!e.touches.length) two = false; }
    if (!pin || e.touches.length >= 2) return;
    const p = pin; pin = null; settling = true;
    cancelAnimationFrame(p.raf);
    if (!p.changed) { settling = false; c.style.overflowAnchor = ""; return; }
    if (p.k.pins) {
      (kzSize[p.k.key] = kzSize[p.k.key] || {})[p.k.tiles ? "pinTiles" : "pins"] = Math.round(p.k.size);
      kzApply(); kzStore(); settling = false; c.style.overflowAnchor = ""; return;
    }
    kzSettle(p.k, () => { settling = false; c.style.overflowAnchor = ""; });
  };
  c.addEventListener("touchstart", e => {
    if (e.touches.length === 1) two = false;   // a fresh touch is never part of the last pinch
    if (e.touches.length !== 2 || reordering || settling || pin) return;
    const k = e.touches[0].target.closest("#pinStrip") ? kzPins() : kzBegin(); if (!k) return;
    e.preventDefault();
    c.dispatchEvent(new PointerEvent("pointercancel"));   // two fingers are never a long press
    c.style.overflowAnchor = "none";
    pin = { k, from: apart(e.touches) || 1, want: k.start, raf: 0 };
    two = true;
  }, { passive: false });
  c.addEventListener("touchmove", e => {
    if (!pin || e.touches.length !== 2) return;
    if (e.cancelable) e.preventDefault();   // or the list scrolls under the pinch
    pin.want = Math.min(pin.k.widest, Math.max(pin.k.narrowest, pin.k.start * apart(e.touches) / pin.from));
    if (!pin.raf) pin.raf = requestAnimationFrame(draw);
  }, { passive: false });
  c.addEventListener("touchend", lift, { passive: true });
  c.addEventListener("touchcancel", lift, { passive: true });
  c.addEventListener("click", e => { if (Date.now() - ended < 350) { e.stopPropagation(); e.preventDefault(); } }, true);   // nor a tap that opens a link
}
// Dragging a finger across links selects the run between where it started and where it is now, like a photo gallery.
// It starts from a hold, or from a sideways swipe while already selecting, so up and down still scrolls.
let dsel = null, dsHeld = () => {};
function initSwipeSel(){
  const c = $("content");
  let touch = null;   // the one finger now down on a link: { id, x, y }
  const begin = (id, on, x, y) => { dsel = { on, x, y, mx: x, my: y, sx: x, sy: y, moved: false, raf: 0 }; };
  const bounds = () => { const r = c.getBoundingClientRect(), bar = $("selbar"); return { top: r.top, bottom: bar.hidden ? r.bottom : Math.min(r.bottom, bar.getBoundingClientRect().top) }; };
  // marks just the links the finger passes over, the ones between two touch reports included
  const mark = () => {
    const d = dsel, b = bounds(), steps = Math.max(1, Math.ceil(Math.hypot(d.x - d.mx, d.y - d.my) / 16));
    const strip = $("pinStrip"), r = strip && strip.getBoundingClientRect();
    let changed = false;
    for (let i = 1; i <= steps; i++) {
      let x = d.mx + (d.x - d.mx) * i / steps; const y = d.my + (d.y - d.my) * i / steps;
      // a finger past either end of the pinned row counts as on its last card there, so none slip by while the row scrolls
      if (r && y >= r.top && y <= r.bottom) x = Math.min(r.right - 4, Math.max(r.left + 4, x));
      const under = document.elementFromPoint(x, Math.min(b.bottom - 2, Math.max(b.top + 2, y)));
      const el = under && under.closest(".tile[data-id], .card[data-id], .row[data-id], .nte-c[data-id]");
      if (!el || !c.contains(el) || sel.has(el.dataset.id) === d.on) continue;
      sel[d.on ? "add" : "delete"](el.dataset.id); changed = true;
    }
    d.mx = d.x; d.my = d.y;
    if (!changed) return;
    syncSel();
    try { navigator.vibrate && navigator.vibrate(5); } catch (e) {}
  };
  // near the top or bottom the list scrolls by itself, faster the closer the finger is
  const roll = () => {
    if (!dsel) return;
    const b = bounds(), edge = 70, over = dsel.y < b.top + edge ? dsel.y - (b.top + edge) : dsel.y > b.bottom - edge ? dsel.y - (b.bottom - edge) : 0;
    if (over && Math.sign(over) * (dsel.y - dsel.sy) > 24) { c.scrollBy({ top: Math.max(-edge, Math.min(edge, over)) / 5, behavior: "instant" }); mark(); }   // only when heading that way, not for a swipe along the top row
    // the same sideways in the pinned row, which a swipe no longer scrolls while selecting
    const strip = $("pinStrip"), r = strip && strip.getBoundingClientRect();
    if (r && dsel.moved && dsel.y >= r.top && dsel.y <= r.bottom) {
      const side = 56, past = dsel.x < r.left + side ? dsel.x - (r.left + side) : dsel.x > r.right - side ? dsel.x - (r.right - side) : 0;
      if (past && Math.sign(past) * (dsel.x - dsel.sx) > 24) { strip.scrollBy({ left: Math.max(-side, Math.min(side, past)) / 6, behavior: "instant" }); mark(); }
    }
    dsel.raf = requestAnimationFrame(roll);
  };
  const end = () => {
    touch = null;
    if (!dsel) return;
    cancelAnimationFrame(dsel.raf); dsel = null;
    if (!sel.size && !selManual && selecting) { selecting = false; syncSel(); }
  };
  dsHeld = id => { if (!touch || touch.id !== id) return; begin(id, sel.has(id), touch.x, touch.y); dsel.raf = requestAnimationFrame(roll); };
  c.addEventListener("touchstart", e => {
    end();
    if (e.touches.length !== 1 || reordering) return;
    const item = e.target.closest("[data-id]"); if (!item || !selecting && e.target.closest("[data-act]")) return;
    const t = e.touches[0];
    touch = { id: item.dataset.id, x: t.clientX, y: t.clientY };
  }, { passive: true });
  c.addEventListener("touchmove", e => {
    if (!touch || e.touches.length !== 1) { end(); return; }
    const x = e.touches[0].clientX, y = e.touches[0].clientY;
    if (!dsel) {
      const dx = Math.abs(x - touch.x), dy = Math.abs(y - touch.y);
      if (!selecting || Math.max(dx, dy) <= 8) return;
      if (dx <= dy) { touch = null; return; }   // that's a scroll
      c.dispatchEvent(new PointerEvent("pointercancel"));   // nor a hold
      begin(touch.id, !sel.has(touch.id), x, y);
      sel[dsel.on ? "add" : "delete"](touch.id); syncSel();
      dsel.mx = touch.x; dsel.my = touch.y;   // from where the swipe started
      dsel.moved = true; dsel.raf = requestAnimationFrame(roll);
    }
    if (e.cancelable) e.preventDefault();   // the finger is selecting now, not scrolling
    dsel.x = x; dsel.y = y;
    if (Math.abs(x - dsel.sx) > 8 || Math.abs(y - dsel.sy) > 8) dsel.moved = true;
    if (dsel.moved) mark();
  }, { passive: false });
  c.addEventListener("touchend", end, { passive: true });
  c.addEventListener("touchcancel", end, { passive: true });
  c.addEventListener("dragstart", e => e.preventDefault());   // or a held picture gets picked up instead
}
function initReorder(){
  const c = $("content");
  c.addEventListener("pointerdown", e => {
    const grip = e.target.closest(".grip"); if (!grip || !reordering) return;
    let el = grip.parentElement, box = el.parentElement; if (!box) return;
    const l0 = byId(el.dataset.id); if (!l0) return;
    e.preventDefault();
    const strip = $("pinStrip"), items = $("items"), cross = !!(strip && items);
    const startPin = box === strip;
    const idsOf = b => b ? [...b.children].filter(k => k.dataset && k.dataset.id).map(k => k.dataset.id) : [];
    const orderNow = () => idsOf(strip).join() + "|" + idsOf(items).join(), before = orderNow(), moved = () => orderNow() !== before;
    // the finger is tied to the list area, because the item underneath gets swapped when it changes section
    try { c.setPointerCapture(e.pointerId); } catch (x) {}
    let x = e.clientX, y = e.clientY, raf = 0, lock = 0, over = false;   // over: the card was let go, nothing may run after that
    let still = false, sx = 0, sy = 0;   // still: the list is scrolling, so the box moves at once with no slide. sx, sy: where the finger was at the last move
    c.style.overflowAnchor = "none";   // or the page shifts itself when the box is moved
    // What follows the finger: list rows keep a small pill, icon tiles a full-size copy, cards a mini copy of the card.
    // The item itself stays in the list as an empty slot in the shape of the section it is over, so nothing has to change shape under the finger.
    const pill = el.classList.contains("row");
    const r0 = el.getBoundingClientRect(), cw = r0.width, chh = r0.height, S = el.classList.contains("tile") ? 1 : Math.min(0.62, 200 / cw);
    const chip = document.createElement("div");
    if (pill) {
      chip.className = "dragchip pill"; chip.style.setProperty("--h", linkHue(l0));
      chip.innerHTML = '<span class="dc-ic">' + esc(letter(l0)) + '</span><span class="dc-t">' + esc(l0.title || domain(l0.url)) + '</span>';
    } else {
      chip.className = "dragchip"; chip.style.width = cw + "px"; chip.style.height = chh + "px";
      const cl = el.cloneNode(true);
      cl.removeAttribute("id"); cl.classList.remove("slot", "slotin", "land", "sel");
      cl.querySelectorAll("[id]").forEach(n => n.removeAttribute("id"));
      cl.querySelectorAll(".grip").forEach(n => n.remove());
      cl.style.cssText = "margin:0;width:100%;height:100%;transform:none;transition:none;animation:none;visibility:visible;opacity:1";
      chip.appendChild(cl);
    }
    document.body.appendChild(chip);
    el.classList.add("slot");
    // Folders to drop on. With the sidebar showing (tablet, PC) its folders take the card. On a narrow screen the sidebar is tucked away, so a tray of folders slides up from the bottom.
    let dropEl = null, tray = null;
    const privRow = db.settings.showPriv !== false && !isPrivLink(l0);
    if ($("side").getBoundingClientRect().right < 8 && (privRow || db.folders.some(f => f.id !== PRIV))) {
      const cur = new Set(fids(l0)), mk = (view, id, ic, nm) => (view === "folder" ? cur.has(id) : !cur.size) ? "" : '<button class="ftray-i" data-view="' + view + '" data-id="' + esc(id) + '">' + ic + '<span class="nm">' + esc(nm) + '</span></button>';
      tray = document.createElement("div"); tray.className = "ftray";
      tray.innerHTML = '<div class="ftray-t">Drop on a folder</div><div class="ftray-s">' + mk("inbox", "", IC.inbox, "No folder") + folderTree().filter(x => x.f.id !== PRIV).map(x => mk("folder", x.f.id, IC.folder, x.f.name)).join("") + (privRow ? mk("folder", PRIV, IC.lock, "Private folder") : "") + '</div>';
      document.body.appendChild(tray);
    }
    const place = () => { if (pill) { chip.style.transform = "translate(" + (x - 26) + "px," + (y - 22) + "px)"; return; } chip.style.transform = "translate(" + (x - cw * S / 2) + "px," + (y - chh * S / 2) + "px) scale(" + S + ")"; };
    // everything else slides to its new place. Only what can be seen is animated, a big library is far too slow otherwise
    const flip = (mutate) => {
      sx = x; sy = y;
      if (still) { mutate(); lock = 0; return; }
      const kids = [...(strip ? strip.children : []), ...(items ? items.children : [])].filter(k => k.dataset && k.dataset.id);
      if (!strip) kids.push(...[...box.children].filter(k => k.dataset && k.dataset.id && !kids.includes(k)));
      const seen = r => r.bottom > -100 && r.top < window.innerHeight + 100;
      const first = new Map(kids.map(k => [k, k.getBoundingClientRect()]));
      mutate();
      kids.forEach(k => { if (k.style.transform) { k.style.transition = "none"; k.style.transform = "none"; } });
      const move = [];
      kids.forEach(k => {
        const a = first.get(k), b = k.getBoundingClientRect(), dx = a.left - b.left, dy = a.top - b.top;
        if ((Math.abs(dx) > 1 || Math.abs(dy) > 1) && (seen(a) || seen(b))) move.push([k, dx, dy]);
      });
      move.forEach(([k, dx, dy]) => { k.style.position = "relative"; k.style.zIndex = k === el ? "0" : "1"; k.style.transition = "none"; k.style.transform = "translate(" + dx + "px," + dy + "px)"; });
      void c.offsetWidth;
      move.forEach(([k]) => { k.style.transition = "transform .24s cubic-bezier(.3,.7,.2,1)"; k.style.transform = "none"; });
      const n = ++flips;
      setTimeout(() => { if (n === flips) kids.forEach(k => { k.style.transition = ""; k.style.transform = ""; k.style.zIndex = ""; k.style.position = ""; }); }, 280);
      lock = performance.now() + 200;
    };
    let flips = 0;
    const reorder = target => flip(() => {
      const all = [...box.children];
      if (all.indexOf(el) < all.indexOf(target)) target.after(el); else target.before(el);
    });
    // over the other section: the slot is replaced by one in that section's shape
    const moveTo = (cont, target) => {
      const toStrip = cont === strip, mode = layoutMode();
      const tmp = document.createElement("div");
      tmp.innerHTML = toStrip ? (db.settings.pinCards ? cardHtml : tileHtml)(l0) : (mode === "list" ? rowHtml : mode === "grid" ? tileHtml : cardHtml)(l0);
      const ne = tmp.firstElementChild; if (!ne) return;
      ne.insertAdjacentHTML("afterbegin", '<span class="grip" aria-label="Drag to move">' + GRIP + '</span>');
      ne.classList.add("slot"); if (!still) ne.classList.add("slotin");
      flip(() => {
        if (target) {
          const tr = target.getBoundingClientRect(), before = y < tr.top + tr.height * 0.35 || (y < tr.bottom - tr.height * 0.35 && x < tr.left + tr.width / 2);
          if (before) target.before(ne); else target.after(ne);
        } else cont.appendChild(ne);
        el.remove(); el = ne; box = cont;
      });
      setTimeout(() => ne.classList.remove("slotin"), 300);
    };
    // a card still sliding out of the way is judged by where it is going, or it gets picked up mid-flight and the box jumps back
    const restsAt = (k, px, py) => {
      const q = k.getBoundingClientRect(), tf = getComputedStyle(k).transform, m = tf && tf !== "none" ? new DOMMatrixReadOnly(tf) : { e: 0, f: 0 }, G = 20;
      return px >= q.left - m.e - G && px <= q.right - m.e + G && py >= q.top - m.f - G && py <= q.bottom - m.f + G;
    };
    let lastT = 0;
    // only ever one frame waiting. Two at once left a loop that could not be stopped, and it went on scrolling the list after the drop
    const again = () => { if (!raf && !over) raf = requestAnimationFrame(step); };
    const step = () => {
      raf = 0;
      if (over) return;
      const r = c.getBoundingClientRect(), Z = 90, overTray = tray && y > tray.getBoundingClientRect().top, edge = !overTray && x >= r.left && x <= r.right && (y < r.top + Z || y > r.bottom - Z);
      const was = c.scrollTop;
      c.style.scrollBehavior = "auto";   // the page has smooth scrolling, which made every small step of this crawl
      // the closer the finger is to the edge, the faster the page scrolls (gentle at the edge of the zone, about the old speed at the very edge)
      const nowT = performance.now(), dt = Math.min(48, nowT - (lastT || nowT - 16.7)); lastT = nowT;
      if (edge && y < r.top + Z) c.scrollTop -= (4 + 14 * Math.min(1, (r.top + Z - y) / Z)) * dt / 16.7;
      else if (edge) c.scrollTop += (4 + 14 * Math.min(1, (y - (r.bottom - Z)) / Z)) * dt / 16.7;
      // the folder list scrolls too when the card is held near its top or bottom, so lower folders can be reached
      const sd = $("side"), sdr = sd.getBoundingClientRect(), onSide = sdr.width > 0 && x >= sdr.left && x <= sdr.right && y >= sdr.top && y <= sdr.bottom && sd.scrollHeight > sd.clientHeight + 1;
      let sideEdge = false;
      if (onSide) {
        const Zs = 80; sd.style.scrollBehavior = "auto";
        if (y > sdr.bottom - Zs) { sd.scrollTop += (4 + 14 * Math.min(1, (y - (sdr.bottom - Zs)) / Zs)) * dt / 16.7; sideEdge = true; }
        else if (y < sdr.top + Zs) { sd.scrollTop -= (4 + 14 * Math.min(1, (sdr.top + Zs - y) / Zs)) * dt / 16.7; sideEdge = true; }
      }
      if (!edge && !sideEdge) lastT = 0;
      place();
      still = c.scrollTop !== was;
      // a fast drag does not wait for the last slide to finish
      const now = performance.now(), far = now >= lock - 140 && Math.hypot(x - sx, y - sy) > 48;
      if (still || now >= lock || far) {
        // while scrolling, the box is kept mostly in view: near an edge it is aimed a little further in than the finger
        const inset = still ? Math.min(el.offsetHeight * 0.6, r.height / 4) : 0, py = still ? Math.max(r.top + inset, Math.min(r.bottom - inset, y)) : y;
        chip.style.visibility = "hidden";
        let under = document.elementFromPoint(x, py);
        // between two cards there is nothing to aim at, so look just beside the finger
        if (still && !(under && under.closest("[data-id]"))) for (const [ox, oy] of [[0, -18], [0, 18], [-18, 0], [18, 0]]) { const u = document.elementFromPoint(x + ox, py + oy); if (u && u.closest("[data-id]")) { under = u; break; } }
        chip.style.visibility = "";
        const t = under && under.closest("[data-id]"), cont = cross && under && under.closest("#pinStrip, #items");
        // over a folder (sidebar or tray): the card waits to be dropped in it, and the list stays as it is
        let want = under && under.closest('#side [data-view="folder"], #side [data-view="inbox"], #side [data-act="openPrivate"], .ftray-i');
        const toPriv = !!want && (want.dataset.id === PRIV || want.dataset.act === "openPrivate");
        const there = !!want && (toPriv ? isPrivLink(l0) : want.dataset.view === "folder" ? fids(l0).includes(want.dataset.id) : !l0.folder);   // it is in that one already
        if (want !== dropEl) { if (dropEl) dropEl.classList.remove("dropin", "nodrop"); dropEl = want; if (dropEl) dropEl.classList.add(there || toPriv && !privOpen && !privReady() ? "nodrop" : "dropin"); chip.classList.toggle("tofolder", !!dropEl); }
        if (dropEl) {}
        else if (cont && cont !== box) moveTo(cont, t && t.parentElement === cont ? t : null);
        else if (t && t !== el && t.parentElement === box && restsAt(t, x, py)) reorder(t);
      }
      if (performance.now() < lock ) again();   // a finger held still right after a swap is looked at again once the swap has settled
      if (tray && overTray) {
        const sc = tray.querySelector(".ftray-s"), sr = sc.getBoundingClientRect();
        if (x < sr.left + 50) { sc.scrollLeft -= 9; again(); } else if (x > sr.right - 50) { sc.scrollLeft += 9; again(); }
      }
      if (edge || sideEdge) again();
    };
    const move = ev => { if (ev.pointerId !== e.pointerId) return; x = ev.clientX; y = ev.clientY; again(); };
    // a new first finger means the old one is gone even if Android never said so: put the card down
    const lost = ev => { if (ev !== e && ev.isPrimary) done(ev); };
    const done = ev => {
      if (over || (ev && ev.type !== "pointerdown" && ev.pointerId !== e.pointerId)) return;
      over = true; dragOver();
      window.removeEventListener("pointerdown", lost, true);
      window.removeEventListener("pointermove", move); window.removeEventListener("pointerup", done); window.removeEventListener("pointercancel", done);
      cancelAnimationFrame(raf); c.style.scrollBehavior = ""; c.style.overflowAnchor = ""; $("side").style.scrollBehavior = "";
      try { c.releasePointerCapture(e.pointerId); } catch (x) {}
      // a folder it is in already, or the private folder before it has a password: nothing is changed, the order neither
      if (dropEl && dropEl.classList.contains("nodrop")) {
        const p = dropEl.dataset.id === PRIV || dropEl.dataset.act === "openPrivate";
        dropEl.classList.remove("nodrop"); chip.remove(); if (tray) tray.remove();
        render(); toast(p && !privOpen ? "Open the Private folder once first, to make its password" : p ? "Already in the Private folder" : dropEl.dataset.view === "inbox" ? "Already in no folder" : "Already in " + folderName(dropEl.dataset.id));
        return;
      }
      // dropped on a folder: the link is only being filed, so it keeps the pin it had even if the finger crossed the other section on the way
      if (dropEl) {}
      else if (cross) {
        const nowPin = box === strip;
        if (moved()) { ownOrder(); if (startPin !== nowPin && !orderWas.pins.has(l0.id)) orderWas.pins.set(l0.id, startPin); }
        l0.pin = nowPin;
        if (moved()) { applyOrder(idsOf(strip)); applyOrder(idsOf(items)); }
      } else if (moved()) { ownOrder(); applyOrder(idsOf(box)); }
      persist();
      if (tray) { tray.remove(); }
      if (dropEl) {
        // dropped on a folder: the card shrinks into it and the link is filed there
        const d = dropEl, fid = d.dataset.view === "inbox" ? null : d.dataset.act === "openPrivate" ? PRIV : d.dataset.id, dr = d.getBoundingClientRect();
        d.classList.remove("dropin");
        chip.style.transition = "transform .2s cubic-bezier(.3,.7,.2,1), opacity .2s ease";
        chip.style.opacity = "0";
        chip.style.transform = "translate(" + (dr.left + dr.width / 2 - 20) + "px," + (dr.top + dr.height / 2 - 20) + "px) scale(.12)";
        setTimeout(() => chip.remove(), 230);
        el.classList.remove("slot");
        // a link that is in no folder yet is simply filed. One that is already in folders asks whether to move it or add the folder.
        if (fid === PRIV && !privOpen) { render(); privLetIn().then(ok => { const l = ok && byId(l0.id); if (l) withUndo("Moved to the Private folder", () => setFolders(l, [PRIV])); }); }
        else if (!fid || !l0.folder || fid === PRIV || isPrivLink(l0)) withUndo(fid ? "Moved to " + placeName(fid) : "Moved to No folder", () => { setFolders(l0, [fid]); });
        else { render(); dropChoice(l0, fid); }   // drawn again first, or a cancelled drop leaves the card where it was carried past
        return;
      }
      // the chip drops into the slot and the real item shows up in it
      el.style.transition = "none"; el.style.transform = ""; el.style.zIndex = ""; el.style.position = "";   // let go mid-slide, so aim for where the slot ends up
      const r = el.getBoundingClientRect();
      chip.style.transition = "transform .2s cubic-bezier(.3,.7,.2,1), opacity .2s ease";
      if (pill) chip.style.transform = "translate(" + (r.left + r.width / 2 - 70) + "px," + (r.top + r.height / 2 - 22) + "px) scale(.7)"; else chip.style.transform = "translate(" + (r.left + r.width / 2 - cw * S * 0.7 / 2) + "px," + (r.top + r.height / 2 - chh * S * 0.7 / 2) + "px) scale(" + (S * 0.7) + ")"; chip.style.opacity = "0";
      el.style.transition = ""; el.classList.remove("slot"); el.classList.add("land");
      setTimeout(() => chip.remove(), 230);
      setTimeout(() => { el.classList.remove("land"); if (startPin !== (box === strip)) render(); }, 480);
    };
    window.addEventListener("pointermove", move); window.addEventListener("pointerup", done); window.addEventListener("pointercancel", done);
    window.addEventListener("pointerdown", lost, true);
    dragEnd = done;
    place();
  });
}
function listAct(a){
  if (a === "searchAll" || a === "searchHere") { if (view.t === "trash") clearSel(); searchHere = a === "searchHere"; shown = 120; toTop(); render(); return; }
  if (a === "lockPrivate") { lockNow(); return; }
  if (a === "searchWeb") { const e = ENGINES[db.settings.engine] || ENGINES.ddg, q = query.trim(); openInternal(e[1].replace("%s", () => encodeURIComponent(q)), q); return; }
  if (a === "searchSave") { openEditor(null, { url: cleanUrl(query.trim()) }); return; }
  if (a === "gsRestore") return syncDialog();
  if (a === "add") openEditor(null);
  else if (a === "import") importDialog();
  else if (a === "newFolder") newFolderFlow();
  else if (a === "clearRecent") withUndo("Recently opened list cleared", () => db.links.forEach(l => { if (l.opened) l.opened = 0; }));
  else if (a === "laterRead") { const L = visibleLinks(); rlDo(L, "Marked " + plural(L.length, "link") + " as read", l => rlRead(l, true)); }
  else if (a === "laterClear") { const L = visibleLinks(); rlDo(L, "Removed " + plural(L.length, "link") + " from the reading list", l => rlSet(l, false)); }
  else if (a === "editTags") tagsDialog();
  else if (a === "viewMenu") { if (view.t === "tag") tagMenu(view.id); else { const f = folderById(view.id); if (f) folderMenu(f); } }
  else if (a === "foldersAz") foldersAz();
  else if (a === "updateAll") updateAllMoved(visibleLinks().filter(isMoved));
  else if (a === "reorder") toggleReorder();
  else if (a === "reorderFolders") toggleFolderReorder();
  else if (a === "select") { if (selecting) { clearSel(); render(); } else { startSel(""); } }
  else if (a === "openAll") { openMany(visibleLinks()); setTimeout(render, 250); }
  else if (a === "showMore") { moreLinks(); watchMore(); }
  else if (a === "clipSave") quickSave(clipOffer, "", null, view.t === "later");
  else if (a === "clipNo") clipDismiss();
}
function openDrawer(){ document.body.classList.add("drawer"); $("scrim").hidden = false; }
function closeDrawer(){ document.body.classList.remove("drawer"); $("scrim").hidden = true; }

// ---- card labels: when they do not fit beside the menu button, the last ones fold into a +N chip ----
function fitFlags(card0){
  card0.querySelectorAll(".flags").forEach(box => {
    box.querySelectorAll(".flagx").forEach(x => x.remove());
    box.closest(".card").querySelectorAll(".flagpop").forEach(x => x.remove());
    const fl = [...box.querySelectorAll(".flag")];
    fl.forEach(f => f.classList.remove("fit-hide"));
    if (fl.length < 2) return;   // nothing to fold away, so nothing needs measuring
    const card = box.closest(".card"), more = card.querySelector(".more");
    const room = card.clientWidth - box.offsetLeft - (more ? more.offsetWidth + 16 : 10);
    const width = () => fl.filter(f => !f.classList.contains("fit-hide")).reduce((s, f, i) => s + f.offsetWidth + (i ? 6 : 0), 0);
    if (width() <= room) return;
    const chip = document.createElement("span");
    chip.className = "flag flagx"; chip.setAttribute("role", "button");
    box.appendChild(chip);
    let hid = [];
    while (fl.length - hid.length > 1) {
      const f = fl[fl.length - 1 - hid.length];
      f.classList.add("fit-hide"); hid.push(f);
      chip.textContent = "+" + hid.length;
      if (width() + 6 + chip.offsetWidth <= room) break;
    }
    chip.dataset.names = hid.reverse().map(f => (f.textContent.trim() || f.getAttribute("title") || "").replace(/^In the reading list$/, "Read")).join(", ");
  });
}
// ---- card tags: one row only, the ones that do not fit fold into a +N chip that shows them in a small popup ----
function fitTags(card0){
  card0.querySelectorAll(".tags").forEach(box => {
    box.querySelectorAll(".tgx").forEach(x => x.remove());
    const tg = [...box.querySelectorAll(".tg")];
    tg.forEach(t => t.classList.remove("fit-hide"));
    if (tg.length < 2) return;
    const room = box.clientWidth;
    const width = () => tg.filter(t => !t.classList.contains("fit-hide")).reduce((n, t, i) => n + t.offsetWidth + (i ? 5 : 0), 0);
    if (width() <= room) return;
    const chip = document.createElement("span");
    chip.className = "tg tgx"; chip.setAttribute("role", "button");
    box.appendChild(chip);
    let hid = [];
    while (tg.length - hid.length > 1) {
      const t = tg[tg.length - 1 - hid.length];
      t.classList.add("fit-hide"); hid.push(t);
      chip.textContent = "+" + hid.length;
      if (width() + 5 + chip.offsetWidth <= room) break;
    }
  });
}
// tapping the note badge shows the whole note in a small popup
let notePopCard = null;
document.addEventListener("click", e => {
  const x = e.target.closest && e.target.closest(".noteflag"), had = document.querySelector(".notepop");
  if (had) had.remove();
  const prev = notePopCard; notePopCard = null;
  if (!x) return;
  e.stopPropagation(); e.preventDefault();
  const card = x.closest(".card");
  if (!card || prev === card) return;
  const l = db.links.find(k => k.id === card.dataset.id);
  if (!l || !noteTxt(l)) return;
  const pop = document.createElement("div");
  pop.className = "notepop"; pop.textContent = noteTxt(l);
  document.body.appendChild(pop);
  const r = x.getBoundingClientRect();
  let top = r.bottom + 6; if (top + pop.offsetHeight > window.innerHeight - 8) top = Math.max(8, r.top - pop.offsetHeight - 6);
  const left = Math.max(8, Math.min(r.left, window.innerWidth - pop.offsetWidth - 8));
  pop.style.top = top + "px"; pop.style.left = left + "px";
  notePopCard = card; fitObs.takeRecords();
}, true);
document.addEventListener("scroll", () => { const p = document.querySelector(".notepop"); if (p) { p.remove(); notePopCard = null; } }, true);
let tagPopCard = null;
document.addEventListener("click", e => {
  const x = e.target.closest && e.target.closest(".tgx"), had = document.querySelector(".tagpop");
  if (had) had.remove();
  const prev = tagPopCard; tagPopCard = null;
  if (!x) return;
  e.stopPropagation(); e.preventDefault();
  const box = x.parentElement, card = box.closest(".card");
  if (prev === card) return;
  const pop = document.createElement("div");
  pop.className = "tagpop";
  box.querySelectorAll(".tg.fit-hide").forEach(t => { const c = t.cloneNode(true); c.classList.remove("fit-hide"); pop.appendChild(c); });
  document.body.appendChild(pop);   // on the page itself, so the card's edge can't clip it
  const r = x.getBoundingClientRect();
  let top = r.bottom + 6; if (top + pop.offsetHeight > window.innerHeight - 8) top = Math.max(8, r.top - pop.offsetHeight - 6);
  const left = Math.max(8, Math.min(r.left, window.innerWidth - pop.offsetWidth - 8));
  pop.style.top = top + "px"; pop.style.left = left + "px";
  tagPopCard = card; fitObs.takeRecords();
}, true);
document.addEventListener("scroll", () => { const p = document.querySelector(".tagpop"); if (p) { p.remove(); tagPopCard = null; } }, true);
let fitQueued = false;
const fitObs = new MutationObserver(queueFit);
// A long title takes room from the buttons step by step before anything moves to a second line: first the spare gaps, then the words on Open all, then the
// words on Select, and last the end of the title itself. Only when that is still not enough does the sort box go on a line of its own.
function fitHead(){
  const hd = document.querySelector("#content .head:not(.vhd)"); if (!hd) return;
  const seg = hd.querySelector(".seg"), t = hd.firstElementChild; if (!seg || !t) return;
  const steps = ["hdt-gap", "hdt-open", "hdt-sel", "hdt-cut"];
  hd.classList.remove("two", "compact", "selabel", "rlabel", "solo", "nosort", ...steps);
  const over = () => seg.offsetTop >= t.offsetTop + t.offsetHeight;
  if (innerWidth > 560) for (const s of steps) { if (!over()) break; hd.classList.add(s); }
  if (over()) {
    hd.classList.remove(...steps);
    hd.classList.add("two");
    // only Select besides the switch: keep it on the title line
    hd.classList.toggle("nosort", !hd.querySelector(".sortsel"));
    hd.classList.toggle("solo", !hd.querySelector(".sortsel, .reorderbtn, [data-act=openAll], [data-act=updateAll]"));
    // show the Select and Reorder labels when the sort box still has room beside the buttons
    const sel = hd.querySelector('[data-act="select"]'), srt = hd.querySelector(".sortsel");
    const roomy = () => !srt || (srt.offsetTop <= sel.offsetTop + 4 && srt.getBoundingClientRect().width >= 150);
    if (sel) {
      hd.classList.add("selabel");
      if (!roomy()) hd.classList.remove("selabel");
      else { hd.classList.add("rlabel"); if (!roomy()) hd.classList.remove("rlabel"); }
    }
  }
}
// Only cards on or near the screen are measured. The rest wait until they are scrolled to, which keeps long lists quick.
const cardWatch = window.IntersectionObserver ? new IntersectionObserver(es => {
  es.forEach(e => { if (e.isIntersecting) { cardWatch.unobserve(e.target); fitCard(e.target); } });
  fitObs.takeRecords();
}, { rootMargin: "600px" }) : null;
function fitCard(card){ if (card.isConnected) { try { fitFlags(card); fitTags(card); } catch (e) {} } }
function fitCards(){
  const cards = [...document.querySelectorAll("#content .card")];
  if (!cardWatch) { cards.forEach(fitCard); return; }
  cardWatch.disconnect();
  const h = window.innerHeight + 200;
  cards.filter(c => { const r = c.getBoundingClientRect(); const on = r.bottom > -200 && r.top < h; if (!on) cardWatch.observe(c); return on; }).forEach(fitCard);
}
function queueFit(){ if (fitQueued) return; fitQueued = true; requestAnimationFrame(() => { fitQueued = false; try { fitHead(); fitCards(); if (window.vFitChips) vFitChips(); } catch (e) {} fitObs.takeRecords(); }); }
fitObs.observe($("content") || document.body, { childList: true, subtree: true });
window.addEventListener("resize", queueFit);
document.addEventListener("click", e => {
  const x = e.target.closest && e.target.closest(".flagx"), had = document.querySelector(".flagpop");
  const hadCard = had && had.parentElement;
  if (had) had.remove();
  if (!x) return;
  e.stopPropagation(); e.preventDefault();
  const box = x.parentElement, card = box.closest(".card");
  if (hadCard === card) return;
  const pop = document.createElement("div");
  pop.className = "flagpop"; pop.style.left = (box.offsetLeft + x.offsetLeft) + "px"; pop.style.top = (box.offsetTop + x.offsetTop + x.offsetHeight + 3) + "px";
  box.querySelectorAll(".flag.fit-hide").forEach(f => { const c = f.cloneNode(true); c.classList.remove("fit-hide"); if (!c.textContent.trim() && c.title) c.appendChild(document.createTextNode(c.title === "In the reading list" ? "Read" : c.title === "Has a note" ? "Note" : c.title)); pop.appendChild(c); });
  card.appendChild(pop); const over = pop.offsetLeft + pop.offsetWidth - (card.clientWidth - 8); if (over > 0) pop.style.left = Math.max(8, pop.offsetLeft - over) + "px"; fitObs.takeRecords();
}, true);

// ---- a link in several folders: the +n button lists the other folders ----
document.addEventListener("click", e => {
  const had = document.querySelector(".fxpop"), x = e.target.closest && e.target.closest(".foldx");
  if (had) had.remove();
  if (!x) return;
  e.stopPropagation(); e.preventDefault();
  if (had && had.dataset.for === x.dataset.fx) return;
  const l = byId(x.dataset.fx); if (!l) return;
  const pop = document.createElement("div");
  pop.className = "fxpop"; pop.dataset.for = l.id;
  pop.innerHTML = '<div class="fxp-t">Also in</div>' + (l.xf || []).filter(folderById).map(id => '<button type="button" data-f="' + esc(id) + '">' + IC.folder + '<span class="nm">' + esc(folderPath(id)) + '</span></button>').join("");
  document.body.appendChild(pop);
  const r = x.getBoundingClientRect(), pw = pop.offsetWidth, ph = pop.offsetHeight;
  pop.style.left = Math.max(8, Math.min(innerWidth - pw - 8, r.left + r.width / 2 - pw / 2)) + "px";
  pop.style.top = (r.bottom + 6 + ph > innerHeight - 8 ? Math.max(8, r.top - ph - 6) : r.bottom + 6) + "px";
  pop.addEventListener("click", ev => { const b = ev.target.closest("button[data-f]"); if (!b) return; ev.stopPropagation(); pop.remove(); setView("folder", b.dataset.f); });
}, true);
// dropping a card on a folder while the link is already in other folders
function dropChoice(l, fid){
  const name = folderName(fid);
  modal({ title: "“" + (l.title || domain(l.url)) + "”", body: '<div class="muted">Put it in <b>' + esc(name) + '</b>.<br>Move takes it out of its other folders.<br>Add keeps it in them too.</div>',
    actions: [{ label: "Cancel" },
      { label: "Add to " + name.slice(0, 24), fn: () => { withUndo("Added to " + name, () => { setFolders(l, fids(l).concat(fid)); }); } },
      { label: "Move here", cls: "pri", fn: () => { withUndo("Moved to " + name, () => { setFolders(l, [fid]); }); } }] });
}
