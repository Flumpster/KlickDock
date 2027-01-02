"use strict";
// ---- tools: menu, backup and import, link checker, duplicates ----
function toolsMenu(){
  const dead = db.links.filter(l => isDead(l) && !isPrivLink(l)).length;
  const m = menuSheet("KlickDock", [
    "# Links",
    { icon: IC.select, label: "Select links", fn: () => { 
      // the passwords and an empty section have nothing to tick
      const L = () => trashOn() ? trashFound() : visibleLinks();
      if (view.t === "vault" || !L().length) setView("all");
      if (!L().length) return toast("Nothing to select yet");
      startSel(""); render();
    } },
    { icon: IC.refresh, label: "Check links", small: dead ? dead + " dead" : "", fn: () => checkDialog() },
    { icon: IC.merge, label: "Find duplicates", fn: dupesDialog },
    "# Passwords",
    { icon: VIC.key, label: "Passwords", small: VAULT.open ? "" : vaultExists() ? "Locked" : "", fn: () => openVault() },
    { icon: IC.clock, label: "Authenticator", fn: openCodes },
    { icon: VIC.wand, label: "Password generator", fn: openGen },
    "# App",
    { icon: IC.download, label: "Backup and restore", fn: backupDialog },
    SHOW_NAT ? { icon: IC.full, label: "Full screen", on: !!db.settings[fullKey()], fn: () => { db.settings[fullKey()] = !db.settings[fullKey()]; persist(); nat("setLibFull", !!db.settings[fullKey()]); } } : null,
    { icon: IC.gear, label: "Settings", fn: settingsDialog },
    { icon: IC.info, label: "About", fn: aboutDialog }
  ], "", $("toolsBtn"));
  boxMenu(m, ["Links", "Passwords", "App"]);
  if (dead) m.el.querySelectorAll(".mi small").forEach(x => { if (x.textContent === dead + " dead") x.className = "lm-bad"; });
}
// The library menu's look: each section in its own soft box. Headings show on larger screens only (style.css).
function boxMenu(m, names){
  m.el.classList.add("lm-menu");
  const list = m.body.querySelector(".menu-list"), rows = Array.from(list.children);
  let box = null, n = 0;
  list.textContent = "";
  rows.forEach(el => {
    if (el.classList.contains("mi-sep")) { box = null; return; }
    if (!box) {
      const h = document.createElement("div"); h.className = "lm-h"; h.textContent = names[n++] || "";
      box = document.createElement("div"); box.className = "lm-box";
      list.append(h, box);
    }
    box.appendChild(el);
  });
}

// ---- export ----
function stamp(){ return new Date().toISOString().slice(0, 10); }
function exportHtml(){
  const out = ["<!DOCTYPE NETSCAPE-Bookmark-file-1>", '<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">', "<TITLE>Bookmarks</TITLE>", "<H1>Bookmarks</H1>", "<DL><p>"];
  const one = (l, pad) => out.push(pad + '<DT><A HREF="' + esc(l.url) + '" ADD_DATE="' + Math.floor(l.added / 1000) + '"' + (l.tags.length ? ' TAGS="' + esc(l.tags.join(",")) + '"' : "") + ">" + esc(l.title || domain(l.url)) + "</A>");
  (function walk(pid, pad){
    childrenOf(pid).filter(f => f.id !== PRIV).forEach(f => { out.push(pad + "<DT><H3>" + esc(f.name) + "</H3>", pad + "<DL><p>"); walk(f.id, pad + "    "); db.links.filter(l => fids(l).includes(f.id)).forEach(l => one(l, pad + "    ")); out.push(pad + "</DL><p>"); });
  })(null, "    ");
  db.links.filter(l => !l.folder).forEach(l => one(l, "    "));
  out.push("</DL><p>");
  return out.join("\n");
}
// ---- encrypted backup ----
// One backup format: everything, private folder included, locked with a passphrase (PBKDF2 then AES-GCM, done by the browser's own crypto).
const b64 = u8 => { let s = ""; for (let i = 0; i < u8.length; i += 8192) s += String.fromCharCode.apply(null, u8.subarray(i, i + 8192)); return btoa(s); };
const unb64 = t => Uint8Array.from(atob(t), c => c.charCodeAt(0));
async function passKey(pass, salt, iter){
  const km = await crypto.subtle.importKey("raw", new TextEncoder().encode(pass), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey({ name: "PBKDF2", salt, iterations: iter, hash: "SHA-256" }, km, { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}
async function encryptText(text, pass){
  const salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12)), iter = 310000;
  const key = await passKey(pass, salt, iter);
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, new TextEncoder().encode(text)));
  return JSON.stringify({ app: "KlickDock", v: 2, enc: "AES-GCM", kdf: "PBKDF2-SHA256", iter, salt: b64(salt), iv: b64(iv), data: b64(ct) });
}
async function decryptText(env, pass){
  const key = await passKey(pass, unb64(env.salt), env.iter || 310000);
  return new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(env.iv) }, key, unb64(env.data)));
}
// A password box with an eye button that shows what is being typed.
function pwField(id){ return '<div class="pw-wrap"><input class="field" id="' + id + '" type="password" autocomplete="off" autocapitalize="off" spellcheck="false"><button type="button" class="pw-eye" aria-label="Show password">' + VIC.eye + '</button></div>'; }
function pwEyes(root){ root.querySelectorAll(".pw-eye").forEach(b => b.onclick = () => { const i = b.parentNode.querySelector("input"), on = i.type === "password"; i.type = on ? "text" : "password"; b.innerHTML = on ? VIC.eyeoff : VIC.eye; b.setAttribute("aria-label", on ? "Hide password" : "Show password"); }); }
// A mistake under a password box. When the two don't match it is also said in a toast, since the line can sit below the keyboard.
function pwError(el, msg){ el.textContent = msg; el.hidden = false; if (/match/.test(msg)) toast(msg); }
// A box asking for the passphrase. With again = true it asks twice and holds the new one to pwWeak.
// check says what is wrong with what was typed, or nothing. The box stays up until it is right, so it is never shut and opened again.
function askPass(title, text, again, okLabel, check, name){
  name = name || "Passphrase";
  return new Promise(res => {
    let val = null, busy = false;
    const m = modal({ title, cancelValue: null, onClose: () => res(val), body:
      '<p class="muted" style="margin:6px 0 10px">' + esc(text) + '</p>' +
      '<div class="fld"><label for="pwA">' + name + '</label>' + pwField("pwA") + '</div>' +
      (again ? '<div class="fld"><label for="pwB">Type it again</label>' + pwField("pwB") + '</div>' : "") +
      '<span class="err" id="pwErr" hidden></span>',
      actions: [{ label: "Cancel", value: null }, { label: okLabel || (again ? "Save backup" : "Open backup"), cls: "pri", fn: (mm, btn) => {
        if (busy) return false;
        const a = mm.body.querySelector("#pwA").value, b = again ? mm.body.querySelector("#pwB").value : a, er = mm.body.querySelector("#pwErr");
        const bad = !a ? "Type " + (/^Sync/.test(name) ? "the " : "a ") + name.toLowerCase() + "." : (again && pwWeak(a)) || (a !== b ? "The two don’t match." : "");
        if (bad) { pwError(er, bad); return false; }
        if (!check) { val = a; return; }
        busy = btn.disabled = true; er.hidden = true;
        const lab = btn.querySelector("span"), was = lab.textContent; lab.textContent = "Opening…";
        return check(a).then(msg => {
          busy = btn.disabled = false; lab.textContent = was;
          if (mm.closed) return false;
          if (msg) { mm.body.querySelector("#pwA").value = ""; pwError(er, msg); return false; }
          val = a;
        });
      } }] });
    pwEyes(m.body);
  });
}
function privateLinksNow(){ return privOpen ? db.links.filter(isPrivLink) : loadPriv(); }

// ---- import ----
function parseBookmarkHtml(text){
  const doc = new DOMParser().parseFromString(text, "text/html");
  const folders = [], links = [];
  function walkDl(dl, parent){
    for (const el of dl.children) {
      if (el.tagName !== "DT") { if (el.tagName === "DL") walkDl(el, parent); continue; }
      const h3 = [...el.children].find(c => c.tagName === "H3");
      if (h3) {
        const f = { id: uid(), name: h3.textContent.trim() || "Folder", parent };
        folders.push(f);
        const sub = [...el.children].find(c => c.tagName === "DL") || (el.nextElementSibling && el.nextElementSibling.tagName === "DL" ? el.nextElementSibling : null);
        if (sub) walkDl(sub, f.id);
        continue;
      }
      const a = [...el.children].find(c => c.tagName === "A");
      if (a && a.getAttribute("href")) {
        const tags = (a.getAttribute("tags") || "").split(",").map(s => s.trim()).filter(Boolean);
        const added = +a.getAttribute("add_date");
        links.push({ url: a.getAttribute("href"), title: a.textContent.trim(), folder: parent, tags, added: added ? added * 1000 : now() });
      }
    }
  }
  const root = doc.querySelector("dl");
  if (root) walkDl(root, null);
  return { folders, links };
}
// Firefox's own bookmarks backup (.json): a tree of places, with folders inside folders.
function parseFirefox(root){
  const folders = [], links = [];
  const NAMES = { bookmarksMenuFolder: "Bookmarks menu", toolbarFolder: "Bookmarks toolbar", unfiledBookmarksFolder: "Other bookmarks", mobileFolder: "Mobile bookmarks" };
  (function walk(n, parent, depth){
    if (!n || typeof n !== "object" || depth > 40) return;
    if (n.type === "text/x-moz-place") {
      if (/^https?:/i.test(n.uri || "")) links.push({ url: n.uri, title: n.title || "", folder: parent, tags: typeof n.tags === "string" ? n.tags.split(",") : [], added: n.dateAdded ? Math.floor(n.dateAdded / 1000) : now() });
      return;
    }
    if (!Array.isArray(n.children) || n.root === "tagsFolder") return;
    let id = parent;
    if (n.root !== "placesRoot") { id = uid(); folders.push({ id, name: NAMES[n.root] || n.title || "Folder", parent }); }
    n.children.forEach(c => walk(c, id, depth + 1));
  })(root, null, 0);
  // folders with nothing in them (Firefox always writes its four top ones) are left out
  const used = new Set(), byFolder = new Map(folders.map(f => [f.id, f]));
  links.forEach(l => { let f = byFolder.get(l.folder); while (f && !used.has(f.id)) { used.add(f.id); f = byFolder.get(f.parent); } });
  return { folders: folders.filter(f => used.has(f.id)), links };
}
function parseAnyImport(text, name){
  const t = text.trim();
  if (t[0] === "{" || t[0] === "[") {
    const j = JSON.parse(t);
    if (Array.isArray(j)) return { folders: [], links: j.map(x => typeof x === "string" ? { url: x } : { url: x.url || x.href || x.link, title: x.title || x.name, tags: x.tags, note: x.note, added: x.added || x.created || x.date }) };
    if (j.root === "placesRoot" || String(j.type || "").startsWith("text/x-moz-place")) return parseFirefox(j);
    if (Array.isArray(j.links)) return { folders: Array.isArray(j.folders) ? j.folders : [], links: j.links, notes: Array.isArray(j.notes) ? j.notes : null, pnotes: Array.isArray(j.pnotes) ? j.pnotes : [], fd: j.fd, settings: j.settings, priv: Array.isArray(j.priv) ? j.priv : [], own: j.app === "KlickDock" || j.app === "KlickDepot", vault: j.vault || null, shield: j.shield || null, byHand: j.byHand };
    if (Array.isArray(j.bookmarks)) return { folders: [], links: j.bookmarks.map(x => ({ url: x.url || x.href, title: x.title || x.name })) };
    throw new Error("unknown json");
  }
  if (/<a\s/i.test(t)) return parseBookmarkHtml(t);
  const urls = t.split(/\s+/).map(cleanUrl).filter(Boolean);
  if (urls.length) return { folders: [], links: urls.map(u => ({ url: u })) };
  throw new Error("nothing found");
}
// ---- putting a file into the library ----
// Two ways, the same for every part of a backup. Adding never changes what is here, it brings in what is missing.
// Replacing makes the ticked parts the same as the backup.

