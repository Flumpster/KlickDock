"use strict";
// ---- Google Drive sync ----
// One file in the app's own hidden Drive folder, locked with the sync password before it leaves the device. Own pictures and icons are files
// of their own beside it, sent once each and locked with a key that is only inside the main file. Each sync compares this device and the cloud copy with what they looked like last time (only short
// fingerprints of that are kept), so a change or a delete on one device reaches the other without one side overwriting the other.
const SKEY = "kdsync", SFILE = "klickdock-sync.json", SMARK = "same-install";
// settings that belong to one device only
const SY_LOCAL = ["lastBackup", "lastFolder", "vaultSynced", "auSort", "vaultPhoneOff", "fullscreen", "splashUntil", "introDone", "adblock", "noteFull"];
// How the library looks (cards or a list, the order, the app text) is kept for each device too, but unlike those above it is in backups
const syOwnLook = k => ["view", "views", "sort", "sorts", "recentSort", "themeDark", "themeLight"].includes(k) || /^t[A-Z]/.test(k);
function syState(){ try { return JSON.parse(lsGet(SKEY, "") || "null") || {}; } catch (e) { return {}; } }
function sySave(s){ lsKeep(SKEY, JSON.stringify(s)); syTopSoon(); }
const SPIC = "klickdock-pic";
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
const syLinkSig = l => syHash(Object.assign({}, picSlim(l), { n: 0, opened: 0, st: null }));
// only what a person can edit. A picture, icon or drawn cover the app put in by itself isn't an edit either
const syOwnSig = l => syHash(SY_EDIT.map(k => syEd(l, k)));
const syNoteSig = n => syHash(Object.assign({}, ntSlim(n), { mt: 0 }));
const syMap = (list, sig) => { const o = {}; list.forEach(x => { o[x.id] = sig(x); }); return o; };

