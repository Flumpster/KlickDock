"use strict";
// ---- notes ----
// A note is { id, t: title, x: text as markdown, c: colour, tags, pin, at: ids of the links it is on, pics: its pictures, rem and rep: the reminder, priv, added, mt }.
// priv is 1 when it was made private by hand, 2 when it is only private because its link is. Private notes live beside the private links
// and are only in memory while that folder is open. The editor is in 06-note-edit.js, files in and out in 06-note-files.js.
const NT_MAX = 200000, NT_PIC = 700000, NT_PICS = 20, NT_BIN = 500;
const NT_COLOURS = { "": "None", sand: "Sand", clay: "Clay", rose: "Rose", plum: "Plum", blue: "Blue", teal: "Teal", sage: "Sage", olive: "Olive", stone: "Stone" };
const NT_REPS = { "": "Once", day: "Every day", week: "Every week", month: "Every month", year: "Every year" };
const NT_SORTS = { edited: "Last edited", made: "Newest first", old: "Oldest first", az: "A to Z" };
const NT_BELL = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 16V11a6 6 0 0112 0v5l1.5 2h-15L6 16zM10 21h4"/></svg>';
const NT_DROP = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3.5s6.5 6.6 6.5 11a6.5 6.5 0 01-13 0c0-4.4 6.5-11 6.5-11z"/></svg>';
const isPrivNote = n => !!n.priv;
const ntId = () => "n" + uid();
const ntById = id => db.notes.find(n => n.id === id);
function fixNote(n){
  if (!n || typeof n !== "object" || !n.id) return null;
  const rem = +n.rem || 0, files = flFix(n.files), nw = (Array.isArray(n.nw) ? n.nw : []).filter(u => /^https?:/i.test(u || "")).map(u => String(u).slice(0, 2000)).slice(0, 50);
  return Object.assign({
    id: safeId(n.id), t: String(n.t || "").replace(/\s*\n\s*/g, " ").slice(0, 300), x: String(n.x || "").slice(0, NT_MAX), c: NT_COLOURS[n.c] ? n.c : "",
    tags: [...new Set((Array.isArray(n.tags) ? n.tags : []).map(t => String(t).trim()).filter(Boolean))].slice(0, 100), pin: !!n.pin,
    at: [...new Set((Array.isArray(n.at) ? n.at : []).filter(Boolean).map(safeId))].slice(0, 200),
    pics: (Array.isArray(n.pics) ? n.pics : []).filter(p => typeof p === "string" && p.startsWith("data:image/") && p.length <= NT_PIC).slice(0, NT_PICS),
    rem, rep: rem && NT_REPS[n.rep] ? n.rep : "", priv: n.priv === 2 ? 2 : n.priv ? 1 : 0, added: +n.added || now(), mt: +n.mt || +n.added || now()
  }, NB[n.bg] ? { bg: n.bg } : {}, files.length ? { files } : {}, nw.length ? { nw } : {});   // left out when there are none, so older notes stay as they were saved
}
function fixNotes(list){ const had = new Set(); return (Array.isArray(list) ? list : []).map(fixNote).filter(n => n && !had.has(n.id) && had.add(n.id)); }
const fixNbin = list => (Array.isArray(list) ? list : []).map(x => { const n = x && fixNote(x.n); return n ? { at: +x.at || now(), n } : null; }).filter(Boolean).slice(0, NT_BIN);
const ntEmpty = n => !n.t.trim() && !n.x.trim() && !n.pics.length && !flOf(n).length;
const ntName = n => n.t || ntPlain(n.x).split("\n").map(s => s.trim()).find(Boolean) || (n.pics.length ? "Picture" : flOf(n).length ? flOf(n)[0].n : "Empty note");

