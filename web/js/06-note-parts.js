"use strict";
// ---- what a note can hold besides words and pictures ----
// Recordings and files. A note only says which ones it has: files: [{ r: "kp:name", k: "a" a recording or "f" a file, n: its name, m: what kind, z: bytes, d: seconds, w: the wave }].
// What is in them is kept like the own pictures, under a name made from it, but is only read when it is played or opened, so big ones cost nothing at the start.
// In the Private folder each one is locked with a key of its own, and those keys are kept with the private notes (fm), which the device locks itself.
const FL_MAX = 10 * 1048576, FL_NUM = 20, FL_PACK = 30 * 1048576, FL_REF = /^kp:c[0-9a-z]{6,58}$/, FL_PEND = "kdpf";
const flOf = n => n.files || [];
// a name short enough for every device, that keeps its ending
function flTrim(s){
  const e = (/\.[a-z0-9]{1,8}$/i.exec(s) || [""])[0], te = new TextEncoder(); let b = [...s.slice(0, s.length - e.length)].slice(0, 120 - e.length);
  while (b.length > 1 && te.encode(b.join("") + e).length > 200) b.pop();
  return b.join("").trim() + e;
}
const flName = f => f.r.slice(3);
const flNames = list => { const s = new Set(); list.forEach(n => (Array.isArray(n.files) ? n.files : []).forEach(f => { if (f && FL_REF.test(f.r || "")) s.add(f.r.slice(3)); })); return s; };
function flFix(list){
  const had = new Set();
  return (Array.isArray(list) ? list : []).filter(f => f && typeof f === "object" && FL_REF.test(f.r || "") && !had.has(f.r) && had.add(f.r)).slice(0, FL_NUM).map(f => {
    const o = { r: f.r, k: f.k === "a" ? "a" : "f", n: flTrim(String(f.n || "").replace(/[\u0000-\u001f\/\\:*?"<>|]+/g, " ").trim()) || (f.k === "a" ? "Recording" : "File"), m: /^[\w.+-]+\/[\w.+-]+$/.test(f.m || "") ? f.m : "application/octet-stream", z: Math.max(0, +f.z || 0) };
    if (o.k === "a") { o.d = Math.max(0, Math.round(+f.d || 0)); o.w = String(f.w || "").replace(/\D/g, "").slice(0, 60); }
    return o;
  });
}
const flSay = z => z < 1000 ? z + " bytes" : z < 1e6 ? Math.round(z / 1000) + " KB" : (z / 1e6).toFixed(1).replace(/\.0$/, "") + " MB";
const flTime = s => { s = Math.max(0, Math.floor(s)); const h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60); return (h ? h + ":" + String(m).padStart(2, "0") : m) + ":" + String(s % 60).padStart(2, "0"); };

// ---- keeping them ----
const flNew = new Set();      // written just now and not in the saved library yet, so a tidy-up leaves them alone
const flPriv = new Map();     // the private ones: name to [name of the locked copy, its key]
let flPend = new Set();       // private ones that still have to be locked
try { flPend = new Set((localStorage.getItem(FL_PEND) || "").split(" ").filter(Boolean).map(x => x.slice(3))); } catch (e) {}
const flPendSave = () => { if (flPend.size) lsSet(FL_PEND, [...flPend].map(n => PIC + n).join(" ")); else try { localStorage.removeItem(FL_PEND); } catch (e) {} };
// which of these are on this device, as they are
function flHere(names){
  if (!names.length) return new Set();
  if (NATIVE && typeof Android.picHas === "function") { const t = nat("picHas", names.join("\n")); return new Set(typeof t === "string" ? t.split("\n").filter(Boolean) : []); }
  try { return new Set(names.filter(n => localStorage.getItem("kdp." + n) !== null)); } catch (e) { return new Set(); }
}
function flWrite(data){ const n = picHash(data); flNew.add(n); if (flHere([n]).size || picWrite(n, data)) return n; flNew.delete(n); return ""; }
function flText(name){ const m = picRead([name]); return m && m.get(name) || ""; }
// what is in one, as a data address. Empty when it isn't on this device
async function flRead(name){
  const open = flText(name); if (open) return open;
  const p = flPriv.get(name), t = p && flText(p[0]); if (!t) return "";
  try { const b = unb64(t), key = await syKey(p[1]), d = new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.subarray(0, 12) }, key, b.subarray(12))); return picHash(d) === name ? d : ""; } catch (e) { return ""; }
}
const flBlob = async d => (await fetch(d)).blob();
const flB64 = d => d.slice(d.indexOf(",") + 1);
function flData(blob){ return new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(String(r.result)); r.onerror = no; r.readAsDataURL(blob); }); }
// a file or recording made into what a note holds, or null with a reason said
async function flMake(blob, o){
  if (blob.size > FL_MAX) { toast("“" + o.n.slice(0, 40) + "” is too big. Files can be up to 10 MB"); return null; }
  let d; try { d = await flData(blob); } catch (e) { toast("That file can’t be opened"); return null; }
  // nothing in it gives an address with no words after the comma
  if (!blob.size || d.indexOf(",") < 0) { toast("That file is empty"); return null; }
  const n = flWrite(d); if (!n) { toast("There’s no room left for that on this device"); return null; }
  return flFix([Object.assign({}, o, { r: PIC + n, z: blob.size, m: o.m || blob.type })])[0];
}