// ---- when a link or folder was last edited ----
// Kept on each one as mt, so that when both devices changed the same thing the newer edit wins. Only what a person can edit counts:
// pictures and titles the app fetches by itself, opens and link checks don't.
const SY_EDIT = ["url", "title", "tags", "note", "folder", "xf", "pin", "later", "read", "noimg", "ico", "pic", "hue", "openIn", "name", "parent"];
// Opening a link marks it read, so read isn't an edit. It counts as unread here rather than being left out, or every fingerprint kept from before would be wrong.
// a picture counts by its name, which changes with what is in it
const syEd = (x, k) => k === "read" ? x[k] === undefined ? undefined : false : k === "pic" || k === "ico" ? picRef(x[k]) : x[k];
let sySeen = new Map();
const syShort = v => typeof v === "string" && v.startsWith("data:") ? v.length + v.slice(-80) : v;
function syStamp(){
  db.links.concat(db.folders).forEach(x => {
    const s = JSON.stringify(SY_EDIT.map(k => syShort(syEd(x, k)))), was = sySeen.get(x.id);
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
  if (from.later && (!to.later || (from.rl || 0) > (to.rl || 0))) { to.read = !!from.read; if (from.rl) to.rl = from.rl; }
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
// A link changed on both sides comes from one of them, but whether it has been read comes from the one that opened or marked it last.
function syReading(out, mine, theirs, base){
  const L = new Map(mine.map(x => [x.id, x])), R = new Map(theirs.map(x => [x.id, x]));
  out.forEach(l => {
    const a = L.get(l.id), b = R.get(l.id), was = base && base[l.id];
    if (!a || !b || !a.later || !b.later || !l.later || was !== undefined && (syLinkSig(a) === was || syLinkSig(b) === was)) return;
    const n = (b.rl || 0) > (a.rl || 0) ? b : (a.rl || 0) > (b.rl || 0) ? a : l;
    l.read = n.read; if (n.rl) l.rl = n.rl;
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
  const gone = new Set(), same = new Set(), swaps = new Map();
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
    gone.add(l.id); swaps.set(l.id, c.id);
    // nothing of this copy is missing from the one that stays, so it doesn't need keeping in Trash
    if (["title", "desc", "note", "pic"].every(k => !l[k] || l[k] === c[k])) same.add(l.id);
  });
  links = links.filter(l => !gone.has(l.id));
  links.forEach(l => { if (l.folder) l.folder = to(l.folder); l.xf = (l.xf || []).map(to); });
  return { folders, links, same, swaps };
}
// the cloud copy as data. A file that isn't one of ours or was cut short is not the same as a wrong password
async function syOpen(text, pass){
  let raw = null, open;
  try { raw = JSON.parse(text); } catch (e) {}
  if (!raw || !raw.salt || !raw.iv || !raw.data) throw syErr("bad");
  try { open = await decryptText(raw, pass); } catch (e) { throw syErr("pass"); }
  try { return JSON.parse(open); } catch (e) { throw syErr("bad"); }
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
  const done = (env, write) => ({ env, write, sig: syVaultSig(env), items: VAULT.open && VAULT.data ? syMap(VAULT.data.items, syHash) : base.vitems,
    folders: VAULT.open && VAULT.data ? syMap(VAULT.data.folders || [], syHash) : base.vfolders, note: "" });
  if (st.vforce === "mine" && mine) return done(mine);
  if (st.vforce === "cloud" && theirs) return done(theirs, theirs);
  const ask = split => ({ env: theirs || null, write: null, sig: base.vault, items: base.vitems, folders: base.vfolders, held: true, split, note: "" });
  // Deleted on another device. That is never copied here by itself, and never undone by itself either: the person says which.
  if (!theirs) return mine && base.vault ? ask("gone") : done(mine);
  if (!mine) return st.vgone && syVaultSig(theirs) === base.vault ? done(null) : done(theirs, theirs);
  const m = syVaultSig(mine), t = syVaultSig(theirs);
  if (m === t) return done(mine);
  // a set started again from nothing on another device must not silently take the place of the one here
  if (m === base.vault && (theirs.vid || "") !== (mine.vid || "")) return ask(true);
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
      VAULT.data.folders = syMerge(VAULT.data.folders || [], data.folders || [], base.vfolders || null, syHash);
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
  return { env: theirs, write: null, sig: base.vault, items: base.vitems, folders: base.vfolders, held: true, split: VAULT.open,
    note: "" };
}

// ---- Google Drive ----
// What can go wrong, and what to say about it. The first four wait for the person, the rest sort themselves out.
const SY_SAYS = {
  signin: "Google needs you to sign in again.",
  pass: "Your sync password no longer opens the cloud copy. If you changed it on another device, type the new one.",
  gone: "The cloud copy isn’t in your Google Drive any more. It may have been deleted on another device, or this is a different Google account.",
  bad: "The cloud copy is damaged and can’t be read. What’s on this device is fine and can replace it.",
  net: "No connection. It will try again by itself.",
  busy: "Google Drive is busy. It will try again by itself.",
  full: "Your Google Drive is full. Free some space there and it will carry on."
};
const syErr = (kind, msg) => Object.assign(new Error(SY_SAYS[kind] || msg), { kind });
// Google's own code for being offline must not look like a sign-in that ran out
function syTokenErr(tk){
  const e = String((tk && tk.err) || "signin");
  return e === "signin" || e === "cancelled" || /code [45]\)/.test(e) ? syErr("signin") : e === "timeout" || /code (7|15|20)\)/.test(e) ? syErr("net") : syErr("", e);
}
const DRIVE = {
  async token(interactive){ return ask("driveToken", [!!interactive], () => ({ err: "Google sign-in only works in the app" }), interactive ? 300000 : 30000); },
  // read says what to do with the answer. A connection that has gone quiet is given up on, or one stuck sync would block every later one
  async call(url, opt, read, ms, again){
    const tk = await this.token(false);
    if (!tk || !tk.t) throw syTokenErr(tk);
    const cut = new AbortController(), t = setTimeout(() => cut.abort(), ms || 45000);
    let r, text = "";
    try {
      r = await fetch(url, Object.assign({}, opt, { signal: cut.signal, headers: Object.assign({ Authorization: "Bearer " + tk.t }, (opt && opt.headers) || {}) }));
      if (r.ok && read) return await read(r);
      if (!r.ok) text = await r.text().catch(() => "");
    } catch (e) { throw syErr("net"); }
    finally { clearTimeout(t); }
    if (r.ok) return r;
    if (r.status === 401) { if (again) throw syErr("signin"); nat("driveClearToken", tk.t); return this.call(url, opt, read, ms, true); }
    if (r.status === 404) return null;
    if (/storageQuotaExceeded/i.test(text)) throw syErr("full");
    if (r.status === 429 || r.status >= 500 || /rateLimitExceeded/i.test(text)) throw syErr("busy");
    if (/insufficient|scope/i.test(text)) throw syErr("signin");
    throw syErr("", "Google Drive answered " + r.status + ".");
  },
  // the newest copy, or the one with this id when the list doesn't show it
  async find(id){
    const got = await this.call("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&orderBy=modifiedTime%20desc&fields=files(id,version)&q=" + encodeURIComponent("name='" + SFILE + "'"), null, r => r.text());
    let list; try { list = JSON.parse(got).files; } catch (e) { throw syErr("busy"); }
    if (list && list[0]) return list[0];
    if (!id) return null;
    const one = await this.call("https://www.googleapis.com/drive/v3/files/" + id + "?fields=id,version", null, r => r.json());
    return one && one.id ? one : null;
  },
  async get(id){ const t = await this.call("https://www.googleapis.com/drive/v3/files/" + id + "?alt=media", null, r => r.text(), 300000); if (t === null) throw syErr("busy"); return t; },
  // resumable upload, because the simple kind stops at 5 MB and card pictures can pass that
  async put(id, text){
    const start = await this.call("https://www.googleapis.com/upload/drive/v3/files" + (id ? "/" + id : "") + "?uploadType=resumable&fields=id,version",
      { method: id ? "PATCH" : "POST", headers: { "Content-Type": "application/json; charset=UTF-8" }, body: JSON.stringify(id ? {} : { name: SFILE, parents: ["appDataFolder"] }) });
    const to = start && start.headers.get("Location");
    if (!to) throw syErr("busy");
    const done = await this.call(to, { method: "PUT", headers: { "Content-Type": "application/octet-stream" }, body: text }, r => r.json(), 300000);
    if (!done || !done.id) throw syErr("busy");
    return done;
  },
  // a small file in one go, as bytes
  async add(name, bytes){
    const b = "kd" + uid(), body = new Blob(["--" + b + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + JSON.stringify({ name, parents: ["appDataFolder"] }) + "\r\n--" + b + "\r\nContent-Type: application/octet-stream\r\n\r\n", bytes, "\r\n--" + b + "--"]);
    const r = await this.call("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id", { method: "POST", headers: { "Content-Type": "multipart/related; boundary=" + b }, body }, r => r.json(), 120000);
    if (!r || !r.id) throw syErr("busy");
    return r.id;
  },
  // null when there is no such file
  async bytes(id){ const b = await this.call("https://www.googleapis.com/drive/v3/files/" + id + "?alt=media", null, r => r.arrayBuffer(), 120000); return b && new Uint8Array(b); },
  async pics(){
    const out = []; let page = "";
    do {
      const r = await this.call("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=1000&fields=nextPageToken,files(id)&q=" + encodeURIComponent("name contains '" + SPIC + "'") + (page ? "&pageToken=" + encodeURIComponent(page) : ""), null, r => r.json());
      ((r && r.files) || []).forEach(f => out.push(f.id)); page = (r && r.nextPageToken) || "";
    } while (page);
    return out;
  },
  async remove(id){ await this.call("https://www.googleapis.com/drive/v3/files/" + id, { method: "DELETE" }); },
  // which Google account it is, so two devices on different ones can be spotted
  async who(){ const j = await this.call("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", null, r => r.json()); return (j && j.user && j.user.emailAddress) || ""; }
};

// ---- the pictures on Drive ----
// The main file holds pk (the key they are locked with), pics (name to Drive file) and drop: ones no link uses now, as [file, since when].
// Those are deleted after a week, as another device may still be working from a main file that has them.
const SY_DROP = 7 * 86400000;
const syKey = pk => crypto.subtle.importKey("raw", unb64(pk), "AES-GCM", false, ["encrypt", "decrypt"]);
// a few at a time, and the first one that fails stops the rest
async function syEach(list, fn){ let i = 0; await Promise.all([0, 1, 2, 3].map(async () => { while (i < list.length) { try { await fn(list[i++]); } catch (e) { i = list.length; throw e; } } })); }
const syTwig = d => (Array.isArray(d.links) ? d.links : []).concat(Array.isArray(d.priv) ? d.priv : [], Array.isArray(d.notes) ? d.notes : [], Array.isArray(d.pnotes) ? d.pnotes : []).filter(l => l && typeof l === "object");
// Pictures that came down stay here until their sync has finished, so one cut off halfway doesn't fetch them again
const syGot = new Map();
// Puts the pictures into the links of a cloud copy. Only ones this device doesn't have are fetched. Answers with the links
// whose picture is gone from Drive: they go back up still naming it, so a device that has it sends it again instead of losing it too.
async function syPicsIn(theirs){
  const links = syTwig(theirs), names = picNames(links), all = new Map();
  const lost = new Map();
  if (!privOpen && ((theirs.pnotes || []).length || picNames(theirs.priv || []).length)) loadPriv();   // so that its pictures and files are known
  await syFilesIn(theirs, links);
  if (!names.length) return lost;
  names.forEach(n => { const d = picBy.get(n) || syGot.get(n); if (d) all.set(n, d); });
  const want = names.filter(n => !all.has(n)), at = theirs.pics || {};
  if (want.length) {
    const key = await syKey(theirs.pk);
    await syEach(want, async n => {
      const b = at[n] ? await DRIVE.bytes(at[n]) : null;
      let d = ""; try { if (b) d = new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.subarray(0, 12) }, key, b.subarray(12))); } catch (e) {}
      if (isPic(d) && picHash(d) === n) { all.set(n, d); syGot.set(n, d); } else delete at[n];
    });
  }
  links.forEach(l => ["pic", "ico"].forEach(k => { if (picNames([{ [k]: l[k] }]).some(n => !all.has(n))) lost.set(l.id, Object.assign(lost.get(l.id) || {}, { [k]: l[k] })); }));
  links.forEach(n => { const miss = (n.pics || []).filter(v => picNames([{ pics: [v] }]).some(x => !all.has(x))); if (miss.length) lost.set(n.id, { pics: miss }); });
  picFill(links, all);
  return lost;
}
// The recordings and files of notes go straight to where this device keeps them, one at a time. What doesn't fit is left for later
async function syFilesIn(theirs, links){
  const names = [...flNames(links)], here = flHere(names), want = names.filter(n => !here.has(n) && !flPriv.has(n)), at = theirs.pics || {};
  if (!want.length || !theirs.pk) return;
  const key = await syKey(theirs.pk);
  for (const n of want) {
    const b = at[n] ? await DRIVE.bytes(at[n]) : null; let d = "";
    try { if (b) d = new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.subarray(0, 12) }, key, b.subarray(12))); } catch (e) {}
    if (d && picHash(d) === n) flWrite(d); else delete at[n];
  }
}
// Sends the pictures Drive doesn't have and fills in up.pk, up.pics and up.drop. Answers with the files to delete once the main file is there.
// What was sent is noted at once, so a sync that is cut off doesn't send it again.
async function syPicsOut(up, theirs, full){
  let st = syState();
  const had = (theirs && theirs.pics) || {}, drop = Object.assign({}, theirs && theirs.drop), old = [];
  const mine = syPassOpen(st.upk);
  up.pk = (theirs && theirs.pk) || mine || b64(crypto.getRandomValues(new Uint8Array(32)));
  if (mine !== up.pk) { old.push(...Object.values(st.ups || {})); st.upk = syPassSeal(up.pk); st.ups = {}; sySave(st); }
  up.pics = {}; const send = [];
  full.forEach((d, n) => {
    const id = had[n] || (drop[n] && drop[n][0]) || (st.ups || {})[n];
    delete drop[n];
    if (id) up.pics[n] = id; else send.push([n, d]);
  });
  // the recordings and files of notes, read only when they are sent
  flNames(syTwig(up)).forEach(n => { const id = had[n] || (drop[n] && drop[n][0]) || (st.ups || {})[n]; delete drop[n]; if (id) up.pics[n] = id; else send.push([n, ""]); });
  if (send.length) {
    const key = await syKey(up.pk);
    await syEach(send, async ([n, d]) => {
      if (!d) d = await flRead(n); if (!d) return;   // not on this device, another one has it
      const iv = crypto.getRandomValues(new Uint8Array(12)), ct = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, new TextEncoder().encode(d));
      const id = await DRIVE.add(SPIC, new Blob([iv, ct]));
      up.pics[n] = id;
      st = syState(); if (!st.on) throw syErr("busy");
      st.ups = Object.assign({}, st.ups, { [n]: id }); sySave(st);
    });
  }
  Object.keys(had).forEach(n => { if (!up.pics[n]) drop[n] = [had[n], now()]; });
  Object.keys(drop).forEach(n => { if (now() - drop[n][1] > SY_DROP) { old.push(drop[n][0]); delete drop[n]; } });
  if (Object.keys(drop).length) up.drop = drop;
  return old;
}