// ---- notes and links ----
// What used to be a link's own note becomes a real one on that link, wherever such a link comes from: an older version, a backup, an import.
// Its id comes from the link's, so two devices doing this make one note between them.
function ntTake(links, notes){
  let n = 0;
  links.forEach(l => {
    const text = String(l.note || "").trim(); if (!l.note) return;
    l.note = ""; if (!text) return;
    const x = ntFromText(text), id = safeId("n" + l.id), had = notes.find(o => o.id === id); n++;
    if (had) { if (!had.x.includes(x)) { had.x = (had.x ? had.x + "\n\n" : "") + x; had.mt = now(); } return; }
    notes.push(fixNote({ id, x, at: [l.id], priv: isPrivLink(l) ? 2 : 0, added: l.added, mt: l.mt || l.added }));
  });
  return n;
}
// Runs before every save. A note on a private link is always private, or it would give away what the link is.
function ntSweep(){
  ntTake(db.links, db.notes);
  if (!privOpen) return;
  const by = new Map(db.links.map(l => [l.id, l]));
  db.notes.forEach(n => {
    const L = n.at.map(i => by.get(i)).filter(Boolean);
    if (!n.priv && L.some(isPrivLink)) { n.priv = 2; n.mt = now(); }
    else if (n.priv === 2 && L.length && !L.some(isPrivLink)) { n.priv = 0; n.mt = now(); }
  });
}
// links that became another one (joined copies, an import)
function ntRepoint(notes, map){ if (map.size) notes.forEach(n => { if (n.at.some(i => map.has(i))) n.at = [...new Set(n.at.map(i => map.get(i) || i))]; }); }
const ntOf = l => db.notes.filter(n => n.at.includes(l.id));
// what is written on each link, worked out once for every redraw
let ntMap = new Map();
function ntIndex(){
  ntMap = new Map();
  db.notes.forEach(n => n.at.forEach(i => { const t = [n.t, ntPlain(n.x)].filter(Boolean).join("\n") || ntName(n), had = ntMap.get(i); ntMap.set(i, had ? had + "\n\n" + t : t); }));
}
const noteTxt = l => ntMap.get(l.id) || l.note || "";
// the notes of one link to choose from: a window, or a menu beside what was tapped, above it where there is more room there
function ntPick(l, at){
  const m = menuSheet("Notes", ntOf(l).map(n => ({ icon: IC.note, label: ntName(n).slice(0, 80), fn: () => ntOpen(n) })).concat("-", { icon: IC.plus, label: "Add another note", fn: () => ntNew({ at: [l.id] }) }), at ? "" : l.title || domain(l.url), at);
  if (isPrivLink(l)) m.shows = () => true;
  if (!at) return;
  const r = at.getBoundingClientRect(), sh = m.el.querySelector(".sheet"), need = m.body.scrollHeight + 2, x = Math.max(6, Math.min(Math.round(r.left), innerWidth - sh.offsetWidth - 6)) + "px";
  m.el.classList.add("ntp", "km-left"); m.el.style.setProperty("--km-left", x); m.el.style.setProperty("--km-top", Math.round(r.bottom + 6) + "px");
  if (need > innerHeight - r.bottom - 14 && r.top > innerHeight - r.bottom) { m.el.classList.add("nq-up"); m.el.style.setProperty("--nq-l", x); m.el.style.setProperty("--nq-b", Math.round(innerHeight - r.top + 6) + "px"); }
}
function ntMenuRow(l){
  const L = ntOf(l);
  return { icon: IC.note, label: L.length ? L.length > 1 ? "Notes" : "Note" : "Add a note", small: L.length > 1 ? String(L.length) : L.length ? ntName(L[0]).slice(0, 20) : "", fn: () => {
    if (!L.length) return ntNew({ at: [l.id] });
    if (L.length === 1) return ntOpen(L[0]);
    ntPick(l);
  } };
}
// the notes in Edit link
function ntRows(box, l){
  const L = ntOf(l);
  box.innerHTML = L.map(n => '<button type="button" class="nte-row" data-n="' + esc(n.id) + '" data-c="' + n.c + '">' + IC.note + '<span><b>' + esc(ntName(n)) + '</b>' + (n.t && n.x ? '<i>' + esc(ntPlain(n.x).replace(/\s+/g, " ").slice(0, 160)) + '</i>' : "") + '</span></button>').join("") +
    '<button type="button" class="btn sm nte-add" data-n="">' + IC.plus + '<span>' + (L.length ? "Add another note" : "Add a note") + '</span></button>';
  box.onclick = e => { const b = e.target.closest("[data-n]"); if (!b) return; if (b.dataset.n) { const n = ntById(b.dataset.n); if (n) ntOpen(n); } else ntNew({ at: [l.id] }); };
}

// ---- finding ----
const ntPrivView = () => view.t === "notes" && view.id === PRIV;
const notesOn = () => view.t === "notes" && (!query || hereOnly());
const ntTagView = () => view.t === "notes" && view.id.startsWith("#") ? view.id.slice(1) : "";
const ntSeek = new WeakMap();
function ntFits(n, terms, names){
  const at = n.at.map(i => names.get(i) || "").concat(flOf(n).map(f => f.n)).join("\n"), raw = n.t + "\u0001" + n.x + "\u0001" + n.tags.join("\n") + "\u0001" + at;
  let x = ntSeek.get(n); if (!x || x.raw !== raw) ntSeek.set(n, x = { raw, t: seek(n.t), x: seek(ntPlain(n.x)), md: seek(n.x), tags: n.tags.map(seek), at: seek(at) });
  let sum = 0;
  for (const { t, tag } of terms) {
    const tg = x.tags.some(g => g === t) ? 20 : x.tags.some(g => tag ? g.startsWith(t) : g.includes(t)) ? 12 : 0;
    if (tag) { if (!tg) return 0; sum += tg; continue; }
    const s = Math.max(wordAt(x.t, t) * 20, tg, wordAt(x.x, t) * 4, wordAt(x.at, t) * 2, x.md.includes(t) ? 1 : 0);
    if (!s) return 0; sum += s;
  }
  return sum;
}
// here: only what this section shows. Otherwise all notes that aren't private, which are only ever found from inside their own list.
function ntFind(here){
  const terms = searchTerms(query), names = terms.length ? new Map(db.links.map(l => [l.id, l.title || domain(l.url)])) : null, tag = ntTagView().toLowerCase();
  const L = db.notes.filter(n => here && ntPrivView() ? n.priv : !n.priv && (!here || (view.id === "rem" ? n.rem : !tag || n.tags.some(t => t.toLowerCase() === tag))));
  if (!terms.length) return L;
  const score = new Map(); L.forEach(n => { const s = ntFits(n, terms, names); if (s) score.set(n, s); });
  return [...score.keys()].sort((a, b) => score.get(b) - score.get(a) || b.mt - a.mt);
}
function ntSorted(L){
  const by = { edited: (a, b) => b.mt - a.mt, made: (a, b) => b.added - a.added, old: (a, b) => a.added - b.added, az: (a, b) => byName.compare(ntName(a), ntName(b)) }[db.settings.noteSort] || ((a, b) => b.mt - a.mt);
  return L.sort(view.id === "rem" && view.t === "notes" ? (a, b) => { const x = ntNext(a), y = ntNext(b), t = now(); return (x < t) - (y < t) || (x < t ? y - x : x - y); } : by);
}