// Finds the copy already here. A link from your own backup is known by its id, so one that has had its name, folder or address
// changed since is still the same link. Anything else goes by the address.
function linkFinder(own){
  const ids = new Map(db.links.map(l => [l.id, l])), urls = new Map();
  // the same answer whether the Private folder is open or locked
  if (own && !privOpen) loadPriv().forEach(l => { if (!ids.has(l.id)) ids.set(l.id, l); });
  db.links.forEach(l => { const k = normKey(l.url); if (!isPrivLink(l) && !urls.has(k)) urls.set(k, l); });
  return l => (own && l.id && ids.get(safeId(l.id))) || urls.get(normKey(l.url || "")) || null;
}
// Pictures, icons and details a saved link has none of come from the backup's copy. What it has stays, and a picture taken off on purpose stays off.
function fillGaps(l, from){
  let n = 0;
  (l.noimg ? ["ico", "icon", "title", "desc", "note"] : ["pic", "img", "ico", "icon", "title", "desc", "note"]).forEach(k => { if (!l[k] && from[k] && !(k === "note" && ntOf(l).length)) { l[k] = from[k]; n++; } });
  if (!l.tags.length && from.tags.length) { l.tags = from.tags.slice(); n++; }
  if (!l.cv && from.cv) l.cv = from.cv;
  if (l.hue == null && from.hue != null) l.hue = from.hue;
  return n > 0;
}
// data.priv is only looked at when the Private folder has been opened for it (withPriv).
function mergeImport(data, replace, withPriv){
  // the file is read and its folder loops opened before anything here is touched, so a broken file can't leave an empty library
  data = { ...data, folders: (Array.isArray(data.folders) ? data.folders : []).filter(f => f && f.id && f.name) };
  const own = !!data.own, clean = fixData({ folders: data.folders, links: data.links });
  const up = new Map(clean.folders.map(f => [f.id, f.parent]));
  // the file's folder ids are cleaned the same way as the links' so they still match
  data.folders = data.folders.map(f => { const id = safeId(f.id); return { ...f, id, parent: up.get(id) || null }; });
  const priv = withPriv ? fixData({ folders: [{ id: PRIV, name: "Private" }], links: (data.priv || []).map(l => l && { ...l, folder: PRIV, xf: [] }) }).links : [];
  const before = libSnap();
  const order = db.folders.map(f => f.id), linkOrder = db.links.map(l => l.id), byHand = !!db.settings.folderMine;
  const hidden = new Set(privOpen ? [] : loadPriv().map(l => l.id));
  const find = linkFinder(own), was = db.links.filter(l => !isPrivLink(l)), libToo = !data.noLib;
  if (replace && withPriv) db.links = was.slice();
  const wasPriv = db.links.filter(isPrivLink);
  if (replace && libToo) { db.links = wasPriv; db.folders = db.folders.filter(f => f.id === PRIV); }
  // folders come with the order they were put in by hand
  const fileHand = data.byHand !== undefined ? !!data.byHand : data.settings ? !!data.settings.folderMine : undefined;
  if (replace && libToo && fileHand !== undefined) db.settings.folderMine = fileHand;
  if (!replace && own && libToo && fileHand && !byHand) { db.folders = folderTree().map(x => x.f); db.settings.folderMine = true; }
  const fmap = new Map(), srcFolders = data.folders, srcById = new Map(srcFolders.map(f => [f.id, f]));
  const hadFolders = new Set(db.folders.map(f => f.id));
  function mapFolder(id){
    if (!id) return null; id = String(id);
    if (fmap.has(id)) return fmap.get(id);
    const f = srcById.get(id); if (!f) return null;
    // your own folder is known by its id too, so one renamed or moved since isn't made again
    let ex = own && id !== PRIV ? folderById(id) : null;
    if (!ex) {
      const parent = mapFolder(f.parent);
      ex = db.folders.find(x => x.id !== PRIV && (x.parent || null) === (parent || null) && x.name.toLowerCase() === String(f.name).toLowerCase());
      if (!ex) { ex = { id: own && id !== PRIV ? id : uid(), name: String(f.name).slice(0, 80), parent }; db.folders.push(ex); }
    }
    fmap.set(id, ex.id); return ex.id;
  }
  let added = 0, skipped = 0, filled = 0, privN = 0;
  // links from your own backup stay the same links, so sync doesn't see them as removed and added again
  const taken = new Set(db.links.map(l => l.id).concat([...hidden]));
  const fresh = [], late = [], seen = new Set(), now0 = new Map();   // now0: the file's link ids, and which link each one is here
  clean.links.forEach(l => {
    const oid = l.id;
    if (replace) {
      if (taken.has(l.id)) {
        // it has been moved to the Private folder since. It stays there, unless that is being put back as well
        if (!withPriv && (hidden.has(l.id) || wasPriv.some(x => x.id === l.id))) { skipped++; return; }
        l.id = uid(); now0.set(oid, l.id);
      }
      taken.add(l.id); fresh.push(l); return;
    }
    const ex = find(l), k = normKey(l.url);
    if (ex) {
      skipped++; if (!isPrivLink(ex)) now0.set(oid, ex.id);
      // a private link says nothing here, so what is in that folder is never given away
      if (!own || isPrivLink(ex)) return;
      if (fillGaps(ex, l)) filled++;
      if (!ex.folder && l.folder && ex.id !== l.id) late.push([ex, l]);
      return;
    }
    if (seen.has(k)) { skipped++; return; }
    seen.add(k);
    if (!own || taken.has(l.id)) l.id = uid();
    now0.set(oid, l.id);
    taken.add(l.id); fresh.push(l);
  });
  // folders are made in the order the file lists them, not the order the links happen to use them. Empty ones only come from your own backup
  const want = new Set(), full = new Set(), mark = (set, id) => { let f = srcById.get(String(id)); while (f && !set.has(f.id)) { set.add(f.id); f = srcById.get(f.parent); } };
  fresh.concat(late.map(x => x[1])).forEach(l => fids(l).forEach(i => mark(want, i)));
  (data.allLinks || clean.links).forEach(l => fids(l).forEach(i => mark(full, safeId(i))));
  srcFolders.forEach(f => { if (f.id !== PRIV && (want.has(f.id) || (own && libToo && (replace || !full.has(f.id))))) mapFolder(f.id); });
  const newFolders = db.folders.filter(f => !hadFolders.has(f.id)).length;
  // parents had to be made before their subfolders, so the new ones are now put back in the file's order
  const rank = new Map();
  srcFolders.forEach((f, i) => { const id = fmap.get(f.id); if (id && !hadFolders.has(id) && !rank.has(id)) rank.set(id, i); });
  const slots = [], made = [];
  db.folders.forEach((f, i) => { if (rank.has(f.id)) { slots.push(i); made.push(f); } });
  made.sort((a, b) => rank.get(a.id) - rank.get(b.id)).forEach((f, k) => { db.folders[slots[k]] = f; });
  late.forEach(([ex, l]) => setFolders(ex, fids(l).map(mapFolder)));
  fresh.forEach(l => { setFolders(l, fids(l).map(mapFolder)); db.links.push(l); added++; });
  if (withPriv) {
    const ids = new Map(db.links.map(l => [l.id, l])), urls = new Map();
    db.links.forEach(l => { if (isPrivLink(l)) urls.set(normKey(l.url), l); });
    priv.forEach(l => {
      const same = ids.get(l.id), k = normKey(l.url), ex = replace ? null : same || urls.get(k);
      if (ex) { now0.set(l.id, ex.id); if (isPrivLink(ex)) fillGaps(ex, l); return; }
      if (same) { const o = l.id; l.id = uid(); now0.set(o, l.id); }
      setFolders(l, [PRIV]); ids.set(l.id, l); urls.set(k, l); db.links.push(l); privN++;
    });
  }
  // what a backup takes the place of goes to Trash, and what it brought back leaves it
  const here = new Set(db.links.map(l => l.id));
  db.trash = (db.trash || []).filter(x => !here.has(x.l.id));
  if (replace && libToo) {
    const at = new Set(fresh.map(l => normKey(l.url)));
    trashLinks(was.filter(l => !here.has(l.id) && (!at.has(normKey(l.url)) || l.pic)));
  }
  const nt = ntImport(data, replace, withPriv, now0); ntSweep();
  persist(); render();
  const back = undoer(before);
  // a Replace can list the same things in another order, so Undo puts yours back as well
  const sortBack = (list, ids) => { const at = new Map(ids.map((id, i) => [id, i])), place = x => at.has(x.id) ? at.get(x.id) : ids.length; list.sort((a, b) => place(a) - place(b)); };
  const undo = () => {
    if (back() === false) return false;
    db.settings.folderMine = byHand;
    if (replace) { sortBack(db.folders, order); sortBack(db.links, linkOrder); }
  };
  return { added, skipped, filled, privN, notes: nt.pub, privNotes: nt.priv, folders: newFolders, undo };
}
// Settings from a backup, with everything that belongs to this one device left as it is (full screen, how it is unlocked, whether the tour was seen).
function takeSettings(from){
  const out = { ...DEFAULTS, ...from };
  SY_LOCAL.concat("tryFull", "folderMine").forEach(k => { if (db.settings[k] === undefined) delete out[k]; else out[k] = db.settings[k]; });
  putSettings(out);
}
// Swaps the settings for others inside the same object, as open windows hold on to it and would go on changing the old one.
function putSettings(o){ const s = db.settings; Object.keys(s).forEach(k => { if (!(k in o)) delete s[k]; }); Object.assign(s, o); }
function importDialog(){
  const m = modal({ title: "Import or restore a file", body:
    '<p class="muted" style="margin:6px 0 8px">Bring in a KlickDock backup, or links from another browser.</p>' +
    '<div class="menu-list"><button class="mi tall" id="impFile" type="button">' + IC.upload + '<span class="mt"><b>Choose a file</b><i>A backup, bookmarks (.html), a JSON list or a text file with one link per line.</i></span></button></div>' +
    '<input type="file" id="impIn" accept=".kdz,.json,.html,.htm,.txt,application/octet-stream,application/json,text/html,text/plain" hidden>' +
    '<div class="fld"><label for="impPaste">Or paste links</label><textarea class="field" id="impPaste" placeholder="One link per line" spellcheck="false"></textarea></div>',
    actions: [{ label: "Cancel" }, { label: "Add links", cls: "pri", fn: () => {
      const t = m.body.querySelector("#impPaste").value;
      if (!t.trim()) toast("Paste a link first"); else runImport(t, "pasted", m);
      return false;
    } }] });
  const inp = m.body.querySelector("#impIn");
  m.body.querySelector("#impFile").onclick = () => inp.click();
  inp.onchange = async () => {
    const f = inp.files && inp.files[0]; if (!f) return;
    let text = ""; try { text = await f.text(); } catch (e) { toast("Couldn’t read that file"); return; }
    runImport(text, f.name, m);
  };
}
// The links to choose from, shown in the file's own folders. A folder's box ticks everything inside it, and tapping its name opens or closes it.
function pickLinks(links, folders, own){
  return new Promise(res => {
    const find = linkFinder(own);
    const byId = new Map((Array.isArray(folders) ? folders : []).filter(f => f && f.id && f.name && String(f.id) !== PRIV).map(f => [String(f.id), f]));
    const node = () => ({ subs: [], links: [] }), root = node(), nodes = new Map([...byId.keys()].map(id => [id, node()]));
    // a broken file can have folders inside each other, those go to the top level
    const parentOf = id => { const p = String(byId.get(id).parent || ""), seen = new Set([id]); for (let q = p; byId.has(q); q = String(byId.get(q).parent || "")) { if (seen.has(q)) return ""; seen.add(q); } return byId.has(p) ? p : ""; };
    byId.forEach((f, id) => (nodes.get(parentOf(id)) || root).subs.push(id));
    let dups = 0;
    links.forEach((l, i) => {
      const home = fids(l).map(String).find(x => byId.has(x)), dup = !!find(l);
      if (dup) dups++;
      (home ? nodes.get(home) : root).links.push({ l, i, dup });
    });
    const count = n => n.links.length + n.subs.reduce((t, id) => t + count(nodes.get(id)), 0);
    const fresh = n => n.links.some(x => !x.dup) || n.subs.some(id => fresh(nodes.get(id)));
    const pad = d => ' style="padding-left:' + (12 + Math.min(d, 6) * 20) + 'px"';
    // the ones already saved go to the bottom, out of the way of the ones to choose from
    const draw = (n, d) => n.subs.filter(id => count(nodes.get(id))).map(id =>
      '<div class="ip-f"><div class="ip-head"' + pad(d) + '><input type="checkbox" class="ip-all" aria-label="Tick folder"><button type="button" class="ip-tw" aria-expanded="false"><span class="imp-t"><b>' + esc(byId.get(id).name) + '</b><i>' + plural(count(nodes.get(id)), "link") + (fresh(nodes.get(id)) ? "" : " (already saved)") + '</i></span><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9 5l7 7-7 7"/></svg></button></div><div class="ip-kids" hidden>' + draw(nodes.get(id), d + 1) + '</div></div>').join("") +
      n.links.slice().sort((a, b) => a.dup - b.dup).map(({ l, i, dup }) =>
      '<label class="imp-row' + (dup ? ' dup' : '') + '"' + pad(d) + '><input type="checkbox" data-i="' + i + '"' + (dup ? ' disabled' : ' checked') + '><span class="imp-t"><b>' + esc(l.title || domain(l.url)) + '</b><i>' + esc(domain(l.url)) + (dup ? ' (already saved)' : '') + '</i></span></label>').join("");
    const h = '<div class="imp-top"><span class="muted" id="impCount"></span><button class="btn" id="impAll" type="button">None</button></div><div class="imp-list">' + draw(root, 0) + '</div>';
    let chosen = null;
    const m = modal({ title: "Choose links to import", wide: true, body: h, cancelValue: null, onClose: () => res(chosen),
      actions: [{ label: "Cancel", value: null }, { id: "impAdd", label: "Add", cls: "pri", fn: () => { chosen = boxes().filter(c => c.checked).sort((a, b) => a.dataset.i - b.dataset.i).map(c => links[+c.dataset.i]); if (!chosen.length) { chosen = null; toast("Nothing ticked"); return false; } } }] });
    const boxes = () => [...m.body.querySelectorAll('input[data-i]:not(:disabled)')];
    const upd = () => {
      const on = boxes().filter(c => c.checked).length;
      m.body.querySelector("#impCount").textContent = dups ? on + " ticked, " + dups + " already saved" : on + " of " + links.length + " ticked";
      m.body.querySelector("#impAll").textContent = on ? "None" : "All"; m.foot.querySelector("#impAdd").disabled = !on;
      m.body.querySelectorAll(".ip-f").forEach(f => {
        const inside = [...f.querySelectorAll('input[data-i]:not(:disabled)')], k = inside.filter(c => c.checked).length, all = f.querySelector(".ip-all");
        all.disabled = !inside.length; all.checked = !!k && k === inside.length; all.indeterminate = k > 0 && k < inside.length;
      });
    };
    const list = m.body.querySelector(".imp-list");
    m.body.addEventListener("change", e => {
      if (e.target.classList.contains("ip-all")) e.target.closest(".ip-f").querySelectorAll('input[data-i]:not(:disabled)').forEach(c => c.checked = e.target.checked);
      upd();
    });
    list.addEventListener("click", e => {
      const t = e.target.closest(".ip-tw"); if (!t) return;
      const kids = t.closest(".ip-f").querySelector(".ip-kids");
      kids.hidden = !kids.hidden; t.setAttribute("aria-expanded", String(!kids.hidden));
      list.dispatchEvent(new Event("scroll"));   // the scroll handle is worked out again for the new length
    });
    kdsGrip(list);
    m.body.querySelector("#impAll").onclick = () => { const on = boxes().some(c => c.checked); boxes().forEach(c => c.checked = !on); upd(); };
    upd();
  });
}
// What to take from a KlickDock backup, and whether it is added to what is here or takes its place.
// bare is a device with nothing on it yet, where there is only one way to do it.
function restoreChoice(data, bare){
  return new Promise(res => {
    const rows = [], row = (k, t, sub, add, rep) => rows.push({ k, t, sub, add, rep });
    if (data.links.length || (data.folders || []).length) row("links", "Links and folders", plural(data.links.length, "link") + ", " + plural((data.folders || []).filter(f => f && f.id !== PRIV).length, "folder"), "", "");
    if ((data.notes || []).length) row("notes", "Notes", plural(data.notes.length, "note"), "", plural(data.notes.length, "note") + ". Your others go to Trash");
    if (data.settings) row("settings", "Settings", "Colours, layout and your other choices", null, "");
    if (data.shield && (NATIVE || window.__DEMO)) row("shield", "Shield", "Your rules, filter lists and protection switches", "Adds rules and lists, your switches stay", "");
    if ((data.priv || []).length || (data.pnotes || []).length) { const has = ntPrivSay((data.priv || []).length, (data.pnotes || []).length); row("priv", "Private folder", has, "", has + ". Others are removed"); }
    if (data.vault) row("vault", "Passwords", "The passwords in this backup", "Adds the ones you don’t have", "Any not in the backup are removed");
    const both = !bare && rows.some(r => r.add !== null), inc = Object.fromEntries(rows.map(r => [r.k, true]));
    let rep = !both, out = null;
    const m = modal({ title: "Restore this backup", body: (both ? '<div class="seg full txt" id="rsSeg"><button type="button" data-r="0">Add what’s missing</button><button type="button" data-r="1">Replace mine</button></div>' : "") +
      '<p class="muted" id="rsNote" style="margin:10px 0"></p><div class="imp-list bk-what" id="rsWhat"></div>', cancelValue: null, onClose: () => res(out),
      actions: [{ label: "Cancel", value: null }, { id: "rsGo", label: "Restore", cls: "pri", fn: () => { out = { inc: live(), replace: rep }; } }] });
    const can = r => rep || r.add !== null, live = () => Object.fromEntries(rows.map(r => [r.k, can(r) && inc[r.k]]));
    const upd = () => { m.foot.querySelector("#rsGo").disabled = !Object.values(live()).some(Boolean); };
    const draw = () => {
      m.body.querySelector("#rsNote").textContent = !both ? "Tick what to restore." : rep
        ? "What you tick becomes the same as the backup. Your links that aren’t in it go to Trash."
        : "Nothing you have is changed or saved twice. Pictures and details your links have lost are filled in.";
      m.body.querySelector("#rsWhat").innerHTML = rows.map(r => '<label class="imp-row' + (can(r) ? "" : " dup") + '"><input type="checkbox" data-k="' + r.k + '"' + (can(r) ? inc[r.k] ? " checked" : "" : " disabled") + '><span class="imp-t"><b>' + r.t + '</b><i>' +
        (!can(r) ? "Yours stay. Choose Replace mine to use the backup’s" : (both && (rep ? r.rep : r.add)) || r.sub) + '</i></span></label>').join("");
      m.body.querySelectorAll("#rsSeg button").forEach(b => b.classList.toggle("on", (b.dataset.r === "1") === rep));
      upd();
    };
    m.body.addEventListener("click", e => { const b = e.target.closest("[data-r]"); if (b) { rep = b.dataset.r === "1"; draw(); } });
    m.body.addEventListener("change", e => { const c = e.target.closest("[data-k]"); if (c) { inc[c.dataset.k] = c.checked; upd(); } });
    draw();
  });
}
// Restored settings take effect at once.
// the lock timing as the app takes it, a custom one carries its minutes
function lockSpec(){ const s = db.settings, p = s.lockWhen || "away"; return p === "custom" ? "custom:" + (s.lockCustom || 10) : p; }
function applySettings(){ applyTheme(); pushEngine(); nat("setLock", lockSpec()); nat("setPhoneUnlock", !db.settings.vaultPhoneOff); if (!db.settings.privPins) nat("setStartPriv", ""); vaultOpts(); render(); setsShow(); setTimeout(privHidden); }
// Hidden from another device while it is open here. Only once whoever brought the settings in has saved the private links.
function privHidden(){ if (privOpen && db.settings.showPriv === false) lockNow(); }
function shieldNow(){ try { return JSON.parse(nat("shieldExport") || "null") || undefined; } catch (e) { return undefined; } }
function restoreShield(sh, replace){ if (!NATIVE || !sh || typeof sh !== "object") return false; nat("shieldImport", JSON.stringify(sh), !!replace); return true; }
async function runImport(text, name, m){
  let data;
  try {
    const t0 = text.trim();
    if (t0[0] === "{") {
      let env = null; try { env = JSON.parse(t0); } catch (e) {}
      if (env && env.enc) {
        let plain = null;
        const pw = await askPass("Open this backup", "Type the passphrase this backup was made with.", false, "", async p => {
          try { plain = await decryptText(env, p); return ""; } catch (e) { return "That passphrase didn’t open it. Try again."; }
        });
        if (!pw) return;
        text = plain;
      }
    }
    data = parseAnyImport(text, name);
  } catch (e) { toast("No links found in that file"); return; }
  if (!data.links.length && !(data.own && (data.vault || data.shield || data.settings || (data.priv || []).length || (data.pnotes || []).length || (data.notes || []).length || (data.folders || []).length))) { toast("No links found in that file"); return; }
  const hasLib0 = db.links.some(l => !isPrivLink(l)) || db.folders.some(f => f.id !== PRIV) || db.notes.length > 0, env0 = vaultEnvRead();
  let replace = false, inc = { links: true };
  if (data.own) {
    const c = await restoreChoice(data, !hasLib0 && !KD.privateCount() && !KD.privateNotes() && (!env0 || env0.empty));
    if (!c) return;
    inc = c.inc; replace = c.replace;
  }
  const lib = !!inc.links;
  let links = lib ? data.links : [];
  if (lib && !replace && links.length) {
    if (m && !m.closed) m.close();
    // your own links that are here already aren't in the list to tick, but still get back what they have lost
    const find = linkFinder(data.own), dups = data.own ? links.filter(l => find(l)) : [];
    if (dups.length < links.length) {
      const pick = await pickLinks(links, data.folders, data.own);
      if (!pick) return;
      links = pick.concat(dups);
    }
  }
  // everything that has to be asked comes first, so nothing is left half done
  const said = [], wantPriv = !!(inc.priv && (data.priv.length || (data.pnotes || []).length));
  let withPriv = false, vault = null;
  if (wantPriv) {
    const r = await ask("unlock", [], () => ({ ok: true }), 300000);
    withPriv = !!(r && r.ok);
  }
  if (inc.vault && data.vault) vault = await vaultPlan(data.vault, replace);
  if (m && !m.closed) m.close();
  const setts = inc.settings && data.settings ? data.settings : null, oldSettings = setts ? JSON.stringify(db.settings) : "";
  const oldShield = inc.shield && data.shield ? shieldNow() : null;
  const shut = withPriv && !privOpen;
  if (withPriv) {
    unlockPriv(true);
    if (privBad && window.syForgetPriv) syForgetPriv();
    privBad = false;   // restoring from a backup replaces whatever this phone couldn't read
  }
  // the library is only touched when it was asked for, so restoring other parts can never empty it
  const res = lib || withPriv || inc.notes ? mergeImport({ ...data, notes: inc.notes ? data.notes : null, links, allLinks: data.links, folders: lib ? data.folders : [], noLib: !lib }, replace, withPriv) : null;
  if (setts) { takeSettings(setts); persist(); applySettings(); }
  let privLost = false;
  if (withPriv) {
    flush();
    privLost = loadPriv().length < db.links.filter(isPrivLink).length;
    if (shut) lockPriv();
  }
  if (inc.shield && data.shield) restoreShield(data.shield, replace);
  const v = vault ? await vaultApply(vault) : null;
  if (res && lib) {
    said.push(plural(res.added, "link") + (replace ? " restored" : " added"));
    if (res.filled) said.push(plural(res.filled, "link") + " got details back");
    if (res.skipped && !replace) said.push(res.skipped + " already saved");
  }
  if (res && inc.notes) said.push(plural(res.notes, "note") + (replace ? " restored" : " added"));
  if (wantPriv) said.push(!withPriv ? "private links not unlocked, so left out" : privLost ? "this device couldn’t save the private links, so keep your backup file" : ntPrivSay(res.privN, res.privNotes) + (replace ? " restored" : " added"));
  if (v) said.push(v.said);
  if (setts) said.push("settings restored");
  if (inc.shield && data.shield) said.push("Shield restored");
  const summary = said.join(", ") || "Nothing new to restore";
  toast(summary[0].toUpperCase() + summary.slice(1), { ms: 9000, ...(res || setts || oldShield || (v && v.undo) ? { action: "Undo", fn: async () => {
    if (oldSettings) putSettings(JSON.parse(oldSettings));
    if (res) res.undo();
    if (oldSettings) applySettings();
    persist(); render();
    if (oldShield) restoreShield(oldShield, true);
    if (v && v.undo) await v.undo();
  } } : {}) });
  // fetch titles and icons for the new ones, a few at a time. They are saved and shown in batches, so a big import doesn't keep redrawing the list
  if (NATIVE) { const todo = db.links.filter(l => !l.title || !l.icon); (async () => { let i = 0, n = 0; const show = () => { persist(); render(); }; await Promise.all([0, 1, 2].map(async () => { while (i < todo.length) { await enrich(todo[i++], false, false, true); if (++n % 12 === 0) show(); } })); show(); })(); }
}
function backupChoice(send){
  let enc = true;
  const inc = { links: true, notes: true, settings: true, shield: true, priv: true, vault: true };
  const hasShield = () => NATIVE || !!window.__DEMO;
  const hasPriv = () => KD.privateCount() + KD.privateNotes() > 0, pubN = () => db.notes.filter(n => !n.priv), hasVault = () => vaultExists();
  const m = modal({ title: send ? "Send a backup to the cloud" : "Save a backup", body:
    '<p class="muted" style="margin:6px 0 10px">' + (send ? "Android’s share list opens next, so you can pick Google Drive, Dropbox, OneDrive or any other app you have." : "Choose where to keep the file on this device.") + '</p>' +
    '<div class="seg full txt" id="cbSeg"><button class="on" data-e="1">Encrypted</button><button data-e="0">Normal</button></div>' +
    '<p class="muted" id="cbNote" style="margin:10px 0"></p>' +
    '<div class="imp-list bk-what" id="cbWhat"></div>' +
    '<div id="cbPass" class="bk-pass"><div class="fld"><label for="pwA">Passphrase</label>' + pwField("pwA") + '</div>' +
    '<div class="fld"><label for="pwB">Type it again</label>' + pwField("pwB") + '</div></div>' +
    '<span class="err" id="pwErr" hidden></span>',
    actions: [{ label: "Cancel" }, { label: send ? "Send" : "Save backup", cls: "pri", fn: async mm => {
      const er = mm.body.querySelector("#pwErr"); er.hidden = true;
      let out, left = 0, fname = "KlickDock-backup-" + stamp() + ".kdz";
      const want = { links: inc.links, notes: inc.notes && pubN().length > 0, settings: inc.settings, shield: inc.shield && hasShield(), priv: enc && inc.priv && hasPriv(), vault: enc && inc.vault && hasVault() };
      if (!want.links && !want.notes && !want.settings && !want.shield && !want.priv && !want.vault) { er.textContent = "Tick at least one thing to include."; er.hidden = false; return false; }
      if (enc) {
        if (!(window.crypto && crypto.subtle)) { er.textContent = "This device can’t encrypt a backup here."; er.hidden = false; return false; }
        const a = mm.body.querySelector("#pwA").value, b = mm.body.querySelector("#pwB").value;
        const bad = !a ? "Type a passphrase." : pwWeak(a) || (a !== b ? "The two don’t match." : "");
        if (bad) { pwError(er, bad); return false; }
        if (want.priv && !privOpen) {
          const r = await ask("unlock", [], () => ({ ok: true }), 300000);
          if (!r || !r.ok) return false;
        }
        const pn = want.priv ? (privOpen ? db.notes.filter(isPrivNote) : loadPrivNotes()) : undefined, pk = await flPack((want.notes ? pubN() : []).concat(pn || [])); left = pk.left;
        const text = JSON.stringify({ app: "KlickDock", v: 2, saved: now(), folders: want.links ? db.folders.filter(f => f.id !== PRIV) : [], links: want.links ? db.links.filter(l => !isPrivLink(l)) : [], priv: want.priv ? privateLinksNow() : [], notes: want.notes ? pubN() : undefined, pnotes: pn, fd: pk.fd, vault: want.vault ? (await vaultBackupEnv() || undefined) : undefined, byHand: want.links ? !!db.settings.folderMine : undefined, settings: want.settings ? db.settings : undefined, shield: want.shield ? shieldNow() : undefined });
        try { out = await encryptText(text, a); } catch (e) { er.textContent = "Couldn’t encrypt the backup."; er.hidden = false; return false; }
      } else { const pk = await flPack(want.notes ? pubN() : []); left = pk.left; out = JSON.stringify({ app: "KlickDock", v: 1, saved: now(), byHand: want.links ? !!db.settings.folderMine : undefined, folders: want.links ? db.folders.filter(f => f.id !== PRIV) : [], links: want.links ? db.links.filter(l => !isPrivLink(l)) : [], notes: want.notes ? pubN() : undefined, settings: want.settings ? db.settings : undefined, shield: want.shield ? shieldNow() : undefined, fd: pk.fd }, null, 1); }
      const name = send ? await shareTextFile(fname, "application/octet-stream", out) : await saveTextFile(fname, "application/octet-stream", out);
      if (!name) return false;
      db.settings.lastBackup = now(); persist(); if (left) toast((send ? "" : "Backup saved. ") + plural(left, "file") + " didn’t fit in it", { ms: 9000 }); else if (!send) toast(enc ? "Encrypted backup saved" : "Backup saved");
    } }] });
  const note = () => {
    m.body.querySelector("#cbNote").textContent = enc
      ? "Locked with a passphrase you choose, so it is safe to keep in the cloud. Tick what goes in."
      : "Not locked, so anyone with the file can read it. The private folder and passwords can only go in an encrypted backup.";
    m.body.querySelector("#cbPass").hidden = !enc;
    const row = (k, t, sub) => '<label class="imp-row"><input type="checkbox" data-k="' + k + '"' + (inc[k] ? " checked" : "") + '><span class="imp-t"><b>' + t + '</b><i>' + sub + '</i></span></label>';
    m.body.querySelector("#cbWhat").innerHTML = row("links", "Links and folders", plural(db.links.filter(l => !isPrivLink(l)).length, "link") + ", tags, pins, pictures") + (pubN().length ? row("notes", "Notes", plural(pubN().length, "note") + ", with pictures, recordings and files" + (flTotal(pubN()) > FL_PACK ? ". Only 30 MB of files fit, the biggest are left out" : "")) : "") + row("settings", "Settings", "Colours, layout and your other choices") +
      (hasShield() ? row("shield", "Shield", "Your rules, filter lists and protection switches") : "") +
      (!enc && hasPriv() ? '<label class="imp-row dup"><input type="checkbox" disabled><span class="imp-t"><b>Private folder</b><i>Not included. Choose Encrypted to back it up</i></span></label>' : "") +
      (enc && hasPriv() ? row("priv", "Private folder", ntPrivSay(KD.privateCount(), KD.privateNotes())) : "") + (enc && hasVault() ? row("vault", "Passwords", "Your vault, still locked by its KlickDock password") : "");
    m.body.querySelectorAll("#cbSeg button").forEach(x => x.classList.toggle("on", (x.dataset.e === "1") === enc));
  };
  m.body.querySelector("#cbSeg").addEventListener("click", e => { const x = e.target.closest("[data-e]"); if (!x) return; enc = x.dataset.e === "1"; m.body.querySelector("#pwErr").hidden = true; note(); });
  pwEyes(m.body);
  m.body.querySelector("#cbWhat").addEventListener("change", e => { const c = e.target.closest("[data-k]"); if (c) inc[c.dataset.k] = c.checked; });
  note();
}
function backupDialog(){
  const sum = () => { const last = db.settings.lastBackup; return [plural(db.links.length, "link"), db.notes.length && plural(db.notes.length, "note")].filter(Boolean).join(", ") + ' and ' + plural(db.folders.length, "folder") + '. ' + (last ? "Last backup " + ago(last) + "." : "You haven’t made a backup yet."); };
  const kept = keptRaw(), keptN = countOf(kept);
  const cell = (k, icon, title, sub) => '<button class="bk-r" data-b="' + k + '"><span class="bk-ic">' + icon + '</span><span class="bk-t"><b>' + title + '</b><i>' + sub + '</i></span></button>';
  const box = (cells, cls) => cells ? '<div class="bk-box' + (cls || "") + '">' + cells + '</div>' : "";
  const m = modal({ title: "Backup and restore", body:
    '<p class="muted" style="margin:6px 0 0" id="bkSum">' + sum() + '</p>' +
    box(keptN ? cell("kept", IC.upload, "Restore safety copy (" + plural(keptN, "link") + ")", "Set aside when your library came up empty. Links you have added since are kept.") +
      cell("keptdel", IC.trash, "Delete safety copy", "Removes only the set aside copy. Your library is not touched.") : "") +
    box(SHOW_NAT ? cell("sync", IC.refresh, "Google Drive sync", sySub("Keeps your devices the same")) : "") +
    box(cell("save", IC.download, "Save a backup", "A file on this device") +
      ((NATIVE || window.__DEMO) ? cell("cloud", IC.upload, "Send to the cloud", "Drive and other apps") : "") +
      cell("html", IC.download, "Export bookmarks", "For Chrome, Firefox or Edge") +
      cell("restore", IC.upload, "Import or restore", "Backup, bookmarks, links"), " bk-grid"),
    actions: [{ label: "Close" }] });
  m.again = () => { m.body.querySelector("#bkSum").textContent = sum(); syRow(m.body, "Keeps your devices the same"); };   // what was done on top of it shows when it comes back
  m.body.addEventListener("click", async e => {
    const b = e.target.closest("[data-b]"); if (!b) return;
    if (b.dataset.b === "kept") { if (restoreCopy(kept)) m.close(); }
    else if (b.dataset.b === "keptdel") { if (await confirmBox("Delete safety copy?", "The set aside copy with " + plural(keptN, "link") + " will be gone for good.", "Delete", true)) { keptWrite(""); m.close(); backupDialog(); } }
    else if (b.dataset.b === "sync") syncDialog(b);
    else if (b.dataset.b === "save") backupChoice(false);
    else if (b.dataset.b === "cloud") backupChoice(true);
    else if (b.dataset.b === "html") { const n = await saveTextFile("KlickDock-bookmarks-" + stamp() + ".html", "text/html", exportHtml()); if (n) { toast("Bookmarks exported"); m.close(); } }
    else importDialog();
  });
}