// ---- one sync ----
function syPassSeal(p){ const s = nat("privSeal", p); return typeof s === "string" && s ? s : p; }
function syPassOpen(s){ return s && s.slice(0, 3) === "k1." ? String(nat("privOpen", s) || "") : String(s || ""); }
function sySettings(){ const o = Object.assign({}, db.settings); Object.keys(o).forEach(k => { if (SY_LOCAL.includes(k) || syOwnLook(k)) delete o[k]; }); return o; }
// what this device holds right now. priv is null when this phone can't read its private folder.
function syLocal(){
  let priv = privOpen ? db.links.filter(isPrivLink) : loadPriv();
  let pnotes = privOpen ? db.notes.filter(isPrivNote) : loadPrivNotes();
  if (privBad) priv = pnotes = null;
  return { notes: db.notes.filter(n => !n.priv), pnotes, folders: db.folders.filter(f => f.id !== PRIV), links: db.links.filter(l => !isPrivLink(l)), priv, settings: sySettings(), shield: shieldNow() || null };
}
const sySent = (d, vsig) => syHash([d.folders, d.links.map(syLinkSig), d.priv && d.priv.map(syLinkSig), d.settings, d.shield, vsig, (d.notes || []).map(syNoteSig), d.pnotes && d.pnotes.map(syNoteSig)]);
// Don't change the library under an open editor or a selection.
// The sync window itself is no reason to wait.
const syBusyUi = () => (modals.length && !modals[modals.length - 1].sync) || selecting || document.querySelector(".vedit") || folderReordering;

