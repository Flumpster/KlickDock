"use strict";
// ---- Google Drive sync ----
// One file in the app's own hidden Drive folder, locked with the sync password before it leaves the device (the same format as an encrypted
// backup, so Import can open it too). Each sync compares this device and the cloud copy with what they looked like last time (only short
// fingerprints of that are kept), so a change or a delete on one device reaches the other without one side overwriting the other.
const SKEY = "kdsync", SFILE = "klickdock-sync.json", SMARK = "same-install";
// settings that belong to one device only
const SY_LOCAL = ["lastBackup", "lastFolder", "vaultSynced", "vaultPhoneOff", "fullscreen", "splashUntil", "introDone"];
function syState(){ try { return JSON.parse(lsGet(SKEY, "") || "null") || {}; } catch (e) { return {}; } }
function sySave(s){ lsKeep(SKEY, JSON.stringify(s)); }
const syOn = () => !!syState().on;

// the same data always gives the same text, whatever order the keys were added in
function syStable(v){
  if (Array.isArray(v)) return "[" + v.map(syStable).join(",") + "]";
  if (v && typeof v === "object") return "{" + Object.keys(v).filter(k => v[k] !== undefined).sort().map(k => JSON.stringify(k) + ":" + syStable(v[k])).join(",") + "}";
  return JSON.stringify(v === undefined ? null : v);
}
function syHash(v){
  const s = syStable(v); let a = 0xdeadbeef, b = 0x41c6ce57;
  for (let i = 0; i < s.length; i++) { const c = s.charCodeAt(i); a = Math.imul(a ^ c, 2654435761); b = Math.imul(b ^ c, 1597334677); }
  a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909);
  b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
  return (b >>> 0).toString(36) + (a >>> 0).toString(36);
}
// opening or checking a link isn't an edit
const syLinkSig = l => syHash(Object.assign({}, l, { n: 0, opened: 0, st: null }));
// only what a person can edit. A picture, icon or drawn cover the app put in by itself isn't an edit either
const syOwnSig = l => syHash(SY_EDIT.map(k => l[k]));
const syMap = (list, sig) => { const o = {}; list.forEach(x => { o[x.id] = sig(x); }); return o; };

// ---- when a link or folder was last edited ----
// Kept on each one as mt, so that when both devices changed the same thing the newer edit wins. Only what a person can edit counts:
// pictures and titles the app fetches by itself, opens and link checks don't.
const SY_EDIT = ["url", "title", "tags", "note", "folder", "xf", "pin", "later", "read", "noimg", "ico", "pic", "hue", "openIn", "name", "parent"];
let sySeen = new Map();
const syShort = v => typeof v === "string" && v.startsWith("data:") ? v.length + v.slice(-80) : v;
function syStamp(){
  db.links.concat(db.folders).forEach(x => {
    const s = JSON.stringify(SY_EDIT.map(k => syShort(x[k]))), was = sySeen.get(x.id);
    if (was !== undefined && was !== s) x.mt = now();
    sySeen.set(x.id, s);
  });
}
// start over from what is here now, without counting any of it as an edit
function sySeed(){ sySeen = new Map(); syStamp(); }
const syWhen = x => x.mt || x.updated || 0;