// ---- reminders ----
// The next time it goes off. A repeating one counts on from the time first chosen, one in the past that doesn't repeat stays where it is.
function ntNext(n, from){
  if (!n.rem) return 0;
  const t = from || now(); if (!n.rep || n.rem > t) return n.rem;
  const a = new Date(n.rem), at = k => {
    const d = new Date(a);
    if (n.rep === "day") d.setDate(a.getDate() + k); else if (n.rep === "week") d.setDate(a.getDate() + 7 * k);
    else { const mo = a.getMonth() + (n.rep === "month" ? k : 12 * k); d.setDate(1); d.setMonth(mo); d.setDate(Math.min(a.getDate(), new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate())); }
    return d.getTime();
  };
  let k = Math.max(0, Math.floor((t - n.rem) / { day: 864e5, week: 6048e5, month: 2678400e3, year: 31622400e3 }[n.rep]) - 1);
  while (at(k) <= t) k++;
  return at(k);
}
const ntClock = t => new Date(t).toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" });
function ntDay(t){
  const d = new Date(t), n = new Date(), k = Math.round((new Date(d.getFullYear(), d.getMonth(), d.getDate()) - new Date(n.getFullYear(), n.getMonth(), n.getDate())) / 864e5);
  return k === 0 ? "Today" : k === 1 ? "Tomorrow" : k === -1 ? "Yesterday" : d.toLocaleDateString(undefined, { weekday: k > 1 && k < 7 ? "long" : undefined, day: k > 1 && k < 7 ? undefined : "numeric", month: k > 1 && k < 7 ? undefined : "short", year: d.getFullYear() === n.getFullYear() ? undefined : "numeric" });
}
const ntWhen = n => { const t = ntNext(n); return ntDay(t) + ", " + ntClock(t); };
// Android keeps the list and rings by itself, also while the app is closed. Private ones are told apart and never name the note.
const ntRang = {};
function ntAlarms(priv){
  const send = (kind, L) => {
    const j = JSON.stringify(L.filter(n => n.rem && (n.rep || n.rem > now())).map(n => ({ id: n.id, at: n.rem, rep: n.rep, title: n.priv ? "Private note" : ntName(n).slice(0, 120), text: n.priv || !n.t ? "" : ntPlain(n.x).slice(0, 300) })));
    if (ntRang[kind] === j) return;
    ntRang[kind] = j; nat("noteAlarms", kind, j);
  };
  if (!priv) send("pub", db.notes.filter(n => !n.priv));
  if (priv || privOpen) send("priv", priv || db.notes.filter(isPrivNote));
}
async function ntFromAlarm(){
  const id = nat("pendingNote"); if (typeof id !== "string" || !id) return;
  let n = ntById(id);
  if (!n && !privOpen && vaultExists() && await privLetIn()) n = ntById(id);
  if (!n) { if (privOpen || !vaultExists()) toast("That note isn’t here any more"); return; }
  if (modals.some(m => m.note === id)) return;
  ntOpen(n);
}