// A folder's full name from the top, which stays the same when a sync swaps its id for the other device's.
function syPath(id){
  const out = [];
  for (let f = folderById(id), n = 0; f && n < 20; f = folderById(f.parent), n++) out.unshift(f.name.toLowerCase());
  return out.join("\n");
}
// puts the merged result into the app, keeping the same link objects so nothing that holds one is left behind
function syApply(out, mine){
  const was = new Map(db.links.map(l => [l.id, l]));
  const own = l => { const o = was.get(l.id); if (!o) return l; delete o.rl; return Object.assign(o, l); };   // rl is left out when empty, so an old one would stay
  const stays = new Set(out.links.map(l => l.id)), privStays = new Set((out.priv || []).map(l => l.id));
  trashLinks(mine.links.filter(l => !stays.has(l.id) && !privStays.has(l.id) && !(out.same && out.same.has(l.id))));
  let priv = db.links.filter(isPrivLink), saved = true;
  if (out.priv && mine.priv && syStable(out.priv.map(picSlim)) !== syStable(mine.priv.map(picSlim))) {
    if (privOpen) priv = out.priv.map(own);
    else saved = privWrite(out.priv, out.pnotes || undefined);
  } else if (out.pnotes && mine.pnotes && !privOpen && syStable(out.pnotes.map(ntSlim)) !== syStable(mine.pnotes.map(ntSlim))) saved = privWrite(out.priv || mine.priv, out.pnotes);
  ntSynced(out, mine);
  db.links = out.links.map(own).concat(privOpen ? priv : []);
  db.trash = (db.trash || []).filter(x => !stays.has(x.l.id) && !privStays.has(x.l.id));   // one the other device has brought back, or made private, is no longer deleted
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
  // saved at once, and what sync itself brought in is not a change waiting to go out
  flush(); clearTimeout(syTimer); syWaits = false; render();
  return saved;
}
// The Private folder was started again or filled from a backup, so what it held at the last sync no longer says anything.
function syForgetPriv(){
  const st = syState(); if (!st.base) return;
  delete st.base.priv; delete st.base.pown; delete st.base.pnotes; st.sent = ""; sySave(st);
}