// Three-way merge of two lists of things with ids. base is { id: fingerprint } from the last sync, or null the first time.
// Changed on one side only: that side wins. Changed on both: the newer edit wins. Deleted on one side and untouched on the other: stays deleted.
function syMerge(mine, theirs, base, sig, order, own){
  const L = new Map(mine.map(x => [x.id, x])), R = new Map(theirs.map(x => [x.id, x]));
  const keep = new Map();
  new Set([...L.keys(), ...R.keys()]).forEach(id => {
    const l = L.get(id), r = R.get(id), b = base ? base[id] : undefined;
    if (l && r) {
      let mineNew = b === undefined || sig(l) !== b, theirsNew = b === undefined || sig(r) !== b;
      // an edit by hand on one side beats something the app filled in by itself on the other
      if (mineNew && theirsNew && own && own[id] !== undefined) { const m = syOwnSig(l) !== own[id], t = syOwnSig(r) !== own[id]; if (m !== t) { mineNew = m; theirsNew = t; } }
      keep.set(id, mineNew !== theirsNew ? (theirsNew ? r : l) : syWhen(r) > syWhen(l) ? r : l);
    }
    else if (l) { if (b === undefined || (own && own[id] !== undefined ? syOwnSig(l) !== own[id] : sig(l) !== b)) keep.set(id, l); }
    else if (b === undefined || (own && own[id] !== undefined ? syOwnSig(r) !== own[id] : sig(r) !== b)) keep.set(id, r);
  });
  // the other side's order counts only when this device hasn't reordered anything since last time
  const known = list => syHash(list.map(x => x.id).filter(id => base && base[id] !== undefined && L.has(id) && R.has(id)));
  const theirsFirst = !!(base && order && known(mine) === order && known(theirs) !== order);
  const first = theirsFirst ? theirs : mine, second = theirsFirst ? mine : theirs;
  const out = first.filter(x => keep.has(x.id)).map(x => x.id), have = new Set(out);
  let after = -1;
  second.forEach(x => {
    if (!keep.has(x.id)) return;
    if (have.has(x.id)) { after = out.indexOf(x.id); return; }
    out.splice(++after, 0, x.id); have.add(x.id);
  });
  return out.map(id => keep.get(id));
}
// Two copies of one link become one. "wins" is for this device's own copy, which keeps everything about it as it was here.
// Otherwise it only fills the gaps.
const SY_OWN = ["title", "desc", "pic", "img", "ico", "icon", "cv", "note", "openIn", "added"];
function syCarry(to, from, wins){
  SY_OWN.forEach(k => { if (from[k] && (wins || !to[k])) to[k] = from[k]; });
  if (from.hue != null && (wins || to.hue == null)) to.hue = from.hue;
  if (wins) to.noimg = !!from.noimg;
  to.tags = [...new Set((to.tags || []).concat(from.tags || []))];
  to.pin = !!(to.pin || from.pin); to.later = !!(to.later || from.later);
  to.n = Math.max(to.n || 0, from.n || 0); to.opened = Math.max(to.opened || 0, from.opened || 0);
}
// With nothing remembered about a link from an earlier sync, there is no telling a removed picture from one that never got here,
// so a copy without a picture or icon never takes away the other's. One removed on purpose (noimg) stays removed.
function syFill(out, mine, theirs, base){
  const L = new Map(mine.map(x => [x.id, x])), R = new Map(theirs.map(x => [x.id, x]));
  out.forEach(l => {
    const a = L.get(l.id), b = R.get(l.id);
    if (!a || !b || (base && base[l.id] !== undefined)) return;
    (l.noimg ? ["ico", "icon", "cv"] : ["pic", "img", "ico", "icon", "cv"]).forEach(k => { l[k] = l[k] || a[k] || b[k]; });
  });
  return out;
}
// The same folder or link added separately on two devices would show twice, so they become one.
function syDedupe(folders, links, base, mine, theirs, lossless){
  const old = (kind, id) => !!(base && base[kind] && base[kind][id] !== undefined);
  const swap = new Map();
  for (let again = true; again;) {
    again = false;
    const seen = new Map();
    folders = folders.filter(f => {
      const k = (f.parent || "") + "\n" + f.name.toLowerCase(), e = seen.get(k);
      if (!e || old("folders", f.id)) { if (!e) seen.set(k, f); return true; }
      swap.set(f.id, e.id); again = true; return false;
    }).map(f => swap.has(f.parent) ? Object.assign({}, f, { parent: swap.get(f.parent) }) : f);
  }
  const to = id => { let i = id, n = 0; while (swap.has(i) && n++ < 20) i = swap.get(i); return i; };
  // The same address under one copy found only here and one found only in the cloud is one link, however old either is
  // (a library Android brought back after a reinstall is full of old ones). Two copies held on the same side stay two.
  const side = l => !mine || !theirs ? "" : mine.has(l.id) ? (theirs.has(l.id) ? "" : "here") : "there";
  const waiting = new Map();
  links.forEach(l => { if (side(l) !== "here") return; const k = normKey(l.url); if (!waiting.has(k)) waiting.set(k, []); waiting.get(k).push(l); });
  const gone = new Set(), same = new Set();
  links.forEach(c => {
    if (side(c) !== "there") return;
    const all = waiting.get(normKey(c.url)); if (!all || !all.length) return;
    const i = all.findIndex(l => l.title === c.title), l = all.splice(i < 0 ? 0 : i, 1)[0];
    // the newer edit counts when both have something, and a gap never replaces anything
    const wins = syWhen(l) >= syWhen(c);
    // the Private folder has no Trash to hold the other copy, so two different notes are joined and nothing written is lost
    const notes = lossless && l.note && c.note && !l.note.includes(c.note) && !c.note.includes(l.note) ? c.note + "\n\n" + l.note : lossless && (l.note || "").length > (c.note || "").length ? l.note : lossless ? c.note : null;
    syCarry(c, l, wins);
    if (notes !== null) c.note = notes || "";
    if (wins) { c.folder = l.folder; c.xf = (l.xf || []).slice(); }
    gone.add(l.id);
    // nothing of this copy is missing from the one that stays, so it doesn't need keeping in Trash
    if (["title", "desc", "note", "pic"].every(k => !l[k] || l[k] === c[k])) same.add(l.id);
  });
  links = links.filter(l => !gone.has(l.id));
  links.forEach(l => { if (l.folder) l.folder = to(l.folder); l.xf = (l.xf || []).map(to); });
  return { folders, links, same };
}
// one value: whoever changed it since last time, this device when both did
function syPick(l, r, b, fresh){
  if (r === undefined || r === null) return l;
  if (l === undefined || l === null) return r;
  if (b === undefined) return fresh ? r : l;
  return syHash(l) === b && syHash(r) !== b ? r : l;
}