// ---- the private ones ----
// Locking takes a moment, so a note goes private at once and its files follow. Until each locked copy is safely written the open one stays.
let flBusy = null;
function flSeal(){
  if (flBusy) return flBusy;
  return flBusy = (async () => {
    for (let i = 0; i < 3 && flPend.size; i++) {
      let any = false;
      for (const n of [...flPend]) {
        if (flPriv.has(n)) { flPend.delete(n); continue; }
        const d = flText(n); if (!d) { flPend.delete(n); continue; }   // it isn't on this device
        try {
          const k = crypto.getRandomValues(new Uint8Array(32)), iv = crypto.getRandomValues(new Uint8Array(12)), ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await syKey(b64(k)), new TextEncoder().encode(d)));
          const all = new Uint8Array(12 + ct.length); all.set(iv); all.set(ct, 12);
          const p = "p" + uid(); if (!picWrite(p, b64(all))) break;
          if (privPics) privPics.add(p);
          flPriv.set(n, [p, b64(k)]); any = true;
        } catch (e) { break; }
      }
      if (any && !privWrite(privOpen ? db.links.filter(isPrivLink) : loadPriv())) break;
      [...flPend].forEach(n => { if (flPriv.has(n)) { flPend.delete(n); flNew.delete(n); } });
      if (!any) break;
    }
    flPendSave(); picTidySoon();
  })().catch(() => {}).finally(() => { flBusy = null; });
}
// Called with the private notes whenever those are written. Says which locked copies they use (kept) and remembers what still has to be locked
function flPrivOut(notes){
  const want = flNames(notes), all = [...want], before = flPend.size, fm = {};
  const need = all.filter(n => !flPriv.has(n)), here = flHere(need);
  flPend = new Set(need.filter(n => here.has(n)));
  if (flPend.size || before) flPendSave();
  if (flPend.size && !flBusy) setTimeout(flSeal, 50);
  // one taken out of the Private folder keeps its locked copy until the open one is there
  const pub = [...flNames(db.notes.filter(n => !n.priv).concat(db.nbin.map(x => x.n)))].filter(n => flPriv.has(n) && !want.has(n)), got = flHere(pub), late = pub.filter(n => !got.has(n));
  if (late.length) setTimeout(() => flOpen(late), 50);
  all.concat(late).sort().forEach(n => { if (flPriv.has(n)) fm[n] = flPriv.get(n); });
  return fm;
}
function flPrivIn(fm){ if (fm && typeof fm === "object") Object.keys(fm).forEach(n => { const v = fm[n]; if (Array.isArray(v) && /^p[a-z0-9]{5,59}$/.test(v[0]) && typeof v[1] === "string") { flPriv.set(n, v); if (privPics) privPics.add(v[0]); } }); }
// writes open copies again, for notes that are not private any more
async function flOpen(names){
  const here = flHere(names); let bad = 0;
  for (const n of names) if (!here.has(n) && flPriv.has(n)) { const d = await flRead(n); if (d) { flNew.add(n); if (!picWrite(n, d)) bad++; } }
  return !bad;
}

// ---- backups ----
// the files of these notes by name, the smallest first when they don't all fit
async function flPack(notes){
  const size = new Map(); notes.forEach(n => flOf(n).forEach(f => size.set(flName(f), f.z))); const fd = {}; let sum = 0, left = 0;
  for (const [n, z] of [...size].sort((a, b) => a[1] - b[1])) { if (sum + z > FL_PACK) { left++; continue; } const d = await flRead(n); if (d) { fd[n] = d; sum += z; } }
  return { fd: Object.keys(fd).length ? fd : undefined, left };
}
const flTotal = notes => { const size = new Map(); notes.forEach(n => flOf(n).forEach(f => size.set(f.r, f.z))); return [...size.values()].reduce((a, b) => a + b, 0); };
function flUnpack(fd, notes){
  if (!fd || typeof fd !== "object") return 0; let bad = 0;
  flNames(notes).forEach(n => { const d = fd[n]; if (typeof d === "string" && d.startsWith("data:") && picHash(d) === n && flWrite(d) !== n) bad++; });
  return bad;
}

