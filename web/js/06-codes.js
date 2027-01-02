"use strict";
// ---- the authenticator: the one-time codes, a page of the passwords with the same lock ----
// A code sits in login.totp of a vault item. One on its own is a login without a password (isCode), one of a saved login shows here too.
const AUQ = svg('<rect x="3.5" y="3.5" width="7" height="7" rx="1.5"/><rect x="13.5" y="3.5" width="7" height="7" rx="1.5"/><rect x="3.5" y="13.5" width="7" height="7" rx="1.5"/><path d="M14 14h2.5v2.5M20.5 14v2M14 20.5h2M19 20.5h1.5V19"/>');
const AUPIC = svg('<rect x="3.5" y="5" width="17" height="14" rx="2.5"/><circle cx="8.5" cy="10" r="1.5"/><path d="M5 17l4.5-4 3 2.5 3.500-3.500 4.500 4"/>');
const AUSORT = svg('<path d="M4 7h16M4 12h11M4 17h6"/>');
const AU_SORTS = { az: "Name, A to Z", za: "Name, Z to A", used: "Most copied" };
const AU = { f: "all", codes: new Map(), timer: 0, batch: null, file: null };
function auForget(){ AU.codes.clear(); AU.batch = null; clearTimeout(AU.timer); }

// ---- reading and writing keys ----
const auClean = s => String(s || "").replace(/[\s=-]/g, "").toUpperCase();
// what a key is made of, for the edit window and to spot one that is already here
function auParts(totp){
  const s = String(totp || "").trim(), o = { secret: auClean(s), digits: 6, period: 30, algo: "SHA1", steam: false };
  if (/^steam:/i.test(s)) { o.secret = auClean(s.replace(/^steam:\/*/i, "")); o.steam = true; }
  else if (/^otpauth:/i.test(s)) try { const q = new URL(s).searchParams; o.secret = auClean(q.get("secret")); o.digits = parseInt(q.get("digits"), 10) || 6; o.period = parseInt(q.get("period"), 10) || 30; o.algo = (q.get("algorithm") || "SHA1").toUpperCase().replace("-", ""); } catch (e) { o.secret = ""; }
  return o;
}
function auMake(p){
  if (p.steam) return "steam://" + p.secret;
  if (p.digits === 6 && p.period === 30 && p.algo === "SHA1") return p.secret;
  return "otpauth://totp/code?secret=" + p.secret + "&algorithm=" + p.algo + "&digits=" + p.digits + "&period=" + p.period;
}
// "Site:me@example.com" under the name Site says it twice
const auUser = (name, user) => { user = String(user || "").trim(); const n = String(name || "").trim(); if (n && user.toLowerCase().startsWith(n.toLowerCase() + ":")) user = user.slice(n.length + 1).trim(); return user.toLowerCase() === n.toLowerCase() ? "" : user; };
const auEntry = (name, user, totp) => { name = String(name || "").trim(); user = String(user || "").trim(); if (!name) { const i = user.indexOf(":"); if (i > 0) { name = user.slice(0, i).trim(); user = user.slice(i + 1).trim(); } } return { name: name || user || "Code", user: name ? auUser(name, user) : "", totp, folder: "" }; };
// One otpauth:// address. Gives an entry, or { bad } with the reason in plain words
function auFromUri(s){
  let u; try { u = new URL(String(s).trim()); } catch (e) { return { bad: "can’t be read" }; }
  if (!/^otpauth:$/i.test(u.protocol)) return { bad: "isn’t a code" };
  let label = u.pathname.replace(/^\/+/, ""); try { label = decodeURIComponent(label); } catch (e) {}
  const kind = (u.hostname || "").toLowerCase(), iss = u.searchParams.get("issuer") || "", en = auEntry(iss, label, "");
  if (!iss && !label) en.name = "";
  if (kind === "hotp") return Object.assign(en, { bad: "uses a counter" });
  const p = auParts(s); if (kind === "steam" || /^steam$/i.test(u.searchParams.get("encoder") || "")) p.steam = true;
  en.totp = auMake(p);
  return totpParse(en.totp) ? en : Object.assign(en, { bad: "has a key that isn’t right" });
}
const AU32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
function auB32(b){ let out = "", v = 0, n = 0; for (const x of b) { v = (v << 8) | x; n += 8; while (n >= 5) { n -= 5; out += AU32[(v >> n) & 31]; } v &= (1 << n) - 1; } return n ? out + AU32[(v << (5 - n)) & 31] : out; }
// Google Authenticator's export: one or more QR codes, each holding a few codes as protobuf
function auFromGoogle(s){
  const raw = unb64((new URL(s).searchParams.get("data") || "").replace(/ /g, "+")), td = new TextDecoder();
  const read = b => {
    const out = []; let i = 0;
    const num = () => { let v = 0, m = 1, c; do { if (i >= b.length) throw new Error("short"); c = b[i++]; v += (c & 127) * m; m *= 128; } while (c & 128); return v; };
    while (i < b.length) { const k = num(), t = k % 8; let v; if (t === 0) v = num(); else if (t === 2) { const n = num(); if (i + n > b.length) throw new Error("short"); v = b.subarray(i, i + n); i += n; } else throw new Error("kind"); out.push([Math.floor(k / 8), v]); }
    return out;
  };
  const o = { list: [], size: 1, at: 0, id: 0 };
  read(raw).forEach(([k, v]) => {
    if (k === 3) o.size = v || 1; else if (k === 4) o.at = v; else if (k === 5) o.id = v;
    else if (k === 1) {
      const f = {}; read(v).forEach(([a, x]) => { f[a] = x; });
      const e = auEntry(f[3] ? td.decode(f[3]) : "", f[2] ? td.decode(f[2]) : "", auMake({ secret: auB32(f[1] || []), digits: f[5] === 2 ? 8 : 6, period: 30, algo: { 2: "SHA256", 3: "SHA512" }[f[4]] || "SHA1" }));
      if (f[6] === 1) e.bad = "uses a counter"; else if (f[4] === 4 || !totpParse(e.totp)) e.bad = "has a key KlickDock can’t use";
      o.list.push(e);
    }
  });
  return o;
}
// Stratum's backup, once it is open
function auFromStratum(j){
  const cats = {}, of = {};
  (j.Categories || []).forEach(c => { cats[c.Id] = String(c.Name || "").trim(); });
  (j.AuthenticatorCategories || []).forEach(c => { if (!of[c.AuthenticatorSecret] && cats[c.CategoryId]) of[c.AuthenticatorSecret] = cats[c.CategoryId]; });
  return (j.Authenticators || []).filter(Boolean).map(a => {
    const e = auEntry(a.Issuer, a.Username, auMake({ secret: auClean(a.Secret), steam: a.Type === 4, digits: a.Digits || 6, period: a.Period || 30, algo: ["SHA1", "SHA256", "SHA512"][a.Algorithm | 0] || "SHA1" }));
    e.folder = of[a.Secret] || "";
    const own = String(a.Icon || "")[0] === "@" && (j.CustomIcons || []).find(c => c && c.Id === a.Icon.slice(1)); if (own && typeof own.Data === "string" && own.Data.length < AU_ICO - 50) e.ico = "data:image/png;base64," + own.Data;
    if (a.Type === 1) e.bad = "uses a counter"; else if (a.Type !== 2 && a.Type !== 4) e.bad = "is a kind KlickDock can’t make"; else if (!totpParse(e.totp)) e.bad = "has a key that isn’t right";
    return e;
  });
}
const auLibs = {};
function auLib(src, name){
  if (window[name]) return Promise.resolve();
  return auLibs[name] || (auLibs[name] = new Promise((ok, no) => { const s = document.createElement("script"); s.src = src; s.onload = ok; s.onerror = () => { delete auLibs[name]; no(new Error("That part of KlickDock couldn’t be loaded.")); }; document.head.appendChild(s); }));
}
// Two layouts: the newer one with Argon2id and AES-GCM, and the one from when it was called Authenticator Pro
async function auOpenStratum(b, pw){
  const P = new TextEncoder().encode(pw), old = b[1] === 117;   // "AuthenticatorPro" against "AUTHENTICATORPRO"
  if (old) {
    const km = await crypto.subtle.importKey("raw", P, "PBKDF2", false, ["deriveKey"]);
    const k = await crypto.subtle.deriveKey({ name: "PBKDF2", salt: b.slice(16, 36), iterations: 64000, hash: "SHA-1" }, km, { name: "AES-CBC", length: 256 }, false, ["decrypt"]);
    return new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-CBC", iv: b.slice(36, 52) }, k, b.slice(52)));
  }
  await auLib("js/06-argon.js", "kdArgon2id");
  const raw = await window.kdArgon2id(P, b.slice(16, 32), { t: 3, m: 65536, p: 4, dkLen: 32 });
  const k = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["decrypt"]);
  return new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.slice(32, 44) }, k, b.slice(44)));
}
// one entry from a program that keeps its parts apart. kind: totp, steam, or anything else that can't be made here
function auPart(name, user, kind, secret, digits, period, algo, folder){
  kind = String(kind || "totp").toLowerCase();
  const e = auEntry(name, user, auMake({ secret: auClean(secret), steam: kind === "steam", digits: digits || 6, period: period || 30, algo: String(algo || "SHA1").toUpperCase().replace("-", "") }));
  e.folder = folder || "";
  if (kind === "hotp") e.bad = "uses a counter"; else if (kind !== "totp" && kind !== "steam") e.bad = "is a kind KlickDock can’t make"; else if (!/^(SHA1|SHA256|SHA512)$/.test(auParts(e.totp).algo) || !totpParse(e.totp)) e.bad = "has a key KlickDock can’t use";
  return e;
}
const auGcm = async (key, iv, data) => { const k = await crypto.subtle.importKey("raw", key, "AES-GCM", false, ["decrypt"]); return new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv }, k, data)); };
const auHex = s => Uint8Array.from(String(s).match(/../g) || [], x => parseInt(x, 16));
// Aegis: the password opens a slot, which holds the key of the codes
async function auOpenAegis(j, pw){
  await auLib("js/06-argon.js", "kdScrypt");
  const P = new TextEncoder().encode(pw);
  for (const s of j.header.slots.filter(x => x.type === 1)) {
    try {
      const k = await window.kdScrypt(P, auHex(s.salt), { N: s.n, r: s.r, p: s.p, dkLen: 32 });
      const master = await auGcm(k, auHex(s.key_params.nonce), catU8(auHex(s.key), auHex(s.key_params.tag)));
      return JSON.parse(new TextDecoder().decode(await auGcm(master, auHex(j.header.params.nonce), catU8(unb64(j.db), auHex(j.header.params.tag)))));
    } catch (e) { if (e.name !== "OperationError") throw e; }
  }
  throw new DOMException("wrong", "OperationError");
}
function auFromAegis(db){
  const g = {}; (db.groups || []).forEach(x => { g[x.uuid] = String(x.name || ""); });
  return (db.entries || []).map(e => { const i = e.info || {}, r = auPart(e.issuer, e.name, e.type, i.secret, i.digits, i.period, i.algo, g[(e.groups || [])[0]] || e.group); r.fav = !!e.favorite; return r; });
}
async function auOpenTwofas(j, pw){
  const p = j.servicesEncrypted.split(":").map(unb64), km = await crypto.subtle.importKey("raw", new TextEncoder().encode(pw), "PBKDF2", false, ["deriveBits"]);
  return JSON.parse(new TextDecoder().decode(await auGcm(await crypto.subtle.deriveBits({ name: "PBKDF2", salt: p[1], iterations: 10000, hash: "SHA-256" }, km, 256), p[2], p[0])));
}
function auFromTwofas(j, list){
  const g = {}; (j.groups || []).forEach(x => { g[x.id] = String(x.name || ""); });
  return list.map(s => { const o = s.otp || {}; return auPart(o.issuer || s.name || o.account, o.account && o.account !== (o.issuer || s.name) ? o.account : "", o.tokenType, s.secret, o.digits, o.period, o.algorithm, g[s.groupId]); });
}
// a key kept by a password manager: a plain one, or a whole address with its own names
function auFromKey(name, user, key){
  if (/^otpauth:/i.test(key)) { const e = auFromUri(key); if (name) { e.user = auUser(name, user || e.user); e.name = name; } return e; }
  const e = auEntry(name, user, auMake(auParts(key))); if (!totpParse(e.totp)) e.bad = "has a key that isn’t right"; return e;
}
function auFromBitwarden(j){
  const g = {}; (j.folders || []).forEach(f => { g[f.id] = String(f.name || ""); });
  return (j.items || []).filter(i => i && !i.deletedDate && i.login && i.login.totp).map(i => { const e = auFromKey(i.name, i.login.username, String(i.login.totp)); e.folder = g[i.folderId] || ""; e.fav = !!i.favorite; e.uris = (i.login.uris || []).map(u => String(u && u.uri || "")).filter(Boolean); return e; });
}
function auFromProton(j){
  return j.entries.map(x => { const c = x.content || {}, n = String(c.name || ""); if (/^steam:/i.test(c.uri)) return auFromKey(n || "Steam", "", c.uri); const e = auFromUri(c.uri); if (n && n !== e.name && !e.user) e.user = n; return e; });
}
// Asks for a file's password until open() likes it. Gives what open() made, or null when the window was closed
async function auAskPw(what, open){
  let got = null;
  await vPwDialog("Open the " + what + " file", "Type the password you gave it when you made it.", ["File password"], "Open", async v => {
    if (!v[0]) return "Type the password.";
    try { got = await open(v[0]); return ""; } catch (e) { return e.name === "OperationError" || e.message === "mac" ? "That password doesn’t open it." : "That file can’t be read."; }
  });
  return got;
}
// Whose file it is shows in what is in it. Gives its entries, null when the password window was closed, or an Error in plain words
async function auReadFile(b){
  if (new TextDecoder("latin1").decode(b.slice(0, 16)).toLowerCase() === "authenticatorpro") { const j = await auAskPw("Stratum", async pw => JSON.parse(await auOpenStratum(b, pw))); return j && auFromStratum(j); }
  const t = new TextDecoder().decode(b).replace(/^\uFEFF/, "").trim();
  if (t[0] === "{") {
    let j; try { j = JSON.parse(t); } catch (e) { throw new Error("That file is damaged and can’t be read."); }
    if (Array.isArray(j.Authenticators)) return auFromStratum(j);
    if (j.db && j.header) { const db = typeof j.db === "string" ? await auAskPw("Aegis", pw => auOpenAegis(j, pw)) : j.db; return db && auFromAegis(db); }
    if (j.servicesEncrypted) { const l = await auAskPw("2FAS", pw => auOpenTwofas(j, pw)); return l && auFromTwofas(j, l); }
    if (Array.isArray(j.services)) return auFromTwofas(j, j.services);
    if (j.encrypted && j.passwordProtected) { const x = await auAskPw("Bitwarden", pw => bwOpen(j, pw)); return x && auFromBitwarden(x); }
    if (j.encrypted) throw new Error("Only your own Bitwarden account can open this file. Export it again as a password protected .json file.");
    if (Array.isArray(j.items)) return auFromBitwarden(j);
    if (Array.isArray(j.entries) && j.entries.every(x => x && x.content)) return auFromProton(j);
    if (j.encryptedData && j.kdfParams) throw new Error("KlickDock can’t open a locked Ente Auth file. Export it again as plain text, and delete that file afterwards.");
  } else { const l = t.split(/\r?\n/).map(x => x.trim()).filter(x => /^(otpauth|steam):\/\//i.test(x)); if (l.length) return l.map(x => /^steam/i.test(x) ? auFromKey("Steam", "", x) : auFromUri(x)); }
  throw new Error("There are no codes in that file that KlickDock can read.");
}

// ---- what is shown ----
const auItems = () => VAULT.data ? VAULT.data.items.filter(i => i.type === 1 && i.login && i.login.totp) : [];
function auUsed(){ try { return JSON.parse(localStorage.getItem("kdau") || "{}") || {}; } catch (e) { return {}; } }
function auCount(id){ const u = auUsed(); u[id] = (u[id] || 0) + 1; try { localStorage.setItem("kdau", JSON.stringify(u)); } catch (e) {} }
function auShown(){
  const q = seek(query).split(/\s+/).filter(Boolean), sort = db.settings.auSort, u = sort === "used" ? auUsed() : {}, nm = new Map();
  const list = auItems().filter(i => {
    nm.set(i, vShown(i));
    if (q.length) { const h = seek([i.name, nm.get(i), i.login.username, (i.login.uris || []).join(" "), vFolderName(i)].join(" ")); return q.every(x => h.includes(x)); }
    return AU.f === "fav" ? i.fav : AU.f.startsWith("f:") ? i.folder === AU.f.slice(2) : true;
  });
  const az = (a, b) => byName.compare(nm.get(a), nm.get(b)) || byName.compare(a.login.username || "", b.login.username || "");
  return list.sort(sort === "za" ? (a, b) => az(b, a) : sort === "used" ? (a, b) => (u[b.id] || 0) - (u[a.id] || 0) || az(a, b) : az);
}
const auSplit = c => c.length === 6 ? c.slice(0, 3) + " " + c.slice(3) : c.length === 8 ? c.slice(0, 4) + " " + c.slice(4) : c.length > 8 ? c.replace(/(\d{3})(?=\d{2})/g, "$1 ") : c;
// A code's icon: its own if it was given one, then one put on a saved link of the same site by hand, then KlickDock's own logos, then the icon that link has.
// Nothing is fetched for a code by itself, as that would tell the site's name to others.
function auIcons(){
  const own = new Map(), m = new Map(), put = (k, l, s) => { if (!k) return; if (l.ico && !own.has(k)) own.set(k, "own:" + s); if (!m.has(k)) m.set(k, l.ico ? "own:" + s : s); };
  db.links.forEach(l => {
    if (isPrivLink(l)) return; const s = l.ico || okPic(l.icon); if (!s) return;
    const h = vHost(l.url), site = vSite(h) || h; put(h, l, s); put(site, l, s); put("=" + site.split(".")[0], l, s);
  });
  return i => {
    if (i.ico) return "own:" + i.ico;
    const hosts = (i.login.uris || []).map(vHost).filter(Boolean), n = String(i.name || "").toLowerCase().trim(), keys = hosts.flatMap(h => [h, vSite(h) || ""]).concat(n, vSite(n) || "", "=" + n.replace(/[^a-z0-9]/g, "")).filter(k => k && k !== "=");
    const at = map => { const k = keys.find(x => map.has(x)); return k ? map.get(k) : ""; };
    return at(own) || auLogo(hosts, n) || at(m);
  };
}
// ---- logos ----
// Sites that use codes, by name and address (06-logos.js, made by tools/logo-list.cjs). Loaded the first time the codes are shown
function auLogo(hosts, n){
  const L = window.kdLogos; if (!L) return "";
  const main = n.replace(/\s*[(:|/–—].*$/, "").replace(/\s+(accounts?|login|sign[ -]?in)$/, ""), keys = hosts.flatMap(h => [h, vSite(h) || ""]).concat(n, vSite(n) || "", n.replace(/[^a-z0-9]/g, ""), main.replace(/[^a-z0-9]/g, ""));
  const k = keys.find(x => x && Object.hasOwn(L.names, x)); return k ? "logo:" + L.names[k] : "";
}
const auHue = h => { const c = [0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16) / 255).map(v => v <= .04 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4); return c[0] * .2126 + c[1] * .7152 + c[2] * .0722; };
function auTile(name, src){
  const logo = /^logo:/.test(src || "") ? src.slice(5) : "", M = logo && window.kdLogos.mono[logo], C = logo && window.kdLogos.col[logo];
  if (M) { const y = auHue(M[0]); return '<span class="au-t au-lg' + (y < .105 ? " au-lgd" : y > .55 ? " au-lgl" : "") + '" style="--lg:#' + M[0] + '">' + (M[1] ? '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="' + M[1] + '"/></svg>' : '<b>' + esc((name || "?").trim().charAt(0).toUpperCase() || "?") + '</b>') + '</span>'; }
  if (C) return '<span class="au-t au-lg' + (C[3] ? " au-lgw" : "") + '"><img decoding="sync" src="data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 ' + C[0] + " " + C[1] + '">' + C[2] + "</svg>") + '" alt=""></span>';
  if (/^own:data:/.test(src || "")) return '<span class="au-t au-lg au-own"><img decoding="sync" src="' + esc(src.slice(4)) + '" alt=""></span>';
  return '<span class="au-t" style="--h:' + vHue(name || "?") + '"><b>' + esc((name || "?").trim().charAt(0).toUpperCase() || "?") + '</b>' + (src ? '<img class="fb" decoding="sync" src="' + esc(src) + '" alt="" referrerpolicy="no-referrer">' : "") + '</span>';
}
// ---- an icon of your own ----
// Kept small inside the item, so it is locked, synced and backed up with it
const AU_ICO = 100000;
async function auIcoFit(src){
  const im = await loadImg(src), c = document.createElement("canvas"); c.width = c.height = 112;
  const x = c.getContext("2d"), w = im.naturalWidth || 112, h = im.naturalHeight || 112, k = Math.min(112 / w, 112 / h); x.imageSmoothingQuality = "high"; x.drawImage(im, (112 - w * k) / 2, (112 - h * k) / 2, w * k, h * k);
  const a = c.toDataURL("image/png"), b = c.toDataURL("image/webp", .9); return b.startsWith("data:image/webp") && b.length < a.length ? b : a;
}
async function auIcoSet(id, ico){
  if (!(await vOpenNow("Your passwords locked while you were choosing."))) return;
  const get = () => VAULT.open && VAULT.data.items.find(i => i.id === id), it = get(); if (!it) return toast("That code isn’t here any more");
  const put = async (x, v) => { if (v) x.ico = v; else delete x.ico; x.updated = now(); await vaultSave(); if (view.t === "vault") vaultDraw(); }, was = it.ico || "";
  await put(it, ico);
  toast(ico ? "Icon changed" : "Your icon is gone", { action: "Undo", fn: async () => { const x = get(); if (!x) return toast("Open your passwords first"); await put(x, was); toast("It’s back"); } });
}
function auIcoMenu(it){
  const id = it.id, nm = vShown(it) || "Code", draw = async (src, title, blank) => { const r = await openImageEditor({ src, blank, ratio: 1, outW: 192, mime: "image/png", title, clear: true }); if (r) await auIcoSet(id, await auIcoFit(r)); };
  const empty = () => { const c = document.createElement("canvas"); c.width = c.height = 192; return c.toDataURL("image/png"); };
  auPick("Change icon", AUPIC, nm, [["photo", IC.upload, "Choose a photo", "From this device"], ["find", IC.search, "Find online", "Searches the web for " + esc(nm)], ["make", IC.plus, "Create one", "Start from nothing"]].concat(it.ico ? [["edit", IC.edit, "Edit it", "Move, zoom or draw on it"], ["gone", IC.trash, "Remove it", "Goes back to the usual one"]] : []), {
    photo: () => auChoose("image/*", async f => { const u = URL.createObjectURL(f); try { const im = await loadImg(u), c = document.createElement("canvas"), k = Math.min(1, 1200 / Math.max(im.naturalWidth || 512, im.naturalHeight || 512)); c.width = Math.round((im.naturalWidth || 512) * k); c.height = Math.round((im.naturalHeight || 512) * k); c.getContext("2d").drawImage(im, 0, 0, c.width, c.height); const s = c.toDataURL("image/png"); return () => draw(s, "Position your icon"); } catch (e) { throw new Error("That picture can’t be opened."); } finally { URL.revokeObjectURL(u); } }),
    find: () => openFinder({ kind: "ico", only: true, url: (it.login.uris || []).map(vWeb).filter(Boolean)[0] || "", title: nm, done: (k, s) => draw(s, "Position your icon") }),
    make: () => draw(empty(), "Create icon", true), edit: () => draw(it.ico, "Edit icon"), gone: () => auIcoSet(id, "")
  });
}
const AURING = '<span class="au-r" aria-hidden="true"><svg viewBox="0 0 40 40"><circle cx="20" cy="20" r="17"/><circle cx="20" cy="20" r="17" pathLength="100" stroke-dasharray="100 100"/></svg><i></i></span>';
function auCard(i, src, list){
  const name = vShown(i) || "(no name)", user = auUser(name, i.login.username), id = ' data-vid="' + i.id + '"';
  const words = '<div class="au-n">' + (i.fav ? VIC.star : "") + '<span>' + esc(name) + '</span></div><div class="au-a">' + esc(user || (isCode(i) ? "" : "Login")) + '</div>';
  const code = '<div class="au-k" aria-live="off">••• •••</div>', more = '<button class="au-m" data-v="auMenu"' + id + ' aria-label="More">' + IC.dots + '</button>';
  return list ? '<div class="au-row" data-v="auCopy"' + id + ' role="button" tabindex="0">' + auTile(name, src) + '<div class="au-w">' + words + '</div>' + code + AURING + more + '</div>'
    : '<article class="au-c" data-v="auCopy"' + id + ' role="button" tabindex="0">' + auTile(name, src) + '<div class="au-w">' + words + code + '</div>' + more + '<div class="au-ln"><b></b></div></article>';
}
function auPageHtml(){
  const all = auItems(), D = VAULT.data, q = query.trim(), n = f => all.filter(f).length;
  const lock = '<button class="btn openall vcog" data-v="lock" aria-label="Lock" title="Lock">' + IC.lock + '</button>';
  if (!all.length) return '<div class="head vhd"><div><h1>Authenticator</h1><div class="sub">No codes yet</div></div><span class="vgrow"></span>' + lock + '</div><div class="empty">' + vBig(IC.code) + '<h2>No codes yet</h2><p>For sites that ask for a 6 digit code when you sign in. Scan the QR code they show, or bring your codes over from another app.</p><div class="acts"><button class="btn pri" data-v="auAdd">' + IC.plus + 'Add a code</button><button class="btn" data-v="auImp">' + IC.upload + 'Import</button></div></div>';
  const chips = [["all", "All", all.length], ["fav", "Favourites", n(i => i.fav)]].concat(D.folders.map(f => ["f:" + f.id, f.name, n(i => i.folder === f.id)])).filter(c => c[2]);
  if (!chips.some(c => c[0] === AU.f)) AU.f = "all";
  const rows = auShown(), list = layoutMode() === "list", sort = AU_SORTS[db.settings.auSort] ? db.settings.auSort : "az", icon = auIcons();
  return '<div class="head vhd au-head"><div><h1>' + (q ? "Search" : "Authenticator") + '</h1><div class="sub">' + (q ? plural(rows.length, "result") + ' for “' + esc(q) + '”' : plural(rows.length, "code")) + '</div></div><span class="vgrow"></span>' +
    (all.length > 1 ? '<span class="au-so">' + AUSORT + '<select class="sortsel" id="auSort" aria-label="Sort">' + Object.keys(AU_SORTS).map(k => '<option value="' + k + '"' + (k === sort ? " selected" : "") + '>' + AU_SORTS[k] + '</option>').join("") + '</select></span>' : "") +
    '<div class="seg" role="group" aria-label="Layout">' + [["cards", IC.cards, "Cards"], ["list", IC.list, "List"]].map(([k, ic, nm]) => '<button data-layout="' + k + '" class="' + ((k === "list") === list ? "on" : "") + '" aria-label="' + nm + '" title="' + nm + '">' + ic + '</button>').join("") + '</div>' + lock + '</div>' +
    (chips.length > 1 && !q ? '<div class="vchips au-bar">' + chips.map(c => '<button class="tagpill au-chip' + (c[0] === AU.f ? " on" : "") + '" data-v="auChip" data-f="' + esc(c[0]) + '"><span>' + esc(c[1]) + '</span><small>' + c[2] + '</small></button>').join("") + '</div>' : '<div class="au-gap"></div>') +
    (rows.length ? '<div class="' + (list ? "au-l" : "au-g") + '" id="auList">' + rows.map(i => auCard(i, icon(i), list)).join("") + '</div>' : '<div class="empty">' + vBig(IC.code) + '<h2>Nothing matches</h2><p>Try a different word.</p></div>');
}
function auBind(c){
  // the letters stay out of sight for the moment the logos take to load, then only the icons are put in
  if (!window.kdLogos && c.querySelector("#auList")) {
    c.querySelector("#auList").classList.add("au-wait");
    const on = () => { const box = $("auList"); if (!box) return; box.classList.remove("au-wait"); if (!window.kdLogos || !VAULT.open) return; const icon = auIcons(), by = new Map(VAULT.data.items.map(i => [i.id, i])); box.querySelectorAll("[data-v=auCopy]").forEach(el => { const i = by.get(el.dataset.vid); if (i) el.querySelector(".au-t").outerHTML = auTile(vShown(i) || "(no name)", icon(i)); }); };
    auLib("js/06-logos.js", "kdLogos").then(on, on);
  }
  const s = c.querySelector("#auSort"); if (s) s.onchange = () => { db.settings.auSort = s.value; persist(); vaultDraw(); };
  auTick(); vFitChips();
}
// The code for one moment, remembered until the next so a redraw never shows an empty place
function auCode(totp, cfg, step){
  const k = step + "|" + totp, had = AU.codes.get(k); if (had) return had;
  if (AU.codes.size > 600) AU.codes.clear();
  const p = totpCode(cfg, step * cfg.period * 1000).then(c => { if (VAULT.open) AU.codes.set(k, c); return c; });
  return p;
}
function auPaint(el, it, t){
  if (el._totp !== it.login.totp) { el._totp = it.login.totp; el._cfg = totpParse(it.login.totp); el._step = null; }
  const cfg = el._cfg, k = el.querySelector(".au-k"), bar = el.querySelector(".au-ln b"), ring = el.querySelector(".au-r");
  if (!cfg) { k.textContent = "Key isn’t right"; k.classList.add("au-bad"); if (ring) ring.style.visibility = "hidden"; return; }
  k.classList.remove("au-bad"); if (ring) ring.style.visibility = "";
  const s = t / 1000, step = Math.floor(s / cfg.period), left = cfg.period - Math.floor(s) % cfg.period, gone = (s % cfg.period) * 1000;
  el.classList.toggle("au-low", left <= 5);
  if (ring) { ring.querySelector("circle + circle").setAttribute("stroke-dasharray", (100 * left / cfg.period).toFixed(1) + " 200"); ring.querySelector("i").textContent = left; }
  if (bar) {
    // the line runs by itself, and is put right when the device has slept or the clock was changed
    if (bar._p !== cfg.period) { bar._p = cfg.period; bar._a = bar.animate([{ transform: "scaleX(1)" }, { transform: "scaleX(0)" }], { duration: cfg.period * 1000, iterations: Infinity }); bar._a.currentTime = gone; }
    else if (Math.abs((bar._a.currentTime || 0) % (cfg.period * 1000) - gone) > 250 && gone > 300 && left > 0) bar._a.currentTime = gone;
  }
  if (el._step === step) return;
  const first = el._step == null; el._step = step;
  if (it.reprompt) { k.textContent = "••• •••"; return; }   // asked for when it is tapped
  const put = c => { if (el._step !== step || !el.isConnected) return; k.textContent = auSplit(c); if (!first) k.animate([{ opacity: 0 }, { opacity: 1 }], 220); };
  const c = auCode(el._totp, cfg, step); if (typeof c === "string") put(c); else c.then(put, () => {});
  // the next one is worked out early, so it is there the moment it is needed
  const nx = auCode(el._totp, cfg, step + 1); if (typeof nx !== "string") nx.catch(() => {});
}
function auTick(){
  clearTimeout(AU.timer);
  const box = $("auList"); if (!box || document.hidden || !VAULT.open) return;
  const t = now(), by = new Map(VAULT.data.items.map(i => [i.id, i]));
  box.querySelectorAll("[data-v=auCopy]").forEach(el => { const it = by.get(el.dataset.vid); if (it && it.login) auPaint(el, it, t); });
  AU.timer = setTimeout(auTick, 1000 - now() % 1000 + 10);
}
document.addEventListener("visibilitychange", () => { if (!document.hidden) auTick(); });

// ---- taps ----
async function auCopy(it, later){
  if (it.reprompt && !(await vReprompt())) return;
  const cfg = totpParse(it.login.totp); if (!cfg) return toast("That key isn’t right. Tap the three dots to edit it.");
  const c = await auCode(it.login.totp, cfg, Math.floor(now() / 1000 / cfg.period) + (later ? 1 : 0));
  vCopy(c, later ? "Next code" : "Code"); auCount(it.id);
}
async function auClick(act, it, b){
  if (act === "auAdd") return auAddMenu();
  if (act === "auImp") return auImpMenu();
  if (act === "auChip") { AU.f = b.dataset.f; return vaultDraw(); }
  if (!it) return;
  if (act === "auCopy") return auCopy(it);
  if (act === "auMenu") { if (it.reprompt && !(await vReprompt())) return; return auMenu(it, b); }
}
document.addEventListener("keydown", e => { if ((e.key === "Enter" || e.key === " ") && e.target.matches && e.target.matches("[data-v=auCopy]")) { e.preventDefault(); e.target.click(); } });
function auMenu(it, btn){
  const web = (it.login.uris || []).map(vWeb).filter(Boolean)[0], alone = isCode(it), nm = vShown(it) || "this code";
  const m = menuSheet(nm, [
    { icon: IC.copy, label: "Copy code", fn: () => auCopy(Object.assign({}, it, { reprompt: 0 })) },
    { icon: IC.clock, label: "Copy next code", fn: () => auCopy(Object.assign({}, it, { reprompt: 0 }), true) },
    web ? { icon: IC.ext, label: "Open website", fn: () => openInternal(web, it.name) } : null,
    "-",
    { icon: IC.edit, label: alone ? "Edit" : "Edit login", fn: () => alone ? auEdit(it, false) : itemEdit(it, false) },
    { icon: AUPIC, label: "Change icon", fn: () => auIcoMenu(it) },
    { icon: VIC.star, label: it.fav ? "Remove from favourites" : "Add to favourites", fn: () => { it.fav = !it.fav; it.updated = now(); vaultSave(); vaultDraw(); } },
    { icon: IC.trash, label: alone ? "Delete" : "Remove code", danger: true, fn: async () => {
      if (!(await confirmBox(alone ? "Delete this code?" : "Remove this code?", "If " + nm + " still asks for a code when you sign in, you could be locked out. Turn that off on the site first." + (alone ? "" : " The login itself stays."), alone ? "Delete" : "Remove", true))) return;
      if (alone) return vaultRemove(it);
      const was = it.login.totp; it.login.totp = ""; it.updated = now(); await vaultSave(); vaultDraw();
      toast("Code removed", { action: "Undo", fn: async () => { const x = VAULT.open && VAULT.data.items.find(y => y.id === it.id); if (!x) return toast("Open your passwords first"); x.login.totp = was; x.updated = now(); await vaultSave(); vaultDraw(); toast("It’s back"); } });
    } }
  ], "", null, btn);
  m.vault = true;
}

// ---- adding ----
const auRow = (id, ic, t, s) => '<button type="button" class="au-add" data-au="' + id + '"><span>' + ic + '</span><span><b>' + t + '</b><small>' + s + '</small></span>' + VIC.chev + '</button>';
function auPick(title, icon, sub, rows, fns){
  const m = modal({ title, icon, sub, body: rows.map(r => auRow(...r)).join("") }); m.vault = true; m.el.classList.add("au-win");
  m.body.querySelectorAll("[data-au]").forEach(b => { b.onclick = () => { m.close(); fns[b.dataset.au](); }; });
}
function auAddMenu(){
  auPick("Add a code", IC.code, "From the site’s sign-in settings", [["scan", AUQ, "Scan a QR code", "Point the camera at it"], ["pic", AUPIC, "Use a picture", "A screenshot of the QR code"], ["key", VIC.key, "Type the key", "If the site shows letters"], ["imp", IC.upload, "Import from another app", "Bring them all over at once"]],
    { scan: () => auScan(), pic: auPicture, key: () => auEdit(null, true), imp: auImpMenu });
}
function auImpMenu(){
  auPick("Import codes", IC.upload, "Your old app keeps its codes", [["st", IC.download, "Backup file", "Stratum, Aegis, 2FAS, Bitwarden, Ente Auth, Proton, or a list of otpauth links"], ["go", AUQ, "Google Authenticator", "Scan its export from another device"]], { st: auBackup, go: () => auScan("In Google Authenticator: menu, Transfer codes, Export codes") });
}
// Picking a file means leaving KlickDock for a moment, which can lock the passwords
async function auStillOpen(){
  return vOpenNow("Your passwords locked while you picked the file.");
}
function auChoose(accept, fn){
  const f = AU.file = document.createElement("input"); f.type = "file"; if (accept) f.accept = accept;
  f.onchange = async () => { const x = f.files && f.files[0]; if (!x) return; try { const got = await fn(x); if (got && await auStillOpen()) got(); } catch (e) { alertBox("Couldn’t read that", e.message || "The file couldn’t be opened."); } };
  f.click();
}
function auBackup(){ auChoose("", async f => { if (f.size > 30e6) throw new Error("That file is too big to be a backup of codes."); const l = await auReadFile(new Uint8Array(await f.arrayBuffer())); return l && (() => auImport(l)); }); }
function auPicture(){
  auChoose("image/*", async f => {
    let bmp; try { bmp = await createImageBitmap(f); } catch (e) { throw new Error("That picture can’t be opened."); }
    await auLib("js/06-qr.js", "kdQr");
    let t = "";
    for (const side of [1000, 1800, 600, 2600]) { t = await auLook(bmp, bmp.width, bmp.height, side); if (t || side > Math.max(bmp.width, bmp.height) * 2) break; }
    if (!t) throw new Error("There is no QR code in that picture, or it is too small or blurred.");
    return () => { const r = auTake(t); if (r.say) alertBox(r.more ? "There is more to add" : "Not a sign-in code", r.say); else r.go(); };
  });
}
// Looks for a QR code. A picture smaller than "side" is looked at as it is
let auCan = null, auDet;
async function auLook(src, w, h, side){
  if (auDet === undefined) { auDet = null; try { if (window.BarcodeDetector && (await BarcodeDetector.getSupportedFormats()).includes("qr_code")) auDet = new BarcodeDetector({ formats: ["qr_code"] }); } catch (e) {} }
  if (auDet) try { const r = await auDet.detect(src); if (r.length) return r[0].rawValue; } catch (e) { auDet = null; }
  const k = Math.min(1, side / Math.max(w, h)), W = Math.max(1, Math.round(w * k)), H = Math.max(1, Math.round(h * k));
  auCan = auCan || document.createElement("canvas"); auCan.width = W; auCan.height = H;
  const x = auCan.getContext("2d", { willReadFrequently: true }); x.fillStyle = "#fff"; x.fillRect(0, 0, W, H); x.drawImage(src, 0, 0, W, H);
  const r = window.kdQr(x.getImageData(0, 0, W, H).data, W, H, { inversionAttempts: "attemptBoth" }); return r ? r.data : "";
}
// What a QR code said: { say } to go on looking, or { go } to carry on with it
function auTake(t){
  t = String(t).trim();
  if (/^otpauth-migration:/i.test(t)) {
    let g; try { g = auFromGoogle(t); } catch (e) { return { say: "That export can’t be read. Try it again." }; }
    if (!AU.batch || AU.batch.id !== g.id || AU.batch.size !== g.size) AU.batch = { id: g.id, size: g.size, got: new Map() };
    const b = AU.batch; b.got.set(g.at, g.list);
    if (b.got.size < b.size) return { more: true, say: b.got.size + " of " + b.size + " read. Now show the next one." };
    AU.batch = null; const l = [...b.got.entries()].sort((a, c) => a[0] - c[0]).flatMap(x => x[1]);
    return { go: () => auImport(l) };
  }
  if (/^otpauth:/i.test(t)) { const e = auFromUri(t); return e.bad ? { say: "That code " + e.bad + ", so KlickDock can’t make it." } : { go: () => auEdit(null, true, e) }; }
  return { say: "That QR code isn’t for an authenticator." };
}
function auScan(hint){
  AU.batch = null;
  const first = hint || "Hold the QR code inside the square";
  const m = modal({ title: "Scan a QR code", icon: AUQ, body: '<div class="au-cam"><video playsinline muted></video><i></i></div><p class="au-say" role="status">' + esc(first) + '</p>', actions: [{ label: "Use a picture", icon: AUPIC, value: "pic" }], onClose: v => { stop(); if (v === "pic") auPicture(); } });
  m.vault = true; m.el.classList.add("au-win", "au-scan");
  const vid = m.body.querySelector("video"), box = m.body.querySelector(".au-cam"), say = m.body.querySelector(".au-say");
  let stream = null, run = 0, last = "";
  const off = () => { run++; if (stream) stream.getTracks().forEach(t => t.stop()); stream = null; box.classList.remove("on"); };
  const hide = () => { if (m.closed) return; if (document.hidden) off(); else if (!stream) start(); };
  const stop = () => { off(); vid.srcObject = null; document.removeEventListener("visibilitychange", hide); };
  const start = async () => {
    const me = ++run;
    try {
      if (!navigator.mediaDevices) throw new Error("none");
      const s = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment", width: { ideal: 1920 }, height: { ideal: 1080 } }, audio: false });
      if (me !== run || m.closed) { s.getTracks().forEach(t => t.stop()); return; }
      stream = s; vid.srcObject = s; await vid.play(); await auLib("js/06-qr.js", "kdQr");
      if (me !== run || m.closed) return;
      box.classList.add("on"); look(me);
    } catch (e) {
      if (me !== run || m.closed) return; off();
      say.textContent = e.name === "NotAllowedError" ? "KlickDock isn’t allowed to use the camera. You can allow it in Android’s settings, or use a picture." : "The camera couldn’t be opened. You can use a picture instead.";
    }
  };
  const look = async me => {
    if (me !== run || m.closed) return;
    try {
      const w = vid.videoWidth, h = vid.videoHeight;
      if (w && h) {
        // only the square that is seen is looked at, so it is quick
        const s = Math.min(w, h), c = look.c || (look.c = document.createElement("canvas")); c.width = c.height = Math.min(s, 720);
        c.getContext("2d", { willReadFrequently: true }).drawImage(vid, (w - s) / 2, (h - s) / 2, s, s, 0, 0, c.width, c.height);
        const t = await auLook(c, c.width, c.height, 720);
        if (me !== run || m.closed) return;
        if (t && t !== last) { last = t; const r = auTake(t); if (r.go) { m.close(); r.go(); return; } say.textContent = r.say; say.classList.toggle("ok", !!r.more); }
      }
    } catch (e) {}
    setTimeout(() => look(me), 110);
  };
  document.addEventListener("visibilitychange", hide);
  setTimeout(() => { if (!m.closed) start(); }, 260);   // once the window has risen
}

// ---- one code: new or changed ----
const auSame = (a, b) => { const x = auParts(a), y = auParts(b); return !!x.secret && x.secret === y.secret && x.steam === y.steam; };
function auEdit(it, isNew, got){
  const D = VAULT.data, old = it, L = it ? it.login : { username: got ? got.user : "", totp: got ? got.totp : "", uris: [] }, p = auParts(L.totp);
  const name0 = it ? it.name : got ? got.name : "", folder0 = it ? it.folder : AU.f.startsWith("f:") ? AU.f.slice(2) : "";
  const f = (id, label, val, o) => { o = o || {}; return '<div class="vef"><input class="vefin ' + (o.cls || "") + '" id="' + id + '" placeholder=" " value="' + esc(val || "") + '"' + (o.secret ? ' type="password"' : "") + ' autocomplete="off" autocapitalize="' + (o.cap || "off") + '" spellcheck="false"' + (o.attrs || "") + '><label for="' + id + '">' + label + '</label>' + (o.secret ? '<span class="vefbs"><button type="button" class="vefb" id="' + id + 'E" aria-label="Show">' + VIC.eye + '</button></span>' : "") + '</div>'; };
  const sl = (id, label, val, opts) => '<div class="vef" id="' + id + 'W"><select class="vefin" id="' + id + '">' + opts.map(o => '<option value="' + esc(o[0]) + '"' + (String(val) === String(o[0]) ? " selected" : "") + '>' + esc(o[1]) + '</option>').join("") + '</select><label class="on" for="' + id + '">' + label + '</label><span class="vefc">' + VIC.chev + '</span></div>';
  // a saved login for the same site and name is offered first
  const nk = s => String(s || "").toLowerCase().replace(/[^a-z0-9]/g, ""), free = vLogins().filter(i => !i.login.totp).map(i => ({ i, n: vShown(i) || "Login" })).sort((a, b) => byName.compare(a.n, b.n));
  const fits = got ? free.filter(x => (nk(x.n) === nk(name0) || x.i.login.uris.some(u => (vSite(vHost(u)) || "").split(".")[0] === nk(name0))) && nk(x.i.login.username) === nk(L.username) && L.username) : [];
  const nums = (list, cur) => (list.includes(cur) ? list : list.concat(cur).sort((a, b) => a - b));
  const body = '<div class="au-c au-pre">' + auTile(name0, "") + '<div class="au-w"><div class="au-n"><span></span></div><div class="au-a"></div><div class="au-k"></div></div><div class="au-ln"><b></b></div></div>' +
    '<div class="vgrp">' + f("auName", "Name", name0, { cap: "words" }) + f("auUserI", "Account", L.username, { attrs: ' inputmode="email"' }) + f("auKey", "Key", p.secret, { secret: true, cls: "mono" }) + '</div>' +
    '<div class="vgrp">' + (free.length ? sl("auLogin", "Goes with", fits.length === 1 ? fits[0].i.id : "", [["", "On its own"]].concat(free.map(x => [x.i.id, x.n + (x.i.login.username ? ", " + x.i.login.username : "")]))) : "") + sl("auFold", "Folder", folder0, [["", "No folder"]].concat(D.folders.map(x => [x.id, x.name])).concat([["__new", "New folder…"]])) + f("auWeb", "Website (optional)", L.uris[0], { attrs: ' inputmode="url"' }) + '</div>' +
    '<button type="button" class="vedmore" id="auMore">Advanced<span class="vedch">' + VIC.chev + '</span></button><div id="auAdv" hidden><div class="vgrp">' + sl("auKind", "Kind", p.steam ? "steam" : p.algo, [["SHA1", "Standard"], ["SHA256", "SHA-256"], ["SHA512", "SHA-512"], ["steam", "Steam"]]) + sl("auDig", "Digits", p.digits, nums([6, 7, 8], p.digits).map(x => [x, x])) + sl("auPer", "New code every", p.period, nums([30, 60], p.period).map(x => [x, x + " seconds"])) + '</div></div><span class="err" id="auErr" hidden></span>';
  const m = modal({ title: isNew ? "Add a code" : "Edit code", icon: IC.code, body, onClose: () => clearTimeout(timer), actions: [{ label: isNew ? "Add code" : "Save", cls: "pri", fn: save }] });
  m.vault = true; m.el.classList.add("au-win", "au-edit");
  let timer = 0, cur = L.totp;
  const q = x => m.body.querySelector("#" + x), v = x => q(x) ? q(x).value.trim() : "";
  const pre = m.body.querySelector(".au-pre"), err = s => { const e = q("auErr"); e.textContent = s; e.hidden = !s; return false; };
  const paint = () => {
    clearTimeout(timer); if (m.closed) return;
    const ok = !!totpParse(cur); pre.classList.toggle("au-off", !ok);
    if (ok) auPaint(pre, { login: { totp: cur } }, now()); else { pre._totp = null; pre.querySelector(".au-k").textContent = "••• •••"; const b = pre.querySelector(".au-ln b"); if (b._a) { b._a.cancel(); b._p = 0; } }
    timer = setTimeout(paint, 1000 - now() % 1000 + 10);
  };
  const type = () => {
    const raw = v("auKey");
    if (/^(otpauth|steam):/i.test(raw)) {   // a whole address pasted in fills the rest by itself
      const e = /^otpauth:/i.test(raw) ? auFromUri(raw) : null, a = auParts(raw);
      if (e && !e.bad) { if (!v("auName")) q("auName").value = e.name; if (!v("auUserI")) q("auUserI").value = e.user; }
      if (a.secret) { const set = (id, x, t) => { const s = q(id); if (![...s.options].some(o => o.value === String(x))) s.add(new Option(t, x)); s.value = String(x); }; q("auKey").value = a.secret; set("auKind", a.steam ? "steam" : a.algo, a.algo); set("auDig", a.digits, a.digits); set("auPer", a.period, a.period + " seconds"); }
    }
    const k = v("auKind"); cur = auMake({ secret: auClean(v("auKey")), steam: k === "steam", algo: k === "steam" ? "SHA1" : k, digits: +v("auDig"), period: +v("auPer") });
    if (!auClean(v("auKey"))) cur = "";
    ["auDigW", "auPerW"].forEach(x => q(x).classList.toggle("au-off", k === "steam"));
    const on = v("auLogin"), li = on && D.items.find(i => i.id === on), n = li ? vShown(li) : v("auName"), u = li ? li.login.username : v("auUserI");
    ["auFoldW"].forEach(x => q(x).classList.toggle("au-off", !!li)); q("auWeb").closest(".vef").classList.toggle("au-off", !!li);
    pre.querySelector(".au-n span").textContent = n || "Name"; pre.querySelector(".au-a").textContent = auUser(n, u) || "Account";
    const w = auIcons()({ ico: li ? li.ico : old && old.ico, name: n, login: { uris: li ? li.login.uris : [v("auWeb")].filter(Boolean) } }), t = pre.querySelector(".au-t"), key = (n || "?") + w; if (t._k !== key) { const d = document.createElement("div"); d.innerHTML = auTile(n, w); d.firstChild._k = key; t.replaceWith(d.firstChild); }
    err(""); paint();
  };
  m.body.addEventListener("input", type); m.body.addEventListener("change", type);
  q("auKeyE").onclick = () => { const i = q("auKey"), on = i.type === "password"; i.type = on ? "text" : "password"; q("auKeyE").innerHTML = on ? VIC.eyeoff : VIC.eye; };
  q("auMore").onclick = () => { const x = q("auAdv"); x.hidden = !x.hidden; m.body.querySelector(".vedch").classList.toggle("up", !x.hidden); if (!x.hidden) x.scrollIntoView({ block: "end", behavior: "smooth" }); };
  q("auFold").addEventListener("change", async () => {
    const s = q("auFold"); if (s.value !== "__new") return; s.value = "";
    const n = await promptBox("New folder", "Name", "", "Create"); if (!n || !VAULT.open) return;
    let fo = VAULT.data.folders.find(x => x.name.toLowerCase() === n.toLowerCase());
    if (!fo) { fo = { id: uid(), name: n }; VAULT.data.folders.push(fo); await vaultSave(); s.add(new Option(fo.name, fo.id), s.options[s.options.length - 1]); }
    s.value = fo.id;
  });
  const state = () => JSON.stringify([...m.body.querySelectorAll("input, select")].map(x => x.value)), was = state();
  m.dirty = () => state() !== was || (isNew && !!got);   // a scanned one would have to be scanned again
  async function save(){
    if (!VAULT.open) return false;
    const on = v("auLogin"), DD = VAULT.data, login = on && DD.items.find(i => i.id === on);
    if (!login && !v("auName")) return err("Give it a name.");
    if (!totpParse(cur)) return err(auClean(v("auKey")) ? "That key isn’t right. It has only the letters A to Z and the numbers 2 to 7." : "Type the key the site gave you.");
    const twin = auItems().find(i => (!old || i.id !== old.id) && auSame(i.login.totp, cur)); if (twin) return err("You already have this code, as " + (vShown(twin) || "another one") + ".");
    if (login) {
      login.login.totp = cur; login.updated = now();
      if (old) { const at = DD.items.findIndex(i => i.id === old.id); if (at >= 0) DD.items.splice(at, 1); }
    } else {
      const x = old ? Object.assign({}, DD.items.find(i => i.id === old.id) || old) : vItem(1), web = v("auWeb");
      x.name = v("auName"); x.folder = v("auFold") === "__new" ? "" : v("auFold"); x.updated = now();
      x.login = Object.assign({}, x.login, { username: v("auUserI"), totp: cur, uris: (web ? [web] : []).concat((x.login.uris || []).slice(1)) });
      const at = DD.items.findIndex(i => i.id === x.id); if (at < 0) DD.items.push(x); else DD.items[at] = x;
    }
    await vaultSave(); if (view.t === "vault") vaultDraw(); toast(isNew ? "Code added" : "Saved");
  }
  type(); if (!window.kdLogos) auLib("js/06-logos.js", "kdLogos").then(() => { if (!m.closed) type(); }, () => {});
}

// ---- many at once ----
async function auImport(list){
  await auLib("js/06-logos.js", "kdLogos").catch(() => {});
  const here = auItems().map(i => i.login.totp), seen = [];
  list.forEach(e => { e.have = !e.bad && (here.some(t => auSame(t, e.totp)) || seen.some(t => auSame(t, e.totp))); if (!e.bad && !e.have) seen.push(e.totp); });
  const fresh = list.filter(e => !e.bad && !e.have), have = list.filter(e => e.have).length, bad = list.filter(e => e.bad), icon = auIcons();
  if (!list.length) return alertBox("Nothing to import", "There are no codes in it.");
  const sub = [have ? have + " already here" : "", bad.length ? bad.length + " can’t be added" : ""].filter(Boolean).join(", ") || "All of them are new";
  const row = e => '<div class="au-row' + (e.have || e.bad ? " au-off" : "") + '">' + auTile(e.name, icon({ ico: e.ico, name: e.name, login: { uris: e.uris || [] } })) + '<div class="au-w"><div class="au-n"><span>' + esc(e.name || "Code") + '</span></div><div class="au-a">' + esc(e.bad ? "Can’t be added, it " + e.bad : e.user || e.folder || "") + '</div></div>' + (e.have ? '<small class="au-has">Already here</small>' : e.folder && !e.bad ? '<small class="au-has">' + esc(e.folder) + '</small>' : "") + '</div>';
  const m = modal({ title: plural(list.length, "code") + " found", icon: IC.code, sub, body: '<div class="au-l">' + fresh.concat(list.filter(e => e.bad), list.filter(e => e.have)).map(row).join("") + '</div>', actions: fresh.length ? [{ label: "Add " + plural(fresh.length, "code"), cls: "pri", fn: async () => {
    if (!VAULT.open) return false;
    const D = VAULT.data, ids = new Set(), made = new Set();
    fresh.forEach(e => {
      const x = vItem(1); x.name = e.name; x.login.username = e.user; x.login.totp = e.totp; x.fav = !!e.fav; if (e.ico) x.ico = e.ico; x.login.uris = e.uris || [];
      if (e.folder) { let f = D.folders.find(y => y.name.toLowerCase() === e.folder.toLowerCase()); if (!f) { f = { id: uid(), name: e.folder }; D.folders.push(f); made.add(f.id); } x.folder = f.id; }
      D.items.push(x); ids.add(x.id);
    });
    await vaultSave(); AU.f = "all"; VAULT.page = "codes"; if (view.t === "vault") vaultDraw();
    toast(plural(fresh.length, "code") + " added", { action: "Undo", fn: async () => { if (!VAULT.open) return toast("Open your passwords first"); const d = VAULT.data; d.items = d.items.filter(i => !ids.has(i.id)); d.folders = d.folders.filter(f => !made.has(f.id) || d.items.some(i => i.folder === f.id)); await vaultSave(); vaultDraw(); toast("Import undone"); } });
  } }] : [] });
  m.vault = true; m.el.classList.add("au-win", "au-list");
}