// ---- the passwords ----
// The vault stays locked by its own master password inside the synced file. When both devices changed it, the items can only be
// combined while it is unlocked here. Until then neither copy is touched.
const syVaultSig = e => e ? syHash({ salt: e.salt, iter: e.iter, wrap: e.wrap, data: e.data, rec: e.rec }) : "";
async function syVault(theirs, st){
  const mine = await vaultBackupEnv(), base = st.base || {};
  const done = (env, write) => ({ env, write, sig: syVaultSig(env), items: VAULT.open && VAULT.data ? syMap(VAULT.data.items, syHash) : base.vitems, note: "" });
  if (st.vforce === "mine" && mine) return done(mine);
  if (st.vforce === "cloud" && theirs) return done(theirs, theirs);
  if (!theirs) return done(mine);
  if (!mine) return st.vgone && syVaultSig(theirs) === base.vault ? done(null) : done(theirs, theirs);
  const m = syVaultSig(mine), t = syVaultSig(theirs);
  if (m === t) return done(mine);
  if (m === base.vault) return done(theirs, theirs);
  // a password made on this device with nothing saved under it yet gives way to the set already on Drive
  if (mine.empty && !base.vault) return done(theirs, theirs);
  if (t === base.vault) return done(mine);
  if (VAULT.open) {
    let data = null;
    try { data = JSON.parse(await vDec(VAULT.key, theirs.data)); } catch (e) {}
    if (data && Array.isArray(data.items)) {
      vDropOld(data.items);
      VAULT.data.items = syMerge(VAULT.data.items, data.items, base.vitems || null, syHash);
      VAULT.data.folders = syMerge(VAULT.data.folders || [], data.folders || [], null, syHash);
      await vaultSave();
      const now2 = await vaultBackupEnv();
      // a master password changed on the other device comes across with it
      if (syHash(now2.wrap) === base.vwrap && syHash(theirs.wrap) !== base.vwrap) Object.assign(now2, { salt: theirs.salt, iter: theirs.iter, wrap: theirs.wrap });
      // and so does a new recovery code
      if (theirs.rec && (!now2.rec || (syHash(now2.rec) === base.vrec && syHash(theirs.rec) !== base.vrec))) now2.rec = theirs.rec;
      return done(now2, now2);
    }
  }
  // open and still not combined means the two were made separately, which only the person can settle
  return { env: theirs, write: null, sig: base.vault, items: base.vitems, held: true, split: VAULT.open,
    note: VAULT.open ? "Your passwords aren’t syncing. This device and Google Drive have two separate sets, so choose which to keep." : "" };
}