// ---- the page ----
function ntLinks(n){ const by = new Map(db.links.map(l => [l.id, l])); return n.at.map(i => by.get(i)).filter(Boolean); }
const ntChip = l => '<span class="nte-l" role="button" data-nl="' + esc(l.id) + '">' + (l.ico || okPic(l.icon) ? '<img class="fb" src="' + esc(l.ico || l.icon) + '" alt="" referrerpolicy="no-referrer">' : IC.link) + '<span>' + esc(l.title || domain(l.url)) + '</span></span>';
function ntCard(n){
  const L = ntLinks(n), past = n.rem && !n.rep && n.rem < now();
  return '<article class="nte-c' + (sel.has(n.id) ? " sel" : "") + '" data-id="' + esc(n.id) + '" data-c="' + n.c + '"' + (n.bg ? ' data-b="' + n.bg + '"' : "") + ' tabindex="0">' + nbHtml(n.bg) +
    (n.pics.length ? '<div class="nte-pic"><img src="' + esc(n.pics[0]) + '" alt="" decoding="async">' + (n.pics.length > 1 ? '<span>+' + (n.pics.length - 1) + '</span>' : "") + '</div>' : "") +
    (n.pin ? '<i class="nte-pin">' + IC.pin + '</i>' : "") +
    (n.t ? '<h3>' + mark(n.t) + '</h3>' : "") + (n.x.trim() ? '<div class="nte-b nte-x">' + ntCardText(n.x) + '</div>' : "") +
    nqCard(n) + (L.length ? '<div class="nte-ls">' + L.slice(0, 2).map(ntChip).join("") + (L.length > 2 ? '<span class="nte-more">' + plural(L.length - 2, "more link") + '</span>' : "") + '</div>' : "") +
    (n.rem || n.tags.length ? '<div class="nte-tags">' + (n.rem ? '<span class="nte-rem' + (past ? " past" : "") + '">' + NT_BELL + esc(ntWhen(n)) + '</span>' : "") + n.tags.map(t => '<span>' + mark(t) + '</span>').join("") + '</div>' : "") +
    '<i class="nte-tick">' + IC.check + '</i></article>';
}
// Cards go into the shortest column one after the other, so the newest are along the top. Only the first ones are drawn, more are added
// below before they come into view. The heights of a batch are read once, all together.
const NT_STEP = 36;
function ntLay(box, list, upTo){
  const w = box.clientWidth || 300, k = Math.max(1, Math.min(6, w < 620 ? w < 300 ? 1 : 2 : Math.floor((w + 14) / 254)));
  box.innerHTML = Array(k).fill('<div class="nte-col"></div>').join("");
  box._n = list; box._w = w; box._i = 0; box._t = Array(k).fill(0);
  ntMore(box, Math.max(NT_STEP, upTo || 0));
}
function ntMore(box, count){
  const list = box._n.slice(box._i, box._i + count); if (!list.length) return false;
  const cols = [...box.children], tall = box._t, had = cols[0].children.length; box._i += list.length;
  cols[0].insertAdjacentHTML("beforeend", list.map(ntCard).join(""));
  const cards = [...cols[0].children].slice(had), hs = cards.map(c => c.offsetHeight), long = cards.map(c => { const b = c.querySelector(".nte-b"); return b && b.scrollHeight > b.clientHeight + 2 ? b : null; });
  cards.forEach((c, i) => { let b = 0; tall.forEach((t, j) => { if (t < tall[b] - 1) b = j; }); tall[b] += hs[i] + 12; if (b) cols[b].appendChild(c); });
  long.forEach(b => { if (b) b.classList.add("cut"); });
  return true;
}
// called while the page scrolls
function ntNear(){
  const c = $("content"), b = c.querySelector(".nte-wall:last-of-type"); if (!notesOn() || !b || !b._n || b._i >= b._n.length) return;
  if (b.getBoundingClientRect().top + Math.min(...b._t) < c.getBoundingClientRect().bottom + 1200) ntMore(b, NT_STEP);
}
$("content").addEventListener("scroll", ntNear, { passive: true });
let ntWide = null;
function ntWatch(){
  if (!window.ResizeObserver) return;
  if (!ntWide) ntWide = new ResizeObserver(es => es.forEach(e => { const b = e.target; if (b.isConnected && b._n && b.clientWidth && Math.abs(b.clientWidth - b._w) > 1) ntLay(b, b._n.map(n => ntById(n.id)).filter(Boolean), b._i); }));
  ntWide.disconnect(); document.querySelectorAll("#content .nte-wall").forEach(b => ntWide.observe(b));
}
function ntBar0(){
  const pub = db.notes.filter(n => !n.priv), rem = pub.filter(n => n.rem).length, at = view.id.toLowerCase(), tags = new Map();
  pub.forEach(n => n.tags.forEach(t => { const k = t.toLowerCase(), e = tags.get(k); if (e) e[1]++; else tags.set(k, [t, 1]); }));
  const pill = (id, nm, c, ic) => '<button type="button" class="tagpill sq-in' + (at === id.toLowerCase() ? " on" : "") + '" data-go="notes" data-id="' + esc(id) + '" aria-pressed="' + (at === id.toLowerCase()) + '">' + (ic || "") + '<span>' + esc(nm) + '</span><i>' + c + '</i></button>';
  const secret = db.settings.showPriv !== false && SHOW_NAT;
  if (!rem && !tags.size && !secret) return "";
  return '<div class="sq-bar nte-bar0">' + pill("", "All", pub.length) + (rem || at === "rem" ? pill("rem", "Reminders", rem, NT_BELL) : "") +
    (secret ? '<button type="button" class="tagpill sq-in' + (ntPrivView() ? " on" : "") + '" data-nta="priv" aria-pressed="' + ntPrivView() + '">' + (privOpen ? IC.unlock : IC.lock) + '<span>Private</span>' + (privOpen ? '<i>' + db.notes.filter(isPrivNote).length + '</i>' : "") + '</button>' : "") +
    [...tags.values()].sort((a, b) => b[1] - a[1] || byName.compare(a[0], b[0])).map(([t, c]) => pill("#" + t, t, c, IC.tag)).join("") + '</div>';
}
function renderNotes(){
  // a tag's last note may have gone
  if (!query && ntTagView() && !ntFind(true).length) view = { t: "notes", id: "" };
  if (query) visibleLinks();   // for the number beside Everywhere
  const L = query ? ntFind(true) : ntSorted(ntFind(true)), all = !view.id, priv = ntPrivView(), sort = NT_SORTS[db.settings.noteSort] ? db.settings.noteSort : "edited";
  const pinned = query || view.id === "rem" ? [] : L.filter(n => n.pin), rest = pinned.length ? L.filter(n => !n.pin) : L;
  let h = '<div class="head' + (query && !priv ? "" : " nte-head") + '"><div' + (priv && !query ? ' class="fdx-own pvf-own"' : "") + '><h1>' + (query ? "Search" : priv ? '<span>Private notes</span><button class="pvf-lock" data-act="lockPrivate" aria-label="Lock the private notes">Lock</button>' : "Notes") + '</h1><div class="sub">' + (query ? plural(L.length, "result") + ' for “' + esc(query.trim()) + '”' : plural(L.length, view.id === "rem" ? "reminder" : "note")) + '</div></div><div class="grow"></div>';
  // the filters under the heading keep their place too, so a short list has the same buttons, greyed
  const open = query ? 0 : db.notes.filter(n => !n.priv).length;
  if (L.length) h += '<button class="btn openall" data-act="select">' + IC.select + 'Select</button>';
  else if (open || query && !priv && found.all) h += ghostSelect();
  if (open > 1 && (L.length < 2 || view.id === "rem")) h += ghostSort(view.id === "rem" ? "By date" : NT_SORTS[sort]);
  else if (L.length > 1 && !query) h += '<select class="sortsel" id="ntSort" aria-label="Sort">' + Object.keys(NT_SORTS).map(k => '<option value="' + k + '"' + (k === sort ? " selected" : "") + '>' + NT_SORTS[k] + '</option>').join("") + '</select>';
  if (query && !priv) h += ghostHead();
  if (!query) h += '<button class="btn openall nte-dots" data-nta="menu" aria-label="More">' + IC.dots + '</button>';
  h += '</div>' + (query ? searchBar() : ntBar0()) + '<div id="clipHost"></div>';
  if (!L.length) h += '<div class="empty">' + EMPTY_ART + '<h2>' + (query ? "Nothing matches" : priv ? "No private notes" : view.id === "rem" ? "No reminders" : "No notes yet") + '</h2><p>' +
    (query ? "No note fits this search." : priv ? "Notes in here are encrypted and stay out of search. Notes on private links are kept here too." : view.id === "rem" ? "Open a note and tap the bell to be reminded of it." : "Write anything down, tick off a list, or put a note on a link from the link’s ⋯ menu.") + '</p>' +
    (query ? noneActs() : '<div class="acts"><button class="btn pri" data-nta="new">' + IC.plus + 'New note</button>' + (all ? '<button class="btn" data-nta="import">' + IC.upload + 'Import notes</button>' : "") + '</div>') + '</div>';
  else h += (pinned.length ? '<div class="sec-t">' + IC.pin + 'Pinned</div><div class="nte-wall" data-w="p"></div>' + (rest.length ? '<div class="sec-t">' + IC.note + 'Everything else</div>' : "") : "") + (rest.length ? (query && !priv ? '<div class="sec-t">' + IC.note + 'Notes</div>' : "") + '<div class="nte-wall" data-w="r"></div>' : "");
  const key = "notes|" + view.id + "|" + query, top = drawnAs === key && !atTop ? $("content").scrollTop : 0, walls = $("content").querySelectorAll(".nte-wall"), many = top ? [...walls].reduce((n, b) => Math.max(n, b._i || 0), 0) : 0;
  drawnAs = key; lastPinSig = "";
  $("content").innerHTML = h;
  const p = $("content").querySelector('[data-w="p"]'), r = $("content").querySelector('[data-w="r"]');
  if (p) ntLay(p, pinned, pinned.length); if (r) ntLay(r, rest, many);
  ntWatch();
  $("content").scrollTo({ top, behavior: "instant" });
  document.body.classList.remove("reordering");
}
// notes that a search everywhere, or a tag's page, found beside the links
function ntBeside(links){
  const L = query ? hereOnly() || inPriv() ? [] : ntFind(false) : view.t === "tag" ? ntSorted(db.notes.filter(n => !n.priv && hasTag(n, view.id))) : [];
  if (!L.length) return "";
  ntFew = L;
  return '<div class="sec-t">' + IC.note + 'Notes</div><div class="nte-wall" data-w="b"></div>' + (L.length > NT_FEW ? '<button type="button" class="btn more-note" data-nta="all">Show all ' + L.length + ' notes</button>' : "") + (links ? '<div class="sec-t">' + IC.layers + 'Links</div>' : "");
}
const NT_FEW = 6; let ntFew = [];
function ntBesideLay(){ const b = document.querySelector('#content [data-w="b"]'); if (b && !b._n) { ntLay(b, ntFew.slice(0, NT_FEW)); ntWatch(); } }
function ntFab(){ const on = view.t === "notes", f = $("fab"), t = on ? "New note" : "Add link"; if (f.textContent !== t) { f.innerHTML = IC.plus + "<span>" + t + "</span>"; f.setAttribute("aria-label", on ? "New note" : "Add a link"); } }
// taps on the page that are about notes. True when it was one
function ntTap(e){
  const a = e.target.closest("[data-nta]"), chip = e.target.closest("[data-nl]"), bin = e.target.closest("[data-nb]"), card = e.target.closest(".nte-c");
  if (a) { ntAct(a.dataset.nta, a); return true; }
  if (bin) { const act = e.target.closest("[data-nbt]"); if (act) ntBinAct(act.dataset.nbt, bin.dataset.nb); return true; }
  if (card && !notesOn()) { const n = ntById(card.dataset.id); if (n) ntOpen(n); return true; }   // beside the links
  if (chip && !selecting) { const l = byId(chip.dataset.nl); if (l) openLink(l); return true; }
  return false;
}
async function ntAct(a, btn){
  if (a === "new") return ntNew();
  if (a === "import") return ntImportAsk();
  if (a === "all") { if (query) { const q = query; setView("notes"); searchBegins(); query = q; render(); } else setView("notes", "#" + view.id); return; }
  if (a === "priv") { if (ntPrivView()) return; if (await ntPrivLetIn()) setView("notes", PRIV); return; }
  if (a === "menu") {
    const m = menuSheet("Notes", [
      { icon: IC.upload, label: "Import notes", fn: ntImportAsk },
      { icon: IC.download, label: "Export as markdown", fn: () => ntExport(ntFind(true)) },
      { icon: IC.gear, label: "Notes settings", fn: () => settingsDialog("notes") }
    ], "", btn);
    return m;
  }
}
async function ntPrivLetIn(){
  if (privOpen) return true;
  if (!vaultExists() && SHOW_NAT) { toast("Make your KlickDock password first"); openPrivate(); return false; }
  return privLetIn();
}