let syRunning = null, syTimer = 0, syNote = () => {}, syAt = 0, syTries = 0, syWaits = false;
// how far the running sync has got: 1 looking, 2 bringing the cloud copy, 3 joining, 4 sending
function syStep(n){ syAt = n; syNote(); }
function syncSoon(ms){ if (!syOn()) return; clearTimeout(syTimer); syTimer = setTimeout(() => syncNow(false), ms); }
function syncNow(manual){
  if (syRunning) { if (!manual) syncSoon(10000); return syRunning; }
  const mark = awayMark();
  syRunning = syRun(manual).then(() => { syTries = 0; }, e => {
    const st = syState(); if (!st.on) return;
    // cut off by leaving the app, not a real fault: run it again on the way back
    if (awayMark() !== mark) { awake(() => false).then(() => syncSoon(500)); return; }
    const kind = (e && e.kind) || "", need = ["signin", "pass", "gone", "bad"].includes(kind) ? kind : "";
    const told = st.need === need;
    st.err = String((e && e.message) || e); st.need = need;
    if (kind === "pass") delete st.npass;
    sySave(st);
    // only something the person has to settle is worth a message, and only once
    if (need) { if (!told && !manual && !modals.length) toast("Google Drive sync has stopped", { action: "See why", fn: () => syncDialog() }); }
    else syncSoon([30000, 60000, 180000, 600000][Math.min(syTries++, 3)]);
  }).then(() => { syRunning = null; syAt = 0; syNote(); syTopSoon(); });
  syNote(); syTop();
  return syRunning;
}
window.addEventListener("online", () => { const st = syState(); if (st.on && st.err && !st.need) syncSoon(1500); });
// what differs between two lists of links: how many are new, edited and gone
function syCount(was, is){
  const W = new Map(was.map(l => [l.id, syOwnSig(l)])), I = new Set(is.map(l => l.id));
  // two copies of one address that became one are neither new nor gone
  const wasUrl = new Set(was.map(l => normKey(l.url))), isUrl = new Set(is.map(l => normKey(l.url)));
  return [is.filter(l => !W.has(l.id) && !wasUrl.has(normKey(l.url))).length, is.filter(l => W.has(l.id) && W.get(l.id) !== syOwnSig(l)).length, was.filter(l => !I.has(l.id) && !isUrl.has(normKey(l.url))).length];
}
async function syRun(manual, again){
  again = again || 0;
  let st = syState();
  if (!st.on || dbUnsafe) return;
  if (!manual && syBusyUi()) { syncSoon(10000); return; }
  const pass = syPassOpen(st.pass); if (!pass) throw syErr("pass");
  syStep(1);
  const file = await DRIVE.find(st.fid);
  // Deleted on another device, or another account. Putting it straight back would undo that, so the person is asked.
  if (!file && st.fid && !st.redo) throw syErr("gone");
  if (file && String(file.version) === st.ver && !st.vforce && !st.held && !st.redo && !st.npass) {
    const env = await vaultBackupEnv();
    if (sySent(syLocal(), syVaultSig(env)) === st.sent) { syWaits = false; st = syState(); if (!st.on) return; st.last = now(); st.err = st.need = ""; sySave(st); return; }
  }
  let theirs = null, lost = new Map();
  if (file && !st.redo) {
    syStep(2);
    theirs = await syOpen(await DRIVE.get(file.id), pass);
    // A picture that isn't there any more was most likely tidied away with a newer main file, so that one is read instead
    lost = await syPicsIn(theirs);
    if (lost.size && again < 3) { const late = await DRIVE.find(file.id); if (late && String(late.version) !== String(file.version)) return syRun(manual, again + 1); }
  }
  st = syState(); if (!st.on) return;
  // a copy that isn't the one this device last synced with says nothing about what was deleted since
  if (st.redo || (st.fid && file && file.id !== st.fid)) { st.base = null; st.sent = ""; st.rev = ""; }
  // Two devices saving in the same second: the later one replaces a copy it never saw. Then what was noted after that save isn't true,
  // and the edits in it would look undone by the other device. What was noted before it is used instead, so they go out again.
  if (theirs && st.rev && theirs.rev !== st.rev && !(theirs.seen || []).includes(st.rev)) { st.base = st.was || null; st.sent = ""; }
  syStep(3);
  const vault = await syVault(theirs && theirs.vault, st);
  if (!syState().on) return;
  if (ntOn || !manual && syBusyUi()) { syncSoon(10000); return; }   // a note opened meanwhile is never swapped under the typing
  // from here to syApply nothing waits, so no edit can slip in between
  syWaits = false;
  const mine = syLocal();
  let base = st.base || null;
  // a library that came up empty with nothing in the trash was lost, not deleted, so it mustn't delete the cloud copy
  if (base && !mine.links.length && !db.trash.length && Object.keys(base.links || {}).length > 3) base = null;
  const fresh = !base && !mine.links.length && !mine.folders.length;
  let out = { folders: mine.folders, links: mine.links, priv: mine.priv, settings: mine.settings, shield: mine.shield, notes: mine.notes, pnotes: mine.pnotes };
  let privSaved = true, had = null, came = null;
  if (theirs) {
    const clean = fixData({ folders: theirs.folders, links: theirs.links });
    const folders = syMerge(mine.folders, clean.folders, base && base.folders, syHash, base && base.forder);
    // links are copied so that tidying them up can't touch the library before it is applied
    const links = syMerge(mine.links, clean.links, base && base.links, syLinkSig, base && base.order, base && base.own).map(l => Object.assign({}, l));
    syFill(links, mine.links, clean.links, base && base.links);
    syReading(links, mine.links, clean.links, base && base.links);
    links.forEach(l => { const a = mine.links.find(x => x.id === l.id), b = clean.links.find(x => x.id === l.id); if (a && b) { l.n = Math.max(a.n, b.n); l.opened = Math.max(a.opened, b.opened); } });
    const d = syDedupe(folders, links, base, new Set(mine.links.map(l => l.id)), new Set(clean.links.map(l => l.id)));
    const swaps = new Map(d.swaps);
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
      if (SY_LOCAL.includes(k) || syOwnLook(k)) return;
      const v = syPick(mine.settings[k], (theirs.settings || {})[k], base && base.settings && base.settings[k], fresh);
      if (v !== undefined) settings[k] = v;
    });
    // the same private link saved separately on both becomes one too
    let priv = theirPriv;
    if (mine.priv) {
      const both = syFill(syMerge(mine.priv, theirPriv, base && base.priv, syLinkSig, null, base && base.pown).map(l => Object.assign({}, l)), mine.priv, theirPriv, base && base.priv);
      priv = syDedupe([], both, base && { links: base.priv }, new Set(mine.priv.map(l => l.id)), new Set(theirPriv.map(l => l.id)), true);
      priv.swaps.forEach((to, from) => swaps.set(from, to)); priv = priv.links;
      if (!base) {
        const at = new Map(mine.priv.map((l, i) => [normKey(l.url), i]));
        const place = l => at.has(normKey(l.url)) ? at.get(normKey(l.url)) : at.size;
        priv.sort((a, b) => place(a) - place(b));
      }
    }
    // put in the Private folder on one device and edited on the other: it stays private, with the newer edit, and never shows in both places
    const secret = new Map(priv.map(l => [l.id, l]));
    tidy.links = tidy.links.filter(l => { const p = secret.get(l.id); if (!p) return true; if (syWhen(l) > syWhen(p)) Object.assign(p, l, { folder: PRIV, xf: p.xf }); return false; });
    out = { same: d.same, folders: tidy.folders, links: tidy.links, priv,
      settings, shield: syPick(mine.shield, theirs.shield, base ? base.shield : undefined, fresh) };
    ntSyncMerge(out, mine, theirs, base, swaps);
    had = mine.priv && syMap(mine.priv, syLinkSig);
    came = syCount(mine.links, out.links);   // before they are put in place, which changes the same objects
    privSaved = syApply(out, mine);
  }
  if (vault.write) {
    if (VAULT.open && syVaultSig(await vaultBackupEnv()) !== vault.sig) vaultLock();
    const cur = vaultEnvRead();
    const waits = syWaits;
    vaultWrite(Object.assign({}, vault.write, { quick: cur && cur.salt === vault.write.salt ? cur.quick : null }));
    syWaits = waits;
    render();
  }
  // how many passwords there are, for the sync window, as a locked set can't be counted
  const vn = vault.held ? st.vn : !vault.env ? 0 : theirs && vault.env === theirs.vault ? theirs.vn : VAULT.open && VAULT.data ? VAULT.data.items.length : st.vn;
  const up = { app: "KlickDock", v: 2, np: 1, saved: now(), vn, folders: out.folders, links: out.links.map(l => Object.assign({}, l)), priv: (out.priv || []).map(l => Object.assign({}, l)), notes: out.notes.map(n => Object.assign({}, n)), pnotes: (out.pnotes || []).map(n => Object.assign({}, n)), vault: vault.env || undefined, settings: out.settings, shield: out.shield || undefined };
  const upSig = sySent({ folders: up.folders, links: up.links, priv: up.priv, notes: up.notes, pnotes: up.pnotes, settings: up.settings, shield: out.shield }, syVaultSig(vault.env));
  const theirSig = theirs && sySent({ folders: theirs.folders || [], links: theirs.links || [], priv: theirs.priv || [], notes: theirs.notes, pnotes: theirs.pnotes || [], settings: theirs.settings, shield: theirs.shield || null }, syVaultSig(theirs.vault));
  const did = theirs ? { in: came, out: syCount(theirs.links || [], out.links) } : { in: [0, 0, 0], out: [out.links.length, 0, 0] };
  let ver = file && String(file.version), fid = file && file.id;
  const full = new Map(); syTwig(up).forEach(l => [l.pic, l.ico].concat(l.pics || []).forEach(v => { if (isPic(v)) full.set(picName(v), v); }));
  const nf = [...flNames(syTwig(up))].filter(n => !((theirs && theirs.pics) || {})[n]), nfHere = flHere(nf);
  const unsent = theirs && nf.some(n => nfHere.has(n) || flPriv.has(n)) || theirs && (!theirs.pk || [...full.keys()].some(n => !(theirs.pics || {})[n]));
  if (upSig !== theirSig || st.npass || unsent || (theirs && !theirs.notes)) {
    syStep(4);
    const slim = l => { const o = picSlim(l), w = !l.noimg && lost.get(l.id); return w ? Object.assign({}, o, { pic: o.pic || w.pic || "", ico: o.ico || w.ico || "" }) : o; };
    up.links = up.links.map(slim); up.priv = up.priv.map(slim);
    const slimN = n => { const o = ntSlim(n), w = lost.get(n.id); return w && w.pics ? Object.assign({}, o, { pics: [...new Set(o.pics.concat(w.pics))] }) : o; };
    up.notes = up.notes.map(slimN); up.pnotes = up.pnotes.map(slimN);
    up.rev = uid(); up.seen = theirs ? [theirs.rev].concat(theirs.seen || []).filter(Boolean).slice(0, 60) : [];
    const old = await syPicsOut(up, theirs, full);
    const text = await encryptText(JSON.stringify(up), st.npass ? syPassOpen(st.npass) : pass);
    // the other device may have saved while this one was working
    const latest = await DRIVE.find(fid);
    if (latest && (!file || String(latest.version) !== String(file.version) || latest.id !== file.id)) {
      if (again > 3) throw syErr("busy");
      const s2 = syState(); if (!s2.on) return;
      if (s2.redo) { s2.redo = false; s2.base = null; s2.fid = ""; sySave(s2); }   // someone else has put a good one there
      return syRun(manual, again + 1);
    }
    if (!syState().on) return;
    const res = await DRIVE.put(latest && latest.id, text);
    ver = String(res.version); fid = res.id;
    const s3 = syState(); delete s3.ups; if (s3.on) sySave(s3);
    // only a tidy-up, so nothing about it can fail the sync. Starting over leaves the pictures of the copy that was replaced
    (async () => {
      const keep = new Set(Object.values(up.pics).concat(Object.values(up.drop || {}).map(x => x[0]))), gone = st.redo ? (await DRIVE.pics()).filter(id => !keep.has(id)) : old;
      await syEach(gone, id => DRIVE.remove(id));
    })().catch(() => {});
  }
  syGot.clear();
  const end = syState(); if (!end.on) return;
  if (st.npass) { end.pass = st.npass; delete end.npass; }
  if (did.in.concat(did.out).some(Boolean)) end.did = Object.assign(did, { at: now() });
  delete end.redo;
  if (up.rev) { end.rev = up.rev; end.was = st.base || null; } else { delete end.rev; delete end.was; }
  const vsig = syVaultSig(await vaultBackupEnv());
  // What the next sync compares the Private folder against. There is none when this phone couldn't read it, or every link
  // would look deleted here. When saving it failed, only what really is on this phone counts.
  const privBase = sig => mine.priv ? syMap((out.priv || []).filter(l => privSaved || had[l.id] === syLinkSig(l)), sig) : undefined;
  Object.assign(end, {
    vn, ver, fid, last: now(), err: "", need: "", vnote: vault.note, held: !!vault.held, split: vault.split || false, vforce: "", vgone: false,
    sent: sySent(out, vsig),
    base: {
      folders: syMap(out.folders, syHash), forder: syHash(out.folders.map(f => f.id)),
      links: syMap(out.links, syLinkSig), own: syMap(out.links, syOwnSig), order: syHash(out.links.map(l => l.id)),
      priv: privBase(syLinkSig), pown: privBase(syOwnSig), notes: syMap(out.notes, syNoteSig), pnotes: mine.pnotes && privSaved ? syMap(out.pnotes || [], syNoteSig) : undefined,
      settings: Object.keys(out.settings).reduce((o, k) => { o[k] = syHash(out.settings[k]); return o; }, {}),
      shield: out.shield ? syHash(out.shield) : undefined,
      vault: vault.sig, vitems: vault.items, vfolders: vault.folders, vwrap: vault.env && !vault.held ? syHash(vault.env.wrap) : (st.base && st.base.vwrap), vrec: vault.env && vault.env.rec && !vault.held ? syHash(vault.env.rec) : (st.base && st.base.vrec)
    }
  });
  sySave(end);
  if (vault.split && !st.split && !manual && !modals.length) toast("Your passwords need a choice", { action: "See why", fn: () => syncDialog() });
}
// called whenever the library or the passwords are saved
function syncDirty(){
  // with the sync window up only the app itself can have changed something, such as a cover for a link that just came in
  const top = modals[modals.length - 1], own = !!(top && top.sync);
  if (!own) syWaits = true;
  syTopSoon();
  syncSoon(own ? 3000 : 15000);
}
// passwords left waiting are combined as soon as the vault is opened
function syncUnlocked(){
  const was = syState();
  // While they were locked a sync could only take them as a whole. What is in them is noted now, before any edit, or a password
  // deleted on one device would come back from the other.
  if (was.on && was.base && !was.held && VAULT.data && syVaultSig(VAULT.env) === was.base.vault) {
    was.base.vitems = syMap(VAULT.data.items, syHash); was.base.vfolders = syMap(VAULT.data.folders || [], syHash); was.vn = VAULT.data.items.length; sySave(was);
  }
  if (!was.on || !was.held) return;
  Promise.resolve(syRunning).then(() => syncNow(true)).then(() => { const st = syState(); if (st.on && !st.held && !st.err) toast("Passwords synced"); });
}
function syncVaultGone(){ const st = syState(); if (st.on) { st.vgone = true; sySave(st); } }