// ---- Google Drive ----
const DRIVE = {
  async token(interactive){ return ask("driveToken", [!!interactive], () => ({ err: "Google sign-in only works in the app" }), 300000); },
  async call(url, opt, again){
    const tk = await this.token(false);
    if (!tk || !tk.t) throw new Error("signin");
    const r = await fetch(url, Object.assign({}, opt, { headers: Object.assign({ Authorization: "Bearer " + tk.t }, (opt && opt.headers) || {}) }));
    if (r.status === 401 && !again) { nat("driveClearToken", tk.t); return this.call(url, opt, true); }
    if (!r.ok && !(r.status === 404 && opt && opt.method === "DELETE")) throw new Error("Google Drive answered " + r.status);
    return r;
  },
  async find(){
    const r = await this.call("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&orderBy=modifiedTime%20desc&fields=files(id,version)&q=" + encodeURIComponent("name='" + SFILE + "'"));
    return ((await r.json()).files || [])[0] || null;
  },
  async get(id){ return (await this.call("https://www.googleapis.com/drive/v3/files/" + id + "?alt=media")).text(); },
  // resumable upload, because the simple kind stops at 5 MB and card pictures can pass that
  async put(id, text){
    const start = await this.call("https://www.googleapis.com/upload/drive/v3/files" + (id ? "/" + id : "") + "?uploadType=resumable&fields=id,version",
      { method: id ? "PATCH" : "POST", headers: { "Content-Type": "application/json; charset=UTF-8" }, body: JSON.stringify(id ? {} : { name: SFILE, parents: ["appDataFolder"] }) });
    const to = start.headers.get("Location");
    if (!to) throw new Error("Google Drive didn’t accept the upload");
    return (await this.call(to, { method: "PUT", headers: { "Content-Type": "application/octet-stream" }, body: text })).json();
  },
  async remove(id){ await this.call("https://www.googleapis.com/drive/v3/files/" + id, { method: "DELETE" }); }
};

// ---- one sync ----
function syPassSeal(p){ const s = nat("privSeal", p); return typeof s === "string" && s ? s : p; }
function syPassOpen(s){ return s && s.slice(0, 3) === "k1." ? String(nat("privOpen", s) || "") : String(s || ""); }
function sySettings(){ const o = Object.assign({}, db.settings); SY_LOCAL.forEach(k => delete o[k]); return o; }
// what this device holds right now. priv is null when this phone can't read its private folder.
function syLocal(){
  let priv = privOpen ? db.links.filter(isPrivLink) : loadPriv();
  if (privBad) priv = null;
  return { folders: db.folders.filter(f => f.id !== PRIV), links: db.links.filter(l => !isPrivLink(l)), priv, settings: sySettings(), shield: shieldNow() || null };
}
const sySent = (d, vsig) => syHash([d.folders, d.links.map(syLinkSig), d.priv && d.priv.map(syLinkSig), d.settings, d.shield, vsig]);
// Don't change the library under an open editor or a selection.
const syBusyUi = () => modals.length || selecting || document.querySelector(".vedit") || folderReordering;

// A folder's full name from the top, which stays the same when a sync swaps its id for the other device's.
function syPath(id){
  const out = [];
  for (let f = folderById(id), n = 0; f && n < 20; f = folderById(f.parent), n++) out.unshift(f.name.toLowerCase());
  return out.join("\n");
}
// puts the merged result into the app, keeping the same link objects so nothing that holds one is left behind
function syApply(out, mine){
  const was = new Map(db.links.map(l => [l.id, l]));
  const own = l => was.has(l.id) ? Object.assign(was.get(l.id), l) : l;
  const stays = new Set(out.links.map(l => l.id)), privStays = new Set((out.priv || []).map(l => l.id));
  trashLinks(mine.links.filter(l => !stays.has(l.id) && !privStays.has(l.id) && !(out.same && out.same.has(l.id))));
  let priv = db.links.filter(isPrivLink), saved = true;
  if (out.priv && mine.priv && syStable(out.priv) !== syStable(mine.priv)) {
    if (privOpen) priv = out.priv.map(own);
    else saved = privWrite(out.priv);
  }
  db.links = out.links.map(own).concat(privOpen ? priv : []);
  const at = view.t === "folder" && view.id !== PRIV ? syPath(view.id) : null;
  db.folders = out.folders.concat(db.folders.filter(f => f.id === PRIV));
  // the folder on screen may have been joined with the same one from the other device, or deleted there
  if (at !== null && !folderById(view.id)) {
    const same = db.folders.find(f => syPath(f.id) === at);
    view = same ? { t: "folder", id: same.id } : { t: "all", id: "" };
  }
  const set = syStable(out.settings) !== syStable(mine.settings);
  if (set) Object.assign(db.settings, out.settings);
  if (out.shield && syStable(out.shield) !== syStable(mine.shield)) restoreShield(out.shield, true);
  if (set) applySettings();
  sySeed();   // what came from the other device keeps its own edit times
  if (privOpen && mine.priv) saved = privWrite(priv);
  persist(); render();
  return saved;
}
// The Private folder was started again or filled from a backup, so what it held at the last sync no longer says anything.
function syForgetPriv(){
  const st = syState(); if (!st.base) return;
  delete st.base.priv; delete st.base.pown; st.sent = ""; sySave(st);
}

