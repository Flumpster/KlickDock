"use strict";
// ---- tools: menu, backup and import, link checker, duplicates ----
function toolsMenu(){
  const dead = db.links.filter(l => isDead(l)).length;
  const m = menuSheet("KlickDock", [
    "# Links",
    { icon: IC.select, label: "Select links", fn: () => { if (!db.links.length) return toast("Nothing to select yet"); startSel(""); selecting = true; render(); } },
    { icon: IC.refresh, label: "Check links", small: dead ? dead + " dead" : "", fn: () => checkDialog(visibleLinks()) },
    { icon: IC.merge, label: "Find duplicates", fn: dupesDialog },
    "# Passwords",
    { icon: VIC.key, label: "Passwords", small: VAULT.open ? "" : vaultExists() ? "Locked" : "", fn: openVault },
    { icon: VIC.wand, label: "Password generator", fn: () => genDialog() },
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
function askPass(title, text, again, okLabel, check){
  return new Promise(res => {
    let val = null, busy = false;
    const m = modal({ title, cancelValue: null, onClose: () => res(val), body:
      '<p class="muted" style="margin:6px 0 10px">' + esc(text) + '</p>' +
      '<div class="fld"><label for="pwA">Passphrase</label>' + pwField("pwA") + '</div>' +
      (again ? '<div class="fld"><label for="pwB">Type it again</label>' + pwField("pwB") + '</div>' : "") +
      '<span class="err" id="pwErr" hidden></span>',
      actions: [{ label: "Cancel", value: null }, { label: okLabel || (again ? "Save backup" : "Open backup"), cls: "pri", fn: (mm, btn) => {
        if (busy) return false;
        const a = mm.body.querySelector("#pwA").value, b = again ? mm.body.querySelector("#pwB").value : a, er = mm.body.querySelector("#pwErr");
        const bad = !a ? "Type a passphrase." : (again && pwWeak(a)) || (a !== b ? "The two don’t match." : "");
        if (bad) { pwError(er, bad); return false; }
        if (!check) { val = a; return; }
        busy = btn.disabled = true; er.hidden = true;
        return check(a).then(msg => {
          busy = btn.disabled = false;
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
    if (Array.isArray(j.links)) return { folders: Array.isArray(j.folders) ? j.folders : [], links: j.links, settings: j.settings, priv: Array.isArray(j.priv) ? j.priv : [], own: j.app === "KlickDock" || j.app === "KlickDepot", vault: j.vault || null, shield: j.shield || null, byHand: j.byHand };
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
  (l.noimg ? ["ico", "icon", "title", "desc", "note"] : ["pic", "img", "ico", "icon", "title", "desc", "note"]).forEach(k => { if (!l[k] && from[k]) { l[k] = from[k]; n++; } });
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
  const before = JSON.stringify({ links: db.links, folders: db.folders, trash: db.trash || [] });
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
  const fresh = [], late = [], seen = new Set();
  clean.links.forEach(l => {
    if (replace) {
      if (taken.has(l.id)) {
        // it has been moved to the Private folder since. It stays there, unless that is being put back as well
        if (!withPriv && (hidden.has(l.id) || wasPriv.some(x => x.id === l.id))) { skipped++; return; }
        l.id = uid();
      }
      taken.add(l.id); fresh.push(l); return;
    }
    const ex = find(l), k = normKey(l.url);
    if (ex) {
      skipped++;
      // a private link says nothing here, so what is in that folder is never given away
      if (!own || isPrivLink(ex)) return;
      if (fillGaps(ex, l)) filled++;
      if (!ex.folder && l.folder && ex.id !== l.id) late.push([ex, l]);
      return;
    }
    if (seen.has(k)) { skipped++; return; }
    seen.add(k);
    if (!own || taken.has(l.id)) l.id = uid();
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
      if (ex) { if (isPrivLink(ex)) fillGaps(ex, l); return; }
      if (same) l.id = uid();
      setFolders(l, [PRIV]); ids.set(l.id, l); urls.set(k, l); db.links.push(l); privN++;
    });
  }
  // what a backup takes the place of goes to Trash, and what it brought back leaves it
  const here = new Set(db.links.map(l => l.id));
  db.trash = (db.trash || []).filter(x => !here.has(x.l.id));
  if (replace && libToo) {
    const at = new Set(fresh.map(l => normKey(l.url)));
    trashLinks(was.filter(l => !here.has(l.id) && (!at.has(normKey(l.url)) || l.note || l.pic)));
  }
  persist(); render();
  const back = undoer(before);
  // a Replace can list the same things in another order, so Undo puts yours back as well
  const sortBack = (list, ids) => { const at = new Map(ids.map((id, i) => [id, i])), place = x => at.has(x.id) ? at.get(x.id) : ids.length; list.sort((a, b) => place(a) - place(b)); };
  const undo = () => {
    if (back() === false) return false;
    db.settings.folderMine = byHand;
    if (replace) { sortBack(db.folders, order); sortBack(db.links, linkOrder); }
  };
  return { added, skipped, filled, privN, folders: newFolders, undo };
}
// Settings from a backup, with everything that belongs to this one device left as it is (full screen, how it is unlocked, whether the tour was seen).
function takeSettings(from){
  const out = { ...DEFAULTS, ...from };
  SY_LOCAL.concat("tryFull", "folderMine").forEach(k => { if (db.settings[k] === undefined) delete out[k]; else out[k] = db.settings[k]; });
  db.settings = out;
}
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
    if (data.settings) row("settings", "Settings", "Colours, layout and your other choices", null, "");
    if (data.shield && (NATIVE || window.__DEMO)) row("shield", "Shield", "Your rules, filter lists and protection switches", "Adds rules and lists, your switches stay", "");
    if ((data.priv || []).length) row("priv", "Private folder", plural(data.priv.length, "private link"), "", plural(data.priv.length, "private link") + ". Others are removed");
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
function applySettings(){ applyTheme(); pushEngine(); nat("setLock", lockSpec()); nat("setPhoneUnlock", !db.settings.vaultPhoneOff); nat("setAdblock", db.settings.adblock !== false); if (!db.settings.privPins) nat("setStartPriv", ""); vaultOpts(); render(); }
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
  if (!data.links.length && !(data.own && (data.vault || data.shield || data.settings || (data.priv || []).length || (data.folders || []).length))) { toast("No links found in that file"); return; }
  const hasLib0 = db.links.some(l => !isPrivLink(l)) || db.folders.some(f => f.id !== PRIV), env0 = vaultEnvRead();
  let replace = false, inc = { links: true };
  if (data.own) {
    const c = await restoreChoice(data, !hasLib0 && !KD.privateCount() && (!env0 || env0.empty));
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
  const said = [], wantPriv = !!(inc.priv && data.priv.length);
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
    unlockPriv();
    if (privBad && window.syForgetPriv) syForgetPriv();
    privBad = false;   // restoring from a backup replaces whatever this phone couldn't read
  }
  // the library is only touched when it was asked for, so restoring other parts can never empty it
  const res = lib || withPriv ? mergeImport({ ...data, links, allLinks: data.links, folders: lib ? data.folders : [], noLib: !lib }, replace, withPriv) : null;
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
  if (wantPriv) said.push(!withPriv ? "private links not unlocked, so left out" : privLost ? "this device couldn’t save the private links, so keep your backup file" : plural(res.privN, "private link") + (replace ? " restored" : " added"));
  if (v) said.push(v.said);
  if (setts) said.push("settings restored");
  if (inc.shield && data.shield) said.push("Shield restored");
  const summary = said.join(", ") || "Nothing new to restore";
  toast(summary[0].toUpperCase() + summary.slice(1), { ms: 9000, ...(res || setts || oldShield || (v && v.undo) ? { action: "Undo", fn: async () => {
    if (oldSettings) db.settings = JSON.parse(oldSettings);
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
  const inc = { links: true, settings: true, shield: true, priv: true, vault: true };
  const hasShield = () => NATIVE || !!window.__DEMO;
  const hasPriv = () => KD.privateCount() > 0, hasVault = () => vaultExists();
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
      let out, fname = "KlickDock-backup-" + stamp() + ".kdz";
      const want = { links: inc.links, settings: inc.settings, shield: inc.shield && hasShield(), priv: enc && inc.priv && hasPriv(), vault: enc && inc.vault && hasVault() };
      if (!want.links && !want.settings && !want.shield && !want.priv && !want.vault) { er.textContent = "Tick at least one thing to include."; er.hidden = false; return false; }
      if (enc) {
        if (!(window.crypto && crypto.subtle)) { er.textContent = "This device can’t encrypt a backup here."; er.hidden = false; return false; }
        const a = mm.body.querySelector("#pwA").value, b = mm.body.querySelector("#pwB").value;
        const bad = !a ? "Type a passphrase." : pwWeak(a) || (a !== b ? "The two don’t match." : "");
        if (bad) { pwError(er, bad); return false; }
        if (want.priv && !privOpen) {
          const r = await ask("unlock", [], () => ({ ok: true }), 300000);
          if (!r || !r.ok) return false;
        }
        const text = JSON.stringify({ app: "KlickDock", v: 2, saved: now(), folders: want.links ? db.folders.filter(f => f.id !== PRIV) : [], links: want.links ? db.links.filter(l => !isPrivLink(l)) : [], priv: want.priv ? privateLinksNow() : [], vault: want.vault ? (await vaultBackupEnv() || undefined) : undefined, byHand: want.links ? !!db.settings.folderMine : undefined, settings: want.settings ? db.settings : undefined, shield: want.shield ? shieldNow() : undefined });
        try { out = await encryptText(text, a); } catch (e) { er.textContent = "Couldn’t encrypt the backup."; er.hidden = false; return false; }
      } else out = JSON.stringify({ app: "KlickDock", v: 1, saved: now(), byHand: want.links ? !!db.settings.folderMine : undefined, folders: want.links ? db.folders.filter(f => f.id !== PRIV) : [], links: want.links ? db.links.filter(l => !isPrivLink(l)) : [], settings: want.settings ? db.settings : undefined, shield: want.shield ? shieldNow() : undefined }, null, 1);
      const name = send ? await shareTextFile(fname, "application/octet-stream", out) : await saveTextFile(fname, "application/octet-stream", out);
      if (!name) return false;
      db.settings.lastBackup = now(); persist(); if (!send) toast(enc ? "Encrypted backup saved" : "Backup saved");
    } }] });
  const note = () => {
    m.body.querySelector("#cbNote").textContent = enc
      ? "Locked with a passphrase you choose, so it is safe to keep in the cloud. Tick what goes in."
      : "Not locked, so anyone with the file can read it. The private folder and passwords can only go in an encrypted backup.";
    m.body.querySelector("#cbPass").hidden = !enc;
    const row = (k, t, sub) => '<label class="imp-row"><input type="checkbox" data-k="' + k + '"' + (inc[k] ? " checked" : "") + '><span class="imp-t"><b>' + t + '</b><i>' + sub + '</i></span></label>';
    m.body.querySelector("#cbWhat").innerHTML = row("links", "Links and folders", plural(db.links.filter(l => !isPrivLink(l)).length, "link") + ", tags, notes, pins, pictures") + row("settings", "Settings", "Colours, layout and your other choices") +
      (hasShield() ? row("shield", "Shield", "Your rules, filter lists and protection switches") : "") +
      (!enc && hasPriv() ? '<label class="imp-row dup"><input type="checkbox" disabled><span class="imp-t"><b>Private folder</b><i>Not included. Choose Encrypted to back it up</i></span></label>' : "") +
      (enc && hasPriv() ? row("priv", "Private folder", plural(KD.privateCount(), "private link")) : "") + (enc && hasVault() ? row("vault", "Passwords", "Your vault, still locked by its KlickDock password") : "");
    m.body.querySelectorAll("#cbSeg button").forEach(x => x.classList.toggle("on", (x.dataset.e === "1") === enc));
  };
  m.body.querySelector("#cbSeg").addEventListener("click", e => { const x = e.target.closest("[data-e]"); if (!x) return; enc = x.dataset.e === "1"; m.body.querySelector("#pwErr").hidden = true; note(); });
  pwEyes(m.body);
  m.body.querySelector("#cbWhat").addEventListener("change", e => { const c = e.target.closest("[data-k]"); if (c) inc[c.dataset.k] = c.checked; });
  note();
}
function backupDialog(){
  const sum = () => { const last = db.settings.lastBackup; return plural(db.links.length, "link") + ' and ' + plural(db.folders.length, "folder") + '. ' + (last ? "Last backup " + ago(last) + "." : "You haven’t made a backup yet."); };
  const kept = keptRaw(), keptN = countOf(kept);
  const cell = (k, icon, title, sub) => '<button class="bk-r" data-b="' + k + '"><span class="bk-ic">' + icon + '</span><span class="bk-t"><b>' + title + '</b><i>' + sub + '</i></span></button>';
  const box = (cells, cls) => cells ? '<div class="bk-box' + (cls || "") + '">' + cells + '</div>' : "";
  const m = modal({ title: "Backup and restore", body:
    '<p class="muted" style="margin:6px 0 0" id="bkSum">' + sum() + '</p>' +
    box(keptN ? cell("kept", IC.upload, "Restore safety copy (" + plural(keptN, "link") + ")", "Set aside when your library came up empty. Links you have added since are kept.") +
      cell("keptdel", IC.trash, "Delete safety copy", "Removes only the set aside copy. Your library is not touched.") : "") +
    box(SHOW_NAT ? cell("sync", IC.refresh, "Google Drive sync", "Keeps your devices the same") : "") +
    box(cell("save", IC.download, "Save a backup", "A file on this device") +
      ((NATIVE || window.__DEMO) ? cell("cloud", IC.upload, "Send to the cloud", "Drive and other apps") : "") +
      cell("html", IC.download, "Export bookmarks", "For Chrome, Firefox or Edge") +
      cell("restore", IC.upload, "Import or restore", "Backup, bookmarks, links"), " bk-grid"),
    actions: [{ label: "Close" }] });
  m.again = () => { m.body.querySelector("#bkSum").textContent = sum(); };   // what was done on top of it shows when it comes back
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
function applyCheck(l, r){
  const code = +r.code || 0;
  let walled = false;
  try { walled = WALLED.test(new URL(l.url).hostname); } catch (e) {}
  const alive = !!r.cert || (walled && code > 0 && code !== 404 && code !== 410) || (code >= 200 && code < 400) || code === 401 || code === 403 || code === 429 || code === 405 || code === 999;
  const st = { ok: alive, c: code, t: now(), to: "", e: alive ? "" : (r.err || (code ? "Answered " + code : "No answer")) };
  // a server error is often over by tomorrow, so a saved link is only Dead once it is still erroring on a later day
  if (!alive && l.id && code >= 500 && code < 600) { st.down = (l.st && l.st.down) || st.t; if (st.t - st.down < 20 * 3600000) { st.ok = true; st.e = ""; } }
  if (alive && !walled && r.final && normKey(r.final) !== normKey(l.url) && /^https?:/i.test(r.final)) {
    const a = new URL(l.url), b = new URL(r.final);
    // sign-in pages and the like count as a move only when the site itself stays the same
    if (a.hostname.replace(/^www\./, "") !== b.hostname.replace(/^www\./, "") || a.pathname.replace(/\/$/, "") !== b.pathname.replace(/\/$/, "")) st.to = r.final;
  }
  l.st = st;
  return st;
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
    return b.ok ? { code: 200, final: b.final } : r;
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
// A page that opens properly in the browser is proof enough, so its Dead mark comes off.
window.KD.pageOk = (urls, heads) => {
  const keys = new Set(urls.filter(Boolean).map(normKey));
  // headings are only sent for a page that answered "not found", and then they have to name the link
  const hit = db.links.filter(l => isDead(l) && keys.has(normKey(l.url)) && (heads === undefined || stillShows(l, heads)));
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
// every link in the list takes its new address in one go, apart from the doubtful ones: a new page that refused the check, or several links all sent to one place.
// One that is already saved there is merged with that copy, and one Undo puts it all back.
async function updateAllMoved(list){
  const times = new Map();
  list.forEach(l => { const k = normKey(l.st.to); times.set(k, (times.get(k) || 0) + 1); });
  const sure = list.filter(l => l.st.c < 400 && times.get(normKey(l.st.to)) === 1), left = list.length - sure.length;
  const kept = left ? plural(left, "link") + " will be left for you to look at, as " + (left === 1 ? "it goes" : "they go") + " to a page that could not be opened to check, or to the same place as another." : "";
  if (!sure.length) { if (left) toast("None are safe to change in one go. Open each one to check it"); return; }
  if (!(await confirmBox("Update " + plural(sure.length, "link") + "?", "Each one is changed to the address the site now sends you to. Copies of the same page are merged. " + (kept ? kept + " " : "") + "You can undo right after.", "Update all"))) return;
  withUndo("Updated " + plural(sure.length, "link"), () => sure.forEach(x => {
    const l = byId(x.id); if (!l || !isMoved(l)) return;   // merged away a moment ago
    const to = l.st.to, other = sameAs(l, to);
    l.url = to; l.st = null;
    if (other) mergeGroup([l, other]);
  }));
}
// Gives a link its new address. When that address is already saved the two become one, with Undo.
function moveLink(l, to){
  const other = sameAs(l, to);
  const set = () => { l.url = to; l.st = null; if (other) mergeGroup([l, other]); };
  if (other) withUndo("Merged 2 copies", set); else { set(); persist(); render(); }
  return !!other;
}
async function checkOne(l){
  toast("Checking…", { ms: 1500 });
  let r = await steadyCheck(l);
  if (noAnswer(r)) r = await steadyCheck(l);
  if (noAnswer(r) && !(await steadyOnline())) { toast("No connection, try again"); return; }
  r = await steadyLook(l, r);
  const st = applyCheck(l, r); persist(); render();
  toast(st.ok && st.down ? "Its server is erroring. It’s marked Dead if it still is on a later day" : st.ok ? (isMoved(l) ? "It now goes to " + domain(st.to) : "The link works") : "Dead: " + (st.e || "no answer"));
}
function checkDialog(list){
  list = list || db.links;
  const m = modal({ title: "Check links", sticky: true, onClose: () => nat("stopLooks"), body: '<p class="muted" style="margin:6px 0 4px" id="ckInfo"></p><div class="pgrow"><div class="bar"><i id="ckBar"></i></div><span id="ckN" class="muted" style="font-size:13px;text-align:right;white-space:nowrap;font-variant-numeric:tabular-nums"></span></div><p class="muted" style="margin:8px 0 0;font-size:13px" id="ckFound"></p><div id="ckRes"></div>',
    actions: [{ label: "Close" }] });
  const info = m.body.querySelector("#ckInfo"), bar = m.body.querySelector("#ckBar"), nTxt = m.body.querySelector("#ckN"), foundTxt = m.body.querySelector("#ckFound"), resBox = m.body.querySelector("#ckRes");
  m.shows = () => list.some(isPrivLink);
  const startBtn = () => m.setActions([{ label: "Close" }, { label: "Start", cls: "pri", keep: true, fn: run }]);
  info.textContent = "Looks at " + plural(list.length, "link") + (query ? " in this search" : view.t !== "all" ? " in “" + viewTitle() + "”" : "") + " and marks the ones that no longer answer." + (NATIVE ? "" : " (In the browser a check only sees whether a site answers at all.)");
  if (!list.length) { info.textContent = "There are no links to check here."; return; }
  // the count and the found line are there from the start, at their full width, so nothing in the box moves once it runs
  nTxt.style.minWidth = (String(list.length).length * 2 + 3) + "ch";
  nTxt.textContent = "0 / " + list.length; foundTxt.textContent = "0 found";
  startBtn();
  async function run(){
    let cancelled = false, halt; const halted = new Promise(go => halt = go);   // each run has its own, so pages still loading from a stopped one change nothing
    resBox.innerHTML = ""; let done = 0, lost = false, found = 0; bar.style.width = "0"; foundTxt.textContent = "0 found"; const total = list.length; nTxt.textContent = "0 / " + total; const queue = [...list], again = [];
    // Stop says so first and tidies up after the screen has drawn it, so the tap always shows straight away
    m.setActions([{ label: "Stop", keep: true, fn: (mm, b) => {
      cancelled = true; nat("stopLooks");
      b.disabled = true; info.textContent = "Stopped after " + done + " of " + total + ".";
      requestAnimationFrame(() => setTimeout(halt));
    } }]);
    const stopped = () => cancelled || m.closed;
    const step = l => { if (isDead(l)) foundTxt.textContent = ++found + " found"; done++; bar.style.width = Math.round(done / total * 100) + "%"; nTxt.textContent = done + " / " + total; if (done % 8 === 0) persist(); };
    // the closer look at a failed link runs on the side (it has its own limit), so a slow page holds nothing else up
    const looking = new Set(); let closing = false;
    const lookAt = (l, r, then) => {
      const p = steadyLook(l, r, stopped).then(f => {
        looking.delete(p);
        if (cancelled || m.closed || lost || !byId(l.id)) return;
        applyCheck(l, f); step(l); if (then) then();
        if (closing && looking.size) info.textContent = "Taking a closer look at " + plural(looking.size, "link") + "…";
      });
      looking.add(p);
    };
    const worker = async () => {
      while (queue.length && !cancelled && !m.closed) {
        const l = queue.shift();
        const r = await steadyCheck(l, stopped);
        if (stopped()) break;
        if (!byId(l.id)) continue;
        if (noAnswer(r)) again.push(l); else if (applyCheck({ url: l.url }, r).ok && !r.doubt && +r.code < 400) { applyCheck(l, r); step(l); } else lookAt(l, r);
      }
    };
    const many = NATIVE ? 20 : 2;
    await Promise.race([Promise.all(Array.from({ length: many }, worker)), halted]);
    // no answer is not proof: each of those gets a second try before it is marked
    let next = 0, left = again.length;
    const retry = async () => {
      while (next < again.length && !lost && !cancelled && !m.closed) {
        const i = next++, l = again[i];
        if (i % 25 === 0 && !(await steadyOnline(stopped))) { lost = true; return; }
        const r = await steadyCheck(l, stopped);
        if (stopped()) return;
        if (!byId(l.id)) continue;
        if (noAnswer(r) && !(await steadyOnline(stopped))) { lost = true; return; }
        if (lost || cancelled || m.closed) return;
        lookAt(l, r, () => { if (!closing) info.textContent = "Trying " + plural(--left, "link") + " again…"; });
      }
    };
    if (left && !cancelled && !m.closed) { info.textContent = "Trying " + plural(left, "link") + " again…"; await Promise.race([Promise.all(Array.from({ length: many }, retry)), halted]); }
    if (looking.size && !lost && !cancelled && !m.closed) {
      closing = true; info.textContent = "Taking a closer look at " + plural(looking.size, "link") + "…";
      await Promise.race([Promise.all(looking), halted]);
    }
    persist(); render();
    if (m.closed) return;
    const bad = list.filter(l => byId(l.id) && isDead(l)), moved = list.filter(l => byId(l.id) && isMoved(l));
    info.textContent = lost ? "The connection dropped" + (netErr ? " (" + netErr + ")" : "") + ", so it stopped after " + done + " of " + total + ". The rest are as they were." : cancelled ? "Stopped after " + done + " of " + total + "." : "Done. " + (bad.length ? plural(bad.length, "link") + " not working" : "Every link answered") + (moved.length ? ", " + moved.length + " with a new address." : ".");
    const twinOf = sameAsAll();
    resBox.innerHTML = bad.concat(moved).slice(0, 150).map(l => {
      const twin = isMoved(l) ? twinOf(l, l.st.to) : null;
      const why = twin ? "Already saved as “" + (twin.title || domain(twin.url)) + "”" : isMoved(l) ? "Now at " + l.st.to : (l.st.e || domain(l.url));
      return '<div class="res" data-id="' + l.id + '"><div class="rb"><b>' + esc(l.title || domain(l.url)) + '</b><span>' + esc(why) + '</span></div>' + (isMoved(l) ? '<span class="pill moved">New address</span><button class="btn sm" data-fix="' + l.id + '">' + (twin ? "Merge" : "Update") + '</button>' : '<span class="pill bad">' + (l.st.c || "Dead") + '</span><button class="btn sm danger" data-del="' + l.id + '">Delete</button>') + '</div>';
    }).join("");
    m.setActions([{ label: "Close" }, bad.length ? { label: "Show dead links", cls: "pri", fn: () => { query = ""; setView("dead"); } } : { label: "Check again", cls: "pri", keep: true, fn: run }]);
  }
  m.body.addEventListener("click", e => {
    const f = e.target.closest("[data-fix]"), d = e.target.closest("[data-del]");
    if (f) { const l = byId(f.dataset.fix); if (l && l.st) { moveLink(l, l.st.to); f.closest(".res").remove(); } }
    if (d) { const l = byId(d.dataset.del); if (l) { trashLinks([l]); db.links = db.links.filter(x => x.id !== l.id); persist(); render(); d.closest(".res").remove(); toast("Deleted"); } }
  });
}

// ---- duplicates ----
function dupGroups(){
  const m = new Map();
  db.links.forEach(l => { const k = (isPrivLink(l) ? "p " : "") + normKey(l.url); if (!m.has(k)) m.set(k, []); m.get(k).push(l); });
  return [...m.values()].filter(g => g.length > 1);
}
function mergeGroup(g){
  const sorted = [...g].sort((a, b) => a.added - b.added), keep = sorted[0];
  sorted.slice(1).forEach(o => {
    o.tags.forEach(t => { if (!hasTag(keep, t)) keep.tags.push(t); });
    if (o.note && o.note !== keep.note) keep.note = keep.note ? keep.note + "\n\n" + o.note : o.note;
    if (!keep.title && o.title) keep.title = o.title;
    if (!keep.img && o.img) keep.img = o.img;
    if (!keep.icon && o.icon) keep.icon = o.icon;
    ["pic", "ico", "desc", "cv"].forEach(f => { if (!keep[f] && o[f]) keep[f] = o[f]; });
    if (keep.openIn === "default" && o.openIn) keep.openIn = o.openIn;
    if (keep.hue == null && o.hue != null) keep.hue = o.hue;
    setFolders(keep, fids(keep).concat(fids(o)));
    keep.pin = keep.pin || o.pin; keep.later = keep.later || o.later; keep.read = keep.later ? (keep.read && (o.later ? o.read : true)) : false;
    keep.n += o.n; keep.opened = Math.max(keep.opened, o.opened);
    db.links = db.links.filter(x => x.id !== o.id);
  });
}
function dupesDialog(){
  const groups = dupGroups();
  if (!groups.length) { modal({ title: "Find duplicates", body: '<div class="empty" style="padding:30px 0 10px">' + EMPTY_ART + '<h2>No duplicates</h2><p>Every link in your library is saved once. Addresses that differ only by tracking parts, a trailing slash or “www” count as the same.</p></div>', actions: [{ label: "Close", cls: "pri" }] }); return; }
  const m = modal({ title: "Find duplicates", wide: true, body: '', actions: [] });
  m.shows = () => db.links.some(isPrivLink);
  function draw(){
    const gs = dupGroups();
    if (!gs.length) { m.close(); toast("No duplicates left"); return; }
    m.body.innerHTML = '<p class="muted" style="margin:6px 0">' + plural(gs.length, "address") + ' saved more than once. Merging keeps the oldest copy and combines the tags and notes.</p>' + gs.map((g, i) => '<div class="group" data-g="' + i + '"><div class="gh"><span>' + esc(domain(g[0].url)) + '</span><button class="btn sm pri" data-merge="' + i + '">Merge ' + g.length + '</button></div>' +
      g.map(l => '<div class="res"><div class="rb"><b>' + esc(l.title || domain(l.url)) + '</b><span>' + esc(l.url) + '</span></div><span class="muted" style="font-size:12.5px">' + esc(ago(l.added)) + '</span></div>').join("") + '</div>').join("");
    m.setActions([{ label: "Close" }, { label: "Merge all", cls: "pri", fn: () => { const n = gs.length; withUndo("Merged " + plural(n, "duplicate"), () => gs.forEach(mergeGroup)); } }]);
    m._groups = gs;
  }
  draw();
  m.body.addEventListener("click", e => {
    const b = e.target.closest("[data-merge]"); if (!b) return;
    const g = m._groups[+b.dataset.merge]; if (!g) return;
    withUndo("Merged " + g.length + " copies", () => mergeGroup(g)); draw();
  });
}