// ---- link checker ----
async function webCheck(url){
  const t0 = performance.now(), ctl = new AbortController(), timer = setTimeout(() => ctl.abort(), 9000);
  try { await fetch(url, { mode: "no-cors", signal: ctl.signal, cache: "no-store" }); return { code: 200, ms: Math.round(performance.now() - t0) }; }
  catch (e) { return { code: 0, err: "Couldn’t reach it" }; }
  finally { clearTimeout(timer); }
}
// These turn automated checks away or send them to a sign-in page, so only "not there" counts against them.
const WALLED = /(^|\.)(facebook\.com|fb\.com|instagram\.com|x\.com|twitter\.com|linkedin\.com|tiktok\.com)$/i;
// Turns the app's answer into the saved status. A page that answers 401, 403 or 429 is alive, it just won't talk to a robot.
// "Not there" and "no such site" are the only answers that mean dead at once. Anything else (too slow, a server error, a dropped connection)
// is often over by tomorrow, so a saved link is only Dead once it still fails on a later day. Until then e says what was wrong.
function applyCheck(l, r){
  const code = +r.code || 0;
  let walled = false;
  try { walled = WALLED.test(new URL(l.url).hostname); } catch (e) {}
  const alive = !!r.cert || (walled && code > 0 && code !== 404 && code !== 410) || (code >= 200 && code < 400) || code === 401 || code === 403 || code === 429 || code === 405 || code === 999;
  const st = { ok: alive, c: code, t: now(), to: "", e: alive ? (r.cert ? "Certificate problem" : "") : (r.err || (code ? "Answered " + code : "No answer")) };
  if (!alive && l.id && code !== 404 && code !== 410 && r.err !== "No such site") { st.down = (l.st && l.st.down) || st.t; st.ok = st.t - st.down < 20 * 3600000; }
  // the app follows the redirects and says how far they were marked as permanent
  if (alive && !walled && r.moved && /^https?:/i.test(r.moved) && normKey(r.moved) !== normKey(l.url) && !sameDoor(l.url, r.final || r.moved)) {
    let to = r.moved;
    try { const a = new URL(l.url), b = new URL(to); if (a.hash && !b.hash) { b.hash = a.hash; to = b.href; } } catch (e) {}   // the same spot on the page
    st.to = to; st.p = 1;
  }
  l.st = st;
  return st;
}
// what was wrong, in plain words
function ckWhy(l){
  const c = l.st.c, e = l.st.e || "";
  if (e === "No such site") return "The site no longer exists";
  if (c === 404 || c === 410) return "The page was removed";
  if (e === "Certificate problem") return "Its security certificate has a problem";
  const w = c >= 500 ? "The site has a server error" : c ? "The site answered with error " + c : /timed? ?out/i.test(e) ? "It took too long to answer" : "It couldn’t be reached";
  return !l.st.ok && l.st.down ? w + ", since " + ago(l.st.down) : w;
}
// Asks the app about one address. The wait is longer than the app can take, so a slow site isn't called dead while it is still being tried.
const askCheck = url => ask("checkLink", [url], () => webCheck(url), 90000);
const noAnswer = r => !+r.code && !r.cert;
// An ended listing and the like can answer "not found" while still showing everything, so a heading that names the saved link counts.
// Short names are left out, a site's own name is often the heading of its "not found" page.
const plainName = s => String(s || "").toLowerCase().replace(/[^\p{L}\p{M}\p{N}]+/gu, " ").trim();
function stillShows(l, heads){
  if (!Array.isArray(heads)) return false;
  // the site's name on the end of a title, as in "Thing | Shop", is not part of the heading
  const name = plainName(String(l.title || "").replace(/\s+[|–—·-]\s+[^|–—·-]*$/, ""));
  const tight = /[\u3040-\u9fff\uac00-\ud7af]/.test(name);   // writing that needs few letters and no spaces
  if (tight ? name.length < 8 : name.length < 15 || name.split(" ").length < 3) return false;
  return heads.some(h => (" " + plainName(h) + " ").includes(" " + name + " "));
}
// A link that fails the quick check gets opened out of sight in a real page before it is called dead. Private links stay out of it.
// Only so many pages are opened at once, fewer on a device with less memory. The rest wait here, so Stop can drop them.
let looks = 0; const lookQueue = [];
async function realLook(l, r, stopped){
  // a refusal (401, 403, 429) says nothing about whether the page is there, so those are opened too
  const unsure = !!r.doubt || [401, 403, 405, 429].includes(+r.code);
  if (!NATIVE || isPrivLink(l) || r.err === "No such site" || (!unsure && applyCheck({ url: l.url }, r).ok)) return r;
  const most = typeof Android.lookLimit === "function" ? Android.lookLimit() : 4;
  while (looks >= most) await new Promise(go => lookQueue.push(go));
  looks++;
  try {
    if (stopped && stopped()) return r;
    const b = await ask("openCheck", [l.url], null, 90000);
    if (!b.ok && stillShows(l, b.heads)) return { code: 200 };
    if (unsure) return b.gone ? { code: 404, err: "Page not found" } : r;
    return b.ok ? { code: 200 } : b.gone ? { code: 404, err: "Page not found" } : r;
  } finally { looks--; const go = lookQueue.shift(); if (go) go(); }
}
const steadyCheck = (l, stopped) => unbroken(() => askCheck(l.url), r => applyCheck({ url: l.url }, r).ok, stopped);
const steadyLook = (l, first, stopped) => unbroken(() => secondLook(l, first, stopped), r => applyCheck({ url: l.url }, r).ok, stopped);
const steadyOnline = stopped => unbroken(online, ok => ok, stopped);
// A page you have to sign in for often says it isn't there to anyone signed out, so it counts as working while its site does.
const SIGNED_IN = /(^|\/)(dashboard|account|accounts|my-?account|settings|admin|wp-admin|portal|secure|log-?in|sign-?in)(\.\w+)?(\/|$)/i;
async function secondLook(l, r, stopped){
  const seen = await realLook(l, r, stopped);
  if (applyCheck({ url: l.url }, seen).ok) return seen;
  let u; try { u = new URL(l.url); } catch (e) { return seen; }
  if (!SIGNED_IN.test(u.pathname) || (stopped && stopped())) return seen;
  return applyCheck({ url: u.origin }, await askCheck(u.origin + "/")).ok ? { code: 401 } : seen;
}
// False when even a site that is always up can't be reached, so the trouble is the connection and not the links.
let netErr = "";   // why that last failed, shown when a check gives up
async function online(){ const r = await askCheck("https://www.google.com/generate_204"); netErr = r.err || ""; return !noAnswer(r); }
// A page that opens properly in the browser is proof enough, so its Dead or Not sure mark comes off.
window.KD.pageOk = (urls, heads) => {
  const keys = new Set(urls.filter(Boolean).map(normKey));
  // headings are only sent for a page that answered "not found", and then they have to name the link
  const hit = db.links.filter(l => (isDead(l) || isShaky(l)) && keys.has(normKey(l.url)) && (heads === undefined || stillShows(l, heads)));
  if (!hit.length) return;
  hit.forEach(l => { l.st = { ok: true, c: 200, t: now(), to: "", e: "" }; });
  persist(); render();
};
// another saved link already at this address (private links only match private ones)
function sameAs(l, url){ const k = normKey(url); return db.links.find(x => x.id !== l.id && isPrivLink(x) === isPrivLink(l) && normKey(x.url) === k); }
// The same for a whole list of results: every address is worked out once, instead of the library being read through again for each row.
function sameAsAll(){
  const m = new Map();
  db.links.forEach(x => { const k = (isPrivLink(x) ? "p " : "") + normKey(x.url); if (!m.has(k)) m.set(k, []); m.get(k).push(x); });
  return (l, url) => (m.get((isPrivLink(l) ? "p " : "") + normKey(url)) || []).find(x => x.id !== l.id);
}
// a different site altogether: it may well be the new home, but an expired name sold on looks just the same
const farMove = l => siteOf(l.st.to) !== siteOf(l.url);
// The ones that can take their new address without a look. Left out: another site, a new page that refused the check, or several links all sent to one place.
function sureMoves(list){
  const times = new Map();
  list.forEach(l => { const k = normKey(l.st.to); times.set(k, (times.get(k) || 0) + 1); });
  return list.filter(l => !farMove(l) && l.st.c < 400 && times.get(normKey(l.st.to)) === 1);
}
// One that is already saved at its new address is merged with that copy, and one Undo puts it all back.
async function updateAllMoved(list, after){
  const sure = sureMoves(list), left = list.length - sure.length;
  const kept = left ? plural(left, "link") + " will be left for you to look at, as " + (left === 1 ? "it goes" : "they go") + " to another site, to a page that couldn’t be opened to check, or to the same place as another. " : "";
  if (!sure.length) { if (left) toast("None are safe to change in one go. Open each one to check it"); return; }
  if (!(await confirmBox("Update " + plural(sure.length, "link") + "?", "Each one is changed to the address the site has moved it to. Copies of the same page are merged. " + kept + "You can undo right after.", "Update"))) return;
  withUndo("Updated " + plural(sure.length, "link"), () => sure.forEach(x => {
    const l = byId(x.id); if (!l || !isMoved(l)) return;   // merged away a moment ago
    const to = l.st.to, other = sameAs(l, to);
    if (other) mergeGroup([l, other], other); else { l.url = to; l.st = null; }
  }), after);
  if (after) after();
}
// Gives a link its new address. When that address is already saved the two become one.
function moveLink(l, to, after){
  const other = sameAs(l, to);
  withUndo(other ? "Merged 2 copies" : "Address updated", () => { if (other) mergeGroup([l, other], other); else { l.url = to; l.st = null; } }, after);
  return !!other;
}
async function checkOne(l){
  toast("Checking…", { ms: 1500 });
  let r = await steadyCheck(l);
  if (noAnswer(r)) r = await steadyCheck(l);
  if (noAnswer(r) && !(await steadyOnline())) { toast("No connection, try again"); return; }
  r = await steadyLook(l, r);
  const st = applyCheck(l, r); persist(); render();
  toast(isShaky(l) ? ckWhy(l) + (st.down ? ". It’s marked Dead if it still fails on a later day" : "") : st.ok ? (isMoved(l) ? "It now goes to " + domain(st.to) : "The link works") : homeOnly(l.url) ? "No answer. It’s on your own network" : ckWhy(l));
}
// Long results are drawn a part at a time.
const RES_STEP = 80;
const moreBtn = n => n > 0 ? '<button class="btn ckd-more" data-more>Show ' + Math.min(n, RES_STEP) + ' more</button>' : "";
// The tabs stay under the finger while the list below them gets shorter.
function holdSize(m){ const b = m.el.querySelector(".sheet"); b.style.minHeight = ""; m._h = Math.max(m._h || 0, b.offsetHeight); b.style.minHeight = "min(" + m._h + "px, 88vh)"; m.foot.style.marginTop = "auto"; }
function freeSize(m){ m.el.querySelector(".sheet").style.minHeight = ""; m._h = 0; }
let resAgain = null;   // the Check links window, drawn again along with the library
function checkDialog(){
  const here = visibleLinks(), all = db.links.filter(l => !isPrivLink(l));
  // inside a folder, a tag or a search you choose, and the private folder is only ever checked from inside itself
  const part = view.t !== "trash" && here.length && (query || view.t !== "all") && here.length !== all.length;
  let list = part ? here : all, tab = "", max = RES_STEP, ran = null, notes = "", head = "";
  // the three boxes count up during a check, and afterwards each one opens its own list below
  const TILES = [["dead", IC.linkoff, "Dead"], ["moved", IC.link, "Moved"], ["shaky", IC.clock, "Not sure"]];
  const m = modal({ title: "Check links", sticky: true, onClose: () => { resAgain = null; nat("stopLooks"); }, body:
    (part ? '<div class="seg full txt ckd-what" id="ckWhat"><button type="button" class="on" data-w="part">' + (query ? "This search" : view.t === "folder" ? "This folder" : view.t === "tag" ? "This tag" : "This list") + '</button><button type="button" data-w="all">Everything</button></div>' : "") +
    '<div class="ckd-top"><b id="ckInfo"></b><span id="ckN"></span></div><div class="bar ckd-bar" id="ckPg"><i id="ckBar"></i></div>' +
    '<div class="ckd-tiles">' + TILES.map(([k, ic, t]) => '<button type="button" class="ckd-t ckd-' + k + '" data-tab="' + k + '" disabled><span class="ckd-n">' + ic + '<b>–</b></span><span>' + t + '</span></button>').join("") + '</div>' +
    '<p class="muted ckd-say" id="ckSay"></p><div id="ckRes"></div>',
    actions: [{ label: "Close" }] });
  // whatever is done from a link's own menu shows here too, once this window is the one in front
  m.again = resAgain = () => { if (modals[modals.length - 1] === m) show(); };
  const q = s => m.body.querySelector(s), info = q("#ckInfo"), bar = q("#ckBar"), nTxt = q("#ckN"), sayTxt = q("#ckSay"), resBox = q("#ckRes"), what = q("#ckWhat");
  m.shows = () => list.some(isPrivLink);
  // n is how many of each, or null when nothing here has been checked yet
  const tiles = (n, open) => TILES.forEach(([k]) => {
    const b = q('[data-tab="' + k + '"]'), c = n ? n[k] : 0;
    b.querySelector("b").textContent = n ? c : "–"; b.classList.toggle("has", c > 0); b.disabled = !open || !c; b.classList.toggle("on", !!open && k === tab);
  });
  const ready = () => {
    const known = list.filter(l => l.st), last = known.reduce((t, l) => Math.max(t, l.st.t || 0), 0);
    ran = null; tab = ""; resBox.innerHTML = ""; bar.style.width = "0"; freeSize(m);
    info.textContent = plural(list.length, "link"); nTxt.textContent = last ? "Last checked " + ago(last) : "Not checked yet";
    tiles(known.length ? { dead: known.filter(isDead).length, moved: known.filter(isMoved).length, shaky: known.filter(isShaky).length } : null, true);
    sayTxt.textContent = "Finds links that are dead or have moved." + (NATIVE || window.__DEMO ? "" : " In a browser it can only see whether the site answers.");
    m.setActions([{ label: "Close" }, { label: last ? "Check again" : "Start", cls: "pri", keep: true, fn: () => run(list) }]);
  };
  if (what) what.addEventListener("click", e => {
    const b = e.target.closest("[data-w]"); if (!b || b.disabled) return;
    list = b.dataset.w === "all" ? all : here;
    what.querySelectorAll("button").forEach(x => x.classList.toggle("on", x === b)); ready();
  });
  if (!list.length) { info.textContent = "There are no links to check here."; q("#ckPg").hidden = q(".ckd-tiles").hidden = true; return; }
  ready();

  // what a run found, read afresh each time so a delete, a merge or an Undo always shows
  const found = () => {
    const L = ran.map(id => byId(id)).filter(l => l && l.st);
    return { dead: L.filter(isDead), moved: L.filter(isMoved), shaky: L.filter(isShaky), home: L.filter(l => !l.st.ok && homeOnly(l.url)) };
  };
  function show(first){
    if (m.closed || !ran) return;
    const f = found(), bad = f.dead.length + f.shaky.length + f.home.length, n = f.dead.length + f.moved.length + f.shaky.length;
    if (first) max = RES_STEP;
    if (first || !f[tab].length && n) tab = f.dead.length ? "dead" : f.moved.length ? "moved" : "shaky";
    if (first) notes = f.home.length ? f.home.length + " on your own network didn’t answer, which is normal when you’re away from it." : "";
    info.textContent = head; nTxt.textContent = Math.max(0, ran.length - bad) + " work";
    tiles({ dead: f.dead.length, moved: f.moved.length, shaky: f.shaky.length }, true);
    const again = { label: "Check again", cls: "pri", keep: true, fn: () => run(list.filter(l => byId(l.id))) };
    if (!n) { sayTxt.textContent = (ran.length ? bad ? "The rest all work." : "Everything checked works." : "Nothing was checked.") + (notes ? " " + notes : ""); resBox.innerHTML = ""; m.setActions([{ label: "Close" }, again]); return; }
    const L = f[tab], twinOf = sameAsAll(), top = m.body.scrollTop;
    const say = { dead: "The page or the whole site is gone.", moved: "The site has moved these for good.", shaky: "Dead only if they still fail another day." };
    const row = l => {
      const twin = tab === "moved" ? twinOf(l, l.st.to) : null;
      const why = tab !== "moved" ? ckWhy(l) : twin ? "Already saved as “" + (twin.title || domain(twin.url)) + "”" : farMove(l) ? "Now on another site, " + domain(l.st.to) : "Now at " + l.st.to.replace(/^https?:\/\/(www\.)?/, "");
      return '<div class="res" data-id="' + esc(l.id) + '"><div class="rb" data-open role="button" tabindex="0"><b>' + esc(l.title || domain(l.url)) + '</b><span>' + esc(why) + '</span></div>' +
        (tab === "moved" ? '<button class="btn sm" data-fix>' + (twin ? "Merge" : "Update") + '</button>' : tab === "dead" ? '<button class="btn sm danger" data-del>Delete</button>' : "") +
        '<button class="more" data-menu aria-label="More">' + IC.dots + '</button></div>';
    };
    sayTxt.textContent = say[tab] + (notes ? " " + notes : "");
    resBox.innerHTML = L.slice(0, max).map(row).join("") + moreBtn(L.length - max);
    const priv = L.some(isPrivLink), sure = tab === "moved" ? sureMoves(L).length : 0;
    m.setActions([tab === "shaky" ? { label: "Close" } : { label: "Check again", keep: true, fn: again.fn }, tab === "dead" ? { label: priv ? "Delete " + (L.length > 1 ? "all " + L.length : "it") : L.length === 1 ? "Move it to Trash" : L.length === 2 ? "Move both to Trash" : "Move all " + L.length + " to Trash", cls: "pri", keep: true, fn: () => drop(L) }
      : tab === "moved" ? (sure ? { label: "Update " + (sure === L.length ? sure > 1 ? "all " + sure : "it" : sure + " of " + L.length), cls: "pri", keep: true, fn: () => { updateAllMoved(L, show); } } : { label: "Close" })
      : { label: "Check " + (L.length > 1 ? "these again" : "it again"), cls: "pri", keep: true, fn: () => run(L) }]);
    holdSize(m); m.body.scrollTop = top;
  }
  // private links never go to Trash, so those are asked about first
  async function drop(L){
    const priv = L.some(isPrivLink);
    if (priv && !(await confirmBox("Delete " + plural(L.length, "private link") + "?", "Private links don’t go to Trash. You can undo right after.", "Delete", true))) return;
    const ids = new Set(L.map(l => l.id));
    withUndo(priv ? "Deleted " + plural(L.length, "link") : "Moved " + plural(L.length, "link") + " to Trash", () => { trashLinks(db.links.filter(l => ids.has(l.id))); db.links = db.links.filter(l => !ids.has(l.id)); }, show);
    show();
  }
  async function run(list){
    let cancelled = false, halt; const halted = new Promise(go => halt = go);   // each run has its own, so pages still loading from a stopped one change nothing
    let done = 0, lost = false, active = 0; const total = list.length, again = [], checked = [];
    const n = { dead: 0, moved: 0, shaky: 0 };
    ran = null; notes = ""; tab = ""; resBox.innerHTML = ""; bar.style.width = "0"; tiles(n); freeSize(m);
    const lock = on => { if (what) what.querySelectorAll("button").forEach(b => b.disabled = on); };
    lock(true); info.textContent = "Checking"; nTxt.textContent = "0 of " + total;
    sayTxt.textContent = "Results are kept if you stop.";
    // Stop says so first and tidies up after the screen has drawn it, so the tap always shows straight away
    m.setActions([{ label: "Stop", keep: true, fn: (mm, b) => {
      cancelled = true; nat("stopLooks");
      b.disabled = true; info.textContent = "Stopped";
      requestAnimationFrame(() => setTimeout(halt));
    } }]);
    const stopped = () => cancelled || m.closed, off = () => stopped() || lost;
    const step = l => { checked.push(l.id); if (isDead(l)) n.dead++; else if (isMoved(l)) n.moved++; else if (isShaky(l)) n.shaky++; tiles(n); done++; bar.style.width = Math.round(done / total * 100) + "%"; nTxt.textContent = done + " of " + total; if (done % 8 === 0) persist(); };
    // the closer look at a failed link runs on the side (it has its own limit), so a slow page holds nothing else up
    const looking = new Set(); let closing = false;
    const lookAt = (l, r, then) => {
      const p = steadyLook(l, r, stopped).then(f => {
        looking.delete(p);
        if (off() || !byId(l.id)) return;
        applyCheck(l, f); step(l); if (then) then();
        if (closing && looking.size) sayTxt.textContent = "Taking a closer look at " + plural(looking.size, "link") + "…";
      });
      looking.add(p);
    };
    // Many at a time, but never more than three at one site: a site asked for twenty pages at once starts refusing them, and its answers mean nothing.
    const spread = (links, job) => new Promise(over => {
      const wait = links.slice(), busy = new Map(), most = NATIVE ? 20 : 2;
      const next = () => {
        if (off() || (!wait.length && !active)) { over(); return; }
        for (let i = 0; i < wait.length && active < most; i++) {
          const l = wait[i], h = siteOf(l.url), n = busy.get(h) || 0;
          if (n >= 3) continue;
          wait.splice(i--, 1); busy.set(h, n + 1); active++;
          job(l).catch(() => {}).then(() => { active--; busy.set(h, busy.get(h) - 1); next(); });
        }
      };
      next();
    });
    await Promise.race([spread(list, async l => {
      const r = await steadyCheck(l, stopped);
      if (stopped() || !byId(l.id)) return;
      if (noAnswer(r)) again.push(l); else if (applyCheck({ url: l.url }, r).ok && !r.doubt && +r.code < 400) { applyCheck(l, r); step(l); } else lookAt(l, r);
    }), halted]);
    // no answer is not proof: each of those gets a second try before it is marked
    let left = again.length, tries = 0; active = 0;
    if (left && !stopped()) {
      sayTxt.textContent = "Trying " + plural(left, "link") + " again…";
      await Promise.race([spread(again, async l => {
        if (tries++ % 25 === 0 && !(await steadyOnline(stopped))) { lost = true; return; }
        const r = await steadyCheck(l, stopped);
        if (stopped() || !byId(l.id)) return;
        if (noAnswer(r) && !(await steadyOnline(stopped))) { lost = true; return; }
        if (off()) return;
        lookAt(l, r, () => { if (!closing) sayTxt.textContent = "Trying " + plural(--left, "link") + " again…"; });
      }), halted]);
    }
    if (looking.size && !off()) {
      closing = true; sayTxt.textContent = "Taking a closer look at " + plural(looking.size, "link") + "…";
      await Promise.race([Promise.all(looking), halted]);
    }
    persist(); render();
    if (m.closed) return;
    lock(false);
    const order = new Map(list.map((l, i) => [l.id, i]));
    ran = checked.sort((a, b) => order.get(a) - order.get(b));
    head = lost ? "Lost connection at " + done + " of " + total : cancelled ? "Stopped at " + done + " of " + total : "Checked " + plural(total, "link");
    if (!lost && !cancelled) bar.style.width = "100%";
    show(true);
    if (lost) toast("No connection" + (netErr ? " (" + netErr + ")" : "") + ", the rest are as they were");
  }
  m.body.addEventListener("click", e => {
    const t = e.target.closest("[data-tab]"); if (t) {
      if (t.disabled) return;
      if (!ran) { ran = list.filter(l => l.st).map(l => l.id); head = "From the last check"; }   // what is known already can be looked at without a new check
      tab = t.dataset.tab; max = RES_STEP; show(); m.body.scrollTop = 0; return; }
    if (e.target.closest("[data-more]")) { max += RES_STEP; show(); return; }
    const r = e.target.closest(".res"), l = r && byId(r.dataset.id); if (!l) return;
    if (e.target.closest("[data-menu]")) linkMenu(l);
    else if (e.target.closest("[data-del]")) drop([l]);
    else if (e.target.closest("[data-fix]")) { if (isMoved(l)) moveLink(l, l.st.to, show); show(); }
    else if (e.target.closest("[data-open]")) openLink(l);
  });
}