let syRunning = null, syTimer = 0, syNote = () => {};
function syncSoon(ms){ if (!syOn()) return; clearTimeout(syTimer); syTimer = setTimeout(() => syncNow(false), ms); }
function syncNow(manual){
  if (syRunning) { if (!manual) syncSoon(10000); return syRunning; }
  const mark = awayMark();
  syRunning = syRun(manual).catch(e => {
    const st = syState(); if (!st.on) return;
    // cut off by leaving the app, not a real fault: run it again on the way back
    if (awayMark() !== mark) { awake(() => false).then(() => syncSoon(500)); return; }
    const msg = String((e && e.message) || e);
    st.err = msg === "signin" ? "Google needs you to sign in again." : msg === "pass" ? "The sync password no longer opens the cloud copy." : /fetch|network/i.test(msg) ? "No connection. It will try again." : msg;
    st.need = msg === "signin" || msg === "pass" ? msg : "";
    sySave(st);
  }).then(() => { syRunning = null; syNote(); });
  syNote();
  return syRunning;
}
async function syRun(manual, again){
  let st = syState();
  if (!st.on || dbUnsafe) return;
  if (!manual && syBusyUi()) { syncSoon(10000); return; }
  const pass = syPassOpen(st.pass); if (!pass) throw new Error("pass");
  const file = await DRIVE.find();
  if (file && String(file.version) === st.ver && !st.vforce && !st.held) {
    const env = await vaultBackupEnv();
    if (sySent(syLocal(), syVaultSig(env)) === st.sent) { st.last = now(); st.err = st.need = ""; sySave(st); return; }
  }
  let theirs = null;
  if (file) {
    const raw = JSON.parse(await DRIVE.get(file.id));
    try { theirs = JSON.parse(await decryptText(raw, pass)); } catch (e) { throw new Error("pass"); }
  }
  st = syState(); if (!st.on) return;
  const vault = await syVault(theirs && theirs.vault, st);
  if (!manual && syBusyUi()) { syncSoon(10000); return; }
  // from here to syApply nothing waits, so no edit can slip in between
  const mine = syLocal();
  let base = st.base || null;
  // a library that came up empty with nothing in the trash was lost, not deleted, so it mustn't delete the cloud copy
  if (base && !mine.links.length && !db.trash.length && Object.keys(base.links || {}).length > 3) base = null;
  const fresh = !base && !mine.links.length && !mine.folders.length;
  let out = { folders: mine.folders, links: mine.links, priv: mine.priv, settings: mine.settings, shield: mine.shield };
  let privSaved = true, had = null;
  if (theirs) {
    const clean = fixData({ folders: theirs.folders, links: theirs.links });
    const folders = syMerge(mine.folders, clean.folders, base && base.folders, syHash, base && base.forder);
    // links are copied so that tidying them up can't touch the library before it is applied
    const links = syMerge(mine.links, clean.links, base && base.links, syLinkSig, base && base.order, base && base.own).map(l => Object.assign({}, l));
    syFill(links, mine.links, clean.links, base && base.links);
    links.forEach(l => { const a = mine.links.find(x => x.id === l.id), b = clean.links.find(x => x.id === l.id); if (a && b) { l.n = Math.max(a.n, b.n); l.opened = Math.max(a.opened, b.opened); } });
    const d = syDedupe(folders, links, base, new Set(mine.links.map(l => l.id)), new Set(clean.links.map(l => l.id)));
    // joining for the first time, this device's order stays and only what is new goes after it
    if (!base) {
      const at = new Map(mine.links.map((l, i) => [normKey(l.url), i]));
      const place = l => at.has(normKey(l.url)) ? at.get(normKey(l.url)) : at.size;
      d.links.sort((a, b) => place(a) - place(b));
    }
    const tidy = fixData({ folders: d.folders, links: d.links });
    const theirPriv = (theirs.priv || []).map(fixLink).filter(Boolean).map(l => Object.assign(l, { folder: PRIV }));
    const settings = {};
    new Set(Object.keys(mine.settings).concat(Object.keys(theirs.settings || {}))).forEach(k => {
      if (SY_LOCAL.includes(k)) return;
      const v = syPick(mine.settings[k], (theirs.settings || {})[k], base && base.settings && base.settings[k], fresh);
      if (v !== undefined) settings[k] = v;
    });
    // the same private link saved separately on both becomes one too
    let priv = theirPriv;
    if (mine.priv) {
      const both = syFill(syMerge(mine.priv, theirPriv, base && base.priv, syLinkSig, null, base && base.pown).map(l => Object.assign({}, l)), mine.priv, theirPriv, base && base.priv);
      priv = syDedupe([], both, base && { links: base.priv }, new Set(mine.priv.map(l => l.id)), new Set(theirPriv.map(l => l.id)), true).links;
      if (!base) {
        const at = new Map(mine.priv.map((l, i) => [normKey(l.url), i]));
        const place = l => at.has(normKey(l.url)) ? at.get(normKey(l.url)) : at.size;
        priv.sort((a, b) => place(a) - place(b));
      }
    }
    out = { same: d.same, folders: tidy.folders, links: tidy.links, priv,
      settings, shield: syPick(mine.shield, theirs.shield, base ? base.shield : undefined, fresh) };
    had = mine.priv && syMap(mine.priv, syLinkSig);
    privSaved = syApply(out, mine);
  }
  if (vault.write) {
    if (VAULT.open && syVaultSig(await vaultBackupEnv()) !== vault.sig) vaultLock();
    const cur = vaultEnvRead();
    vaultWrite(Object.assign({}, vault.write, { quick: cur && cur.salt === vault.write.salt ? cur.quick : null }));
    render();
  }
  const up = { app: "KlickDock", v: 2, saved: now(), folders: out.folders, links: out.links, priv: out.priv || [], vault: vault.env || undefined, settings: out.settings, shield: out.shield || undefined };
  const upSig = sySent({ folders: up.folders, links: up.links, priv: up.priv, settings: up.settings, shield: out.shield }, syVaultSig(vault.env));
  const theirSig = theirs && sySent({ folders: theirs.folders || [], links: theirs.links || [], priv: theirs.priv || [], settings: theirs.settings, shield: theirs.shield || null }, syVaultSig(theirs.vault));
  let ver = file && String(file.version), fid = file && file.id;
  if (upSig !== theirSig) {
    const text = await encryptText(JSON.stringify(up), pass);
    // the other device may have saved while this one was working
    const latest = await DRIVE.find();
    if (file && latest && String(latest.version) !== String(file.version) && !again) return syRun(manual, true);
    const res = await DRIVE.put(latest && latest.id, text);
    ver = String(res.version); fid = res.id;
  }
  const end = syState(); if (!end.on) return;
  const vsig = syVaultSig(await vaultBackupEnv());
  // What the next sync compares the Private folder against. There is none when this phone couldn't read it, or every link
  // would look deleted here. When saving it failed, only what really is on this phone counts.
  const privBase = sig => mine.priv ? syMap((out.priv || []).filter(l => privSaved || had[l.id] === syLinkSig(l)), sig) : undefined;
  Object.assign(end, {
    ver, fid, last: now(), err: "", need: "", vnote: vault.note, held: !!vault.held, split: !!vault.split, vforce: "", vgone: false,
    sent: sySent(out, vsig),
    base: {
      folders: syMap(out.folders, syHash), forder: syHash(out.folders.map(f => f.id)),
      links: syMap(out.links, syLinkSig), own: syMap(out.links, syOwnSig), order: syHash(out.links.map(l => l.id)),
      priv: privBase(syLinkSig), pown: privBase(syOwnSig),
      settings: Object.keys(out.settings).reduce((o, k) => { o[k] = syHash(out.settings[k]); return o; }, {}),
      shield: out.shield ? syHash(out.shield) : undefined,
      vault: vault.sig, vitems: vault.items, vwrap: vault.env && !vault.held ? syHash(vault.env.wrap) : (st.base && st.base.vwrap), vrec: vault.env && vault.env.rec && !vault.held ? syHash(vault.env.rec) : (st.base && st.base.vrec)
    }
  });
  sySave(end);
}
// called whenever the library or the passwords are saved
function syncDirty(){ syncSoon(15000); }
// passwords left waiting are combined as soon as the vault is opened
function syncUnlocked(){
  if (!syOn() || !syState().held) return;
  Promise.resolve(syRunning).then(() => syncNow(true)).then(() => { const st = syState(); if (st.on && !st.held && !st.err) toast("Passwords synced"); });
}
function syncVaultGone(){ const st = syState(); if (st.on) { st.vgone = true; sySave(st); } }