// ---- a row in the note ----
const NQ_IC = {
  mic: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3"/></svg>',
  cam: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 8h3.200L8.800 5.500h6.400L16.800 8H20a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z"/><circle cx="12" cy="13" r="3.400"/></svg>',
  draw: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 20l1-4L16 5l3 3L8 19z"/><path d="M13 20c2-2 4 1 7-1"/></svg>',
  file: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M7 3h7l5 5v13H7zM14 3v5h5M10 13h6M10 17h4"/></svg>',
  plus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M12 5v14M5 12h14"/></svg>',
  play: '<svg class="nq-pl" viewBox="0 0 24 24" fill="currentColor"><path d="M8 5.500v13l11-6.500z"/></svg><svg class="nq-pa" viewBox="0 0 24 24" fill="currentColor"><path d="M7 5h3.600v14H7zM13.400 5H17v14h-3.600z"/></svg>'
};
const nqWave = (w, n) => { const s = (w || "").length ? w : "2".repeat(44); let h = ""; for (let i = 0; i < n; i++) h += '<i style="height:' + (14 + 86 * +s[Math.floor(i * s.length / n)] / 9).toFixed(0) + '%"></i>'; return '<span class="nq-v" aria-hidden="true">' + h + '</span>'; };
const nqKind = f => { const e = /\.([a-z0-9]{1,5})$/i.exec(f.n); return (e ? e[1].toUpperCase() : f.m.split("/")[0] === "text" ? "Text" : "File") + ", " + flSay(f.z); };
function nqRow(f, i){
  return '<div class="nq-r' + (f.k === "a" ? " nq-a" : "") + '" data-fr="' + esc(f.r) + '" data-fi="' + i + '">' +
    (f.k === "a" ? '<button type="button" class="nq-p" data-fa="play" aria-label="Play ' + esc(f.n) + '">' + NQ_IC.play + '</button><button type="button" class="nq-w nq-sk" data-fa="seek" aria-label="Move through the recording">' + nqWave(f.w, 44) + '</button><span class="nq-t">' + flTime(f.d) + '</span>'
      : '<button type="button" class="nq-go" data-fa="open"><span class="nq-i">' + NQ_IC.file + '</span><span class="nq-w"><b>' + esc(f.n) + '</b><i>' + esc(nqKind(f)) + '</i></span></button>') +
    '<button type="button" class="nq-m" data-fa="menu" aria-label="More">' + IC.dots + '</button></div>';
}

// a row's menu opens upwards where there is no room for it below
function nqMenu(title, items, sub, at){
  const mm = menuSheet(title, items, sub, at), sh = mm.el.querySelector(".sheet"), r = at.getBoundingClientRect();
  if (sh.scrollHeight > sh.clientHeight + 2 || mm.body.scrollHeight > mm.body.clientHeight + 2) { mm.el.classList.add("nq-up", "nq-ur"); mm.el.style.setProperty("--nq-b", Math.round(innerHeight - r.top + 2) + "px"); }
  return mm;
}

// ---- playing ----
// one at a time, and it stops when its note is closed
let nqOn = null;
function nqStop(){ if (!nqOn) return; const p = nqOn; nqOn = null; try { p.au.pause(); URL.revokeObjectURL(p.url); } catch (e) {} cancelAnimationFrame(p.raf); nqPaint(p.f, 0, false); }
function nqPaint(f, t, on){
  document.querySelectorAll('.nte-win .nq-a[data-fr="' + f.r + '"]').forEach(x => {
    x.classList.toggle("on", on); const L = x.querySelectorAll(".nq-v i"), k = f.d ? t / f.d * L.length : 0; L.forEach((b, i) => b.classList.toggle("y", i < k));
    x.querySelector(".nq-t").textContent = flTime(t > 0 ? t : f.d); x.querySelector(".nq-p").setAttribute("aria-label", (on ? "Pause " : "Play ") + f.n);
  });
}
async function nqPlay(f, at){
  if (nqOn && nqOn.f.r === f.r) {
    const { au } = nqOn;
    if (at !== undefined) { au.currentTime = at * f.d; if (!au.paused) return; }
    else if (!au.paused) { au.pause(); return; }
    au.play().catch(() => {}); return;
  }
  nqStop(); const me = nqOn = { f, au: new Audio(), url: "", raf: 0 };
  const d = await flRead(flName(f)); if (nqOn !== me) return;
  if (!d) { nqOn = null; nqGone(); return; }
  me.url = URL.createObjectURL(await flBlob(d)); if (nqOn !== me) { URL.revokeObjectURL(me.url); return; }
  const go = () => { if (nqOn !== me) return; nqPaint(f, Math.min(f.d, me.au.currentTime), !me.au.paused); if (!me.au.paused) me.raf = requestAnimationFrame(go); };
  me.au.onplay = me.au.onpause = me.au.onseeked = go; me.au.onended = () => { if (nqOn === me) nqStop(); };
  me.au.onerror = () => { if (nqOn === me) { nqStop(); toast("This recording can’t be played here"); } };
  me.au.src = me.url;
  if (at) me.au.addEventListener("loadedmetadata", () => { me.au.currentTime = at * f.d; }, { once: true });
  me.au.play().catch(() => {});
}
const nqGone = () => toast(syState().on ? "It isn’t on this device yet. Sync this device and the one it was added on" : "It isn’t on this device");

