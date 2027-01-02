"use strict";
// ---- KlickDock core: helpers, saved data, the Android bridge, dialogs ----
// The js/ files load in number order and share one scope.
const $ = id => document.getElementById(id);
const esc = s => String(s == null ? "" : s).replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
const now = () => Date.now();
const sleep = ms => new Promise(r => setTimeout(r, ms));
function lsGet(k, d){ try { const v = localStorage.getItem(k); return v == null ? d : v; } catch (e) { return d; } }
function lsSet(k, v){ try { localStorage.setItem(k, v); return true; } catch (e) { return false; } }
// The browser part keeps about 5 MB. When something important doesn't fit, the spare copies make room for it.
function lsKeep(k, v){
  if (lsSet(k, v)) return true;
  if (typeof dbUnsafe === "undefined" || dbUnsafe) return false;
  ["kd1b", "kd1x"].forEach(x => { try { if (x !== k) localStorage.removeItem(x); } catch (e) {} });
  return lsSet(k, v);
}

// ---- icons (24px line icons) ----
const svg = p => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + p + '</svg>';
const IC = {
  chev: svg('<path d="M6 9l6 6 6-6"/>'),
  search: svg('<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>'),
  plus: svg('<path d="M12 5v14M5 12h14"/>'),
  menu: svg('<path d="M4 7h16M4 12h16M4 17h16"/>'),
  x: svg('<path d="M6 6l12 12M18 6L6 18"/>'),
  dots: svg('<circle cx="12" cy="5" r="1.4" fill="currentColor"/><circle cx="12" cy="12" r="1.4" fill="currentColor"/><circle cx="12" cy="19" r="1.4" fill="currentColor"/>'),
  more: svg('<path d="M4 7h16M4 12h16M4 17h10"/>'),
  pin: svg('<path d="M9 4h6l-1 6 3 3H7l3-3-1-6zM12 13v7"/>'),
  later: svg('<path d="M6 4h12v17l-6-4-6 4V4z"/>'),
  folder: svg('<path d="M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2V7z"/>'),
  unlock: svg('<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V7.5a4 4 0 017.6-1.7"/>'),
  lock: svg('<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 018 0v3"/>'),
  folderPlus: svg('<path d="M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2V7zM12 11v5M9.5 13.5h5"/>'),
  tag: svg('<path d="M3 12V4h8l10 10-8 8L3 12z"/><circle cx="7.5" cy="8.5" r="1.2" fill="currentColor"/>'),
  cards: svg('<rect x="3" y="4" width="8" height="7" rx="1.5"/><rect x="13" y="4" width="8" height="7" rx="1.5"/><rect x="3" y="13" width="8" height="7" rx="1.5"/><rect x="13" y="13" width="8" height="7" rx="1.5"/>'),
  list: svg('<path d="M8 6h13M8 12h13M8 18h13"/><circle cx="3.5" cy="6" r="1" fill="currentColor"/><circle cx="3.5" cy="12" r="1" fill="currentColor"/><circle cx="3.5" cy="18" r="1" fill="currentColor"/>'),
  grid: svg('<rect x="4" y="4" width="4" height="4" rx="1"/><rect x="10" y="4" width="4" height="4" rx="1"/><rect x="16" y="4" width="4" height="4" rx="1"/><rect x="4" y="10" width="4" height="4" rx="1"/><rect x="10" y="10" width="4" height="4" rx="1"/><rect x="16" y="10" width="4" height="4" rx="1"/><rect x="4" y="16" width="4" height="4" rx="1"/><rect x="10" y="16" width="4" height="4" rx="1"/><rect x="16" y="16" width="4" height="4" rx="1"/>'),
  ext: svg('<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 01-1 1H5a1 1 0 01-1-1V7a1 1 0 011-1h5"/>'),
  globe: svg('<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3.2 3 14.8 0 18M12 3c-3 3.2-3 14.8 0 18"/>'),
  tabs: svg('<rect x="3" y="4" width="18" height="16" rx="2.5"/><path d="M3 9h18M6.5 6.5h.01M9.5 6.5h.01"/>'),
  check: svg('<path d="M5 12.5l4.5 4.5L19 7.5"/>'),
  trash: svg('<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>'),
  edit: svg('<path d="M4 20h4L19 9a2.8 2.8 0 00-4-4L4 16v4zM13.5 6.5l4 4"/>'),
  copy: svg('<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 00-2-2H6a2 2 0 00-2 2v8a2 2 0 002 2h2"/>'),
  share: svg('<circle cx="6" cy="12" r="2.5"/><circle cx="18" cy="6" r="2.5"/><circle cx="18" cy="18" r="2.5"/><path d="M8.2 10.8l7.6-3.6M8.2 13.2l7.6 3.6"/>'),
  undo: svg('<path d="M9 14L4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 010 11H11"/>'),
  refresh: svg('<path d="M20 11a8 8 0 10-2.3 6M20 4v7h-7"/>'),
  alert: svg('<path d="M12 4l9.5 16h-19L12 4zM12 10v4.5M12 17.2v.2"/>'),
  download: svg('<path d="M12 4v11M7 11l5 5 5-5M5 20h14"/>'),
  moveto: svg('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><path d="M9 14h6M13 11l3 3-3 3"/>'),
  upload: svg('<path d="M12 16V5M7 9l5-5 5 5M5 20h14"/>'),
  gear: svg('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 00.3 1.9l.1.1a2 2 0 11-2.8 2.8l-.1-.1a1.7 1.7 0 00-1.9-.3 1.7 1.7 0 00-1 1.5V21a2 2 0 11-4 0v-.1a1.7 1.7 0 00-1.1-1.5 1.7 1.7 0 00-1.9.3l-.1.1a2 2 0 11-2.8-2.8l.1-.1a1.7 1.7 0 00.3-1.9 1.7 1.7 0 00-1.5-1H3a2 2 0 110-4h.1a1.7 1.7 0 001.5-1.1 1.7 1.7 0 00-.3-1.9l-.1-.1a2 2 0 112.8-2.8l.1.1a1.7 1.7 0 001.9.3h.1a1.7 1.7 0 001-1.5V3a2 2 0 114 0v.1a1.7 1.7 0 001 1.5 1.7 1.7 0 001.9-.3l.1-.1a2 2 0 112.8 2.8l-.1.1a1.7 1.7 0 00-.3 1.9v.1a1.7 1.7 0 001.5 1H21a2 2 0 110 4h-.1a1.7 1.7 0 00-1.5 1z"/>'),
  code: svg('<rect x="6.5" y="3" width="11" height="18" rx="2.5"/><path d="M9.6 12.2l1.7 1.7 3.1-3.6"/>'),
  dup: svg('<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 00-2-2H6a2 2 0 00-2 2v8a2 2 0 002 2h2M14 11.2v5.6M11.2 14h5.6"/>'),
  clock: svg('<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>'),
  inbox: svg('<path d="M3 13l3-8h12l3 8v6a1 1 0 01-1 1H4a1 1 0 01-1-1v-6zM3 13h5l1 3h6l1-3h5"/>'),
  layers: svg('<path d="M12 3l9 5-9 5-9-5 9-5zM3 13l9 5 9-5M3 17.5l9 5 9-5" />'),
  full: svg('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
  link: svg('<path d="M10 14a4 4 0 005.7 0l3-3a4 4 0 00-5.7-5.7l-1 1M14 10a4 4 0 00-5.7 0l-3 3a4 4 0 005.7 5.7l1-1"/>'),
  linkoff: svg('<path d="M10 14a4 4 0 005.7 0l3-3a4 4 0 00-5.7-5.7l-1 1M14 10a4 4 0 00-5.7 0l-3 3a4 4 0 005.7 5.7l1-1M4 4l16 16"/>'),
  select: svg('<rect x="4" y="4" width="16" height="16" rx="3"/><path d="M8.5 12.5l2.5 2.5 4.5-5"/>'),
  shield: svg('<path d="M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6z"/>'),
  merge: svg('<path d="M6 4v6a4 4 0 004 4h4a4 4 0 014 4v2M18 4v6M6 20v-2"/>'),
  clip: svg('<rect x="6" y="5" width="12" height="16" rx="2"/><path d="M9 5V4a1 1 0 011-1h4a1 1 0 011 1v1M9 12h6M9 16h4"/>'),
  note: svg('<path d="M5 4h14v12l-5 5H5V4zM14 21v-5h5M8.5 9h7M8.5 13h4"/>'),
  info: svg('<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.2"/>'),
  sun: svg('<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"/>'),
  device: svg('<rect x="6" y="3" width="12" height="18" rx="2"/><path d="M11 18h2"/>'),
  moon: svg('<path d="M20 14.5A8.5 8.5 0 119.5 4a7 7 0 0010.5 10.5z"/>')
};
const LOGO = '<svg viewBox="0 0 32 32" aria-hidden="true"><rect x=".5" y=".5" width="31" height="31" rx="9" fill="#fff" stroke="#dfe3ea"/><g fill="none" stroke-width="4.4" stroke-linecap="round" stroke-linejoin="round"><path d="M11.5 8.3v15.4" stroke="#3b6cf4"/><path d="M16 16.6L21.8 9" stroke="#ffb224"/><path d="M16 16.6l5.8 7.1" stroke="#ef5b5b"/></g></svg>';
const EMPTY_ART = '<svg class="big" viewBox="0 0 96 96" fill="none" aria-hidden="true"><path d="M48 12l34 17.5L48 47 14 29.5 48 12z" fill="currentColor" opacity=".95"/><path d="M14 44l34 17.5L82 44" stroke="currentColor" stroke-width="5" stroke-linecap="round" stroke-linejoin="round" opacity=".6"/><path d="M14 59l34 17.5L82 59" stroke="currentColor" stroke-width="5" stroke-linecap="round" stroke-linejoin="round" opacity=".3"/></svg>';

// ---- addresses ----
// Typed without http in front, a device on your own network (192.168.1.50:8080, nas:8080, router.local) is taken as http, as those rarely answer on https.
// The browser's address bar does the same.
function ownNet(s){
  const h = s.split(/[\/?#]/)[0].toLowerCase();
  return /^\d{1,3}(\.\d{1,3}){3}(:\d{1,5})?$/.test(h) || /^\[[\da-f:]+\](:\d{1,5})?$/.test(h) || /^localhost(:\d{1,5})?$/.test(h) || /^[a-z][a-z0-9-]*:\d{1,5}$/.test(h) || /\.(local|lan|home|internal|localdomain|home\.arpa)(:\d{1,5})?$/.test(h);
}
// Pasted or shared words with a link among them: only the link is kept, without a full stop or bracket that belongs to the sentence.
function pullUrl(text){
  const t = String(text || "").trim(), hit = t.match(/https?:\/\/[^\s<>"“”]+/i);
  let u = hit ? hit[0] : /\s/.test(t) ? t.split(/\s+/).find(w => /^[\w-]+(\.[\w-]+)*\.[a-z]{2,}([\/:?#]|\W*$)/i.test(w) && cleanUrl(w)) || t : t;
  if (u === t) return u;
  for (;;) {
    const c = u.slice(-1), n = x => u.split(x).length;
    if (/[.,;:!?'’»*]/.test(c) || (c === ")" && n(")") > n("(")) || (c === "]" && n("]") > n("["))) u = u.slice(0, -1); else return u;
  }
}
function cleanUrl(raw){
  let s = String(raw || "").trim();
  if (!s || /\s/.test(s)) return "";
  const hasScheme = /^[a-z][a-z0-9+.-]*:\/\//i.test(s);
  const own = !hasScheme && ownNet(s);
  if (!hasScheme) {
    if (/^[a-z][a-z0-9+.-]*:/i.test(s) && !/^[^\/:]+:\d+(\/|$)/.test(s)) return "";   // mailto:, tel:, javascript: ...
    if (/^[^\/?#]*@/.test(s) || (/^[\d.,]+$/.test(s) && !own)) return "";   // an email address or a plain number
    s = (own ? "http://" : "https://") + s;
  }
  try {
    const u = new URL(s);
    if (u.protocol !== "http:" && u.protocol !== "https:") return "";
    if (!hasScheme && !own && !u.hostname.includes(".")) return "";
    return u.href;
  } catch (e) { return ""; }
}
// asked for many times over on every redraw, so each address is only taken apart once
const domains = new Map();
function domain(url){
  let d = domains.get(url);
  if (d === undefined) { try { d = new URL(url).hostname.replace(/^www\./i, ""); } catch (e) { d = String(url || ""); } if (domains.size > 5000) domains.clear(); domains.set(url, d); }
  return d;
}
// A key that is the same for two addresses that lead to the same page (used to spot duplicates).
const TRACK = /^(utm_|mc_|at_(medium|campaign|custom|link|bbc|ptr|format)|(fb|g|d|tw|tt|y|ys)clid$|msclkid$|[gw]braid$|srsltid$|igshid$|igsh$|ref_$|_hsenc$|_hsmi$|_ga$|_gl$|mkt_tok$|li_fat_id$|vero_id$|oly_(enc|anon)_id$|_openstat$)/i;
function normKey(url){
  try {
    const u = new URL(url);
    let port = u.port; if ((u.protocol === "http:" && port === "80") || (u.protocol === "https:" && port === "443")) port = "";
    const ps = [...u.searchParams.entries()].filter(([k]) => !TRACK.test(k)).sort((a, b) => a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0);
    const qs = ps.map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(v)).join("&");
    let path = u.pathname.replace(/%[0-9a-f]{2}/gi, c => c.toUpperCase()).replace(/\/+$/, "").replace(/\/index\.(html?|php)$/i, "");
    // "#/…" and "#!…" name different pages in many web apps. A plain "#section" is a spot on the same page
    let hash = /^#(\/|!)/.test(u.hash) ? u.hash.replace(/\/+$/, "") : "";
    if (hash.length < 3) hash = "";
    return u.hostname.toLowerCase().replace(/^www\./, "") + (port ? ":" + port : "") + path + (qs ? "?" + qs : "") + hash;
  } catch (e) { return String(url).toLowerCase(); }
}
// A looser key, for addresses that probably show the same page but can't be merged without asking: a phone version, a short or shared link,
// one spot on a page, or an old name of the same site.
const SHARED = /^(ref|referrer|source|src|si|feature|share|shared|share_id|sharing|spm|from|via|smid|cmpid|ito|ncid|ocid|amp|outputtype)$/i;
const SAME_SITE = { "youtu.be": "youtube.com", "twitter.com": "x.com", "old.reddit.com": "reddit.com", "np.reddit.com": "reddit.com" };
function looseKey(url){
  try {
    const u = new URL(url);
    let host = u.hostname.toLowerCase().replace(/^((www|m|mobile|amp|touch)\.)+/, ""), path = u.pathname.replace(/\/+$/, "").replace(/\/amp$/i, "").replace(/\.amp$/i, "").replace(/\/index\.(html?|php)$/i, "");
    let q = [...u.searchParams.entries()].filter(([k]) => !TRACK.test(k) && !SHARED.test(k));
    const vid = host === "youtu.be" ? /^\/([\w-]{6,})$/.exec(path) : host === "youtube.com" ? /^\/(?:shorts|live|embed)\/([\w-]{6,})$/.exec(path) : null;
    if (host === "youtube.com" && path === "/watch") q = q.filter(([k]) => k === "v");
    if (vid) { path = "/watch"; q = [["v", vid[1]]]; }
    host = SAME_SITE[host] || host;
    const hash = /^#(\/|!)/.test(u.hash) && u.hash.length > 2 ? u.hash.replace(/\/+$/, "") : "";
    return host + (u.port ? ":" + u.port : "") + path.toLowerCase() + "?" + q.map(([k, v]) => encodeURIComponent(k) + "=" + encodeURIComponent(v)).sort().join("&") + hash;
  } catch (e) { return String(url).toLowerCase(); }
}
// the spot on the page an address points at, when it names one
function spotOf(url){ try { const h = new URL(url).hash; return /^#(\/|!|:~:|top$)/i.test(h) || h.length < 2 ? "" : h; } catch (e) { return ""; } }
// The name a site is registered under, so shop.example.co.uk and www.example.co.uk are one site and example.com is another.
function siteOf(url){
  try {
    const h = new URL(url).hostname.toLowerCase().replace(/\.$/, ""), p = h.split(".");
    if (/^[\d.]+$/.test(h) || h.includes(":")) return h;
    return p.slice(p.length > 2 && p[p.length - 1].length === 2 && /^(co|com|org|net|gov|edu|ac|or|ne|go|gob|nom|ltd|plc|sch|nhs|police|me)$/.test(p[p.length - 2]) ? -3 : -2).join(".");
  } catch (e) { return ""; }
}
function hue(s){ let h = 0; s = String(s); for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) >>> 0; return h % 360; }
// Colours a new link can get. Older links without one keep the colour of their site.
const PALETTE = [8, 28, 48, 90, 130, 160, 190, 215, 245, 275, 305, 335];
const randomHue = () => PALETTE[Math.floor(Math.random() * PALETTE.length)];
function linkHue(l){ return l && l.hue != null ? l.hue : hue(domain(l.url)); }
function letter(l){ const t = (l.title || domain(l.url) || "?").trim(); return (t[0] || "?").toUpperCase(); }
function ago(ts){
  if (!ts) return "";
  const s = Math.max(0, (now() - ts) / 1000);
  if (s < 60) return "just now";
  if (s < 3600) return Math.floor(s / 60) + "m ago";
  if (s < 86400) return Math.floor(s / 3600) + "h ago";
  if (s < 86400 * 7) return Math.floor(s / 86400) + "d ago";
  if (s < 86400 * 60) return Math.floor(s / 604800) + "w ago";
  return new Date(ts).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
}
const plural = (n, a, b) => n + " " + (n === 1 ? a : (b || a + "s"));

// ---- saved data ----
const KEY = "kd1";
const DEFAULTS = { lockWhen: "away", theme: "system", themeDark: "", themeLight: "", tTitle: "", tMeta: "", tTags: "", tSide: "", tButtons: "", tHead: "", tDesc: "", tFDesc: "", tFTitle: "", tFMeta: "", tFTags: "", tFSide: "", tFButtons: "", tFHead: "", tWeight: "", tSize: "", tAll: 0, tItalic: "", tCaps: "", tSolid: false, openMode: "internal", chooser: false, clip: true, showPriv: true, pinCards: true, desktop: true, adblock: true, privPins: false, fullscreen: false, view: "cards", sort: "new", engine: "ddg", lastBackup: 0, splash: "on", splashUntil: 0 };
let db = { v: 1, links: [], folders: [], settings: { ...DEFAULTS }, trash: [], notes: [], nbin: [] };
// A link has one main folder (folder) and any number of extra ones (xf). It shows up in every one of them.
const fids = l => l.folder ? [l.folder].concat(l.xf || []) : [];
const inFolders = (l, set) => fids(l).some(i => set.has(i));
function setFolders(l, ids){ ids = [...new Set(ids.filter(Boolean))]; l.folder = ids[0] || null; l.xf = ids.slice(1); if (l.folder === PRIV) rlSet(l, false); }   // the reading list never holds private links
// The reading list. rl is when a link was put on it, or last went from unread to read or back. It decides the order there, and which device is right.
function rlSet(l, on){ l.later = !!on; l.read = false; if (on) l.rl = now(); else delete l.rl; }
function rlRead(l, read){ if (!l.later || !!l.read === read) return; l.read = read; l.rl = now(); }
// Ids from a file are put straight into the page, so only plain characters are let through. The same id always comes out the same.
const safeId = v => String(v).replace(/[^\w.:-]/g, "_").slice(0, 80);
const NOTE_MAX = 20000, ICO_MAX = 100000;
function fixLink(l){
  if (!l || typeof l !== "object") return null;
  const url = cleanUrl(l.url); if (!url) return null;
  const st = l.st && typeof l.st === "object" ? { ok: !!l.st.ok, c: +l.st.c || 0, t: +l.st.t || 0, to: typeof l.st.to === "string" ? l.st.to : "", e: typeof l.st.e === "string" ? l.st.e : "", ...(+l.st.down ? { down: +l.st.down } : {}), ...(l.st.p ? { p: 1 } : {}) } : null;
  return {
    id: safeId(l.id || uid()), url, title: String(l.title || "").slice(0, 300), desc: String(l.desc || "").slice(0, 600),
    img: String(l.img || ""), icon: String(l.icon || ""), folder: l.folder ? safeId(l.folder) : null,
    xf: l.folder && l.folder !== PRIV && Array.isArray(l.xf) ? [...new Set(l.xf.filter(Boolean).map(safeId).filter(x => x !== safeId(l.folder) && x !== PRIV))].slice(0, 60) : [],
    tags: [...new Set((Array.isArray(l.tags) ? l.tags : []).map(t => String(t).trim()).filter(Boolean))].slice(0, 100),
    pin: !!l.pin, later: !!l.later && l.folder !== PRIV, read: !!l.read && l.folder !== PRIV, note: String(l.note || "").slice(0, NOTE_MAX * 5),   // two merged notes can be longer than one typed
    noimg: !!l.noimg,
    cv: typeof l.cv === "string" && /^[a-z]{1,12}$/.test(l.cv) ? l.cv : "",
    ico: typeof l.ico === "string" && l.ico.startsWith("data:image/") && l.ico.length < ICO_MAX ? l.ico : "",
    pic: typeof l.pic === "string" && l.pic.startsWith("data:image/") && l.pic.length < 400000 ? l.pic : "",
    hue: l.hue != null && l.hue !== "" && isFinite(+l.hue) ? ((+l.hue % 360) + 360) % 360 : null,
    openIn: ["internal", "external", "ask"].includes(l.openIn) ? l.openIn : "default",
    added: +l.added || now(), mt: +l.mt || 0, opened: +l.opened || 0, n: +l.n || 0, st, ...(l.later && +l.rl && l.folder !== PRIV ? { rl: +l.rl } : {})
  };
}
// what is in Trash: when it was deleted, the link, and the names of the folders it was in (f), so they can be made again if they have gone since
const fixTrash = list => (Array.isArray(list) ? list : []).map(x => { const l = x && fixLink(x.l); return l ? { at: +x.at || Date.now(), l, ...(Array.isArray(x.f) ? { f: x.f.slice(0, 60).map(p => (Array.isArray(p) ? p : []).slice(0, 20).map(n => String(n).slice(0, 80))) } : {}) } : null; }).filter(Boolean);
function fixData(j){
  // a folder or link listed twice (an old dragging fault did this) is kept once
  const once = (list, key) => { const seen = new Set(); return list.filter(x => { const k = key(x); return !seen.has(k) && seen.add(k); }); };
  const folders = once((Array.isArray(j.folders) ? j.folders : []).filter(f => f && f.id && f.name), f => safeId(f.id)).map(f => ({ id: safeId(f.id), name: String(f.name).slice(0, 80), parent: f.parent ? safeId(f.parent) : null, mt: +f.mt || 0 }));
  const ids = new Set(folders.map(f => f.id));
  folders.forEach(f => { if (f.parent && (!ids.has(f.parent) || f.parent === f.id)) f.parent = null; });
  // folders put inside each other (moved both ways on two synced devices) would vanish from the list, so the loop is opened at the same folder on every device
  const fm = new Map(folders.map(f => [f.id, f]));
  folders.slice().sort((a, b) => a.id < b.id ? -1 : 1).forEach(f => {
    const met = new Set([f.id]);
    for (let p = fm.get(f.parent); p; p = fm.get(p.parent)) { if (p === f) { f.parent = null; break; } if (met.has(p.id)) break; met.add(p.id); }
  });
  const links = once((Array.isArray(j.links) ? j.links : []).map(fixLink).filter(Boolean), l => l.id + " " + l.url);
  links.forEach(l => { if (l.folder && !ids.has(l.folder)) setFolders(l, fids(l).filter(i => ids.has(i))); else l.xf = l.xf.filter(i => ids.has(i)); });
  return { links, folders };
}
// ---- own pictures and icons ----
// In memory a link holds its own picture and icon itself (pic, ico). Everywhere they are written down, each one is saved once under a name made
// from what is in it, and the link only says which (kp:name), so a small change to the library stays small to save.
// A computer build only needs the same three functions on its own file system: picSave, picLoad and picTidy.
const PIC = "kp:", picBy = new Map(), picOf = new Map();   // name to picture, and back
let picHave = new Set();   // names known to be saved on this device
const isPic = v => typeof v === "string" && v.startsWith("data:image/");
function picHash(s){
  let a = 0xdeadbeef, b = 0x41c6ce57;
  for (let i = 0; i < s.length; i++) { const c = s.charCodeAt(i); a = Math.imul(a ^ c, 2654435761); b = Math.imul(b ^ c, 1597334677); }
  a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909);
  b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
  return "c" + (b >>> 0).toString(36).padStart(7, "0") + (a >>> 0).toString(36).padStart(7, "0") + s.length.toString(36);
}
function picKnow(name, data){ picOf.set(data, name); picBy.set(name, data); }
function picName(data){ let n = picOf.get(data); if (!n) picKnow(n = picHash(data), data); return n; }
const picRef = v => isPic(v) ? PIC + picName(v) : v;
// a link as it is written down, and a whole list of them or of the Trash
// A note holds its pictures the same way, as a list (pics)
const ntSlim = n => n.pics && n.pics.length ? Object.assign({}, n, { pics: n.pics.map(picRef) }) : n;
const ntBin = (t, fn) => (t || []).map(x => x.n.pics.length ? Object.assign({}, x, { n: fn(x.n) }) : x);
const picSlim = l => l.pic || l.ico ? Object.assign({}, l, { pic: picRef(l.pic), ico: picRef(l.ico) }) : l;
const picNames = list => { const s = new Set(); list.forEach(l => [l.pic, l.ico].concat(Array.isArray(l.pics) ? l.pics : []).forEach(v => { if (typeof v === "string" && v.startsWith(PIC)) s.add(v.slice(3)); })); return [...s]; };
// puts the pictures back into links that were read, in place. Ones not in "from" come out empty
function picFill(list, from){
  list.forEach(l => ["pic", "ico"].forEach(k => { if (typeof l[k] === "string" && l[k].startsWith(PIC)) l[k] = from.get(l[k].slice(3)) || ""; }));
  list.forEach(n => { if (Array.isArray(n.pics)) n.pics = n.pics.map(v => typeof v === "string" && v.startsWith(PIC) ? from.get(v.slice(3)) || "" : v).filter(Boolean); });
  return list;
}
function picWrite(name, text){
  if (NATIVE && typeof Android.picSave === "function") return nat("picSave", name, text) === true;
  return lsSet("kdp." + name, text);
}
// what is saved under these names, or null when they couldn't be read at all. One that isn't there is left out
function picRead(names){
  const out = new Map(); if (!names.length) return out;
  if (!(NATIVE && typeof Android.picLoad === "function")) {
    try { names.forEach(n => { const t = localStorage.getItem("kdp." + n); if (t) out.set(n, t); }); return out; } catch (e) { return null; }
  }
  const t = nat("picLoad", names.join("\n"));
  if (typeof t !== "string" || t === "!") return null;
  t.split("\n").forEach(x => { const i = x.indexOf("\t"); if (i > 0) out.set(x.slice(0, i), x.slice(i + 1)); });
  return out;
}
// The pictures of a library that was just read, in the Trash too. False when they couldn't be read, so nothing is saved over them
function picOpen(j){
  const list = (Array.isArray(j.links) ? j.links : []).concat((Array.isArray(j.trash) ? j.trash : []).map(x => x && x.l)).concat(Array.isArray(j.notes) ? j.notes : [], (Array.isArray(j.nbin) ? j.nbin : []).map(x => x && x.n)).filter(l => l && typeof l === "object"), names = picNames(list);
  const got = picRead(names.filter(n => !picBy.has(n))); if (!got) return false;
  got.forEach((t, n) => { if (isPic(t)) { picKnow(n, t); picHave.add(n); } });
  picFill(list, picBy);
  return true;
}
// for saving: writes a picture that isn't saved yet. One that can't be written stays inside the link, so it is never lost
function picPut(l){
  if (!l.pic && !l.ico) return l;
  return Object.assign({}, l, { pic: picPutOne(l.pic), ico: picPutOne(l.ico) });
}
function picPutOne(v){ if (!isPic(v)) return v; const n = picName(v); if (!picHave.has(n)) { if (!picWrite(n, v)) return v; picHave.add(n); } return PIC + n; }
const ntPut = n => n.pics.length ? Object.assign({}, n, { pics: n.pics.map(picPutOne) }) : n;
const picTrash = (t, fn) => (t || []).map(x => x.l.pic || x.l.ico ? Object.assign({}, x, { l: fn(x.l) }) : x);
// Pictures nothing uses any more are deleted a little later. The safety copies count as using them. The ones of the Private folder have names
// starting with p, and are only judged when what it holds is known.
let picUsed = new Set(), picT = 0, privPics = null;
function picTidySoon(ms){ clearTimeout(picT); picT = setTimeout(picTidy, ms || 15000); }
function picTidy(){
  if (!dbLoaded || dbUnsafe) return;
  const keep = new Set(picUsed);
  flNew.forEach(n => keep.add(n));
  [KEY, BAK, "kd1x", KEPT, FL_PEND].forEach(k => (lsGet(k, "").match(/kp:c[0-9a-z]+/g) || []).forEach(x => keep.add(x.slice(3))));
  if (privPics) { privPics.forEach(n => keep.add(n)); flPriv.forEach((v, n) => { if (!privPics.has(v[0])) flPriv.delete(n); }); } else keep.add("*");   // a locked copy about to go mustn't count as there
  picHave = new Set([...picHave].filter(n => keep.has(n)));
  if (NATIVE) { nat("picTidy", [...keep].join("\n")); return; }
  try { Object.keys(localStorage).filter(k => k.startsWith("kdp.")).forEach(k => { const n = k.slice(4); if (!keep.has(n) && !(n[0] === "p" && !privPics)) localStorage.removeItem(k); }); } catch (e) {}
}
// forgets the pictures only the Private folder used, once it has locked
function picForget(){
  const own = [], add = l => { [l.pic, l.ico].concat(l.pics || []).forEach(v => { if (isPic(v)) own.push([picName(v), v]); }); };
  db.links.forEach(add); (db.trash || []).forEach(x => add(x.l)); db.notes.forEach(add); db.nbin.forEach(x => add(x.n));
  picBy.clear(); picOf.clear(); own.forEach(([n, v]) => picKnow(n, v));
  privPic.clear(); privWas = "";
}
// Safety net for the saved links. BAK holds the last good copy, and nothing is ever written over data that could not be read.
const BAK = "kd1b";
let dbUnsafe = false, allowEmpty = false;
let dbLoaded = false;   // until the saved library has been read, what is in memory is empty and must never be saved over it
function rawGet(k){ try { return localStorage.getItem(k); } catch (e) { dbUnsafe = true; return null; } }
// A library too big for the browser part lives in the file copy, and only a note saying so (with the settings) is kept here.
const BIG = 4000000;
let inFile = false;
const isNote = raw => typeof raw === "string" && raw.slice(0, 40).includes('"inFile":1');
function loadDb(){
  healPriv();
  let raw = rawGet(KEY);
  // nothing here at all, not even an emptied library: the page's storage was lost, so the file copy comes straight back
  if (raw === null && !dbUnsafe) { const m = mirrorRaw(); if (countOf(m) || ntCount(m)) raw = m; }
  if (isNote(raw)) { inFile = true; raw = mirrorRaw(); if (!raw) { dbUnsafe = true; return; } }
  if (raw) {
    try {
      const j = JSON.parse(raw);
      if (j && Array.isArray(j.links)) {
        if (!picOpen(j)) { dbUnsafe = true; return; }   // the library is fine, only its pictures can't be read this time
        const d = fixData(j);
        db = { v: 1, links: d.links, folders: d.folders, settings: { ...DEFAULTS, ...(j.settings || {}) }, trash: fixTrash(j.trash), notes: fixNotes(j.notes), nbin: fixNbin(j.nbin) };
        ntSweep();
        if (!inFile && d.links.length && raw.length < 1500000 && rawGet(BAK) !== raw) lsSet(BAK, raw);
      } else dbUnsafe = true;
    } catch (e) { dbUnsafe = true; }
    if (dbUnsafe && !inFile) lsSet("kd1x", raw);
  }
}
function mirrorRaw(){ try { const r = nat("loadMirror"); return typeof r === "string" ? r : ""; } catch (e) { return ""; } }
function ntCount(raw){ try { return fixNotes(JSON.parse(raw || "").notes).length; } catch (e) { return 0; } }
function countOf(raw){ try { const j = JSON.parse(raw || ""); return j && Array.isArray(j.links) ? fixData(j).links.length : 0; } catch (e) { return 0; } }
// the copy with the most links, from the in-storage copy or the file copy
function bestCopy(){ const a = rawGet(BAK) || "", b = mirrorRaw(); const na = countOf(a), nb = countOf(b); return nb > na ? { raw: b, n: nb } : { raw: a, n: na }; }
// When the library comes up empty the safety copy is also set aside, where normal saving never writes.
// It stays in Backup and restore until it is restored or deleted.
const KEPT = "kdkept";
function keptRaw(){ if (!NATIVE) return lsGet(KEPT, ""); try { const r = nat("keptCopy"); return typeof r === "string" ? r : ""; } catch (e) { return ""; } }
function keptWrite(raw){ if (NATIVE) nat("keepCopy", raw); else lsSet(KEPT, raw); }
// a smaller copy never takes the place of a bigger one
function keepAside(raw, n){ if (n >= countOf(keptRaw())) keptWrite(raw); }
// Into an empty library the copy comes back exactly as it was. Otherwise only what is missing is added, so newer links stay.
function restoreCopy(raw){
  try {
    const j = JSON.parse(raw), was = keptRaw();
    if (!picOpen(j)) throw 0;
    if (db.links.some(l => !isPrivLink(l)) || db.folders.some(f => f.id !== PRIV)) {
      const res = mergeImport({ ...j, own: true }, false);
      keptWrite("");
      toast(plural(res.added, "link") + " added" + (res.skipped ? ", " + res.skipped + " already saved" : ""), { action: "Undo", fn: () => { res.undo(); if (was) keptWrite(was); persist(); render(); } });
      return true;
    }
    const d = fixData(j);
    db.links = d.links.concat(db.links.filter(isPrivLink)); db.folders = d.folders.concat(db.folders.filter(f => f.id === PRIV)); db.settings = { ...DEFAULTS, ...(j.settings || {}) };
    db.trash = fixTrash(j.trash);
    { const have = new Set(db.notes.map(n => n.id)); db.notes = db.notes.concat(fixNotes(j.notes).filter(n => !have.has(n.id))); }
    persist(); render(); keptWrite(""); toast("Links restored");
    return true;
  } catch (e) { toast("The safety copy couldn’t be read"); return false; }
}
// Called once at start: explains an unreadable library, or offers the safety copy when the library came up empty.
function checkSafety(){
  if (!dbUnsafe && !inFile && db.links.some(l => !isPrivLink(l))) flush();   // makes sure the file copy exists after an update
  if (dbUnsafe) { modal({ title: "Your links couldn’t be read", body: '<p class="muted" style="margin:6px 0 8px">Android didn’t let KlickDock read its saved links this time. Nothing has been changed or saved over them. Close KlickDock fully and open it again. If they’re still missing, restore your backup from Backup and restore.</p>', actions: [{ label: "OK", cls: "pri" }] }); return; }
  const best = bestCopy(), n = best.n;
  if (!n || db.links.some(l => !isPrivLink(l)) || db.folders.length) return;
  keepAside(best.raw, n);
  modal({ title: "Restore your links?", body: '<p class="muted" style="margin:6px 0 8px">' + esc("Your library is empty, but KlickDock kept a safety copy with " + plural(n, "link") + ". Restore it?") + '</p>', cancelValue: false,
    actions: [{ label: "Not now", fn: () => { toast("The copy is kept in Backup and restore"); } }, { label: "Restore", cls: "pri", fn: () => { restoreCopy(best.raw); } }] });
}
let saveT = 0;
function persist(ms){ clearTimeout(saveT); saveT = setTimeout(flush, ms || 200); }
// ---- the private folder ----
// Its links live in their own storage and only join the library in memory while it is unlocked.
// It is only ever open when its links could be read, so nothing can be put in it that would be saved nowhere.
// They are left out of the main save, out of backups and out of exports.
const PRIV = "__priv", PKEY = "kd1p";
let privOpen = false;
// While private links or passwords are open, the recent apps picture doesn't show them. Screenshots still work.
function guardRecents(){ if (NATIVE && typeof Android.hideRecents === "function") nat("hideRecents", privOpen || !!(window.vaultIsOpen && vaultIsOpen())); }
const isPrivLink = l => l.folder === PRIV;
// On the phone the saved private links are locked with a key Android keeps (PrivBox.kt), so a copy of the app's files can't be read.
// If this phone's key can't open them (restored from a cloud backup onto another phone, say) they are left exactly as they are and never written over.
let privBad = false;
// The private notes are kept beside the links. privNotes is what was last read while the folder is locked, null when it has to be read first.
let privNotes = null;
function privRead(){
  privBad = false; privNotes = null;
  const raw = lsGet(PKEY, "");
  if (!raw) { privNotes = []; return []; }
  let txt = raw;
  if (raw.slice(0, 3) === "k1.") {
    txt = NATIVE ? String(nat("privOpen", raw) || "") : "";
    if (!txt) { privBad = true; return []; }
  }
  try { const j = JSON.parse(txt); if (j && Array.isArray(j.links)) { const nn = Array.isArray(j.notes) ? j.notes : []; if (privPicsIn(j.links.concat(nn))) { flPrivIn(j.fm); privNotes = nn; return j.links; } } } catch (e) {}
  privBad = true; return [];   // damaged, so it is not written over either
}
// Its pictures are saved beside it, each locked with the same key and under a name that says nothing. One that can't be locked stays inside the links.
const privPic = new Map();   // picture to its name there
let privT = 0, privWas = "", privBox = "";   // what was last written, before and after locking
function privPicsIn(links){
  const names = picNames(links), known = new Map([...privPic].map(([d, n]) => [n, d])), got = picRead(names.filter(n => !known.has(n)));
  if (!got) return false;
  for (const [n, t] of got) {
    const d = t.slice(0, 3) === "k1." ? (NATIVE ? String(nat("privOpen", t) || "") : "") : t;
    if (!isPic(d)) return false;
    known.set(n, d); privPic.set(d, n);
  }
  privPics = new Set(names);
  known.forEach(d => picName(d));
  picFill(links, known);
  return true;
}
function privPicsOut(links, notes){
  const used = new Set();
  const put = v => {
    if (!isPic(v)) return v;
    let n = privPic.get(v);
    if (!n) {
      const s = NATIVE ? nat("privSeal", v) : v; n = "p" + uid();
      if (typeof s !== "string" || !s || !picWrite(n, s)) return v;
      privPic.set(v, n);
    }
    used.add(n); return PIC + n;
  };
  const out = links.map(l => l.pic || l.ico ? Object.assign({}, l, { pic: put(l.pic), ico: put(l.ico) }) : l);
  return [out, used, notes.map(n => (n.pics || []).length ? Object.assign({}, n, { pics: n.pics.map(put) }) : n)];
}
function privWrite(links, notes){
  if (!notes) { if (!privOpen && !privNotes) privRead(); notes = privOpen ? db.notes.filter(isPrivNote) : privNotes; }
  if (privBad) return false;
  const [slim, used, slimN] = privPicsOut(links, notes), fm = flPrivOut(slimN);
  Object.values(fm).forEach(v => used.add(v[0]));
  const was = JSON.stringify(Object.assign(slimN.length ? { links: slim, notes: slimN } : { links: slim }, Object.keys(fm).length ? { fm } : {}));
  let out = was;
  // locking takes a while, so it is skipped when nothing in there has changed
  if (was === privWas && lsGet(PKEY, "") === privBox) return true;
  if (NATIVE) { const s = nat("privSeal", out); if (typeof s === "string" && s) out = s; }
  const ok = lsKeep(PKEY, out);
  if (!ok) { storeWarn(); return false; }
  if (!privOpen) privNotes = notes;
  privCopy(out); privWas = was; privBox = out;
  const gone = !privPics || [...privPics].some(n => !used.has(n)); privPics = used;
  if (gone) { privPic.forEach((n, d) => { if (!used.has(n)) privPic.delete(d); }); picTidySoon(); }
  return true;
}
// empties it for good
function privClear(){ lsSet(PKEY, ""); privCopy(""); privPics = new Set(); privPic.clear(); flPriv.clear(); flPend.clear(); flPendSave(); picTidySoon(); }
// A second copy of the locked private links is kept outside the page's storage, as for the library and the passwords.
function privCopy(sealed){ if (NATIVE && (!sealed || sealed.slice(0, 3) === "k1.")) nat("privMirror", sealed); }
// Brings it back if the storage was lost. An emptied private folder still has its (empty) entry, so it stays empty.
function healPriv(){
  try {
    const raw = localStorage.getItem(PKEY);
    if (raw === null) { const m = nat("privLoad"); if (typeof m === "string" && m) lsSet(PKEY, m); }
    else privCopy(raw);   // makes sure the copy exists after an update
  } catch (e) {}
}
// Clearing website data also empties this page's own storage, so the app keeps it here and puts it back.
let kept = null;
function keepStore(){
  flush();
  kept = {};
  try { for (let i = 0; i < localStorage.length; i++) { const k = localStorage.key(i); kept[k] = localStorage.getItem(k); } } catch (e) {}
}
function putStoreBack(){
  Object.keys(kept || {}).forEach(k => { try { localStorage.removeItem(k); } catch (e) {} lsSet(k, kept[k]); });
  kept = null;
}
// Links saved by an older version are plain text. Lock them once at start-up.
function lockPrivStore(){
  try { const raw = lsGet(PKEY, ""); if (raw && raw.slice(0, 3) !== "k1." && NATIVE) { const arr = privRead(); if (!privBad && (arr.length || privNotes.length)) privWrite(arr); } } catch (e) {}
}
function loadPriv(){
  const out = privRead().map(fixLink).filter(Boolean).map(l => Object.assign(l, { folder: PRIV }));
  // read while it is locked, for a sync say: its pictures aren't kept in memory for longer than that takes
  clearTimeout(privT); if (!privOpen) privT = setTimeout(() => { if (!privOpen) { privNotes = null; picForget(); } }, 3000);
  return out;
}
function loadPrivNotes(){ loadPriv(); return fixNotes(privNotes).map(n => Object.assign(n, { priv: n.priv || 1 })); }
// The private links couldn't be written. Ones that came out of the library just now go back to where they were, or they would be saved nowhere.
function privBack(){
  let was = []; try { was = JSON.parse(inFile ? mirrorRaw() : rawGet(KEY) || "").links || []; } catch (e) {}
  const at = new Map(was.map(l => [l.id, l])); let n = 0;
  try { const nt = new Set((JSON.parse(inFile ? mirrorRaw() : rawGet(KEY) || "").notes || []).map(x => x.id)); db.notes.forEach(x => { if (x.priv && nt.has(x.id)) x.priv = 0; }); } catch (e) {}
  db.links.forEach(l => { const o = isPrivLink(l) && at.get(l.id); if (o) { l.folder = o.folder || null; l.xf = (o.xf || []).slice(); n++; } });
  if (n) setTimeout(render);
}
let storeTold = false;
function storeWarn(){
  if (storeTold) return; storeTold = true;
  setTimeout(() => modal({ title: "Your last changes couldn’t be saved", body: '<p class="muted" style="margin:6px 0 8px">There’s no room left for them on this device. Make a backup now, then free some space on the device or remove a few of your own pictures. Changes made until then are lost when KlickDock closes.</p>', actions: [{ label: "OK", cls: "pri" }] }), 0);
}
function saveLib(out){
  const big = out.length > BIG;
  if (!big && lsKeep(KEY, out)) {
    inFile = false; storeTold = false;
    nat("saveMirror", out, allowEmpty);   // plain file copy outside the WebView storage
    return true;
  }
  // The file copy takes over. The old copy here only makes way once the file is known to be written.
  const ok = inFile ? nat("saveMirror", out, allowEmpty) : nat("saveMirrorNow", out);
  if (ok !== true) { if (big && lsKeep(KEY, out)) return true; storeWarn(); return false; }
  if (!inFile) ["kd1b", KEY].forEach(k => { try { localStorage.removeItem(k); } catch (e) {} });
  inFile = lsSet(KEY, JSON.stringify({ inFile: 1, v: 1, settings: db.settings }));
  return true;
}
function flush(){
  clearTimeout(saveT);
  if (!dbLoaded || dbUnsafe) return;   // not read yet, or could not be read, so never write over the saved links
  if (!db.links.some(l => !isPrivLink(l))) {
    if (allowEmpty) lsSet(BAK, "");
    else { const prev = rawGet(KEY); if (prev && prev.length < 1500000) { try { const p = JSON.parse(prev); if (p && Array.isArray(p.links) && p.links.length) lsSet(BAK, prev); } catch (e) {} } }
  } else allowEmpty = false;
  ntSweep();
  if (window.syStamp) syStamp();
  const locked = privOpen ? lsGet(PKEY, "") : "";
  if (privOpen && !privWrite(db.links.filter(isPrivLink))) privBack();
  const lib = { links: db.links.filter(l => !isPrivLink(l)).map(picPut), trash: picTrash(db.trash, picPut), notes: db.notes.filter(n => !n.priv).map(ntPut), nbin: ntBin(db.nbin, ntPut) };
  const out = JSON.stringify(Object.assign({}, db, lib, { folders: db.folders.filter(f => f.id !== PRIV) }));
  const used = new Set(picNames(lib.links.concat(lib.trash.map(x => x.l), lib.notes, lib.nbin.map(x => x.n))));
  flNames(lib.notes.concat(lib.nbin.map(x => x.n))).forEach(n => used.add(n));
  if ([...picUsed].some(n => !used.has(n))) picTidySoon();
  picUsed = used;
  // the library wasn't saved, so a link just taken out of the private folder is only safe in there
  const saved = saveLib(out); if (saved) used.forEach(n => flNew.delete(n));
  if (!saved && locked) { if (lsSet(PKEY, locked)) privCopy(locked); privPics = null; }
  pushHues(); ntAlarms();
  if (window.syncDirty) syncDirty();
}
// The built-in browser colours each tab letter the same as that link in the library, and shows the icon chosen for it.
let lastHues = "";
let lastStart = "";
// The pinned links the built-in browser's new tab page shows. Icons for the private folder's pins are only ones kept inside the link, nothing is fetched.
function pinItems(list, own, named){
  return list.filter(l => l.pin).sort((a, b) => a.added - b.added).slice(0, 60).map(l => ({ d: l.id, u: l.url, t: (l.title || domain(l.url) || "").slice(0, 60), i: l.ico && l.ico.length < 200000 ? (named ? picName(l.ico) : l.ico) : (!own && l.icon && l.icon.length < 20000 ? l.icon : ""), o: l.ico ? 1 : 0, h: linkHue(l), c: (l.title || domain(l.url) || "?").trim().charAt(0).toUpperCase() }));
}
// Called by the browser when private mode is entered (the lock has just been passed).
// a screen being tried on a tablet keeps a full screen switch of its own, so it never changes the app's
const fullKey = () => nat("forceLayout") ? "tryFull" : "fullscreen";
window.__setFull = on => { db.settings[fullKey()] = !!on; persist(); setsShow(); };
window.__privStart = () => {
  if (!NATIVE) return;
  if (!db.settings.privPins) { nat("setStartPriv", ""); return; }
  const arr = privOpen ? db.links.filter(isPrivLink) : loadPriv();
  nat("setStartPriv", JSON.stringify({ pins: pinItems(arr, true) }));
};
function pushStart(){ try {
  const L = (db.links || []).filter(l => !isPrivLink(l)), s = JSON.stringify(pinItems(L, false, true));   // compared by the icons' names, they are long
  if (s !== lastStart) { lastStart = s; nat("setStart", JSON.stringify({ logo: LOGO, pins: pinItems(L, false) })); }
} catch (e) {} }
let lastSug = "";
function pushSuggest(){ try { const s = JSON.stringify((db.links || []).filter(l => !isPrivLink(l)).map(l => [l.url, (l.title || "").slice(0, 120)])); if (s !== lastSug) { lastSug = s; nat("setSuggest", s); } } catch (e) {} }
function pushHues(){ pushSuggest(); pushStart(); try { const all = ico => JSON.stringify((db.links || []).map(l => isPrivLink(l) ? [l.url, domain(l.url), linkHue(l)] : [l.url, domain(l.url), linkHue(l), l.ico ? ico(l.ico) : "", /^https?:/i.test(l.icon || "") && l.icon.length < 2000 ? l.icon : ""])), s = all(picName); if (s !== lastHues) { lastHues = s; nat("setHues", all(x => x)); } } catch (e) {} }
window.addEventListener("pagehide", flush);
document.addEventListener("visibilitychange", () => { if (document.hidden) flush(); });
const byId = id => db.links.find(l => l.id === id);
const folderById = id => db.folders.find(f => f.id === id);
// a folder's name inside a sentence
const placeName = id => id === PRIV ? "the Private folder" : folderName(id);
const folderName = id => { const f = folderById(id); return f ? f.name : ""; };
function childrenOf(pid){ const l = db.folders.filter(f => (f.parent || null) === (pid || null)); return db.settings.folderMine ? l : l.sort((a, b) => (a.id === PRIV) - (b.id === PRIV) || a.name.localeCompare(b.name, undefined, { sensitivity: "base", numeric: true })); }
function folderTree(){ const out = []; (function walk(pid, depth){ childrenOf(pid).forEach(f => { out.push({ f, depth }); walk(f.id, depth + 1); }); })(null, 0); return out; }
// how far in a folder starts. Deep ones step in less and less, so their names keep some room
const folderPad = depth => 10 + Math.min(depth, 3) * 18 + Math.max(0, Math.min(depth, 7) - 3) * 6;
// another folder with this name in the same place, whichever way it is written
const folderTwin = (name, parent, own) => db.folders.find(f => f.id !== own && f.id !== PRIV && (f.parent || null) === (parent || null) && fold(f.name) === fold(name));
function folderIds(id){ const s = new Set([id]); let grew = true; while (grew) { grew = false; db.folders.forEach(f => { if (f.parent && s.has(f.parent) && !s.has(f.id)) { s.add(f.id); grew = true; } }); } return s; }
function folderNames(id){ const out = []; let f = folderById(id), n = 0; while (f && n++ < 20) { out.unshift(f.name); f = f.parent ? folderById(f.parent) : null; } return out; }
const folderPath = id => folderNames(id).join(" / ");
function allTags(){ const m = new Map(); db.links.forEach(l => isPrivLink(l) || l.tags.forEach(t => { const k = t.toLowerCase(); const e = m.get(k); if (e) e.n++; else m.set(k, { name: t, n: 1 }); }));
  db.notes.forEach(n => n.priv || n.tags.forEach(t => { const k = t.toLowerCase(), e = m.get(k); if (e) e.n++; else m.set(k, { name: t, n: 1 }); }));
  return [...m.values()].sort((a, b) => b.n - a.n || a.name.localeCompare(b.name)); }
// a tag as it is saved: no # in front, no commas, no double spaces. One that is on a link already keeps the way it was first written
function canonTag(t){
  t = String(t).replace(/[,\s]+/g, " ").trim().replace(/^[#\s]+/, "");
  const k = t.toLowerCase(), e = allTags().find(x => x.name.toLowerCase() === k);
  return e ? e.name : t.slice(0, 60).trim();
}
// for searching: lower case with the accents taken off, so "cafe" finds "Café"
const fold = s => { s = String(s).toLowerCase(); return /[^\x00-\x7f]/.test(s) ? s.normalize("NFD").replace(/[\u0300-\u036f]/g, "") : s; };
const hasTag = (l, t) => l.tags.some(x => x.toLowerCase() === String(t).toLowerCase());
// Only the library. What is in the Private folder is never given away here, so the answer is the same whether it is open or locked.
function findByUrl(url){ const k = normKey(url); return db.links.find(l => !isPrivLink(l) && normKey(l.url) === k); }

// Undo for bigger changes: keeps the data from before and puts it back.
// Deleted links wait in the trash (the last 1,000) until they are restored or deleted for good. The private folder's links never go there.
function trashLinks(list){
  const t = (list || []).filter(l => l && !isPrivLink(l)).map(l => ({ at: Date.now(), l, ...(l.folder ? { f: fids(l).map(folderNames) } : {}) }));
  if (!t.length) return;
  db.trash = t.concat(db.trash || []).slice(0, 1000);
}
function withUndo(label, fn, after){   // after: runs once it has been undone, for a window that is still showing the result
  const before = libSnap();
  fn(); ntSweep();
  const back = undoer(before);
  persist(); render();
  toast(label, { action: "Undo", fn: () => { back(); persist(); render(); if (after) after(); } });
}
// Notes what has changed since "before" and returns the step back. Only those things are put back, so anything saved or edited in the
// meantime stays, and private links go back into the private folder even when it has locked since.
const libSnap = () => JSON.stringify({ links: db.links.map(picSlim), folders: db.folders, trash: picTrash(db.trash, picSlim), notes: db.notes.map(ntSlim), nbin: ntBin(db.nbin, ntSlim) });
function undoer(before){
  const j = JSON.parse(before); picFill(j.links.concat((j.trash || []).map(x => x.l), j.notes || [], (j.nbin || []).map(x => x.n)), picBy);
  const txt = x => JSON.stringify(x), tid = x => x.at + "|" + x.l.id;
  const diff = (was, is, key) => {
    const W = new Map(was.map(x => [key(x), x])), I = new Map(is.map(x => [key(x), x])), order = was.map(key);
    const gone = [], came = [], edits = [];
    was.forEach((x, i) => { if (!I.has(key(x))) gone.push({ x, after: order.slice(0, i) }); });
    is.forEach(x => {
      const o = W.get(key(x)); if (!o) { came.push(key(x)); return; }
      const f = {}; let n = 0;
      new Set(Object.keys(o).concat(Object.keys(x))).forEach(k => { if (k !== "mt" && o[k] !== x[k] && txt(o[k]) !== txt(x[k])) { f[k] = o[k]; n++; } });
      if (n) edits.push([key(x), f]);
    });
    return { gone, came, edits, key };
  };
  const put = (list, d) => {
    const out = new Set(d.came); list = list.filter(x => !out.has(d.key(x)));
    const at = new Map(list.map(x => [d.key(x), x]));
    d.edits.forEach(([k, f]) => { const x = at.get(k); if (x) Object.keys(f).forEach(q => { if (f[q] === undefined) delete x[q]; else x[q] = f[q]; }); });
    d.gone.forEach(g => {
      if (at.has(d.key(g.x))) return;
      // back to its old place: behind the nearest one before it that is still there
      let i = -1; for (let n = g.after.length - 1; n >= 0 && i < 0; n--) if (at.has(g.after[n])) i = list.findIndex(x => d.key(x) === g.after[n]);
      list.splice(i + 1, 0, g.x); at.set(d.key(g.x), g.x);
    });
    return list;
  };
  const id = x => x.id, L = diff(j.links, db.links, id), F = diff(j.folders, db.folders, id), T = j.trash ? diff(j.trash, db.trash || [], tid) : null;
  const nid = x => x.at + "|" + x.n.id, N = j.notes ? diff(j.notes, db.notes, id) : null, B = j.nbin ? diff(j.nbin, db.nbin, nid) : null, nowP = new Map(db.notes.map(n => [n.id, n.priv]));
  const now2 = new Map(db.links.map(l => [l.id, isPrivLink(l)]));
  const secret = L.gone.some(g => isPrivLink(g.x)) || L.came.some(k => now2.get(k)) || L.edits.some(([k, f]) => now2.get(k) || f.folder === PRIV) ||
    !!N && (N.gone.some(g => g.x.priv) || N.came.some(k => nowP.get(k)) || N.edits.some(([k, f]) => nowP.get(k) || f.priv));
  return () => {
    const shut = secret && !privOpen, hidden = shut ? loadPriv() : [], hiddenN = shut ? loadPrivNotes() : [];
    if (shut && privBad) { toast("The Private folder can’t be opened, so this can’t be undone"); return false; }
    const all = put(db.links.concat(hidden), L);
    const allN = N ? put(db.notes.concat(hiddenN), N) : db.notes.concat(hiddenN);
    if (shut && !privWrite(all.filter(isPrivLink), allN.filter(isPrivNote))) return false;
    db.notes = shut ? allN.filter(n => !n.priv) : allN;
    db.links = shut ? all.filter(l => !isPrivLink(l)) : all;
    db.folders = put(db.folders, F);
    if (!privOpen) db.folders = db.folders.filter(f => f.id !== PRIV);
    if (T) db.trash = put(db.trash || [], T).slice(0, 1000);
    if (B) db.nbin = put(db.nbin, B).slice(0, 500);
    return true;
  };
}

// ---- the Android bridge ----
const NATIVE = !!(window.Android && typeof window.Android.openInternal === "function");
const pending = {};
let nid = 0;
window.__kdReply = (id, json) => { const f = pending[id]; if (!f) return; delete pending[id]; let v; try { v = JSON.parse(json); } catch (e) { v = {}; } f(v); };
// Asks the app to do something that needs the network or the file system and waits for its answer.
// Android cuts the network to an app that is out of sight, so checking waits until you are back, and a failure it cut across is tried again.
const awayMark = () => NATIVE && typeof Android.awayMark === "function" ? Android.awayMark() : 0;
const pause = ms => new Promise(go => setTimeout(go, ms));
async function awake(stopped){
  if (awayMark() >= 0) return;
  while (awayMark() < 0 && !stopped()) await pause(500);
  await pause(1500);   // the network takes a moment to come back
}
async function unbroken(job, good, stopped = () => false){
  for (;;) {
    await awake(stopped);
    const mark = awayMark(), r = await job();
    if (stopped() || good(r) || awayMark() === mark) return r;
  }
}
function ask(method, args, fallback, timeout){
  return new Promise(res => {
    if (!NATIVE || typeof Android[method] !== "function") { Promise.resolve(fallback ? fallback() : {}).then(res, () => res({})); return; }
    const id = "n" + (++nid);
    const t = setTimeout(() => { if (pending[id]) { delete pending[id]; res({ err: "timeout" }); } }, timeout || 25000);
    pending[id] = v => { clearTimeout(t); res(v); };
    try { Android[method](id, ...args); } catch (e) { delete pending[id]; clearTimeout(t); res({ err: String(e) }); }
  });
}
function nat(method, ...args){ try { if (NATIVE && typeof Android[method] === "function") return Android[method](...args); } catch (e) {} }
function openExternal(url){
  if (NATIVE) { nat("openExternal", url, !!db.settings.chooser); return; }
  window.open(url, "_blank", "noopener");
}
// Links from the Private folder open in private tabs, so they leave no history
function openPrivTabs(urls){
  if (NATIVE && typeof Android.openPrivateMany === "function") { nat("openPrivateMany", JSON.stringify(urls)); return; }
  urls.slice(0, 8).forEach(u => openInternal(u));
}
function openInternal(url, title){
  if (NATIVE) { nat("openInternal", url, title || ""); return; }
  window.open(url, "_blank", "noopener");
}
let copyRun = 0;   // goes up with every copy, so clearing a password later can tell whether something else was copied since
function copyText(text, msg, secret){
  copyRun++;
  const done = () => toast(msg || "Copied");
  if (NATIVE && typeof Android.copyText === "function") { if (secret && typeof Android.copySecret === "function") nat("copySecret", text); else nat("copyText", text); done(); return; }
  try { navigator.clipboard.writeText(text).then(done, () => toast("Couldn’t copy")); } catch (e) { toast("Couldn’t copy"); }
}
function shareLink(l){
  if (NATIVE) { nat("shareText", l.url, l.title || domain(l.url)); return; }
  if (navigator.share) navigator.share({ url: l.url, title: l.title || domain(l.url) }).catch(() => {}); else copyText(l.url, "Link copied");
}
// Saves a text file: through Android's file picker in the app, as a normal download elsewhere.
// Opens Android's share list so the file can go to Google Drive, Dropbox, OneDrive or any other app.
async function shareTextFile(name, mime, text){
  if (!NATIVE) return saveTextFile(name, mime, text);
  const r = await ask("shareFile", [name, mime, text], null, 600000);
  if (r && r.ok) return name;
  toast("Couldn’t open the share list"); return null;
}
// The Save file window, one of the app's own so it slides and shades like every other. The native side only writes the file.
function saveWindow(name, mime, text){
  return new Promise(res => {
    const direct = !NATIVE || nat("canSaveDirect") !== false;
    let out = null, busy = false;
    const m = modal({ title: "Save file", icon: IC.download, body:
      '<div class="fld kw-fld"><label for="svName">Name</label><input class="field" id="svName" autocomplete="off" autocapitalize="off" spellcheck="false" value="' + esc(name) + '"></div>' +
      (direct ? '<p class="kw-hint">Saves to Downloads/KlickDock</p><div class="menu-list"><button type="button" class="mi tall" id="svDir">' + IC.folder + '<span class="mt"><b>Choose another folder</b><i>Pick where this file goes.</i></span></button></div>' : ""),
      onClose: () => res(out), actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", fn: () => { send(direct ? "downloads" : "folder"); return false; } }] });
    const field = m.body.querySelector("#svName");
    const send = async how => {
      if (busy) return;
      busy = true;
      field.setAttribute("value", field.value);   // the copy that slides away keeps what was typed
      const picked = (field.value.trim() || name).replace(/[\\/:*?"<>|]/g, "_");
      // Android's folder picker comes up over the page, so this window gets out of its way and comes back if nothing was picked
      const back = how === "folder" ? await sfAside() : null;
      const r = NATIVE ? await ask("saveFile", [picked, mime, text, how], null, 600000) : { ok: true, name: picked };
      busy = false;
      if (r && r.cancelled) { if (back) back(); return; }
      if (r && r.ok) out = r.name || picked; else toast("Couldn’t save the file");
      if (back) m.el.classList.add("sf-own");   // it is already out of sight, so nothing slides
      m.close();
    };
    const dir = m.body.querySelector("#svDir");
    if (dir) dir.onclick = () => send("folder");
    field.addEventListener("keydown", e => { if (e.key === "Enter") { e.preventDefault(); e.stopPropagation(); send(direct ? "downloads" : "folder"); } });
  });
}
// Bytes instead of words are given as base64 after this mark
const FL_RAW = "b64,";
async function saveTextFile(name, mime, text){
  if (NATIVE) return saveWindow(name, mime, text);
  if (text.startsWith(FL_RAW)) text = unb64(text.slice(FL_RAW.length));
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([text], { type: mime }));
  a.download = name; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 4000);
  return name;
}

// ---- messages ----
// Where the last press was, so on a wide screen the message comes up on that side. A press in a window or menu leaves it as it was.
let tsSide = false;
window.addEventListener("pointerdown", e => { const t = e.target; if (!t || !t.closest) return; if (t.closest("#side")) tsSide = true; else if (t.closest("#app, header, main")) tsSide = false; }, true);
function toast(msg, o){
  o = o || {};
  const box = $("toasts"), t = document.createElement("div");
  t.className = "toast" + (tsSide ? " ts-side" : ""); if (o.secret) t.dataset.priv = "1";   // names a private link, so it goes when the folder locks
  t.innerHTML = "<span>" + esc(msg) + "</span>" + (o.action ? "<button>" + esc(o.action) + "</button>" : "");
  const kill = () => { if (t.parentNode) t.remove(); };
  if (o.action) t.querySelector("button").onclick = () => {
    kill();
    const b = box.lastChild; if (b && b._stay) b._stay();   // the one before it shows again, with time to tap that as well
    try { o.fn(); } catch (e) {}
  };
  if (o.at) {
    // shown next to an element instead of at the bottom of the screen
    const r = o.at.getBoundingClientRect();
    t.style.cssText = "position:fixed;z-index:90;left:" + Math.max(8, r.left + 8) + "px;top:" + (r.bottom + 6) + "px;max-width:" + Math.max(180, Math.min(300, innerWidth - r.left - 16)) + "px";
    document.body.appendChild(t);
    setTimeout(kill, o.ms || 2600);
    return;
  }
  while (box.children.length > 2) box.firstChild.remove();
  // only the newest is seen (style.css), the ones before wait behind it
  let tm = 0;
  const ms = o.ms || (o.action ? 7000 : 2600);
  t._stay = () => { clearTimeout(tm); tm = setTimeout(kill, ms); };
  // on a phone it goes above Add link, never over it
  const add = $("fab"); box.classList.toggle("ts-lift", innerWidth < 900 && !modals.length && !selecting && !add.hidden && add.offsetWidth > 0);
  box.appendChild(t); t._stay();
}

// ---- dialogs ----
const modals = [];
// every popup window has a tile beside its title with an icon to suit it
function kwIcon(t){
  const rules = [[/^(delete|wipe)/i,"trash"], [/^restore (\d|this)/i,"undo"], [/^move/i,"moveto"], [/^“/,"link"], [/couldn|can.t|failed|not ready|discard|^reset/i,"alert"], [/password|vault|recovery|private|one more step/i,"lock"],
    [/^new (sub)?folder/i,"folderPlus"], [/folder/i,"folder"], [/tag/i,"tag"], [/^add a link/i,"plus"], [/^edit/i,"edit"], [/position/i,"edit"], [/settings/i,"gear"], [/about/i,"info"],
    [/import/i,"upload"], [/^update \d/i,"refresh"], [/^send a backup/i,"upload"], [/sync|cloud/i,"refresh"], [/restore|backup|download|install|update available|^$/i,"download"], [/check links/i,"refresh"], [/updated/i,"check"],
    [/duplicates/i,"merge"], [/tabs/i,"tabs"], [/^open/i,"ext"]];
  if (/generator/i.test(t)) return VIC.wand;
  const r = rules.find(x => x[0].test(t));
  return IC[r ? r[1] : "info"] || IC.info;
}
// A closed window leaves a copy behind that slides down. The window itself is gone at once, so nothing else has to wait for it.
let sfOpened = 0, sfShutAt = -1;
// Android's own box comes up over the page, so the window showing slides out of its way first, and back afterwards
async function sfAside(){
  const top = modals[modals.length - 1], el = top && top.el;
  if (!el) return () => {};
  el.classList.remove("ep-back"); el.classList.add("ep-wait");
  await new Promise(ok => setTimeout(ok, 210));
  return () => { el.classList.remove("ep-wait"); el.classList.add("ep-back"); el._in = Date.now(); };
}
// still waiting below the screen for the one before to go, so there is nothing to slide down
function sfUnseen(wrap){ return Date.now() - (wrap._in || 0) < 200; }
// Runs fn once the window has really slid off, or faded out. The slide starts with the next picture on the screen, which comes late when the library is
// being drawn again, so counting the time from here would take the window away before it got there.
function slidOff(wrap, fn){
  let done = false; const end = () => { if (!done) { done = true; fn(); } };
  setTimeout(end, 1500);
  requestAnimationFrame(() => {
    const s = wrap.querySelector(".sheet") || wrap, a = s.getAnimations ? s.getAnimations() : [];   // the launch and welcome screens fade as a whole
    if (!a.length) return end();
    setTimeout(end, 900);
    Promise.all(a.map(x => x.finished)).then(end, end);
  });
}
// A window that fills the screen fades in and out instead of sliding. What it covers stays still underneath and is in sight until the fade is over.
function fullFade(m, under, settled){
  const el = m.el, shut = m.close; let on = true;
  const done = () => { if (!on) return; on = false; el.classList.remove("fpf-hold", "fpf-on"); under.forEach(x => x.classList.remove("fpf-see")); if (settled) settled(); };
  under.forEach(x => x.classList.add("fpf-see"));
  el.classList.add("fpf-hold");   // drawn first, or a slow first picture would swallow the fade
  requestAnimationFrame(() => requestAnimationFrame(() => { if (!on) return; el.classList.remove("fpf-hold"); el.classList.add("fpf-on"); slidOff(el, done); }));
  // the window itself closes at once, and a copy of it fades, so nothing waits and a second tap finds nothing to press
  m.close = v => {
    if (m.closed) return;
    const seen = getComputedStyle(el.querySelector(".sheet")).opacity, ghost = el.cloneNode(true);
    const was = el.querySelectorAll("*"), now = ghost.querySelectorAll("*");
    was.forEach((x, i) => {
      if (x.tagName === "CANVAS" && x.width && x.height) now[i].getContext("2d").drawImage(x, 0, 0);
      now[i].removeAttribute("id");
    });
    done();
    ghost.classList.remove("fpf-hold", "fpf-on"); ghost.classList.add("fpf-gone"); ghost.setAttribute("aria-hidden", "true");
    ghost.querySelector(".sheet").style.opacity = seen;
    const tops = [...was].map((x, i) => [now[i], x.scrollTop, x.scrollLeft]).filter(x => x[1] || x[2]);
    el.after(ghost); tops.forEach(x => { x[0].scrollTop = x[1]; x[0].scrollLeft = x[2]; });
    slidOff(ghost, () => ghost.remove());
    shut(v);
  };
}
const fullGoing = () => !!document.querySelector("#layer .fpf-gone");
function sfLeave(wrap){
  if (wrap.classList.contains("nti") && wrap.isConnected) {   // a panel in a note only fades
    const g = wrap.cloneNode(true), top = wrap.querySelector(".sh-body").scrollTop; g.querySelectorAll("[id]").forEach(x => x.removeAttribute("id")); g.classList.add("nti-out"); g.setAttribute("aria-hidden", "true");
    wrap.before(g); g.querySelector(".sh-body").scrollTop = top; setTimeout(() => g.remove(), 140); return;
  }
  if (["km-wrap", "iex-wrap", "sf-own", "ep-out", "sf-away"].some(c => wrap.classList.contains(c)) || !wrap.isConnected) return;
  if (sfUnseen(wrap)) return;
  const ghost = wrap.cloneNode(true), top = wrap.querySelector(".sh-body").scrollTop, opened = sfOpened;
  ghost.querySelectorAll("[id]").forEach(x => x.removeAttribute("id"));
  ghost.classList.remove("ep-win", "ep-back", "ep-wait"); ghost.classList.add("sf-gone"); ghost.setAttribute("aria-hidden", "true");
  wrap.before(ghost); ghost.querySelector(".sh-body").scrollTop = top;
  // with another window straight after, that one keeps the shade and this one only slides away behind it
  queueMicrotask(() => { if (sfOpened !== opened) ghost.classList.add("sf-under"); slidOff(ghost, () => ghost.remove()); });
}
// the end of a long window fades out while there is more below
// The yellow grip of the long lists, for a list that scrolls inside a window. It sits beside the list so it never covers a row.
function kdsGrip(list){
  const box = document.createElement("div"); box.className = "kds-box";
  list.before(box); box.appendChild(list);
  const h = document.createElement("div"); h.className = "kds-h"; h.setAttribute("aria-hidden", "true");
  h.innerHTML = '<svg viewBox="0 0 10 54" width="10" height="54"><rect width="10" height="54" rx="5"/>' + [20, 27, 34].map(y => '<circle cx="3.2" cy="' + y + '" r="1.2"/><circle cx="6.8" cy="' + y + '" r="1.2"/>').join("") + '</svg>';
  // a clear strip beside the list: the track in it scrolls too, and the grip has a wide margin round it
  const strip = document.createElement("div"); strip.className = "kds-t"; strip.hidden = true;
  const lane = document.createElement("div"); lane.className = "kds-l";
  strip.append(lane, h); box.appendChild(strip);
  const range = () => list.scrollHeight - list.clientHeight, track = () => Math.max(1, list.clientHeight - 54 - 12);
  const place = () => {
    const long = range() > Math.max(200, list.clientHeight / 2);
    strip.hidden = !long; list.classList.toggle("kds-on", long);
    if (long) h.style.transform = "translateY(" + (6 + track() * list.scrollTop / range()) + "px)";
  };
  list.addEventListener("scroll", place, { passive: true });
  new ResizeObserver(place).observe(list);
  let grab = null;   // where on the grip the finger is, so it doesn't jump when picked up
  const follow = e => { list.scrollTop = range() * Math.min(1, Math.max(0, (e.clientY - grab - strip.getBoundingClientRect().top - 6) / track())); };
  strip.addEventListener("pointerdown", e => {
    if (e.button || grab !== null) return;
    e.preventDefault(); e.stopPropagation(); strip.setPointerCapture(e.pointerId);
    const onGrip = h.contains(e.target);
    grab = onGrip ? e.clientY - h.querySelector("svg").getBoundingClientRect().top : 27;
    if (!onGrip) follow(e);   // on the track the grip comes to the finger
  });
  strip.addEventListener("pointermove", e => { if (grab !== null) follow(e); });
  strip.addEventListener("pointerup", () => grab = null);
  strip.addEventListener("pointercancel", () => grab = null);
  place();
}
// Newer phones do all of it in the styles (--sfe), this is for a WebView that can't
function sfFade(body){
  if (window.CSS && CSS.supports("timeline-scope", "--a")) return;
  const look = () => body.classList.toggle("sf-more", body.scrollHeight - body.scrollTop - body.clientHeight > 4);
  body.addEventListener("scroll", look, { passive: true });
  if (window.ResizeObserver) { const ro = new ResizeObserver(look); ro.observe(body); [...body.children].forEach(c => ro.observe(c)); }
  new MutationObserver(look).observe(body, { childList: true, subtree: true, attributes: true, attributeFilter: ["hidden", "style"] });
  requestAnimationFrame(look);
}
// What is opened from a note comes up inside it, as a panel under its top buttons, and the note stays where it is. Under the top is also
// clear of the keyboard. o.low puts it above the bar, o.wide over the whole of the note, and with o.see the note isn't dimmed.
function noteInside(m, o, host){
  const wrap = m.el, note = wrap._note = host._note || host, up = note.querySelector(".sheet"), head = note.querySelector(".sh-head"), bar = note.querySelector(".nte-bar");
  wrap.classList.add("nti", "sf-own"); wrap.classList.toggle("nti-low", !!o.low); wrap.classList.toggle("nti-all", !!o.wide); wrap.classList.toggle("nti-see", !!o.see);
  const place = () => {
    const l = up.offsetLeft, t = note.offsetTop + up.offsetTop, h = up.offsetHeight, tight = h - head.offsetHeight < 330;   // beside a keyboard on a phone lying down it needs all the room there is
    const v = { l, t, r: innerWidth - l - up.offsetWidth, b: innerHeight - t - h, h: tight ? 4 : head.offsetHeight, f: o.low && !tight ? bar.offsetHeight + 6 : 8 };
    Object.keys(v).forEach(k => wrap.style.setProperty("--ni-" + k, Math.max(0, Math.round(v[k])) + "px"));
    const at = document.activeElement; if (at && wrap.contains(at) && at.matches(KB_BOX)) at.scrollIntoView({ block: "nearest" });   // made shorter by the keyboard
  };
  place(); const eye = window.ResizeObserver ? new ResizeObserver(place) : null; if (eye) eye.observe(up); window.addEventListener("resize", place);
  const shut = m.close; m.close = v => { if (eye) eye.disconnect(); window.removeEventListener("resize", place); shut(v); };
}
// Everything in front of a note takes the note's colour, menus and pickers too. The drawing screen doesn't, colours have to look true there.
function noteTone(){
  let at = -1; modals.forEach((x, i) => { if (x.el && x.el.classList.contains("nte-win")) at = i; });
  if (at < 0) return;
  const up = modals[at].el.querySelector(".sheet"), on = !!up.dataset.c, c = on ? getComputedStyle(up).getPropertyValue("--nc").trim() : "";
  modals.slice(at + 1).forEach(x => {
    if (!x.el || x.ownSlide) return;
    x.el.classList.toggle("ntt", on); if (on) { x.el.style.setProperty("--ntt", c); x.el.style.setProperty("--ntt-s", "var(--ncw)"); }
  });
}
// A short window can slide out from underneath the one that opened it, which stays put.
// Where there isn't room below, it opens over it like the others do.
function tuckUnder(m, under){
  const wrap = m.el, sheet = wrap.querySelector(".sheet"), up = under.querySelector(".sheet");
  const place = () => {
    const top = up.offsetTop + up.offsetHeight - 3;   // just under its edge, so the rounded corners leave no gap
    wrap.style.paddingTop = top + "px"; sheet.style.maxWidth = (up.offsetWidth - 24) + "px";
    // a little short of room: it closes up its own spacing before giving up on sliding out
    wrap.classList.remove("m-tight");
    if (top + sheet.offsetHeight > wrap.clientHeight) wrap.classList.add("m-tight");
    return top + sheet.offsetHeight <= wrap.clientHeight;
  };
  wrap.classList.add("m-over", "m-tuck");
  if (!place()) { wrap.classList.remove("m-over", "m-tuck", "m-tight"); wrap.style.paddingTop = sheet.style.maxWidth = ""; return; }
  window.addEventListener("resize", place);
  const shut = m.close; m.close = v => { window.removeEventListener("resize", place); shut(v); };
}
// One window at a time: a window opened from another slides it down and then rises, and closing it brings the other one back up.
// Only a window that slides out from underneath and the picture editor's windows leave the one before where it is.
// There is one shade, held by the bottom window. Says whether a window has just been sent down.
function sfStack(){
  // the launch animation, the welcome and the tour stand in the list without a window of their own
  const L = modals.filter(x => x.el && !x.el.classList.contains("km-wrap")).map(x => x.el), own = e => !e || e.classList.contains("sf-own");
  let taken = false, sent = false;
  for (let i = L.length - 1; i >= 0; i--) {
    const el = L[i], c = el.classList;
    if (taken && c.contains("m-under") && !c.contains("sf-away")) continue;   // hidden under the picture editor, and has to be in its place when that fades
    if (taken && !own(el)) { if (!c.contains("sf-away")) sent = true; c.add("sf-away"); c.remove("sf-after", "sf-return"); }
    else if (c.contains("sf-away")) { c.remove("sf-away"); c.add("sf-return"); el._in = Date.now(); }
    if (!["sf-own", "m-tuck"].some(x => c.contains(x))) taken = true;
  }
  L.forEach((el, i) => {
    el.classList.toggle("sf-over", i > 0 && !own(el));
    el.classList.toggle("ov-dim", !own(L[i + 1]) && !L[i + 1].classList.contains("m-tuck"));
  });
  return sent;
}
// ---- windows with boxes to type in, and the keyboard ----
// Android shrinks the page when the keyboard comes up, which would carry the window's buttons up with it. Instead the
// window stays as it was, the keyboard covers its lower part, and it lifts only as far as the boxes need.
const KB_BOX = 'input:not([type=checkbox]):not([type=radio]):not([type=range]):not([type=color]):not([type=file]), textarea';
const kbTall = {};   // the tallest the page has been at each width, which is its height without a keyboard
kbTall[window.innerWidth] = window.innerHeight;
let kbUnder = 0;   // how much of the page a rising keyboard is about to cover, before the page is made smaller
function kbComing(h){ kbUnder = h; kbStay(); return !!document.querySelector(".kb-stay"); }
function kbStay(){
  // with no box in use the page may have become shorter for good, as when Full screen is turned off
  const tall = kbTall[innerWidth] || 0, idle = !kbUnder && !(document.activeElement && document.activeElement.matches(KB_BOX));
  if (innerHeight > tall || (idle && tall - innerHeight <= 150)) kbTall[innerWidth] = innerHeight;
  modals.forEach(m => {
    if (!m.el) return;
    const wrap = m.el, sheet = wrap.querySelector(".sheet"), body = m.body, at = document.activeElement;
    if (["km-wrap", "sf-own", "iex-wrap", "m-tuck"].some(c => wrap.classList.contains(c))) return;
    const typing = !!(at && wrap.contains(at) && at.matches(KB_BOX));
    // with no keyboard about, remember how tall the window is and put back anything that was scrolled for one
    const down = !kbUnder && kbTall[innerWidth] - innerHeight <= 150;
    if (down && !wrap.classList.contains("kb-stay")) m.kbHigh = sheet.offsetHeight;
    // a window without buttons has nothing to leave behind, and its results want to sit above the keyboard
    const stay = typing && m.foot.children.length > 0 && kbTall[innerWidth] - innerHeight + kbUnder > 150;
    if (!stay) {
      if (wrap.classList.contains("kb-stay")) { wrap.classList.remove("kb-stay"); wrap.style.height = wrap.style.bottom = sheet.style.height = sheet.style.maxHeight = sheet.style.translate = ""; }
      if (down && m.kbScroll != null) { body.scrollTo({ top: m.kbScroll, behavior: "smooth" }); m.kbScroll = null; }
      return;
    }
    const full = kbTall[innerWidth];
    wrap.classList.add("kb-stay");
    wrap.style.bottom = "auto"; wrap.style.height = full + "px";
    // exactly as tall as it was, or its title moves
    const high = m.kbHigh || Math.round(full * (innerWidth >= 600 ? .88 : .92));
    if (m.kbHigh) sheet.style.height = high + "px";
    sheet.style.maxHeight = high + "px";
    if (m.kbScroll == null) m.kbScroll = body.scrollTop;
    // where things are without the lift that may already be on
    const was = sheet.style.translate, off = () => sheet.getBoundingClientRect().top - sheet.offsetTop;
    sheet.style.transition = "none"; sheet.style.translate = "";
    const seen = innerHeight - kbUnder - 12, boxes = [...body.querySelectorAll(KB_BOX)].filter(x => x.offsetParent);
    let own = at.getBoundingClientRect();
    // a long window scrolls the box into the part that can be seen first
    if (own.bottom > seen) {
      const by = Math.max(0, Math.min(own.bottom - seen, body.scrollHeight - body.clientHeight - body.scrollTop));
      // ahead of the keyboard it glides, once the page has been made smaller it is already there
      if (kbUnder) body.scrollBy({ top: by, behavior: "smooth" }); else body.scrollTop += by;
      own = new DOMRect(own.x, own.y - by, own.width, own.height);
    }
    const moved = own.bottom - at.getBoundingClientRect().bottom;   // what a glide has still to travel
    const low = Math.max(own.bottom, ...boxes.map(x => x.getBoundingClientRect().bottom + moved));
    // a short window shows every box if they fit. A long one only has to show the box being typed in
    let lift = low - seen;
    if (body.scrollHeight > body.clientHeight + 4 || own.top - lift < 8) lift = own.bottom - seen;
    lift = Math.max(0, Math.min(Math.round(lift), Math.round(own.top - 8)));
    sheet.style.translate = was; void sheet.offsetWidth; sheet.style.transition = "";
    sheet.style.translate = lift ? "0 " + -lift + "px" : "";
  });
}
window.addEventListener("resize", () => { kbUnder = 0; kbStay(); });
document.addEventListener("focusin", () => requestAnimationFrame(kbStay));
document.addEventListener("focusout", () => setTimeout(kbStay, 60));
// In a window of password boxes the keyboard's arrow goes to the next box, and from the last one presses the main button,
// which may well be behind the keyboard
function kbEnter(m, e){
  if (e.key !== "Enter" || e.defaultPrevented || !e.target.matches("input")) return;
  const all = [...m.body.querySelectorAll(KB_BOX)].filter(x => x.offsetParent), i = all.indexOf(e.target);
  if (i < 0 || !all.every(x => x.closest(".pw-wrap") || x.type === "password" || /^pw/.test(x.id))) return;
  e.preventDefault();
  if (all[i + 1]) all[i + 1].focus(); else { const b = m.foot.querySelector(".pri, .danger-pri"); if (b) b.click(); }
}
// ---- a window over a web page ----
// Edit link opened from the browser comes up over the page. The library is in front then, with only its windows to be seen (ovb-on).
let overIs = false, overFn = null, overTm = 0;
function overOn(){
  if (modals.length) return false;   // something is still open in the library, so that is where it goes
  overIs = true; overFn = null; $("toasts").textContent = "";
  document.documentElement.classList.add("ovb-on"); overStep(0); return true;
}
// The window is made behind the browser: first in its place so all of it is drawn (ovb-draw), then below the screen (ovb-low).
// With neither it slides up, which is once the library is in front.
function overStep(n){ const c = document.documentElement.classList; c.toggle("ovb-draw", n === 0); c.toggle("ovb-low", n === 1); }
function overOff(){ overIs = false; clearTimeout(overTm); overStep(2); document.documentElement.classList.remove("ovb-on"); }
// Once the last window has slid away the browser is in front again, and shows the message that was left, such as Undo
function overLook(){
  if (!overIs) return;
  clearTimeout(overTm);
  overTm = setTimeout(() => {
    if (!overIs || modals.length) return;
    if (document.querySelector("#layer .modal")) return overLook();   // still sliding
    const t = $("toasts").lastChild, b = t && t.querySelector("button");
    overFn = b ? b.onclick : null;
    nat("overDone", t ? t.querySelector("span").textContent : "", b ? b.textContent : "");
    $("toasts").textContent = "";
  }, 40);
}
function modal(o){
  sfOpened++;
  const wrap = document.createElement("div");
  wrap.className = "modal";
  wrap.innerHTML = '<div class="sheet' + (o.wide ? " wide" : "") + '" role="dialog" aria-modal="true"><div class="sh-head"><button class="icon-btn kb-back" data-kb aria-label="Back" title="Back" hidden><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg></button><h2></h2><button class="icon-btn" data-x aria-label="Close">' + IC.x + '</button></div><div class="sh-body"></div><div class="sh-foot"></div></div>';
  wrap.querySelector("h2").textContent = o.title || "";
  // a menu's title can be the person's own words, so those are never read for the icon or the red look
  const h2 = wrap.querySelector("h2"), tile = document.createElement("span"), words = document.createElement("div");
  tile.className = "kw-tile"; tile.innerHTML = o.icon || kwIcon(o.title || ""); words.className = "kw-words";
  h2.before(tile, words); words.appendChild(h2);
  if (o.sub) { const p = document.createElement("p"); p.className = "kw-sub"; p.textContent = o.sub; words.appendChild(p); }
  if (!o.menu && (/^(Delete|Wipe|Reset)/.test(o.title || "") || (o.actions || []).some(a => /danger-pri/.test(a.cls || "")))) wrap.querySelector(".sheet").classList.add("kw-bad");
  const body = wrap.querySelector(".sh-body"), foot = wrap.querySelector(".sh-foot");
  if (typeof o.body === "string") body.innerHTML = o.body; else if (o.body) body.appendChild(o.body);
  const m = { el: wrap, body, foot, closed: false };
  m.close = v => { if (m.closed) return; m.closed = true; sfShutAt = sfOpened; queueMicrotask(() => { sfShutAt = -1; }); const i = modals.indexOf(m); if (i >= 0) modals.splice(i, 1); sfLeave(wrap); wrap.remove(); sfStack(); if (o.onClose) o.onClose(v); const top = modals[modals.length - 1]; if (top && top.again) top.again(); overLook(); };
  m.setActions = list => {
    foot.innerHTML = "";
    // the cross at the top does the closing, so a button that only closes is left out
    (list || []).filter(a => a.fn || a.keep || a.value !== undefined || !/^(Close|Done)$/.test(a.label)).forEach(a => {
      const b = document.createElement("button");
      b.className = "btn " + (a.cls || ""); b.innerHTML = (a.icon || "") + "<span>" + esc(a.label) + "</span>";
      b.onclick = () => { const r = a.fn ? a.fn(m, b) : undefined; Promise.resolve(r).then(v => { if (v === false) return; if (!a.keep) m.close(a.value); }); };
      if (a.id) b.id = a.id;
      foot.appendChild(b);
    });
  };
  m.setActions(o.actions);
  body.addEventListener("keydown", e => kbEnter(m, e));
  // the cross and a tap outside ask first when something typed would be lost, the same as Back
  let asking = false;   // a second tap doesn't ask twice
  m.leave = () => { if (asking) return; if (m.dirty && m.dirty()) { asking = true; askDiscard().then(ok => { asking = false; if (ok) m.close(o.cancelValue); }); } else m.close(o.cancelValue); };
  wrap.querySelector("[data-x]").onclick = () => m.leave();
  m.setBack = fn => { m.back = fn || null; wrap.querySelector("[data-kb]").hidden = !fn; };
  wrap.querySelector("[data-kb]").onclick = () => { if (m.back) m.back(); };
  wrap.addEventListener("pointerdown", e => { if (e.target === wrap && !o.sticky) { m._down = true; } else m._down = false; });
  wrap.addEventListener("click", e => { if (e.target === wrap && m._down && !o.sticky) m.leave(); });
  // the picture editor's windows look after themselves: the one underneath is hidden while they are up
  if (o.ownSlide) wrap.classList.add("sf-own");
  if (o.over && o.ownSlide && modals.length && modals[modals.length - 1].el) { const under = modals[modals.length - 1].el; wrap.classList.add("m-over"); under.classList.add("m-under"); const shut = m.close; m.close = v => { under.classList.remove("m-under"); shut(v); }; }
  try { const ae = document.activeElement; if (ae && ae !== document.body && ae.blur) ae.blur(); } catch (e) {}
  const below = modals.length && modals[modals.length - 1].el, inNote = !!below && !o.drop && !o.ownSlide && (below.classList.contains("nte-win") || below.classList.contains("nti"));
  if (inNote) noteInside(m, o, below);
  else if (sfShutAt === sfOpened - 1) wrap.classList.add("sf-swap");
  if (o.drop) wrap.classList.add("km-wrap");   // set before the shading is worked out, a drop-down shades nothing
  $("layer").appendChild(wrap);
  m.ownSlide = !!o.ownSlide; modals.push(m); noteTone();
  if (o.tuck && modals.length > 1 && modals[modals.length - 2].el) tuckUnder(m, modals[modals.length - 2].el);
  // it waits for the one before to get out of the way
  if ((sfStack() || wrap.classList.contains("sf-swap")) && !wrap.classList.contains("sf-own")) { wrap.classList.add("sf-after"); wrap._in = Date.now(); }
  sfFade(body);
  return m;
}
// Back on an editor with unsaved changes asks first. An editor says whether it has any with its own dirty().
const askDiscard = () => confirmBox("Discard changes?", "What you changed has not been saved.", "Discard", true);
function closeTopModal(){
  const m = modals[modals.length - 1]; if (!m) return false;
  if (m.dirty && m.dirty()) askDiscard().then(ok => { if (ok) m.close(); });
  else if (m.back) m.back();
  else m.close();
  return true;
}
function confirmBox(title, text, okLabel, danger, sub){
  return new Promise(res => modal({ title, sub, body: '<p class="muted" style="margin:6px 0 8px">' + esc(text) + '</p>', cancelValue: false, onClose: v => res(!!v),
    actions: [{ label: "Cancel", value: false }, { label: okLabel || "OK", cls: danger ? "pri danger-pri" : "pri", value: true }] }));
}
function promptBox(title, label, value, okLabel, hint){
  return new Promise(res => {
    let out = null;
    const m = modal({ title, body: '<div class="fld kw-fld"><label for="pbIn">' + esc(label) + '</label><input class="field" id="pbIn" autocomplete="off" autocapitalize="sentences" value="' + esc(value || "") + '"' + (/folder/i.test(title) ? ' placeholder="Untitled folder"' : "") + '></div>' + (hint ? '<p class="kw-hint">' + esc(hint) + '</p>' : ""),
      onClose: () => res(out), actions: [{ label: "Cancel" }, { label: okLabel || "Save", cls: "pri", fn: mm => { const v = mm.body.querySelector("#pbIn").value.trim(); if (!v) return false; out = v; } }] });
    const inp = m.body.querySelector("#pbIn");
    inp.addEventListener("keydown", e => { if (e.key === "Enter") { const v = inp.value.trim(); if (v) { out = v; m.close(); } } });
  });
}
// A list of actions in a sheet: items are { icon, label, fn, danger, small } or "-" for a divider.
// With "at" (a button) it drops down from that button like the browser's menu, with lines between the sections and no title.
function menuSheet(title, items, sub, at, from){
  const m = modal({ title, menu: true, drop: !!at, icon: IC.list, body: (sub ? '<div class="lnk-head">' + esc(sub) + '</div>' : "") + '<div class="menu-list"></div>' });
  if (at) {
    const r = at.getBoundingClientRect();   // off the top bar it stands clear of the bar, as the browser's menu does
    m.el.style.setProperty("--km-top", Math.round(r.bottom + (at.closest("#top") ? 12 : 2)) + "px");
    // the tabs button is on the left on wide screens, so its menu opens to the right
    if (at.id === "tabsBtn" && r.left + r.right < innerWidth) { m.el.classList.add("km-left"); m.el.style.setProperty("--km-left", Math.max(6, Math.round(r.left)) + "px"); }
    else m.el.style.setProperty("--km-right", Math.max(6, Math.round(innerWidth - r.right)) + "px");
    m.el.querySelector(".sheet").setAttribute("aria-label", title);
  }
  m.el.classList.add("mnu"); const list = m.body.querySelector(".menu-list");
  items.forEach(it => {
    if (it === "-") { const d = document.createElement("div"); d.className = "mi-sep"; list.appendChild(d); return; }
    if (!it) return;
    if (at && typeof it === "string" && it.charAt(0) === "#") { if (list.children.length) { const d = document.createElement("div"); d.className = "mi-sep"; list.appendChild(d); } return; }
    if (typeof it === "string" && it.charAt(0) === "#") { const h = document.createElement("div"); h.className = "mi-h"; h.textContent = it.slice(1).trim(); list.appendChild(h); return; }
    const b = document.createElement("button");
    b.className = "mi" + (it.danger ? " danger" : "");
    b.innerHTML = (it.icon || "") + "<span>" + esc(it.label) + "</span>" + (it.small ? "<small>" + esc(it.small) + "</small>" : "");
    if (typeof it.on === "boolean") { b.insertAdjacentHTML("beforeend", '<i class="toggle km-tg' + (it.on ? " on" : "") + '" aria-hidden="true"></i>'); b.setAttribute("role", "switch"); b.setAttribute("aria-checked", String(it.on)); }
    // straight on from a sheet menu, so the next window rises the way one opened from another does
    b.onclick = () => { m.close(); if (!it.fn) return; if (at) setTimeout(it.fn, 0); else it.fn(); };
    list.appendChild(b);
  });
  // the button that opened the menu stays lit while it is up
  const lit = from || at;
  if (lit) { lit.classList.add("km-lit"); const shut = m.close; m.close = v => { lit.classList.remove("km-lit"); shut(v); }; }
  return m;
}
// The phone's own drop-down list can't be themed, so every select opens the app's own list instead.
function pickFromSelect(sel){
  const lab = sel.getAttribute("aria-label") || (sel.id && document.querySelector('label[for="' + sel.id + '"]') ? document.querySelector('label[for="' + sel.id + '"]').textContent : "") || "Choose";
  const items = [];
  Array.from(sel.options).forEach(o => {
    if (o.disabled || o.hidden) return;
    const on = o.value === sel.value;
    const eng = o.dataset.eng;   // search engines carry their icon. The tick sits at the end of the row
    items.push({ icon: eng ? engIcon(eng) : o.dataset.kth ? themeSwatch(o.dataset.kth, o.value) : "", small: on ? "✓" : "", label: o.textContent.replace(/\u00a0/g, " ").trim() || o.value, fn: () => {
      if (sel.value === o.value) return;
      sel.value = o.value;
      sel.dispatchEvent(new Event("change", { bubbles: true }));
    } });
  });
  // it drops from the box itself, lined up with its left edge, never narrower than the box or than its longest name. Upwards when there is more room there
  const box = sel.closest(".kse-box") || sel, m = menuSheet(lab, items, "", box), sheet = m.el.querySelector(".sheet");
  const r = box.getBoundingClientRect(), below = innerHeight - r.bottom - 10, above = r.top - 10;
  m.el.classList.add("km-drop");
  sheet.style.width = "max-content"; sheet.style.minWidth = Math.round(r.width) + "px";
  sheet.style.left = Math.round(Math.max(6, Math.min(r.left, innerWidth - sheet.offsetWidth - 6))) + "px"; sheet.style.right = "auto";
  const h = sheet.querySelector(".sh-body").scrollHeight + 2;
  const up = h > below && above > below, room = up ? above : below;
  sheet.style.maxHeight = Math.round(room) + "px";
  if (up) { sheet.style.top = Math.round(r.top - 2 - Math.min(h, room)) + "px"; sheet.style.transformOrigin = "bottom right"; }
}
["mousedown", "click"].forEach(t => document.addEventListener(t, e => {
  const sel = e.target && e.target.closest && e.target.closest("select");
  if (!sel || sel.disabled) return;
  e.preventDefault();
  if (t === "click") { e.stopImmediatePropagation(); pickFromSelect(sel); }
}, true));
function toggleHtml(id, title, sub, on){
  return '<div class="sw"><div class="st"><b>' + esc(title) + '</b>' + (sub ? '<span>' + esc(sub) + '</span>' : '') + '</div><button class="toggle' + (on ? " on" : "") + '" id="' + id + '" role="switch" aria-checked="' + (on ? "true" : "false") + '" aria-label="' + esc(title) + '"></button></div>';
}
function bindToggle(root, id, fn){
  const b = root.querySelector("#" + id);
  b.onclick = () => { const on = !b.classList.contains("on"); setToggle(root, id, on); fn(on); };
  // the words beside it flip it too
  const row = b.closest(".sw"), words = row && row.querySelector(".st");
  if (words) { row.classList.add("sw-tap"); words.onclick = () => { if (!b.disabled) b.click(); }; }
}
function setToggle(root, id, on){ const b = root.querySelector("#" + id); if (b) { b.classList.toggle("on", !!on); b.setAttribute("aria-checked", on ? "true" : "false"); } }

// ---- theme ----
const darkQuery = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;
// the themes on offer for dark and for light, each with page, card and accent colour for its swatch
const THEMES = {"dark": {"": ["Standard", "#0f1115", "#272c37", "#ffb224"], "oled": ["OLED", "#000000", "#232325", "#dcdcde"], "slate": ["Slate", "#1b1e22", "#363c43", "#b3c0cd"], "moss": ["Moss", "#131513", "#30352f", "#b4bfa8"], "mocha": ["Mocha", "#161311", "#37302b", "#cbb69e"], "graphite": ["Graphite", "#212121", "#3e3e3e", "#c8c8c8"], "ink": ["Ink", "#0b0e14", "#242d3c", "#9db0cc"], "petrol": ["Petrol", "#0f1719", "#29393e", "#98b9b9"], "rosewood": ["Rosewood", "#181213", "#3b2f30", "#caa7a3"], "brass": ["Brass", "#141414", "#333231", "#c4b080"]}, "light": {"": ["Standard", "#e8e4da", "#f7f5f0", "#e08e00"], "white": ["White", "#f1f1f2", "#ffffff", "#2b2b2f"], "mist": ["Mist", "#e4e7ea", "#fafbfc", "#475666"], "linen": ["Linen", "#eeebe6", "#fdfcfa", "#6b5847"], "lichen": ["Lichen", "#e3e6e1", "#fafbf9", "#4d5d4e"], "silver": ["Silver", "#d3d4d6", "#f4f4f5", "#3a3d43"], "porcelain": ["Porcelain", "#f1f3f6", "#ffffff", "#33465f"], "clay": ["Clay", "#eae2de", "#fcf9f8", "#7a5146"], "eucalyptus": ["Eucalyptus", "#dfe6e6", "#f9fbfb", "#3d5f60"], "parchment": ["Parchment", "#f0ebdc", "#fdfbf5", "#675a31"]}};
const themeKey = dark => dark ? "themeDark" : "themeLight";
const themeSwatch = (mode, k) => { const t = THEMES[mode][k] || THEMES[mode][""]; return '<span class="kth-sw">' + t.slice(1).map(c => '<i style="background:' + c + '"></i>').join("") + "</span>"; };
// the colours of the theme in use, for the browser and the phone's own bars
function themeColours(light){
  const cs = getComputedStyle(document.documentElement), o = { light };
  ["bg", "surface", "surface2", "surface3", "line", "edge", "ink", "muted", "accent", "accent-ink", "bad"].forEach(k => { o[k] = cs.getPropertyValue("--" + k).trim(); });
  return JSON.stringify(o);
}
function applyTheme(){
  const t = db.settings.theme;
  const dark = t === "dark" || (t !== "light" && (!darkQuery || darkQuery.matches));
  document.documentElement.setAttribute("data-theme", dark ? "dark" : "light");
  const skin = db.settings[themeKey(dark)], on = !!skin && Object.prototype.hasOwnProperty.call(THEMES[dark ? "dark" : "light"], skin);
  if (on) document.documentElement.setAttribute("data-kth", skin); else document.documentElement.removeAttribute("data-kth");
  nat("setSkin", on ? themeColours(!dark) : "");
  nat("setThemeMode", t || "system");
  nat("setTheme", dark ? "dark" : "light");
  applyText();
  setsShow();
  themeTop();
}
// the theme button in the top bar of wide screens shows the choice in use, and each tap goes on to the next: device, dark, light
const themeNow = () => db.settings.theme === "dark" || db.settings.theme === "light" ? db.settings.theme : "system";
function themeTop(){
  const b = $("themeBtn"), t = themeNow();
  b.innerHTML = t === "dark" ? IC.moon : t === "light" ? IC.sun : IC.device;
  b.setAttribute("aria-label", "Theme: " + (t === "system" ? "device" : t));
}
function themeNext(){
  const t = themeNow(), to = t === "system" ? "dark" : t === "dark" ? "light" : "system";
  db.settings.theme = to; persist(); applyTheme();
  toast(to === "system" ? "Same theme as your device" : to === "dark" ? "Dark theme" : "Light theme");   // on a dark device the first tap changes nothing else
}
// the colours and weight of the writing round the app
const TEXT_COLOURS = ["white", "grey", "cream", "ice", "amber"];
// the fonts on offer. Narrow is the phone’s own, the rest are in the fonts folder
const TEXT_FONTS = { slab: "tx-slab, sans-serif", condensed: "sans-serif-condensed, 'Roboto Condensed', sans-serif", exo: "tx-exo, sans-serif", oswald: "tx-oswald, sans-serif" };
// Tablets and computers have room for thin text, phones need card details and tags bold to be readable
const bigScreen = () => Math.min(screen.width, screen.height) >= 600;
const textBase = (name, px) => parseInt(getComputedStyle(document.documentElement).getPropertyValue(name), 10) || px;
// each part of the app's text: its size to begin with, how far that can go down and up, and its weight (0 normal, 1 bold, 2 extra bold)
const TEXT_PARTS = {
  tHead: { z: () => textBase("--txh", 26), lo: -4, hi: 8, w: () => 1 },
  tTitle: { z: () => 15, lo: -3, hi: 7, w: () => 1 },
  tMeta: { z: () => textBase("--txm", 13), lo: -2, hi: 5, w: () => bigScreen() ? 0 : 1 },
  tTags: { z: () => 12, lo: -2, hi: 5, w: () => bigScreen() ? 0 : 1 },
  tSide: { z: () => 15, lo: -3, hi: 5, w: () => 0 },
  tButtons: { z: () => textBase("--txk", 15), lo: -2, hi: 3, w: () => 0 },
  tDesc: { z: () => 13, lo: -2, hi: 5, w: () => 0 }
};
const TEXT_ALL = [-3, 5];
// "part:number" pairs, kept only for the parts that were changed
const textPairs = key => { const o = {}; String(db.settings[key] || "").split(" ").forEach(x => { const [k, v] = x.split(":"); if (TEXT_PARTS[k] && v !== "" && isFinite(v)) o[k] = Math.round(+v); }); return o; };
const textPair = (key, k, v) => { const o = textPairs(key); if (v === null) delete o[k]; else o[k] = v; db.settings[key] = Object.keys(o).map(x => x + ":" + o[x]).join(" "); };
const textHas = (key, k) => String(db.settings[key] || "").split(" ").includes(k);
const textAll = () => Math.max(TEXT_ALL[0], Math.min(TEXT_ALL[1], Math.round(+db.settings.tAll) || 0));
const textBy = k => { const p = TEXT_PARTS[k]; return Math.max(p.lo, Math.min(p.hi, textAll() + (textPairs("tSize")[k] || 0))); };
const textWeight = k => { const w = textPairs("tWeight")[k]; return w === 0 || w === 1 || w === 2 ? w : TEXT_PARTS[k].w(); };
// Settings from an earlier version or an older backup had a list of bold parts and a list of bigger ones
function textMend(s){
  if (s.tV2) return;
  const list = v => String(v || "").split(" ").filter(k => TEXT_PARTS[k]), bold = list(s.tBold), W = [], Z = [];
  bold.forEach(k => { if (k === "tTitle" || k === "tHead") W.push(k + ":2"); else if (k !== "tMeta" && k !== "tTags") W.push(k + ":1"); });
  // switched off by hand, as these two were bold to begin with
  if (s.tB1) ["tMeta", "tTags"].forEach(k => { if (!bold.includes(k)) W.push(k + ":0"); });
  list(s.tBig).forEach(k => { if (k !== "tTags") Z.push(k + ":" + ({ tHead: 4, tButtons: 1 }[k] || 2)); });
  if (W.length) s.tWeight = W.join(" ");
  if (Z.length) s.tSize = Z.join(" ");
  delete s.tBold; delete s.tBig; delete s.tB1; s.tV2 = 1;
}
function applyText(){
  const s = db.settings, r = document.documentElement;
  textMend(s);
  [["data-tt", s.tTitle], ["data-tm", s.tMeta], ["data-tg", s.tTags], ["data-tv", s.tSide], ["data-tk", s.tButtons], ["data-th", s.tHead], ["data-td", s.tDesc]].forEach(([a, v]) => TEXT_COLOURS.includes(v) ? r.setAttribute(a, v) : r.removeAttribute(a));
  [["t", s.tFTitle], ["m", s.tFMeta], ["g", s.tFTags], ["v", s.tFSide], ["k", s.tFButtons], ["h", s.tFHead], ["d", s.tFDesc]].forEach(([k, v]) => {
    const on = Object.prototype.hasOwnProperty.call(TEXT_FONTS, v);
    r.toggleAttribute("data-f" + k, on);
    if (on) r.style.setProperty("--f" + k, TEXT_FONTS[v]); else r.style.removeProperty("--f" + k);
  });
  const keys = Object.keys(TEXT_PARTS), put = (a, on) => r.setAttribute(a, keys.filter(on).join(" "));
  // the parts that look as they always did are left out, except card details and tags, which differ between phones and tablets
  const own = k => k === "tMeta" || k === "tTags" || textWeight(k) !== TEXT_PARTS[k].w();
  put("data-tn", k => own(k) && textWeight(k) === 0);
  put("data-tb", k => own(k) && textWeight(k) === 1);
  put("data-te", k => textWeight(k) === 2);
  put("data-ti", k => textHas("tItalic", k));
  put("data-tc", k => textHas("tCaps", k));
  put("data-tz", k => textBy(k) !== 0);
  keys.forEach(k => { const z = textBy(k); if (z) r.style.setProperty("--z-" + k, z + "px"); else r.style.removeProperty("--z-" + k); });
  const all = Math.min(3, textAll());
  r.toggleAttribute("data-ta", !!all);
  if (all) r.style.setProperty("--z-all", all + "px"); else r.style.removeProperty("--z-all");
  r.toggleAttribute("data-ts", !!s.tSolid);
}
if (darkQuery && darkQuery.addEventListener) darkQuery.addEventListener("change", () => { if (db.settings.theme === "system") applyTheme(); });

// Pictures that wouldn't load. They are left out from then on, also after a restart, or every redraw would try them again and the card would
// flicker. badAgain tries them out of sight, and one that works again comes back. A private link's picture is never written down.
const badPics = new Set();
try { JSON.parse(localStorage.getItem("kdbad") || "[]").forEach(s => badPics.add(s)); } catch (e) {}
const okPic = s => s && !badPics.has(s) ? s : "";
// One not shown before since the app opened stays clear until it is ready, then fades in, so a broken one is never seen. The rest are drawn at once.
const picSeen = new Set();
const picNew = s => /^https?:/i.test(s || "") && !picSeen.has(s) ? " fbq" : "";
document.addEventListener("load", e => { const t = e.target; if (t && t.tagName === "IMG" && t.classList.contains("fb")) { const s = t.getAttribute("src") || ""; if (/^https?:/i.test(s)) picSeen.add(s); t.classList.remove("fbq"); } }, true);
let badT = 0;
function badKeep(){
  clearTimeout(badT);
  badT = setTimeout(() => {
    const own = new Set(); db.links.forEach(l => { if (!isPrivLink(l)) own.add(l.img).add(l.icon); });
    try { localStorage.setItem("kdbad", JSON.stringify([...badPics].filter(s => own.has(s)).slice(-600))); } catch (e) {}
  }, 1000);
}
// with no connection every picture fails, which says nothing about the picture
function badPic(s, on){ if (!/^https?:/i.test(s || "")) return; if (on) badPics.add(s); else badPics.delete(s); if (!on || navigator.onLine !== false) badKeep(); }
function badAgain(){
  const todo = [...badPics]; let i = 0, back = 0, busy = 0;
  const next = () => {
    if (i >= todo.length) { if (!busy && back) { back = 0; render(); } return; }
    const s = todo[i++], im = new Image(), end = ok => { busy--; if (ok) { back++; badPic(s, false); } next(); };
    busy++; im.referrerPolicy = "no-referrer"; im.onload = () => end(true); im.onerror = () => end(false); im.src = s;
  };
  for (let n = 0; n < 3; n++) next();
}
window.addEventListener("online", () => setTimeout(badAgain, 1500));
// Broken images (a preview or icon that fails to load) simply disappear, so the colour tile shows through.
document.addEventListener("error", e => { const t = e.target; if (t && t.tagName === "IMG" && t.classList.contains("fb")) {
  const src = t.getAttribute("src") || ""; badPic(src, true);
  // a card picture that won't load gets a drawn cover instead
  const card = t.classList.contains("pv") && t.closest(".card[data-id]"), cl = card && byId(card.dataset.id);
  if (cl && t.src.slice(0, 5) !== "data:") { t.classList.add("fbq"); t.src = coverFor(cl); return; }
  const ic = t.parentNode; t.remove(); if (ic && ic.classList && !ic.querySelector("img") && ic.classList.contains("hasimg")) ic.classList.replace("hasimg", "fbl"); } }, true);

// a see-through icon with only dark drawing on it disappears on the dark theme, so it is marked for a light tile.
// Kept in memory only, so nothing about private links is written anywhere
const dkSeen = new Map(), dkWait = [];
let dkBusy = 0;
// true or false, or null when the picture's pixels may not be read (it came straight from a site)
function dkTest(img){
  try {
    const c = document.createElement("canvas"); c.width = c.height = 32;
    const g = c.getContext("2d", { willReadFrequently: true }); g.drawImage(img, 0, 0, 32, 32);
    const px = g.getImageData(0, 0, 32, 32).data; let seen = 0, dark = 0;
    for (let i = 0; i < px.length; i += 4) if (px[i + 3] > 128) { seen++; if (px[i] * .299 + px[i + 1] * .587 + px[i + 2] * .114 < 80) dark++; }
    return seen > 0 && seen <= 1024 * .85 && dark >= seen * .85;
  } catch (e) { return null; }
}
// the app fetches a copy it can read, a few at a time
function dkNext(){
  if (dkBusy >= 3 || !dkWait.length) return;
  dkBusy++;
  const job = dkWait.shift();
  job().finally(() => { dkBusy--; dkNext(); });
  dkNext();
}
function dkCheck(img){
  if (!img.closest(".tm-ic, .ric, .tile .ic, .kw-tile, .icobox")) return;
  const src = img.src;
  let found = dkSeen.get(src);
  if (found === undefined) {
    const now = dkTest(img);
    found = now !== null ? Promise.resolve(now) : new Promise(done => {
      dkWait.push(() => ask("fetchImage", [src], null, 30000).then(r => r && r.data ? loadImg(r.data) : null).then(im => done(!!im && dkTest(im) === true), () => done(false)));
      dkNext();
    });
    dkSeen.set(src, found);
  }
  found.then(dk => { if (img.src === src) img.classList.toggle("dk-ic", dk); });
}
document.addEventListener("load", e => { if (e.target.tagName === "IMG") dkCheck(e.target); }, true);

// Sliders only move when dragged sideways, so scrolling past one with a finger leaves it alone
(() => {
  let s = null;
  const isSlider = e => e.target && e.target.tagName === "INPUT" && e.target.type === "range";
  const putBack = () => { if (s && !s.go) s.el.value = s.v; };
  const done = () => { const was = s; setTimeout(() => { putBack(); if (s === was) s = null; }, 0); };
  addEventListener("pointerdown", e => { s = e.pointerType !== "mouse" && isSlider(e) ? { el: e.target, v: e.target.value, x: e.clientX, y: e.clientY, go: false } : null; }, true);
  addEventListener("touchmove", e => {
    if (!s || s.go || e.target !== s.el) return;
    const t = e.touches[0], dx = Math.abs(t.clientX - s.x), dy = Math.abs(t.clientY - s.y);
    if (dx > 8 && dx > dy) s.go = true;
  }, { capture: true, passive: true });
  ["input", "change"].forEach(n => addEventListener(n, e => { if (s && !s.go && e.target === s.el) { putBack(); e.stopImmediatePropagation(); } }, true));
  addEventListener("touchend", done, true);
  addEventListener("touchcancel", done, true);
})();