// ---- turning it on, and the sync window ----
let syTurning = false;
// Google can take a few seconds to answer, so more taps in the meantime do nothing
async function syTurnOn(btn){
  if (syTurning) return;
  syTurning = true;
  const label = btn && (btn.querySelector("b") || btn), was = label && label.textContent;
  if (label) { btn.disabled = true; label.textContent = "Signing in…"; }
  try { await syDoTurnOn(); }
  finally { syTurning = false; if (label) { btn.disabled = false; label.textContent = was; } }
}
async function syDoTurnOn(){
  const tk = await DRIVE.token(true);
  if (!tk || !tk.t) { if (tk && tk.err !== "cancelled") toast(tk.err || "Couldn’t sign in to Google", { ms: 6000 }); return; }
  let file, fetched = null;
  const lost = e => { toast("Couldn’t reach Google Drive. " + e.message, { ms: 6000 }); };
  try { file = await DRIVE.find(); }
  catch (e) { lost(e); return; }
  let pass = null;
  if (file) {
    // the cloud copy comes down while the password is being typed
    fetched = DRIVE.get(file.id).then(JSON.parse);
    fetched.catch(() => {});
    let gone = null;
    pass = await askPass("Open your synced data", "There’s already a copy in your Google Drive. Type its sync password to bring it to this device.", false, "Turn on sync", async p => {
      let raw;
      try { raw = await fetched; } catch (e) { gone = e; return ""; }
      try { await decryptText(raw, p); return ""; } catch (e) { return "That password didn’t open it. Try again."; }
    });
    if (gone) { lost(gone); return; }
  } else pass = await askPass("Choose a sync password", "Your library goes in KlickDock’s own hidden folder in your Google Drive, locked with this password before it leaves this device. Use at least 10 characters. Nobody can recover it if you forget it.", true, "Turn on sync");
  if (!pass) return;
  const old = syState(), fresh = !old.on;
  // Android can bring this memory back after a reinstall beside an older library, which would then pass for newer edits.
  // The key that sealed the mark doesn't survive a reinstall, so a memory that came back that way is dropped.
  const ours = syPassOpen(old.mark) === SMARK;
  sySave({ on: true, pass: syPassSeal(pass), mark: syPassSeal(SMARK), base: ours && old.base && old.fid === (file && file.id) ? old.base : null, fid: file && file.id });
  syNote();
  if (fresh) toast("Syncing…");
  await syncNow(true);
  if (!syState().err) toast("Sync is on");
  else if (fresh) syncDialog();   // it shows what went wrong
}
// With sync off there is nothing to show, so it goes straight to Google and the password. The window is for sync that is on.
function syncDialog(btn){
  if (!syState().on) return syTurnOn(btn);
  const m = modal({ title: "Google Drive sync", body: '<div id="syBox"></div>', actions: [{ label: "Done", cls: "pri" }], onClose: () => { syNote = () => {}; } });
  const box = m.body.querySelector("#syBox");
  const item = (k, icon, title, sub, cls) => '<button class="mi tall' + (cls || "") + '" data-sy="' + k + '">' + icon + '<span class="mt"><b>' + title + '</b><i>' + sub + '</i></span></button>';
  syNote = () => {
    const st = syState();
    if (!st.on) return;
    box.innerHTML = '<p class="muted" style="margin:6px 0 0">' + (syRunning ? "Syncing…" : st.last ? "Last synced " + ago(st.last) + "." : "Not synced yet.") + '</p>' +
      (st.err && !syRunning ? '<p class="err" style="margin:8px 0 0">' + esc(st.err) + '</p>' : "") +
      (st.held && !st.split ? '<p class="muted" style="margin:8px 0 0">Your passwords will sync next time you open Passwords.</p>' : "") +
      (st.vnote ? '<p class="err" style="margin:8px 0 0">' + esc(st.vnote) + '</p>' : "") +
      '<div class="menu-list" style="margin-top:10px">' +
      (st.need ? item("on", IC.refresh, st.need === "pass" ? "Type the sync password again" : "Sign in again", "Picks up where it left off") : item("now", IC.refresh, "Sync now", "It also syncs on start and after changes")) +
      (st.split ? item("vmine", VIC.key, "Keep this device’s passwords", "Replaces the passwords in the cloud copy") + item("vcloud", IC.download, "Use the cloud passwords", "Replaces the passwords on this device", " danger") : "") +
      item("off", IC.x, "Turn off sync", "Your links stay on this device and the cloud copy stays in Drive") +
      item("wipe", IC.trash, "Delete the cloud copy", "Removes it from Google Drive and turns sync off", " danger") + '</div>';
  };
  box.addEventListener("click", async e => {
    const b = e.target.closest("[data-sy]"); if (!b) return;
    const k = b.dataset.sy;
    if (k === "on") syTurnOn(b);
    else if (k === "now") syncNow(true);
    else if (k === "off") { clearTimeout(syTimer); const st = syState(); sySave({ base: st.base, fid: st.fid, mark: st.mark }); m.close(); toast("Sync is off"); }   // kept so turning it on again picks up where it was
    else if (k === "vmine" || k === "vcloud") {
      if (!(await confirmBox("Passwords", k === "vmine" ? "Replace the passwords in the cloud with the ones on this device?" : "Replace the passwords on this device with the ones in the cloud?", "Replace", true))) return;
      const st = syState(); st.vforce = k === "vmine" ? "mine" : "cloud"; sySave(st);
      if (k === "vcloud") vaultLock();
      syncNow(true);
    } else if (k === "wipe") {
      if (!(await confirmBox("Delete the cloud copy?", "The synced data is removed from your Google Drive and sync is turned off here. What’s on this device stays.", "Delete", true))) return;
      m.close(); toast("Deleting the cloud copy…");
      try { let f; while ((f = await DRIVE.find())) await DRIVE.remove(f.id); } catch (er) { toast("Couldn’t delete it. " + er.message); return; }
      clearTimeout(syTimer); sySave({}); toast("Cloud copy deleted");
    }
  });
  syNote();
}
// An earlier version could swap this device's links for the cloud's when joining sync, leaving the originals in Trash.
// They are put back as they were, once, without anyone having to do anything.
function syMend(){
  const MENDED = "kdmend1";
  if (dbUnsafe || lsGet(MENDED, "")) return 0;   // a library that couldn't be read is tried again next time
  // only a great many links trashed in the same moment, nearly all still saved under another id, are that fault
  const T = (db.trash || []).slice(), batches = [];
  T.sort((a, b) => b.at - a.at).forEach(x => {
    const last = batches[batches.length - 1];
    if (last && last[last.length - 1].at - x.at < 2000) last.push(x); else batches.push([x]);
  });
  const live = new Map();
  db.links.filter(l => !isPrivLink(l)).forEach(l => { const k = normKey(l.url); if (!live.has(k)) live.set(k, []); live.get(k).push(l); });
  const pairs = [], used = new Set();
  batches.filter(b => b.length >= 20).forEach(b => {
    const found = [];
    // Trash holds them in the order they had here
    db.trash.filter(x => b.includes(x)).forEach(x => {
      const all = (live.get(normKey(x.l.url)) || []).filter(l => !used.has(l.id) && l.id !== x.l.id);
      const l = all.find(y => y.title === x.l.title) || all[0];
      if (l) { used.add(l.id); found.push({ x, l }); }
    });
    if (found.length >= b.length * 0.8) pairs.push(...found);
  });
  if (pairs.length) {
    // the old folder ids are gone, so each old folder is taken to be the one most of its links are in now
    const votes = new Map();
    pairs.forEach(p => { const f = p.x.l.folder; if (!f) return; if (!votes.has(f)) votes.set(f, new Map()); const v = votes.get(f); v.set(p.l.folder, (v.get(p.l.folder) || 0) + 1); });
    const now_ = new Map([...votes].map(([f, v]) => [f, [...v].sort((a, b) => b[1] - a[1])[0][0]]));
    pairs.forEach(p => {
      const old = p.x.l, folder = folderById(old.folder) ? old.folder : now_.get(old.folder);
      syCarry(p.l, old, true);
      p.l.pin = !!old.pin; p.l.later = !!old.later; p.l.read = !!old.read;
      if (folder && folderById(folder)) { p.l.folder = folder; p.l.xf = (p.l.xf || []).filter(x => x !== folder); }
      p.l.mt = now();
    });
    const at = new Map(pairs.map((p, i) => [p.l.id, i]));
    const place = l => at.has(l.id) ? at.get(l.id) : at.size;
    db.links.sort((a, b) => place(a) - place(b));
    const done = new Set(pairs.map(p => p.x));
    db.trash = db.trash.filter(x => !done.has(x));
    sySeed(); persist(); render();
    toast("Your links are back as they were");
  }
  lsKeep(MENDED, "1");
  return pairs.length;
}
function syncStart(){ syMend(); if (syOn()) syncSoon(2500); }