// ---- selecting ----
function ntBar(bar){
  const there = new Set(db.notes.map(n => n.id)); let gone = 0;
  [...sel].forEach(id => { if (!there.has(id)) { sel.delete(id); gone++; } });
  if (gone && !sel.size && !selManual) selecting = false;
  document.body.classList.toggle("selecting", selecting);
  document.querySelectorAll('[data-act="select"]').forEach(b => b.classList.toggle("on", selecting));
  bar.hidden = !selecting; if (!selecting) return;
  const vis = ntFind(true), S = db.notes.filter(n => sel.has(n.id)), all = vis.length > 0 && vis.every(n => sel.has(n.id)), unpin = S.length > 0 && S.every(n => n.pin), open = S.length > 0 && S.every(isPrivNote);
  bar.classList.add("slx-six");
  const b = (act, ic, nm) => '<button class="icon-btn" data-sel="' + act + '" aria-label="' + nm + '"' + (act !== "all" && !S.length ? " disabled" : "") + '>' + ic + '<span>' + nm + '</span></button>';
  bar.innerHTML = '<button class="icon-btn" data-sel="cancel" aria-label="Cancel">' + IC.x + '</button><span class="cnt">' + sel.size + '<span class="w"> selected</span></span>' +
    b("all", IC.select, all ? "None" : "All") + b("pin", IC.pin, unpin ? "Unpin" : "Pin") + b("tag", IC.tag, "Tag") + b("colour", NT_DROP, "Colour") + (SHOW_NAT ? b("priv", open ? IC.unlock : IC.lock, open ? "Not private" : "Private") : b("export", IC.download, "Export")) + b("del", IC.trash, "Delete");
}
function ntSel(a){
  const vis = ntFind(true), S = db.notes.filter(n => sel.has(n.id));
  if (a === "cancel") { clearSel(); render(); return; }
  if (a === "all") { const on = !vis.every(n => sel.has(n.id)); vis.forEach(n => sel[on ? "add" : "delete"](n.id)); syncSel(); return; }
  if (!S.length) return;
  if (a === "pin") { const on = !S.every(n => n.pin); clearSel(); withUndo((on ? "Pinned " : "Unpinned ") + plural(S.length, "note"), () => S.forEach(n => { n.pin = on; n.mt = now(); })); }
  else if (a === "tag") selTags(S, () => {});
  else if (a === "colour") ntColour(S.every(n => n.c === S[0].c) ? S[0].c : null, c => { clearSel(); withUndo("Colour changed", () => S.forEach(n => { n.c = c; n.mt = now(); })); }, S.some(isPrivNote));
  else if (a === "priv") ntPrivate(S, !S.every(isPrivNote));
  else if (a === "export") ntExport(S);
  else if (a === "del") ntDelete(S);
}
// For one note it stays open, so a colour and a background can be tried together
function ntColour(cur, fn, secret, bg, bgFn){
  if (bgFn) nbStyle();
  const m = modal({ title: bgFn ? "Colour and background" : "Colour", icon: NT_DROP, see: true, body: (bgFn ? '<h4 class="nq-h">Colour</h4>' : "") + '<div class="nte-cs">' + Object.keys(NT_COLOURS).map(c => '<button type="button" data-c="' + c + '" class="' + (c === cur ? "on" : "") + '"><i></i><span>' + NT_COLOURS[c] + '</span></button>').join("") + '</div>' +
    (bgFn ? '<h4 class="nq-h">Background</h4><div class="nte-cs nb-cs" data-c="' + cur + '">' + [["", "None"]].concat(Object.entries(NB)).map(([k, t]) => '<button type="button" data-k="' + k + '" class="' + (k === bg ? "on" : "") + '"><i' + (k ? ' data-b="' + k + '">' + nbHtml(k) : ">") + '</i><span>' + t + '</span></button>').join("") + '</div>' : ""), actions: [] });
  if (secret) m.shows = () => true;
  m.body.addEventListener("click", e => {
    const b = e.target.closest("button"); if (!b) return;
    if (!bgFn) { m.close(); fn(b.dataset.c); return; }
    b.parentNode.querySelectorAll("button").forEach(x => x.classList.toggle("on", x === b));
    if (b.dataset.k !== undefined) bgFn(b.dataset.k); else { m.body.querySelector(".nb-cs").dataset.c = b.dataset.c; fn(b.dataset.c); }
  });
}
// Into the private notes, or out of them. One on a private link can't come out.
async function ntPrivate(S, on, after){
  if (on && !(await ntPrivLetIn())) return false;
  const ids = new Set(S.map(n => n.id)), L = db.notes.filter(n => ids.has(n.id)), stuck = on ? [] : L.filter(n => ntLinks(n).some(isPrivLink)), go = L.filter(n => !stuck.includes(n) && !!n.priv !== on);
  if (!go.length) { toast(stuck.length ? "A note on a private link stays private" : "Nothing to change"); return false; }
  if (!on) await flOpen([...flNames(go)]);   // their files come out first
  clearSel();
  withUndo(on ? (go.length === 1 ? "Note is private" : plural(go.length, "note") + " are private") : (go.length === 1 ? "Note isn’t private any more" : plural(go.length, "note") + " aren’t private any more"), () => go.forEach(n => { n.priv = on ? 1 : 0; n.mt = now(); }), after);
  return true;
}
// Deleted notes go to Trash, private ones are gone after the Undo like private links.
async function ntDelete(S){
  const P = S.filter(isPrivNote);
  if (P.length && !(await confirmBox(S.length === 1 ? "Delete this private note?" : "Delete " + plural(S.length, "note") + "?", "Private notes don’t go to Trash. You can undo right after.", "Delete", true))) return false;
  const ids = new Set(S.map(n => n.id));
  clearSel();
  withUndo(S.length === 1 ? "Note deleted" : "Deleted " + plural(S.length, "note"), () => { ntToBin(db.notes.filter(n => ids.has(n.id))); db.notes = db.notes.filter(n => !ids.has(n.id)); });
  return true;
}
function ntToBin(L){ db.nbin = L.filter(n => !n.priv && !ntEmpty(n)).map(n => ({ at: now(), n })).concat(db.nbin).slice(0, NT_BIN); }