// ---- the cloud in the top bar of wide screens: a tick when all is the same, plain while something waits, a spinner at work, red when it needs you ----
const SY_CLOUD = d => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17.5 19a4.5 4.5 0 0 0 .6-8.96A6.5 6.5 0 0 0 5.6 11.2 4 4 0 0 0 6.5 19z"/>' + d + '</svg>';
let syTopWait = 0, syTopIs = "", syTopAt = 0;
function syTopSoon(ms){ clearTimeout(syTopWait); syTopWait = setTimeout(syTop, ms || 30); }
function syTop(){
  const b = $("syncBtn"), st = syState(); if (!b) return;
  // a quick sync still turns for a moment, so it can be seen that something happened
  const left = syTopIs === "busy" && !syRunning && st.on ? 600 - (now() - syTopAt) : 0;
  if (left > 0) { syTopSoon(left); return; }
  const is = !st.on ? "off" : syRunning ? "busy" : st.need || st.split ? "bad" : syWaits || st.err || !st.last ? "waits" : "ok";
  if (is === syTopIs) return;
  if (is === "busy") syTopAt = now();
  syTopIs = is;
  b.hidden = is === "off";
  b.classList.toggle("ktr-bad", is === "bad");
  b.setAttribute("aria-label", { busy: "Google Drive sync, syncing", bad: "Google Drive sync needs a look", waits: "Google Drive sync, changes are waiting" }[is] || "Google Drive sync, up to date");
  b.innerHTML = is === "off" ? "" : is === "busy" ? SY_SPIN : SY_CLOUD({ ok: '<path d="m9.2 13.8 2 2 3.6-3.8"/>', bad: '<path d="M12 11v2.6M12 16.2v.01"/>' }[is] || "");
}
// a tap opens the sync window. A hold syncs at once, or opens the window too when something needs settling
function syTopTap(){ if (syOn() && !modals.length) syncDialog(); }
function syTopHold(){
  const st = syState();
  if (!st.on || syRunning) return;
  if (st.need || st.split) { syncDialog(); return; }
  if (syBusyUi()) { toast("It will sync when you’re done here"); syncSoon(10000); return; }
  syncNow(true).then(() => { const end = syState(); if (end.on && end.err && !modals.length) toast(end.err, { ms: 6000 }); });
}