// ---- opening and saving ----
async function nqOut(f, how){
  const d = await flRead(flName(f)); if (!d) { nqGone(); return; }
  let name = f.n; if (f.k === "a" && !/\.[a-z0-9]{2,5}$/i.test(name)) name += /webm/.test(f.m) ? ".webm" : /amr|3gp/.test(f.m) ? ".3gp" : ".m4a";
  if (how === "save") { if (await saveTextFile(name, f.m, FL_RAW + flB64(d))) toast("Saved"); return; }
  if (!NATIVE) {   // a computer's browser opens what it can and saves the rest
    const a = document.createElement("a"); a.href = URL.createObjectURL(await flBlob(d)); a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 20000); return;
  }
  const r = await ask("noteFile", [how, name, f.m, flB64(d)], null, 60000);
  if (!r || !r.ok) toast(r && r.err === "none" ? "No app on this device opens this kind of file" : "That didn’t work");
}

// ---- previews of web addresses ----
// Looked up once and kept on this device (kdnw), not in the note. Never for private notes, as the site would be asked.
const NW_KEY = "kdnw", NW_SHOW = 5;
let nwAll = null, nwAsked = new Set();
function nwLoad(){ if (!nwAll) { try { nwAll = new Map(JSON.parse(localStorage.getItem(NW_KEY) || "[]")); } catch (e) { nwAll = new Map(); } } return nwAll; }
function nwKeep(){ const m = nwLoad(); while (m.size > 300) m.delete(m.keys().next().value); lsSet(NW_KEY, JSON.stringify([...m])); }
const nwSeen = new WeakMap();
function nwUrls(n){
  const was = nwSeen.get(n); if (was && was.x === n.x) return was.L;
  let L = []; if (/https?:\/\//i.test(n.x)) { const t = document.createElement("template"); t.innerHTML = ntHtml(n.x); L = [...new Set([...t.content.querySelectorAll("a[href]")].map(a => a.getAttribute("href")).filter(u => /^https?:\/\/[^\/]+\./i.test(u)))]; }
  nwSeen.set(n, { x: n.x, L }); return L;
}
const nwWant = n => n.priv || db.settings.notePrev === false ? [] : nwUrls(n).filter(u => !(n.nw || []).includes(u) && !ntLinks(n).some(l => normKey(l.url) === normKey(u))).slice(0, NW_SHOW);
function nwInfo(u){
  const l = findByUrl(u); if (l && !isPrivLink(l) && l.title) return { t: l.title, i: l.pic || l.img || "", s: l.ico || l.icon || "" };
  const e = nwLoad().get(u); return e && e.t ? e : null;
}
const nwOf = n => nwWant(n).map(u => [u, nwInfo(u)]).filter(x => x[1]);
// looks up what isn't known yet, then says so once for each that was found
async function nwFetch(n, done){
  for (const u of nwWant(n)) {
    if (n.priv) return;   // made private meanwhile
    const e = nwLoad().get(u); if (nwInfo(u) || nwAsked.has(u) || e && now() - e.at < 864e5) continue;
    nwAsked.add(u);
    const r = await ask("fetchMeta", [u], () => window.__DEMO && window.__demoMeta ? window.__demoMeta(u) : { err: "web" }, 30000);
    nwAsked.delete(u); if (!r || r.err === "web" || navigator.onLine === false) continue;
    const ok = !r.err && r.title; nwAll.delete(u); nwAll.set(u, ok ? { t: String(r.title).slice(0, 200), i: String(r.img || "").slice(0, 2000), s: String(r.icon || "").length < 20000 ? String(r.icon || "") : "", at: now() } : { at: now() }); nwKeep();
    if (ok) done();
  }
}
const nwPic = e => okPic(e.i) ? '<span class="nq-th"><img src="' + esc(e.i) + '" alt="" decoding="async" referrerpolicy="no-referrer"></span>' : '<span class="nq-i">' + (okPic(e.s) ? '<img src="' + esc(e.s) + '" alt="" referrerpolicy="no-referrer">' : IC.globe || IC.link) + '</span>';
const nwRow = ([u, e]) => '<div class="nq-r" data-wu="' + esc(u) + '"><button type="button" class="nq-go" data-wa="open">' + nwPic(e) + '<span class="nq-w"><b>' + esc(e.t) + '</b><i>' + esc(domain(u)) + '</i></span></button><button type="button" class="nq-m" data-wa="menu" aria-label="More">' + IC.dots + '</button></div>';

// the same on its card: small, and two at most
function nqCard(n){
  const A = flOf(n).map(f => f.k === "a" ? '<span class="nq-c nq-ca">' + NQ_IC.mic + nqWave(f.w, 26) + '<u>' + flTime(f.d) + '</u></span>' : '<span class="nq-c">' + NQ_IC.file + '<span>' + esc(f.n) + '</span></span>')
    .concat(nwOf(n).map(([u, e]) => '<span class="nq-c nq-cw">' + nwPic(e) + '<span>' + esc(e.t) + '</span></span>'));
  return A.length ? '<div class="nq-cs">' + A.slice(0, 2).join("") + (A.length > 2 ? '<span class="nte-more">' + (A.length - 2) + ' more</span>' : "") + '</div>' : "";
}

// ---- backgrounds ----
// Drawn here from a few numbers, in the note's colour, or in grey when it has none.
const NB = { hills: "Hills", pines: "Pines", waves: "Waves", night: "Night", dunes: "Dunes", blossom: "Blossom", autumn: "Autumn", snow: "Snow", peaks: "Peaks" };
function nbStyle(){
  if (document.getElementById("nbCss")) return;
  // W is the width it is drawn at, 300 the height. Cards and the picker use 400 and crop it. A wide window gets a wider drawing with more in it,
  // as a stretched one would be too tall and lose its top. There the sun and the moon come apart from the rest (far), so they are always whole.
  const draw = (W, far) => { const H = 300, q = W / 400, P = (d, o) => '<path d="' + d + '" opacity="' + o + '"/>', rnd = s => () => (s = s * 16807 % 2147483647) / 2147483647;
  const hill = (y, a, f, ph, o) => { let d = "M0 " + H; for (let x = 0; x <= W; x += 10) d += "L" + x + " " + (y + a * Math.sin(x * f + ph) + a * .4 * Math.sin(x * f * 2.3 + ph * 2)).toFixed(1); return P(d + "L" + W + " " + H + "Z", o); };
  const pine = (x, y, h, o) => { let d = ""; const r = v => v.toFixed(1); for (let i = 0; i < 4; i++) { const t = y - h + h * .2 * i, w = h * (.13 + .075 * i); d += "M" + r(x) + " " + r(t) + "L" + r(x + w) + " " + r(t + h * .34) + "L" + r(x - w) + " " + r(t + h * .34) + "Z"; } return P(d + "M" + r(x - h * .03) + " " + r(y - h * .1) + "h" + r(h * .06) + "v" + r(h * .14) + "h" + r(-h * .06) + "Z", o); };
  const dots = (n, R, top, a, b, o1, o2) => { let s = ""; for (let i = 0; i < n; i++) s += '<circle cx="' + (R() * W).toFixed(0) + '" cy="' + (R() * top).toFixed(0) + '" r="' + (a + R() * b).toFixed(1) + '" opacity="' + (o1 + R() * o2).toFixed(2) + '"/>'; return s; };
  const at = (x, y, a, k, o, in_) => '<g transform="translate(' + x + " " + y + ") rotate(" + a.toFixed(0) + ") scale(" + k.toFixed(2) + ')" opacity="' + o + '">' + in_ + "</g>", D = {}, sky = {};
  D.hills = hill(190, 18, .016, 1, .16) + hill(225, 16, .021, 3, .24) + hill(262, 11, .017, 5, .34);
  { const R = rnd(7); let s = hill(252, 7, .015, 2, .2); for (let i = 0; i < 13 * q; i++) s += pine(i * 33 + R() * 14, 262 + R() * 6, 62 + R() * 50, .2); for (let i = 0; i < 10 * q; i++) s += pine(i * 44 + R() * 20, 300, 70 + R() * 55, .34); D.pines = s; }
  D.waves = hill(206, 7, .05, 0, .13) + hill(228, 7, .043, 2, .18) + hill(250, 6, .05, 4, .24) + hill(270, 5, .04, 1, .32);
  const moon = P("M292 60a30 30 0 1 0 26 45a25 25 0 0 1-26-45Z", .4), sun = '<circle cx="292" cy="118" r="34" opacity=".3"/>', x = v => Math.round(v * q);
  if (far) { sky.night = moon; sky.dunes = sun; }
  D.night = dots(Math.round(46 * q), rnd(3), 225, .8, 1.5, .3, .4) + (far ? "" : moon) + hill(262, 10, .014, 2, .2) + hill(282, 7, .02, 0, .32);
  const dune = (a, b, c, d, e, f, o) => P("M0 " + a + "Q" + x(b) + " " + c + " " + x(d) + " " + e + "T" + W + " " + f + "V300H0Z", o);
  D.dunes = (far ? "" : sun) + dune(232, 90, 176, 190, 214, 190, .17) + dune(262, 120, 196, 232, 250, 236, .27) + dune(288, 150, 236, 270, 276, 262, .38);
  { const R = rnd(5), leaf = [0, 72, 144, 216, 288].map(t => '<path transform="rotate(' + t + ')" d="M0 -2C7 -6 8 -15 2.5 -18L0 -15.5L-2.5 -18C-8 -15 -7 -6 0 -2Z"/>').join("");
    let s = '<g fill="none" stroke="#000" stroke-linecap="round" opacity=".3"><path d="M410 205C350 212 300 232 232 226" stroke-width="5"/><path d="M350 214C330 190 306 180 286 176M308 224C290 246 268 256 250 260" stroke-width="3"/></g>';
    [[232, 226, 1], [254, 214, .8], [286, 176, 1.05], [306, 186, .75], [330, 196, .9], [250, 260, .95], [276, 246, .75], [352, 222, 1], [380, 196, .85], [318, 236, .7], [372, 232, .65]].forEach(([x, y, k]) => { s += at(x, y, R() * 70, k, .42, leaf); });
    s = W > 400 ? '<g transform="translate(' + (W - 400) + ' 0)">' + s + "</g>" : s;   // the branch grows in from the right
    for (let g = W - 400; g > -110; g -= 220) [[150, 250, .4], [190, 196, .35], [96, 278, .45], [212, 284, .35], [40, 262, .35], [126, 212, .3]].forEach(([x, y, k]) => { if (x + g > 8) s += at(x + g, y, R() * 70, k, .3, leaf); }); D.blossom = s; }
  { const R = rnd(23), leaf = '<path d="M0 24V8C-5 11 -11 11 -13 8L-10 6L-20 -1L-16 -3L-18 -11L-10 -8L-8 -11L-4 -5L-6 -19L-2 -16L0 -23L2 -16L6 -19L4 -5L8 -11L10 -8L18 -11L16 -3L20 -1L10 6L13 8C11 11 5 11 1.5 8V24Z"/>'; let s = "";
    for (let g = 0; g < W; g += 400) [[340, 120, .8, .24], [250, 170, .6, .22], [120, 190, .7, .22], [40, 140, .5, .18], [366, 196, 1, .28], [200, 222, .9, .26], [300, 236, .7, .28], [70, 240, 1, .3]].forEach(([x, y, k, o]) => { if (x + g < W) s += at(x + g, y, R() * 360, k, o, leaf); });
    for (let i = 0; i < 15 * q; i++) s += at((i * 29 + R() * 10).toFixed(0), (284 + R() * 12).toFixed(0), R() * 360, .9 + R() * .6, .32, leaf); D.autumn = s; }
  { let s = dots(Math.round(60 * q), rnd(17), 250, 1, 2.4, .2, .35) + hill(246, 9, .014, 1, .2); [[58, 262, 58], [88, 266, 40], [322, 258, 70], [356, 264, 48]].forEach(([x, y, h]) => { s += pine(x < 200 ? x : x + W - 400, y, h, .3); }); D.snow = s + hill(270, 7, .018, 4, .4); }
  { const side = (x, y, w, o) => P("M" + (x - w) + " 300L" + (x - w * .42) + " " + (y + (300 - y) * .46) + "L" + (x - w * .3) + " " + (y + (300 - y) * .38) + "L" + x + " " + y + "L" + (x + w * .26) + " " + (y + (300 - y) * .3) + "L" + (x + w * .36) + " " + (y + (300 - y) * .42) + "L" + (x + w) + " 300Z", o);
    const cap = (x, y, w, o) => { const k = 300 - y, b = y + k * .27; return P("M" + x + " " + y + "L" + (x + w * .234) + " " + b + "L" + (x + w * .1) + " " + (b - k * .07) + "L" + (x + w * .03) + " " + (b + k * .05) + "L" + (x - w * .07) + " " + (b - k * .06) + "L" + (x - w * .213) + " " + b + "Z", o); };
    // wider than one range, more of them stand side by side, every other one turned round and a little lower
    const n = Math.max(1, Math.round(W / 430)), f = W / n / 400, all = (fn, x, y, w, o) => { let z = ""; for (let i = 0; i < n; i++) z += fn((i + (i % 2 ? 1 - x / 400 : x / 400)) * W / n, y + (i % 2 ? 12 : 0), w * f, o); return z; };
    D.peaks = all(side, 66, 168, 130, .15) + all(side, 372, 156, 140, .15) + all(side, 214, 122, 150, .2) + all(cap, 214, 122, 150, .34) + all(side, 128, 196, 110, .22) + all(cap, 128, 196, 110, .28) + all(side, 312, 186, 120, .24) + all(cap, 312, 186, 120, .3) + hill(278, 7, .016, 1, .34); }
  return { D, sky }; };
  const css = document.createElement("style"); css.id = "nbCss";
  const url = x => 'url("data:image/svg+xml,' + encodeURIComponent(x) + '")', svg = (a, x) => '<svg xmlns="http://www.w3.org/2000/svg"' + a + ">" + x + "</svg>", box = (w, h, fit) => ' viewBox="' + w + " " + h + '" preserveAspectRatio="' + fit + '"';
  const base = draw(400).D, rules = sel => w => { const { D, sky } = draw(w, true); return Object.keys(D).map(k => sel + " > .sheet > .nb-" + k + " { --nbi: " + url(svg("", svg(' width="100%" height="100%"' + box("0 0", w + " 300", "xMidYMax slice"), D[k]) +
    (sky[k] ? svg(' width="100%" height="62%"' + box((k === "night" ? 60 : 90) + " " + (k === "night" ? 44 : 68), "310 130", "xMaxYMin meet"), sky[k]) : ""))) + "; }").join("\n"); };
  css.textContent = Object.keys(base).map(k => ".nb-" + k + " { --nbi: " + url(svg(box("0 0", "400 300", "xMidYMax slice"), base[k])) + "; }").join("\n") + rules(".nte-win")(400) +
    "@media (min-width: 720px) {" + rules(".nte-win")(560) + "}@media (min-width: 900px) {" + rules(".nte-win.nte-full")(860) + "}@media (min-width: 1500px) {" + rules(".nte-win.nte-full")(1300) + "}";
  document.head.appendChild(css);
}
const nbHtml = b => { if (!NB[b]) return ""; nbStyle(); return '<div class="nb nb-' + b + '" aria-hidden="true"></div>'; };
// the fitting attribute for a window or card, and its drawing behind the words
function nbPut(sheet, b){ const was = sheet.querySelector(":scope > .nb"); if ((sheet.dataset.b || "") === (NB[b] ? b : "") && !!was === !!NB[b]) return; if (was) was.remove(); if (NB[b]) { sheet.dataset.b = b; sheet.insertAdjacentHTML("afterbegin", nbHtml(b)); } else delete sheet.dataset.b; }

// ---- recording ----
// The app on Android records by itself and can write down the words at the same time. Elsewhere the browser records, without words.
// Resolves with { blob, d: seconds, w: the wave, text }, or null when it was thrown away
function nqRecord(secret){
  return new Promise(async res => {
    const own = NATIVE && typeof Android.recStart === "function", levels = []; let out = null, over = false, words = false, t0 = 0, tick = 0, web = null, fin = null;
    const m = modal({ title: "Recording", icon: NQ_IC.mic, sticky: true, low: true, body: '<div class="nq-rec"><b class="nq-clock">0:00</b><div class="nq-live" aria-hidden="true">' + "<i></i>".repeat(48) + '</div><p class="nq-said muted">Starting…</p></div>',
      onClose: () => { clearInterval(tick); window.__rec = null; if (!over) { over = true; if (web) web.end(); } if (own) nat("recStop", false); res(out); },
      actions: [{ label: "Discard", fn: () => { m.leave(); return false; } }, { label: "Done", cls: "pri", id: "nqDone", fn: () => { finish(); return false; } }] });
    if (secret) m.shows = () => true;
    m.recording = true; m.dirty = () => !over && t0 && now() - t0 > 3000;
    const say = m.body.querySelector(".nq-said"), clock = m.body.querySelector(".nq-clock"), bars = [...m.body.querySelectorAll(".nq-live i")], btn = m.foot.querySelector("#nqDone"); btn.disabled = true;
    const level = l => { levels.push(Math.max(0, Math.min(1, l))); const L = levels.slice(-bars.length); bars.forEach((b, i) => { const v = L[i - (bars.length - L.length)]; b.style.height = (v === undefined ? 5 : 5 + 95 * v) + "%"; }); };
    const wave = () => { if (!levels.length) return ""; const n = Math.min(44, levels.length), top = Math.max(.05, ...levels); return Array.from({ length: n }, (_, i) => { const a = levels.slice(Math.floor(i * levels.length / n), Math.max(Math.floor(i * levels.length / n) + 1, Math.floor((i + 1) * levels.length / n))); return Math.round(Math.max(...a) / top * 9); }).join(""); };
    const fail = t => { if (m.closed) return; over = true; if (own) nat("recStop", false); if (web) web.end(); m.close(); toast(t); };
    const done = (blob, d, text) => { if (m.closed) return; over = true; out = { blob, d, w: wave(), text: text || "" }; m.close(); };
    const began = () => { t0 = now(); btn.disabled = false; say.textContent = words ? "Your words show up here" : secret && own ? "Recording only. Private notes aren’t written down by a speech service" : "Recording"; tick = setInterval(() => { clock.textContent = flTime((now() - t0) / 1000); }, 250); };
    const finish = () => { if (over || !t0 || btn.disabled) return; btn.disabled = true; clearInterval(tick); say.textContent = "Saving…"; if (own) { nat("recStop", true); fin = setTimeout(() => fail("The recording couldn’t be saved"), 15000); } else web.stop(); };
    if (own) {
      window.__rec = e => {
        if (e.l !== undefined) level(e.l);
        if (e.t !== undefined && !m.closed) { say.textContent = e.t; say.classList.remove("muted"); say.scrollTop = say.scrollHeight; }
        if (e.words === false && words && !m.closed && say.classList.contains("muted")) { words = false; say.textContent = "Recording only. Speech can’t be written down on this device"; }
        if (e.err) fail(e.err);
        if (e.b !== undefined) { clearTimeout(fin); fetch("data:audio/mp4;base64," + e.b).then(r => r.blob()).then(b => done(b, e.d, e.text), () => fail("The recording couldn’t be saved")); }
      };
      const r = await ask("recStart", [!!secret], null, 120000); if (m.closed) { nat("recStop", false); return; }
      if (!r || !r.ok) return fail(r && r.err === "perm" ? "Allow the microphone to record" : "The microphone isn’t available right now");
      words = !!r.words; began(); return;
    }
    try {
      const st = await navigator.mediaDevices.getUserMedia({ audio: true }); if (m.closed) { st.getTracks().forEach(t => t.stop()); return; }
      const ac = new AudioContext(), an = ac.createAnalyser(); an.fftSize = 1024; ac.createMediaStreamSource(st).connect(an); const a = new Float32Array(an.fftSize), part = [], mr = new MediaRecorder(st, { audioBitsPerSecond: 32000 });
      const look = setInterval(() => { an.getFloatTimeDomainData(a); level(Math.min(1, Math.sqrt(a.reduce((x, v) => x + v * v, 0) / a.length) * 5)); }, 100);
      web = { end(){ clearInterval(look); st.getTracks().forEach(t => t.stop()); ac.close().catch(() => {}); }, stop(){ mr.onstop = () => { web.end(); done(new Blob(part, { type: (mr.mimeType || "audio/webm").split(";")[0] }), (now() - t0) / 1000); }; mr.stop(); } };
      mr.ondataavailable = e => { if (e.data.size) part.push(e.data); }; mr.start(1000); began();
    } catch (e) { fail("Allow the microphone to record"); }
  });
}

// ---- drawing ----
// The full page picture editor on an empty sheet, or on a picture that is there already
const nqSheet = () => { const c = document.createElement("canvas"); c.width = 1280; c.height = 960; return c.toDataURL("image/png"); };
async function nqDraw(src){
  const dark = document.documentElement.dataset.theme !== "light"; let ratio = 4 / 3, w = 1280;
  if (src) { try { const im = await loadImg(src); ratio = im.naturalWidth / im.naturalHeight; w = Math.min(1600, im.naturalWidth); } catch (e) { toast("That picture can’t be opened"); return ""; } }
  const d = await openImageEditor({ src: src || nqSheet(), blank: true, draw: true, under: !!src, paper: dark ? 0 : 5, pen: src ? "#ff5a5f" : dark ? "#ffffff" : "#000000", ratio, outW: w, mime: "image/jpeg", title: src ? "Draw on picture" : "Drawing" });
  if (!d) return "";
  // kept as small as the other pictures of notes
  return d.length <= NT_PIC * .8 ? d : ntShrink(await flBlob(d));
}

// ---- find in a note ----
// The found words are only coloured, nothing in the note changes for it
function nqFind(head, box, sc){
  const el = document.createElement("div"); el.className = "nq-find";
  el.innerHTML = '<input class="field" type="search" placeholder="Find in note" aria-label="Find in note" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search"><span class="nq-n" aria-live="polite"></span><button type="button" class="icon-btn" data-d="-1" aria-label="Previous"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 15l6-6 6 6"/></svg></button><button type="button" class="icon-btn" data-d="1" aria-label="Next"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg></button><button type="button" class="icon-btn" data-d="0" aria-label="Close find">' + IC.x + '</button>';
  head.after(el); const inp = el.querySelector("input"), say = el.querySelector(".nq-n"), can = !!(window.CSS && CSS.highlights && window.Highlight); let R = [], at = -1;
  const paint = () => { if (can) { CSS.highlights.set("nq-hit", new Highlight(...R.filter((_, i) => i !== at))); CSS.highlights.set("nq-now", new Highlight(...(R[at] ? [R[at]] : []))); } say.textContent = inp.value.trim() ? R.length ? at + 1 + " of " + R.length : "None" : ""; el.querySelectorAll('[data-d="1"],[data-d="-1"]').forEach(b => { b.disabled = R.length < 2; }); };
  const show = () => { const r = R[at]; if (!r) return; const a = r.getBoundingClientRect(), b = sc.getBoundingClientRect(); if (a.top < b.top + 30 || a.bottom > b.bottom - 30) sc.scrollTop += a.top - b.top - b.height * .35; };
  const look = keep => {
    const s = inp.value.trim().toLowerCase(), was = at; R = []; if (s) [...box.children].forEach(d => {
      const w = document.createTreeWalker(d, NodeFilter.SHOW_TEXT), T = []; let x, all = ""; while ((x = w.nextNode())) { T.push([all.length, x]); all += x.data; }
      const low = all.toLowerCase(); if (low.length !== all.length) return;
      const spot = i => { let k = T.length - 1; while (k > 0 && T[k][0] > i) k--; return [T[k][1], i - T[k][0]]; };
      for (let i = low.indexOf(s); i >= 0 && R.length < 2000; i = low.indexOf(s, i + s.length)) { const a = spot(i), b = spot(i + s.length - 1), r = document.createRange(); r.setStart(a[0], a[1]); r.setEnd(b[0], b[1] + 1); R.push(r); }
    });
    at = R.length ? keep && was >= 0 ? Math.min(was, R.length - 1) : 0 : -1; paint(); if (!keep) show();
  };
  const go = d => { if (!R.length) return; at = (at + d + R.length) % R.length; paint(); show(); };
  const end = () => { if (can) { CSS.highlights.delete("nq-hit"); CSS.highlights.delete("nq-now"); } el.remove(); };
  inp.addEventListener("input", () => look()); inp.addEventListener("keydown", e => { e.stopPropagation(); if (e.key === "Enter") { e.preventDefault(); go(e.shiftKey ? -1 : 1); } });
  paint(); inp.focus({ preventScroll: true });
  return { el, end, go, again: () => look(true), focus: () => { inp.focus(); inp.select(); } };
}