// ---- notes in Trash ----
function ntBinFound(){ const terms = searchTerms(query), names = new Map(); const T = db.nbin.slice().sort((a, b) => b.at - a.at); return terms.length ? T.filter(x => ntFits(x.n, terms, names)) : T; }
function ntBinHtml(T, links){
  if (!T.length) return "";
  return '<div class="sec-t">' + IC.note + 'Notes</div><div class="rows nte-bin">' + T.map(x => '<div class="row trow" data-nb="' + esc(x.n.id) + '"><div class="ric nte-ric">' + IC.note + '</div><div class="rb"><div class="ttl">' + mark(ntName(x.n)) + '</div><div class="meta"><span class="trs-at">' + esc(dayLabel(x.at)) + '</span>' + (x.n.t && x.n.x ? '<span class="dot"></span><span class="dm">' + esc(ntPlain(x.n.x).replace(/\s+/g, " ").slice(0, 120)) + '</span>' : "") + '</div></div>' +
    '<button class="btn sm trs-back" data-nbt="back" aria-label="Restore">' + IC.undo + '<span>Restore</span></button><button class="more" data-nbt="kill" aria-label="Delete for good">' + IC.trash + '</button></div>').join("") + '</div>' + (links ? '<div class="sec-t">' + IC.link + 'Links</div>' : "");
}
async function ntBinAct(a, id){
  const x = db.nbin.find(x => x.n.id === id); if (!x) return;
  if (a === "back") { withUndo("Note restored", () => { db.nbin = db.nbin.filter(y => y.n.id !== id); if (!ntById(id)) db.notes.push(x.n); x.n.mt = now(); }); return; }
  if (!(await confirmBox("Delete this note for good?", "“" + ntName(x.n).slice(0, 80) + "” can’t be brought back after this.", "Delete", true))) return;
  db.nbin = db.nbin.filter(y => y.n.id !== id); persist(); render();
}
async function ntBinAll(a){
  const L = (db.trash || []).map(x => x.l.id), N = new Set(db.nbin.map(x => x.n.id)), say = [L.length && plural(L.length, "link"), plural(N.size, "note")].filter(Boolean).join(" and ");
  if (a === "emptyAll") {
    if (!(await confirmBox("Empty Trash?", say[0].toUpperCase() + say.slice(1) + (L.length + N.size === 1 ? " is" : " are") + " deleted for good.", "Empty", true))) return;
    const out = new Set(L); clearSel(); db.trash = db.trash.filter(x => !out.has(x.l.id)); db.nbin = db.nbin.filter(x => !N.has(x.n.id)); persist(); render(); return;
  }
  if (L.length) await trashBack(L, true);
  if (L.length && db.trash.some(x => L.includes(x.l.id))) return;   // he said no
  withUndo(L.length ? "Links and notes restored" : "Restored " + plural(N.size, "note"), () => { db.nbin.forEach(x => { if (N.has(x.n.id) && !ntById(x.n.id)) { x.n.mt = now(); db.notes.push(x.n); } }); db.nbin = db.nbin.filter(x => !N.has(x.n.id)); });
}