// ---- duplicates ----
// Pairs you have said are not the same, as "id id". Kept with the settings, so they sync.
const pairKey = (a, b) => a.id < b.id ? a.id + " " + b.id : b.id + " " + a.id;
const dupApart = g => { const no = new Set(db.settings.dupNo || []); return g.every((a, i) => g.slice(i + 1).every(b => no.has(pairKey(a, b)))); };
function dupGroups(){
  const m = new Map();
  // two spots on one page are two different links, so those are only ever offered as look-alikes
  db.links.forEach(l => { const k = (isPrivLink(l) ? "p " : "") + normKey(l.url) + " " + spotOf(l.url); if (!m.has(k)) m.set(k, []); m.get(k).push(l); });
  return [...m.values()];
}
// {same: certain copies, alike: probable ones}. A look-alike shares a looser address, or a long name on the same site.
function dupFind(){
  const all = dupGroups(), same = all.filter(g => g.length > 1 && !dupApart(g));
  const reps = all.map(g => g.length > 1 ? dupBest(g) : g[0]), up = reps.map((_, i) => i);
  const root = i => { while (up[i] !== i) i = up[i] = up[up[i]]; return i; };
  const tie = (key, most) => {
    const at = new Map();
    reps.forEach((l, i) => { const k = key(l); if (k) { if (!at.has(k)) at.set(k, []); at.get(k).push(i); } });
    at.forEach(is => { if (is.length > 1 && is.length <= most) is.slice(1).forEach(i => { up[root(i)] = root(is[0]); }); });
  };
  const p = l => isPrivLink(l) ? "p " : "";
  tie(l => p(l) + looseKey(l.url), 8);
  // a name many pages of a site share is only the site's own title
  tie(l => {
    const n = plainName(l.title), tight = /[\u3040-\u9fff\uac00-\ud7af]/.test(n);
    return (tight ? n.length < 8 : n.length < 15 || n.split(" ").length < 3) ? "" : p(l) + siteOf(l.url) + " " + n;
  }, 3);
  const sets = new Map();
  reps.forEach((l, i) => { const r = root(i); if (!sets.has(r)) sets.set(r, []); sets.get(r).push(l); });
  return { same, alike: [...sets.values()].filter(g => g.length > 1 && !dupApart(g)) };
}
// The copy worth keeping: one that works, then the one with the most of your own things on it, then the cleanest address, then the oldest.
function dupBest(g){
  const own = l => (l.folder ? 1 : 0) + (l.tags.length ? 1 : 0) + (ntOf(l).length ? 1 : 0) + (l.pin ? 1 : 0) + (l.pic ? 1 : 0);
  const mess = l => { try { const u = new URL(l.url); return (u.protocol === "http:" ? 2 : 0) + ([...u.searchParams.keys()].some(k => TRACK.test(k)) ? 1 : 0); } catch (e) { return 9; } };
  const bare = l => !l.title || l.title === domain(l.url) ? 1 : 0;
  return [...g].sort((a, b) => isDead(a) - isDead(b) || own(b) - own(a) || bare(a) - bare(b) || mess(a) - mess(b) || a.url.length - b.url.length || b.n - a.n || a.added - b.added)[0];
}
// One copy stays and gets what the others have. The others go to Trash as they were.
function mergeGroup(g, keep){
  keep = keep || dupBest(g);
  const rest = g.filter(l => l !== keep).sort((a, b) => a.added - b.added);
  trashLinks(rest);
  rest.forEach(o => {
    o.tags.forEach(t => { if (!hasTag(keep, t)) keep.tags.push(t); });
    if (o.note && !keep.note.includes(o.note)) keep.note = keep.note && !o.note.includes(keep.note) ? keep.note + "\n\n" + o.note : o.note;
    if ((!keep.title || keep.title === domain(keep.url)) && o.title) keep.title = o.title;
    // a picture taken off on purpose stays off
    (keep.noimg ? ["icon", "ico", "desc", "cv"] : ["pic", "img", "icon", "ico", "desc", "cv"]).forEach(f => { if (!keep[f] && o[f]) keep[f] = o[f]; });
    if (keep.openIn === "default" && o.openIn) keep.openIn = o.openIn;
    if (keep.hue == null && o.hue != null) keep.hue = o.hue;
    setFolders(keep, fids(keep).concat(fids(o)));
    if (keep.rl || o.rl) keep.rl = Math.max(keep.rl || 0, o.rl || 0);
    keep.read = keep.later ? keep.read && (o.later ? o.read : true) : !!o.later && o.read;
    keep.pin = keep.pin || o.pin; keep.later = keep.later || o.later;
    keep.n += o.n; keep.opened = Math.max(keep.opened, o.opened); keep.added = Math.min(keep.added, o.added);
  });
  ntRepoint(db.notes, new Map(rest.map(l => [l.id, keep.id])));
  const gone = new Set(rest.map(l => l.id));
  db.links = db.links.filter(x => !gone.has(x.id));
}
function dupesDialog(){
  const first = dupFind();
  if (!first.same.length && !first.alike.length) { modal({ title: "Find duplicates", body: '<div class="empty" style="padding:30px 0 10px">' + EMPTY_ART + '<h2>No duplicates</h2><p>Every page in your library is saved once.</p></div>', actions: [{ label: "Close", cls: "pri" }] }); return; }
  let tab = first.same.length ? "same" : "alike", max = RES_STEP, now2 = first;
  const picks = new Map();   // the copy you chose, by group
  const m = modal({ title: "Find duplicates", wide: true, body: '', actions: [] });
  m.shows = () => db.links.some(isPrivLink);
  const gid = g => g.map(l => l.id).sort().join(" "), keepOf = g => { const id = picks.get(gid(g)); return g.find(l => l.id === id) || dupBest(g); };
  function draw(){
    if (m.closed) return;
    now2 = dupFind();
    if (!now2.same.length && !now2.alike.length) { m.close(); return; }
    if (!now2[tab].length) { tab = tab === "same" ? "alike" : "same"; max = RES_STEP; }
    const gs = now2[tab], top = m.body.scrollTop;
    const place = l => isPrivLink(l) ? "Private folder" : fids(l).map(folderName).join(", ") || "No folder";
    m.body.innerHTML = '<div class="seg full txt ckd-tabs" style="margin-top:6px">' + [["same", "Same page"], ["alike", "Look alike"]].map(([k, t]) => '<button type="button" data-tab="' + k + '"' + (k === tab ? ' class="on"' : "") + (now2[k].length ? "" : " disabled") + '>' + t + " " + now2[k].length + '</button>').join("") + '</div>' +
      '<p class="muted" style="margin:10px 0 0">' + (tab === "same" ? "" : "These are probably the same page, so have a look first. ") + 'The ticked copy stays and gets the tags, notes and folders of the others. Tap a copy to keep that one.</p>' +
      gs.slice(0, max).map((g, i) => {
        const k = keepOf(g);
        return '<div class="ckd-g" data-g="' + i + '">' + g.map(l => '<button type="button" class="res ckd-c" data-id="' + esc(l.id) + '" aria-pressed="' + (l === k) + '"><span class="rb"><b>' + esc(l.title || domain(l.url)) + '</b><span>' + esc(l.url.replace(/^https?:\/\/(www\.)?/, "")) + '</span><span>' + esc(place(l)) + (isDead(l) ? ' · <i class="ckd-bad">Dead</i>' : "") + '</span></span><span class="ckd-k">' + (l === k ? IC.check : "") + '</span></button>').join("") +
          '<div class="ckd-f"><button class="btn sm" data-no>Keep ' + (g.length > 2 ? "all" : "both") + '</button><button class="btn sm pri" data-merge>Merge</button></div></div>';
      }).join("") + moreBtn(gs.length - max);
    m.setActions([{ label: "Close" }, tab === "same" && gs.length > 1 ? { label: "Merge all " + gs.length, cls: "pri", keep: true, fn: () => merge(gs) } : { label: "Close" }]);
    holdSize(m); m.body.scrollTop = top;
  }
  async function merge(gs){
    const priv = gs.some(g => isPrivLink(g[0])), n = gs.reduce((s, g) => s + g.length, 0);
    if (priv && !(await confirmBox("Merge private links?", "The extra copies are deleted, as private links don’t go to Trash. You can undo right after.", "Merge"))) return;
    withUndo("Merged " + n + " copies" + (gs.length > 1 ? " into " + gs.length : ""), () => gs.forEach(g => mergeGroup(g, keepOf(g))), draw);
    draw();
  }
  draw();
  m.body.addEventListener("click", e => {
    const t = e.target.closest("[data-tab]"); if (t) { if (t.disabled) return; tab = t.dataset.tab; max = RES_STEP; draw(); m.body.scrollTop = 0; return; }
    if (e.target.closest("[data-more]")) { max += RES_STEP; draw(); return; }
    const box = e.target.closest("[data-g]"), g = box && now2[tab][+box.dataset.g]; if (!g) return;
    const c = e.target.closest(".ckd-c");
    if (c) { picks.set(gid(g), c.dataset.id); draw(); }
    else if (e.target.closest("[data-merge]")) merge([g]);
    else if (e.target.closest("[data-no]")) {
      const was = db.settings.dupNo || [], add = [];
      g.forEach((a, i) => g.slice(i + 1).forEach(b => add.push(pairKey(a, b))));
      db.settings.dupNo = [...new Set(was.concat(add))].slice(-2000); persist(); draw();
      toast("Kept, and won’t be shown again", { action: "Undo", fn: () => { const no = new Set(add.filter(k => !was.includes(k))); db.settings.dupNo = (db.settings.dupNo || []).filter(k => !no.has(k)); persist(); draw(); } });
    }
  });
}