// ---- turning it on, and the sync window ----
let syTurning = false, syTurnSay = "", syTurnShow = () => {};
function syTurnStep(t){ syTurnSay = t; syTurnShow(); }
const SY_SPIN = '<svg class="sy-spin" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" opacity=".22"/><path d="M12 3a9 9 0 0 1 9 9"/></svg>';
// Google can take a few seconds to answer, so more taps in the meantime do nothing.
// A row keeps its name, its icon turns into a spinner and the line under the name says how far it is. A plain button says it itself.
async function syTurnOn(btn){
  if (syTurning) return;
  syTurning = true;
  const icon = btn && btn.querySelector("svg"), was = btn && !icon && btn.textContent;
  let spin = null;
  if (icon) {
    const t = document.createElement("template"); t.innerHTML = SY_SPIN; spin = t.content.firstChild;
    icon.replaceWith(spin); btn.setAttribute("aria-busy", "true");
    syTurnShow = () => {
      const m = modals.find(x => x.el && x.el.contains(btn)), ct = btn.querySelector(".ct");
      if (m && m.again) m.again();
      if (ct) ct.textContent = syTurnSay ? "Turning on…" : syOn() ? sySub("").replace(/, .*/, "") : "Off";
    };
  } else if (btn) { btn.disabled = true; btn.textContent = "Signing in…"; }
  syTurnStep("Signing in to Google…");
  try { await syDoTurnOn(); }
  finally {
    syTurning = false; syTurnStep(""); syTurnShow = () => {};
    if (icon) { spin.replaceWith(icon); btn.removeAttribute("aria-busy"); }
    else if (btn) { btn.disabled = false; btn.textContent = was; }
  }
}
async function syDoTurnOn(){
  const tk = await DRIVE.token(true);
  if (!tk || !tk.t) { if (tk && tk.err !== "cancelled") toast(tk.err === "signin" || !tk.err ? "Couldn’t sign in to Google" : syTokenErr(tk).message.replace(" It will try again by itself.", ""), { ms: 6000 }); return; }
  syTurnStep("Looking at Google Drive…");
  let file, fetched = null;
  const lost = e => { toast(e.message, { ms: 6000 }); };
  const old = syState();
  try { file = await DRIVE.find(old.fid); }
  catch (e) { lost(e); return; }
  let pass = null;
  // only the Google sign-in had run out, so a password that is already here isn't asked for again
  const quick = !!(old.on && old.need === "signin" && syPassOpen(old.pass));
  if (quick) pass = syPassOpen(old.pass);
  else if (file) {
    // the cloud copy comes down while the password is being typed
    fetched = DRIVE.get(file.id);
    fetched.catch(() => {});
    let gone = null;
    pass = await askPass("Open your synced data", "There’s already a copy in your Google Drive. Type its sync password to bring it to this device.", false, "Turn on sync", async p => {
      let raw;
      try { raw = await fetched; } catch (e) { gone = e; return ""; }
      try { await syOpen(raw, p); return ""; } catch (e) { if (e.kind === "pass") return "That password didn’t open it. Try again."; gone = e; return ""; }
    }, "Sync password");
    // a damaged copy can only be replaced, which the sync window offers. The password just typed becomes its password
    if (gone && gone.kind !== "bad") { lost(gone); return; }
  } else pass = await askPass("Choose a sync password", "Your library goes in KlickDock’s own hidden folder in your Google Drive, locked with this password before it leaves this device. Use at least 10 characters. Nobody can recover it if you forget it.", true, "Turn on sync", null, "Sync password");
  if (!pass) return;
  const fresh = !old.on;
  // Android can bring this memory back after a reinstall beside an older library, which would then pass for newer edits.
  // The key that sealed the mark doesn't survive a reinstall, so a memory that came back that way is dropped.
  const ours = syPassOpen(old.mark) === SMARK;
  sySave({ on: true, pass: syPassSeal(pass), mark: syPassSeal(SMARK), base: file && ours && old.base ? old.base : null, fid: file || quick ? (ours && old.fid) || (file && file.id) || "" : "", did: ours ? old.did : undefined });
  syNote();
  syTurnStep("Syncing…");
  if (fresh && !document.querySelector(".sy-spin")) toast("Syncing…");   // a row says it itself
  await syncNow(true);
  if (syOn() && !syState().need) syWho();
  if (!syState().err) toast("Sync is on");
  else if (fresh) syncDialog();   // it shows what went wrong
}
// how sync is doing in a few words, for its row in Settings and in Backup and restore
function sySub(off){
  if (syTurnSay) return syTurnSay;
  const st = syState();
  return !st.on ? off : st.need ? "Stopped, tap to see why" : st.split || st.held ? "On, but passwords are waiting" : st.err ? "On, waiting to try again" : st.last ? "On, synced " + ago(st.last) : "On";
}
function syRow(root, off){ const i = root.querySelector('[data-b="sync"] i, [data-s="sync"] i'); if (i) i.textContent = sySub(off); }
// Counts of what is new, edited and gone as words
function syWords(c){
  const w = [[c[0], "added"], [c[1], "changed"], [c[2], "removed"]].filter(x => x[0]).map(x => x[0] + " " + x[1]);
  return w.length ? w.join(", ") : "Nothing";
}
// With sync off there is nothing to show, so it goes straight to Google and the password. The window is for sync that is on.
function syncDialog(btn){
  if (!syState().on) return syTurnOn(btn);
  const STEPS = ["", "Looking at Google Drive…", "Getting the cloud copy…", "Putting them together…", "Saving to Google Drive…"];
  const act = (k, icon, title, sub, cls) => '<button type="button" class="ksd-row' + (cls || "") + '" data-sy="' + k + '">' + icon + '<span><b>' + title + '</b><i>' + sub + '</i></span></button>';
  let tick = 0;
  const m = modal({ title: "Google Drive sync", onClose: () => { syNote = () => {}; clearInterval(tick); }, body:
    '<div class="ckd-top"><b id="syHead"></b><span id="syWhen"></span></div><div class="bar ckd-bar" id="syBar"><i></i></div>' +
    '<div class="ckd-tiles">' + [["l", "Links"], ["f", "Folders"], ["p", "Passwords"]].map(([k, t]) => '<div class="gds-t"><b id="syN' + k + '"></b><span>' + t + '</span></div>').join("") + '</div>' +
    '<p class="muted gds-say" id="sySay"></p><div id="sySplit"></div>' +
    '<div class="gds-h">Last changes<span id="syAgo"></span></div><div class="gds-l"><div>' + IC.download + '<b>To this device</b><span id="syIn"></span></div><div>' + IC.upload + '<b>To Google Drive</b><span id="syOut"></span></div></div>' +
    '<div class="ksd-list gds-sets">' + act("newpass", IC.lock, "Change the sync password", "Your other devices will ask for the new one") +
      act("off", IC.x, "Turn off sync", "Everything stays here and in Google Drive") +
      act("wipe", IC.trash, "Delete the cloud copy", "Also turns sync off. This device keeps everything", " bad") + '</div>' });
  m.sync = true;
  const q = s => m.body.querySelector(s), put = (s, t) => { const el = q(s); if (el.textContent !== String(t)) el.textContent = t; };
  let foot = "", split = null;
  syNote = () => {
    const st = syState();
    if (!st.on || m.closed) return;
    const busy = !!syRunning, stuck = !busy && !!(st.err || st.split), bar = q("#syBar");
    put("#syHead", busy ? STEPS[syAt] || STEPS[1] : st.need ? "Sync has stopped" : st.err ? "Not synced" : st.split ? "Passwords need your choice" : syWaits ? "Changes waiting" : "Up to date");
    put("#syWhen", busy ? "" : st.last ? "Synced " + ago(st.last) : "Not synced yet");
    bar.classList.toggle("gds-bad", stuck);
    bar.firstChild.style.width = busy ? [8, 20, 45, 65, 85][syAt] + "%" : "100%";
    put("#syNl", db.links.filter(l => !isPrivLink(l)).length);
    put("#syNf", db.folders.filter(f => f.id !== PRIV).length);
    put("#syNp", VAULT.open && VAULT.data ? VAULT.data.items.length : !vaultExists() ? 0 : st.vn != null ? st.vn : "–");
    put("#sySay", !busy && st.err ? st.err : !busy && st.split === "gone" ? "Your passwords were deleted on another device. They are still here, so choose what to do." : !busy && st.split ? "This device and Google Drive have two separate sets of passwords. Choose which to keep." :
      st.held && !st.split ? "Your passwords will sync the next time you open Passwords." :
      "Locked with your sync password and kept in " + (st.who ? "the Google Drive of " + st.who : "your Google Drive") + ".");
    if ((st.split || false) !== split) {
      split = st.split || false;
      q("#sySplit").innerHTML = split === "gone" ? '<div class="ksd-list gds-sets">' + act("vmine", VIC.key, "Keep them", "Puts them back on your other devices too") + act("vgone", IC.trash, "Delete them here too", "They can’t be brought back", " bad") + '</div>' : split ? '<div class="ksd-list gds-sets">' + act("vmine", VIC.key, "Keep this device’s passwords", "Replaces the ones in Google Drive") + act("vcloud", IC.download, "Use the ones in Google Drive", "Replaces the ones on this device", " bad") + '</div>' : "";
    }
    const d = st.did;
    put("#syAgo", d ? ago(d.at) : ""); put("#syIn", d ? syWords(d.in) : "Nothing yet"); put("#syOut", d ? syWords(d.out) : "Nothing yet");
    const go = busy ? ["Syncing…"] : { signin: ["Sign in again", "on"], pass: ["Type the sync password", "on"], gone: ["Put it back", "redo"], bad: ["Replace the cloud copy", "redo"] }[st.need] || ["Sync now", "now"];
    if (go[0] !== foot) {
      foot = go[0];
      m.setActions([{ label: go[0], cls: "pri", keep: true, id: "syGo", fn: () => { doIt(go[1], m.foot.querySelector("#syGo")); } }]);
      m.foot.querySelector("#syGo").disabled = busy;
    }
  };
  async function doIt(k, b){
    if (k === "on") syTurnOn(b);
    else if (k === "now") syncNow(true);
    else if (k === "redo") { const st = syState(); st.redo = true; sySave(st); syncNow(true); }
    else if (k === "newpass") {
      const p = await askPass("Change the sync password", "Use at least 10 characters. Nobody can recover it if you forget it. Your other devices will stop syncing until you type it there too.", true, "Change it", null, "New password");
      if (!p) return;
      await syRunning;
      const st = syState(); if (!st.on) return;
      st.npass = syPassSeal(p); sySave(st);
      await syncNow(true);
      const end = syState();
      toast(end.npass ? "It will change at the next sync" : end.err || "Sync password changed");
    }
    else if (k === "off") { clearTimeout(syTimer); const st = syState(); sySave({ base: st.base, fid: st.fid, mark: st.mark, did: st.did }); m.close(); toast("Sync is off"); }   // kept so turning it on again picks up where it was
    else if (k === "vgone") {
      if (!(await confirmBox("Delete your passwords here?", "Every password, card and secure note on this device is erased and can’t be brought back.", "Delete", true))) return;
      await syRunning;
      vaultDelete(); VAULT.page = "home"; VAULT.sub = ""; vaultDraw(); syncNow(true);
    }
    else if (k === "vmine" || k === "vcloud") {
      if (syState().split !== "gone" && !(await confirmBox("Passwords", k === "vmine" ? "Replace the passwords in the cloud with the ones on this device?" : "Replace the passwords on this device with the ones in the cloud?", "Replace", true))) return;
      await syRunning;
      const st = syState(); st.vforce = k === "vmine" ? "mine" : "cloud"; sySave(st);
      if (k === "vcloud") vaultLock();
      syncNow(true);
    } else if (k === "wipe") {
      if (!(await confirmBox("Delete the cloud copy?", "The synced data is removed from your Google Drive and sync is turned off here. Everything on this device stays, and your other devices will say that sync has stopped.", "Delete", true))) return;
      m.close(); toast("Deleting the cloud copy…");
      // sync goes off first and a running one is let finish, or it would put the copy straight back
      const st = syState();
      clearTimeout(syTimer); sySave(Object.assign({}, st, { on: false }));
      await syRunning;
      try { let f, n = 0; while (n++ < 20 && (f = await DRIVE.find())) await DRIVE.remove(f.id); await syEach(await DRIVE.pics(), id => DRIVE.remove(id)); }
      catch (er) { sySave(Object.assign({}, st, { on: true })); syncSoon(30000); toast("Couldn’t delete it. " + er.message.replace(" It will try again by itself.", ""), { ms: 6000 }); return; }
      sySave({}); toast("Cloud copy deleted");
    }
  }
  m.body.addEventListener("click", e => { const b = e.target.closest("[data-sy]"); if (b) doIt(b.dataset.sy, b); });
  syNote();
  tick = setInterval(syNote, 20000);
  // what it shows should be how things are now
  const st = syState();
  if (!syRunning && !st.need && (syWaits || st.err || now() - (st.last || 0) > 60000)) syncNow(false);
  if (!st.who && !st.need) syWho();
}
// the address of the Google account, only ever kept on this device
function syWho(){ DRIVE.who().then(w => { const st = syState(); if (w && st.on) { st.who = w; sySave(st); syNote(); } }).catch(() => {}); }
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
      p.l.pin = !!old.pin; p.l.later = !!old.later; p.l.read = !!old.read; if (old.rl) p.l.rl = old.rl; else delete p.l.rl;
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