// ---- backups and sync ----
const ntPrivSay = (l, n) => [l || !n ? plural(l, "private link") : "", n ? plural(n, "private note") : ""].filter(Boolean).join(", ");
function ntImport(data, replace, withPriv, map){
  const to = n => { n.at = [...new Set(n.at.map(i => map.get(i) || i))]; return n; }, same = n => n.t + "\n" + n.x, out = { pub: 0, priv: 0 };
  const put = (list, secret, key) => {
    const L = fixNotes(list).map(to); flUnpack(data.fd, L); L.forEach(n => { n.priv = secret ? n.priv || 1 : 0; });
    if (replace) {
      const stay = new Set(L.map(n => n.id)), old = db.notes.filter(n => !!n.priv === secret);
      if (!secret) ntToBin(old.filter(n => !stay.has(n.id)));
      db.notes = db.notes.filter(n => !!n.priv !== secret);
    }
    const ids = new Set(db.notes.map(n => n.id)), texts = new Set(db.notes.filter(n => !!n.priv === secret && !n.pics.length && !flOf(n).length).map(same));
    L.forEach(n => {
      if (!replace && (ids.has(n.id) || !n.pics.length && !flOf(n).length && texts.has(same(n)))) return;
      if (ids.has(n.id)) n.id = ntId();
      ids.add(n.id); db.notes.push(n); out[key]++;
    });
    const here = new Set(db.notes.map(n => n.id)); db.nbin = db.nbin.filter(x => !here.has(x.n.id));
  };
  if (Array.isArray(data.notes)) put(data.notes, false, "pub");
  if (withPriv && Array.isArray(data.pnotes)) put(data.pnotes, true, "priv");
  return out;
}
const ntCopy = n => Object.assign({}, n, { at: n.at.slice(), tags: n.tags.slice(), pics: n.pics.slice() }, n.files ? { files: n.files.map(f => Object.assign({}, f)) } : {}, n.nw ? { nw: n.nw.slice() } : {});
// One list of notes from two devices. When both changed the text of the same note, the newer one stays and the other is kept beside it.
function ntJoin(mine, theirs, base){
  const R = new Map(theirs.map(n => [n.id, n])), out = syMerge(mine, theirs, base || null, syNoteSig).map(ntCopy), by = new Map(out.map(n => [n.id, n]));
  mine.forEach(l => {
    const r = R.get(l.id), w = by.get(l.id), b = base ? base[l.id] : undefined; if (!r || !w) return;
    const a = syNoteSig(l), c = syNoteSig(r); if (a === c || (b !== undefined && (a === b || c === b))) return;
    const lost = syNoteSig(w) === a ? r : l;
    w.pics = [...new Set(w.pics.concat(lost.pics))].slice(0, NT_PICS); w.at = [...new Set(w.at.concat(lost.at))]; w.tags = [...new Set(w.tags.concat(lost.tags))];
    { const F = flFix(flOf(w).concat(flOf(lost))); if (F.length) w.files = F; }
    if (w.t === lost.t && w.x === lost.x || !lost.x.trim() || (w.t === lost.t || !lost.t) && w.x.includes(lost.x.trim())) return;
    const id = "n" + syHash([lost.id, lost.t, lost.x]); if (by.has(id)) return;
    const copy = Object.assign(ntCopy(lost), { id, t: (lost.t || ntName(lost).slice(0, 60)) + " (other version)", pics: [], pin: false, rem: 0, rep: "" }); delete copy.files;
    by.set(id, copy); out.push(copy);
  });
  return out;
}
function ntSyncMerge(out, mine, theirs, base, swaps){
  // a copy last saved by an older version has no notes in it at all, which says nothing about them having been deleted
  const T = theirs.notes ? fixNotes(theirs.notes) : null, P = fixNotes(theirs.pnotes).map(n => Object.assign(n, { priv: n.priv || 1 }));
  // saved by a version that didn't know recordings, files and backgrounds: it dropped them without anyone asking, so they are put back
  if (!theirs.np) { const own = new Map(mine.notes.concat(mine.pnotes || []).map(n => [n.id, n])); (T || []).concat(P).forEach(r => { const o = own.get(r.id); if (o) ["bg", "files", "nw"].forEach(k => { if (o[k] && !r[k]) r[k] = o[k]; }); }); }
  let notes = T ? ntJoin(mine.notes, T, base && base.notes) : mine.notes.map(ntCopy);
  const pnotes = !mine.pnotes ? P : theirs.pnotes ? ntJoin(mine.pnotes, P, base && base.pnotes) : mine.pnotes.map(ntCopy);
  // made private on one device and edited on the other: it stays private, with the newer words
  const secret = new Map(pnotes.map(n => [n.id, n]));
  notes = notes.filter(n => { const p = secret.get(n.id); if (!p) return true; if (n.mt > p.mt) Object.assign(p, n, { priv: p.priv }); return false; });
  ntRepoint(notes.concat(pnotes), swaps);
  ntTake(out.links, notes); ntTake(out.priv || [], pnotes);
  out.notes = notes; out.pnotes = pnotes;
}
function ntSynced(out, mine){
  if (!out.notes) return;
  const stays = new Set(out.notes.concat(out.pnotes || []).map(n => n.id));
  ntToBin(mine.notes.filter(n => !stays.has(n.id)));
  db.nbin = db.nbin.filter(x => !stays.has(x.n.id));
  db.notes = out.notes.map(ntCopy).concat(privOpen ? (out.pnotes || db.notes.filter(isPrivNote)).map(ntCopy) : []);
  if (!privOpen && out.pnotes) ntAlarms(out.pnotes);
}

function ntDemo(){
  const at = t => db.links.filter(l => l.title.startsWith(t)).map(l => l.id), day = 864e5, t = now(), d = new Date(); d.setDate(d.getDate() + 1); d.setHours(9, 0, 0, 0);
  const N = (age, o) => fixNote(Object.assign({ id: ntId(), added: t - (age + 1) * day, mt: t - age * day }, o));
  db.notes = [
    N(0.05, { t: "Shopping", pin: true, tags: ["home"], x: "- [ ] Milk\n- [ ] Coffee beans\n- [ ] AA batteries\n- [x] Bread", rem: d.getTime(), rep: "week" }),
    N(0.3, { t: "Server box", pin: true, c: "blue", tags: ["network", "linux"], at: at("Arch"), x: "Runs on the **small PC** under the desk.\n\n- Backup every Sunday night\n- Router is on the top shelf" }),
    N(1, { t: "Rust, what to try next", tags: ["code"], at: at("Rust"), x: "Finish **chapter 8**, then the small web server at the end of the book." }),
    N(1.2, { t: "Film list", c: "clay", x: "- [ ] The one Sam talked about\n- [ ] Anything with trains\n- [x] The long space one" }),
    N(4, { t: "Paint colours", c: "sage", tags: ["home"], x: "Hall: warm white, two coats.\n\nKitchen: soft grey green, *one tin left* in the shed." }),
    N(5, { x: "Ask about the bike on Tuesday" }),
    N(8, { t: "Useful commands", tags: ["linux"], at: at("MDN"), x: "```\ndf -h\njournalctl -b -p err\n```\nThe second one lists errors since the last start." }),
    N(11, { t: "Holiday ideas", c: "sand", x: "# Somewhere by the sea\n1. Not too far\n2. Trains before flights\n3. A kitchen would be nice" })
  ];
}
