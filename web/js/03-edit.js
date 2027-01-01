"use strict";
// ---- adding and editing links, folders ----
function newLink(url, extra){
  return fixLink(Object.assign({ id: uid(), url, added: now(), hue: randomHue() }, extra || {}));
}
// Fills in the title, description, preview picture and icon from the page itself (the app does this, the page can't).
async function enrich(l, force, added, quiet){
  if (!NATIVE) return;
  if (!force && l.title && l.icon && (l.img || l.noimg)) return;
  const r = await unbroken(() => ask("fetchMeta", [l.url], null, 30000), r => r && !r.err);
  if (!r || r.err || !byId(l.id)) return;
  badPic(r.img, false); badPic(r.icon, false);   // just looked up, so they get a fresh try
  if (r.title && (force || !l.title)) l.title = String(r.title).slice(0, 300);
  if (r.desc && (force || !l.desc)) l.desc = String(r.desc).slice(0, 600);
  if (r.img && !l.noimg && (force || !l.img)) l.img = String(r.img);
  if (r.icon && (force || !l.icon)) l.icon = String(r.icon);
  if (quiet) return;
  persist(); render();
  if (added) noteTwin(l, r.final);
}
// a link just added under an old address that forwards to one already saved (a renamed repo, say)
function noteTwin(l, final){
  if (!/^https?:/i.test(final || "") || normKey(final) === normKey(l.url)) return;
  const twin = sameAs(l, final); if (!twin) return;
  toast("Same page as “" + (twin.title || domain(twin.url)) + "”", { action: "Merge", ms: 10000, secret: isPrivLink(l), fn: () => { const x = byId(l.id); if (x) moveLink(x, final); } });
}
function quickSave(url, title, folder, later){
  const u = cleanUrl(url); if (!u) { toast("That isn’t a web address"); return null; }
  const ex = findByUrl(u);
  if (ex) { toast("Already in your library"); clipOffer = ""; renderClip(); return ex; }
  const l = newLink(u, { title: title || "", folder: folder || null });
  if (later) rlSet(l, true);
  db.links.unshift(l); persist();
  clipOffer = ""; if (view.t === "tag" || view.t === "folder") { /* stay where we are */ }
  render();
  toast((later ? "Added to the reading list: " : "Saved ") + domain(u), { action: "Edit", fn: () => openEditor(l) });
  enrich(l, false, true);
  return l;
}
// Called by the built-in browser's "Save to KlickDock" button.
window.KD = {
  keepStore: () => keepStore(), putStoreBack: () => putStoreBack(),
  findSel(src, small){ if (findNow) findNow.sel(src, small); },
  findShot(data){ if (findNow && findNow.shot) findNow.shot(data); },
  editLink(id){ const l = byId(id); if (l) openEditor(l); return !!l; },
  overOn: () => overOn(), overOff: () => overOff(), overStep: n => overStep(n), overTap: () => { const f = overFn; overFn = null; if (f) f(); },
  unpinLink(id){ const l = byId(id); if (l) { l.pin = false; persist(); render(); } },
  deleteLink(id){ const l = byId(id); if (l) { trashLinks([l]); db.links = db.links.filter(x => x.id !== id); persist(); render(); } },
  saveFromBrowser(url, title, later){
    const had = findByUrl(url);
    if (had) { if (later) { if (had.later && !had.read) return "listed:" + had.id; rlSet(had, true); persist(); render(); return "later:" + had.id; } return "exists:" + had.id; }
    const l = quickSave(url, title, null, later); return l ? (later ? "later:" : "added:") + l.id : "bad";
  },
  isSaved(url){ return !!findByUrl(url); },
  saveInfo(url){ const l = findByUrl(url); return !l ? "none:" : (l.later ? "later:" : "saved:") + l.id; },
  // The browser's Bookmarks list: the saved links by folder, private folder left out.
  bookmarks(){
    const mine = db.links.filter(l => !isPrivLink(l)), row = l => [l.url, (l.title || domain(l.url) || l.url).slice(0, 160)];
    const out = folderTree().filter(x => x.f.id !== PRIV).map(x => ({ n: x.f.name, l: mine.filter(l => fids(l).includes(x.f.id)).map(row) }));
    out.push({ n: "No folder", l: mine.filter(l => !fids(l).some(folderById)).map(row) });
    return JSON.stringify(out.filter(g => g.l.length));
  },
  saveState(url){ const l = findByUrl(url); return !l ? "none" : l.later ? "later" : "saved"; },
  removeLater(url){ const l = findByUrl(url); if (!l) return "bad"; rlSet(l, false); persist(); render(); return "ok"; },
  // A link saved from a private tab goes into the private folder, even while that folder is locked.
  savePrivate(url, title){
    const u = cleanUrl(url); if (!u) return "bad";
    const k = normKey(u);
    if (privOpen) {
      if (db.links.some(l => isPrivLink(l) && normKey(l.url) === k)) return "exists";
      const l = newLink(u, { title: title || "", folder: PRIV }); db.links.unshift(l); persist(); render(); enrich(l, false, true); return "added";
    }
    const arr = loadPriv();
    if (privBad) return "stuck";
    if (arr.some(l => normKey(l.url) === k)) return "exists";
    arr.unshift(newLink(u, { title: title || "", folder: PRIV }));
    if (!privWrite(arr)) return "bad";
    if (clipOffer && normKey(clipOffer) === k) { clipOffer = ""; renderClip(); }
    if (window.syncDirty) syncDirty();
    return "added";
  }
};

// ---- the editor ----
// copy and paste icons at the end of a row in the edit box
function clipBtns(id){
  return '<span class="cpb"><button class="icon-btn" type="button" data-cp="copy" data-for="' + id + '" aria-label="Copy">' + IC.copy + '</button><button class="icon-btn" type="button" data-cp="paste" data-for="' + id + '" aria-label="Paste">' + IC.clip + '</button></span>';
}
async function readClip(){
  let t = "";
  try { if (NATIVE && typeof Android.clipboard === "function") t = String(Android.clipboard() || ""); else if (navigator.clipboard && navigator.clipboard.readText) t = await navigator.clipboard.readText(); } catch (e) {}
  return t;
}
// A detailed photo makes an icon too big to keep, so it is packed tighter, then made smaller. See-through parts stay.
async function icoFit(src){
  const fits = s => s.length < ICO_MAX - 5000;
  if (fits(src)) return src;
  const im = await loadImg(src);
  for (const [w, mime, q] of [[192, "image/webp", 0.92], [192, "image/webp", 0.8], [144, "image/png"], [112, "image/png"], [96, "image/png"], [64, "image/png"]]) {
    const c = document.createElement("canvas"); c.width = c.height = w;
    const x = c.getContext("2d"); x.imageSmoothingQuality = "high"; x.drawImage(im, 0, 0, w, w);
    const s = c.toDataURL(mime, q);
    if (s.startsWith("data:" + mime) && fits(s)) return s;
  }
  return src;
}
// a window that slides down and away when it closes. A second tap while it goes does nothing.
function slideShut(m){
  const shut = m.close; let going = false;
  m.close = v => { if (going) return; going = true; if (sfUnseen(m.el)) return shut(v); m.el.classList.remove("ep-back", "ep-wait", "ep-hold"); m.el.classList.add("ep-out"); slidOff(m.el, () => shut(v)); };
}
function openEditor(link, pre){
  const isNew = !link;
  const d = link ? { ...link, tags: [...link.tags], xf: [...(link.xf || [])] } : { url: (pre && pre.url) || "", title: (pre && pre.title) || "", note: "", tags: [], folder: (pre && pre.folder !== undefined ? pre.folder : view.t === "folder" ? view.id : null), xf: [], pin: !(pre && pre.url) && view.t === "pinned", later: !(pre && pre.url) && view.t === "later", openIn: "default", hue: randomHue(), pic: "" };
  const html =
    '<div class="fld"><label for="eUrl">Address</label><div class="inline"><input class="field" id="eUrl" inputmode="url" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="example.com/page" value="' + esc(d.url) + '">' + clipBtns("eUrl") + '</div><div class="el-line" id="eLine" role="status"><span></span><button type="button" hidden></button></div></div>' +
    '<div class="fld"><label for="eTitle">Title</label><div class="inline"><input class="field" id="eTitle" autocomplete="off" placeholder="From the page if left empty" value="' + esc(d.title) + '">' + clipBtns("eTitle") + '</div></div>' +
    '<div class="fld"><span class="lbl">Folders</span><div id="eFolders"></div></div>' +
    '<div class="fld"><label for="eTag">Tags</label><div class="tagwrap"><div class="chips" id="eChips"><input id="eTag" placeholder="Add a tag" autocomplete="off" autocapitalize="off" enterkeyhint="done"></div><div class="sugs" id="eSugs" hidden></div></div></div>' +
    (link ? '<div class="fld"><span class="lbl">Notes</span><div id="eNotes"></div></div>' : '<div class="fld"><label for="eNote">Note</label><div class="inline top"><textarea class="field" id="eNote" maxlength="' + NOTE_MAX + '" placeholder="Why you saved it, a login hint, anything">' + esc(d.note) + '</textarea>' + clipBtns("eNote") + '</div></div>') +
    '<div class="fld"><span class="lbl">Open with</span><div class="seg full" id="eOpen">' + [["default", "Default"], ["internal", "KlickDock"], ["external", "External"], ["ask", "Ask"]].map(([k, n]) => '<button type="button" data-v="' + k + '" class="' + (d.openIn === k ? "on" : "") + '">' + n + '</button>').join("") + '</div><span class="hint" id="eOpenHint"></span></div>' +
    '<div class="fld"><span class="lbl">Card picture</span><div class="picrow"><div class="picbox" id="ePicPrev"><div class="ph"><span></span></div><img id="ePicCur" alt="" referrerpolicy="no-referrer" hidden></div><div class="picbtns v"><button class="btn sm" type="button" id="ePicPick">' + IC.upload + '<span id="ePicPickT">Choose photo</span></button><button class="btn sm" type="button" id="ePicNew">' + IC.plus + '<span>Create</span></button><button class="btn sm pri" type="button" id="ePicFind">' + IC.search + '<span>Find online</span></button>' + (link && NATIVE ? '<button class="btn sm" type="button" id="ePicGet">' + IC.refresh + '<span>Page picture</span></button>' : "") + '<button class="btn sm" type="button" id="ePicEdit">' + IC.edit + '<span>Edit</span></button><button class="btn sm" type="button" id="ePicDel">' + IC.trash + '<span>Remove</span></button></div></div><input type="file" id="ePicIn" accept="image/*" hidden></div>' +
    '<div class="fld"><span class="lbl">Icon</span><div class="picrow"><div class="icobox" id="eIcoPrev"><span class="ltr"></span><img id="eIcoImg" alt="" referrerpolicy="no-referrer" hidden></div><div class="picbtns v"><button class="btn sm" type="button" id="eIcoPick">' + IC.upload + '<span id="eIcoPickT">Choose icon</span></button><button class="btn sm" type="button" id="eIcoNew">' + IC.plus + '<span>Create</span></button><button class="btn sm pri" type="button" id="eIcoFind">' + IC.search + '<span>Find online</span></button><button class="btn sm" type="button" id="eIcoEdit">' + IC.edit + '<span>Edit</span></button><button class="btn sm" type="button" id="eIcoDel">' + IC.trash + '<span>Remove</span></button></div></div><div class="muted" style="font-size:13px;margin-top:6px">Shown on pins, tiles and browser tabs</div><input type="file" id="eIcoIn" accept="image/*" hidden></div>' +
    '<div class="fld"><span class="lbl">Colour</span><div class="swatches" id="eHue">' + [null].concat(PALETTE).map(h => '<button type="button" class="swatch' + (h === null ? " auto" : "") + ((d.hue == null ? null : d.hue) === h ? " on" : "") + '" data-h="' + (h === null ? "" : h) + '" aria-label="' + (h === null ? "Automatic" : "Colour " + h) + '"' + (h === null ? "" : ' style="--h:' + h + '"') + '>' + (h === null ? "A" : "") + '</button>').join("") + '</div></div>' +
    toggleHtml("ePin", "Pin to the top", "Pinned links also appear in the quick launcher", d.pin) +
    toggleHtml("eLater", "Reading list", "Keep it to read later", d.later);
  const m = modal({ title: isNew ? "Add a link" : "Edit link", body: html, wide: false, focus: !isNew, actions: (isNew ? [] : [{ label: "Delete", cls: "danger e-del", icon: IC.trash, fn: async () => { if (isPrivLink(link) && !(await askPrivDel(link))) return false; withUndo("Link deleted", () => { trashLinks([link]); db.links = db.links.filter(x => x.id !== link.id); }); } }]).concat([{ label: "Cancel", fn: () => { m.leave(); return false; } }, { label: isNew ? "Save" : "Save changes", cls: "pri", fn: save }]) });
  m.el.classList.add("ep-win"); slideShut(m);   // Edit link slides up and down like the picture editor
  // it is a long window and slow to draw the first time, so it is held below the screen until drawn. Otherwise the start of the slide is skipped
  m.el.classList.add("ep-hold"); requestAnimationFrame(() => requestAnimationFrame(() => { m.el.classList.remove("ep-hold"); if (m.el.classList.contains("sf-after")) m.el._in = Date.now(); }));
  setTimeout(() => { if (!m.closed) (window.requestIdleCallback || setTimeout)(() => needPacks()); }, 700);   // Create and Edit need the stickers, so they are fetched once this window is up and still
  const del = m.foot.querySelector(".e-del"); if (del) del.setAttribute("aria-label", "Delete link");
  const q = s => m.body.querySelector(s);
  const urlIn = q("#eUrl"), titleIn = q("#eTitle"), chips = q("#eChips"), tagIn = q("#eTag"), line = q("#eLine");
  let openIn = d.openIn, ready = false, fsel = null;
  const hint = () => { const own = fsel && fsel.has(PRIV) ? "a private tab" : "KlickDock’s browser"; q("#eOpenHint").textContent = openIn === "default" ? "Uses your setting: " + ({ internal: own, external: "the external browser", ask: "ask each time" }[db.settings.openMode]) : ({ internal: "Always opens in " + own, external: "Always opens in the external browser", ask: "Asks each time you open it" }[openIn]); };
  hint();
  const picPrev = q("#ePicPrev"), picIn = q("#ePicIn");
  const paintHue = () => picPrev.style.setProperty("--h", d.hue != null ? d.hue : hue(domain(cleanUrl(urlIn.value) || d.url || "x")));
  paintHue(); urlIn.addEventListener("change", paintHue);
  let pgSrc = "";   // the page's own picture as a data URL, once it has been fetched
  let noPg = !!d.noimg;   // the page's picture was removed for this link
  // What the page says about itself, for the address in the box. It is only kept when Save is tapped.
  let pg = null, looking = "";
  const keyNow = () => { const u = cleanUrl(urlIn.value); return u ? normKey(u) : ""; };
  const sameUrl = () => !!link && keyNow() === normKey(link.url);
  const pgHas = () => pg && pg.k === keyNow() ? pg : null;
  const pageImg = () => { if (noPg) return ""; const p = pgHas(); return p ? p.img : sameUrl() ? link.img : ""; };
  const pageIcon = () => { const p = pgHas(); return p ? p.icon : sameUrl() ? link.icon : ""; };
  // a picture from a file is cut to the shape it will be shown in, centred. The Edit button moves, zooms and changes it.
  // Edit link slides out of the way for the picture editor, and comes back after it
  let waiting = false;
  function showAgain(){
    if (!waiting || waitOn.classList.contains("m-under")) return;   // not while the picture editor is over it
    waiting = false;
    // the full page editor fades away with this window already in its place
    if (fullGoing()) { waitOn.classList.remove("ep-wait", "ep-back", "sf-return", "sf-after"); waitOn.classList.add("fpf-still"); return; }
    waitOn.classList.remove("ep-wait", "fpf-still"); waitOn.classList.add("ep-back");
  }
  let waitOn = null;
  // Edit link stays where it is while the phone's photo picker is up, and is still there if nothing is picked
  function pickFile(input){ input.click(); }
  // the Edit buttons do the same as picking a photo: Edit link slides away, the picture editor slides up, then both go back.
  // Create opens the full page editor, which fades in over this window, so that stays where it is
  async function editAside(from, how){
    if (waiting) return null;
    if (how.blank) { waiting = true; try { return await openImageEditor(how); } finally { waiting = false; } }
    waitOn = from.closest(".modal");
    if (waitOn) { waiting = true; waitOn.classList.remove("ep-back", "fpf-still"); waitOn.classList.add("ep-wait"); await sleep(220); }
    const r = await openImageEditor(Object.assign({ fade: true }, how));
    showAgain();
    return r;
  }
  async function readPic(file){
    const src = await new Promise((ok, no) => { const fr = new FileReader(); fr.onload = () => ok(String(fr.result)); fr.onerror = no; fr.readAsDataURL(file); });
    return loadImg(src);
  }
  // With no picture of your own the box shows what the card shows now: the page's picture, or the letter on the colour.
  function paintCover(){
    const cur = q("#ePicCur"), u = cleanUrl(urlIn.value) || d.url, src = pageImg() || (u ? coverFor(link, u) : "");
    picPrev.querySelector(".ph span").textContent = letter({ title: titleIn.value.trim(), url: cleanUrl(urlIn.value) || d.url || "" });
    if (src) { cur.hidden = false; if (cur.getAttribute("src") !== src) cur.src = src; } else { cur.hidden = true; cur.removeAttribute("src"); }
  }
  function drawPic(){
    paintCover();
    picPrev.classList.toggle("has", !!d.pic);
    picPrev.style.backgroundImage = d.pic ? 'url("' + d.pic + '")' : "";
    q("#ePicDel").hidden = !(d.pic || pageImg());
    q("#ePicEdit").hidden = !(d.pic || pgSrc);
    q("#ePicPickT").textContent = d.pic ? "Change photo" : "Choose photo";
  }
  drawPic();
  async function editPic(){
    const src = d.pic || pgSrc; if (!src) { toast("Choose a photo first"); return; }
    const r = await editAside(picPrev, { src, ratio: 16 / 9, outW: 720, mime: "image/jpeg", title: "Edit card picture" });
    if (r) { d.pic = r; drawPic(); }
  }
  // a picture or icon made from nothing: the editor opens on an empty sheet
  const blankSheet = (w, h) => { const c = document.createElement("canvas"); c.width = w; c.height = h; return c.toDataURL("image/png"); };
  q("#ePicNew").onclick = async () => {
    const r = await editAside(picPrev, { src: blankSheet(720, 405), blank: true, ratio: 16 / 9, outW: 720, mime: "image/jpeg", title: "Create card picture" });
    if (r) { d.pic = r; drawPic(); }
  };
  // the icon pins show: a small square picture of its own
  const icoPrev = q("#eIcoPrev"), icoImg = q("#eIcoImg"), icoIn = q("#eIcoIn");
  function drawIco(){
    const src = d.ico || pageIcon();
    icoPrev.style.setProperty("--h", d.hue != null ? d.hue : hue(domain(cleanUrl(urlIn.value) || d.url || "x")));
    icoPrev.querySelector(".ltr").textContent = letter({ title: titleIn.value.trim(), url: cleanUrl(urlIn.value) || d.url || "" });
    // only set when it changes, so a picture that would not load stays hidden and the letter shows, as it does on the pin
    if (src) { if (icoImg.getAttribute("src") !== src) { icoImg.hidden = false; icoImg.src = src; } } else { icoImg.hidden = true; icoImg.removeAttribute("src"); }
    icoPrev.classList.toggle("has", !!d.ico);
    q("#eIcoDel").hidden = !d.ico; q("#eIcoEdit").hidden = !d.ico; q("#eIcoPickT").textContent = d.ico ? "Change icon" : "Choose icon";
  }
  // hidden, not removed like other broken pictures, so a new one can still be shown here
  icoImg.onerror = () => { icoImg.hidden = true; };
  q("#ePicCur").onerror = e => { e.target.hidden = true; };
  drawIco();
  titleIn.addEventListener("input", drawIco);
  q("#eIcoPick").onclick = () => pickFile(icoIn);
  q("#eIcoDel").onclick = () => { d.ico = ""; drawIco(); };
  async function editIco(){
    if (!d.ico) return;
    const r = await editAside(icoPrev, { src: d.ico, ratio: 1, outW: 192, mime: "image/png", title: "Edit icon", clear: true });
    if (r) { d.ico = await icoFit(r); drawIco(); }
  }
  q("#eIcoEdit").onclick = editIco;
  q("#eIcoNew").onclick = async () => {
    const r = await editAside(icoPrev, { src: blankSheet(192, 192), blank: true, ratio: 1, outW: 192, mime: "image/png", title: "Create icon", clear: true });
    if (r) { d.ico = await icoFit(r); drawIco(); }
  };
  icoIn.onchange = async () => {
    const f = icoIn.files && icoIn.files[0]; icoIn.value = ""; if (!f) return;
    // the whole picture goes to the editor, so the part to keep can be chosen
    try { const im = await readPic(f), r = await editAside(icoPrev, { src: im.src, ratio: 1, outW: 192, mime: "image/png", title: "Position your icon", clear: true }); if (r) { d.ico = await icoFit(r); drawIco(); } } catch (e) { toast("That file isn’t a picture I can use"); }
  };
  titleIn.addEventListener("input", paintCover); urlIn.addEventListener("input", paintCover);
  // a picture found online goes to the editor like one from a file, so the part to keep can be chosen
  async function useFound(kind, data){
    try {
      const ico = kind === "ico", src = ico ? data : /^data:image\/(svg|png|gif|x-icon|vnd)/.test(data) ? await fpBack(data) : data;
      const r = await openImageEditor({ src, ratio: ico ? 1 : 16 / 9, outW: ico ? 192 : 720, mime: ico ? "image/png" : "image/jpeg", title: ico ? "Position your icon" : "Position your picture", clear: ico });
      if (!r) return;
      if (ico) { d.ico = await icoFit(r); drawIco(); } else { d.pic = r; drawPic(); }
    } catch (e) { toast("That picture can’t be opened"); }
  }
  const find = kind => openFinder({ kind, url: cleanUrl(urlIn.value) || d.url || "", title: titleIn.value.trim(), priv: fsel.has(PRIV), done: useFound });
  q("#ePicFind").onclick = () => find("pic");
  q("#eIcoFind").onclick = () => find("ico");
  q("#ePicPick").onclick = () => pickFile(picIn);
  q("#ePicEdit").onclick = editPic;
  // With no picture of your own, the page picture is fetched in the background so Edit can work on it straight away.
  async function loadPre(){
    pgSrc = ""; drawPic();
    const src = pageImg();
    if (d.pic || !src || !NATIVE) return;
    const r = await ask("fetchImage", [src], null, 30000);
    if (!r || !r.data || d.pic || noPg) return;
    pgSrc = String(r.data); drawPic();
  }
  loadPre();
  q("#ePicDel").onclick = () => { if (d.pic) d.pic = ""; else noPg = true; drawPic(); loadPre(); };
  // Fetches the page's own picture again (a link's picture is only read when it is first saved).
  if (q("#ePicGet")) q("#ePicGet").onclick = async () => {
    const b = q("#ePicGet"), u = cleanUrl(urlIn.value) || link.url, t = q("#ePicGet span");
    b.disabled = true; t.textContent = "Looking…";
    const r = await ask("fetchMeta", [u], null, 30000);
    b.disabled = false; t.textContent = "Page picture";
    if (m.closed || u !== (cleanUrl(urlIn.value) || link.url)) return;
    if (!r || r.err || !r.img) { toast("No picture found on that page"); return; }   // a picture of your own stays
    d.pic = ""; pg = pageSays(u, r); noPg = false;
    await loadPre(); toast("Page picture updated. Tap Edit to adjust it");
  };
  picIn.onchange = async () => {
    const f = picIn.files && picIn.files[0]; picIn.value = ""; if (!f) return;
    try { const im = await readPic(f), r = await editAside(picPrev, { src: im.src, ratio: 16 / 9, outW: 720, mime: "image/jpeg", title: "Position your picture" }); if (r) { d.pic = r; drawPic(); } } catch (e) { toast("That file isn’t a picture I can use"); }
  };
  q("#eHue").onclick = e => { const b = e.target.closest("button"); if (!b) return; d.hue = b.dataset.h === "" ? null : +b.dataset.h; paintHue(); drawIco(); q("#eHue").querySelectorAll("button").forEach(x => x.classList.toggle("on", x === b)); };
  q("#eOpen").onclick = e => { const b = e.target.closest("button"); if (!b) return; openIn = b.dataset.v; q("#eOpen").querySelectorAll("button").forEach(x => x.classList.toggle("on", x === b)); hint(); };
  function drawChips(){
    chips.querySelectorAll(".chip").forEach(c => c.remove());
    d.tags.forEach((t, i) => { const c = document.createElement("span"); c.className = "chip"; c.innerHTML = esc(t) + '<button type="button" aria-label="Remove ' + esc(t) + '">' + IC.x + '</button>'; c.querySelector("button").onclick = () => { d.tags.splice(i, 1); drawChips(); }; chips.insertBefore(c, tagIn); });
  }
  function takeTags(){
    tagIn.value.split(/[,\n]/).map(canonTag).filter(Boolean).forEach(tag => { if (!d.tags.some(x => x.toLowerCase() === tag.toLowerCase())) d.tags.push(tag); });
    tagIn.value = ""; drawChips(); showSugs();
  }
  drawChips();
  tagIn.addEventListener("keydown", e => { if (e.key === "Enter" || e.key === ",") { e.preventDefault(); takeTags(); } else if (e.key === "Backspace" && !tagIn.value && d.tags.length) { d.tags.pop(); drawChips(); } });
  // the app's own suggestion list, since the stock one can't be themed
  const sugs = q("#eSugs");
  function showSugs(){
    const typed = tagIn.value.trim().toLowerCase().replace(/^#/, "");
    const have = new Set(d.tags.map(t => t.toLowerCase()));
    const list = allTags().filter(t => !have.has(t.name.toLowerCase()) && (!typed || t.name.toLowerCase().includes(typed))).slice(0, 8);
    if (!list.length || document.activeElement !== tagIn) { sugs.hidden = true; return; }
    sugs.innerHTML = list.map(t => '<button type="button" class="sug" data-t="' + esc(t.name) + '"><span>' + esc(t.name) + '</span><i>' + t.n + '</i></button>').join("");
    sugs.hidden = false;
  }
  sugs.addEventListener("pointerdown", e => e.preventDefault());   // keeps the typing box focused so nothing is added half-typed
  sugs.addEventListener("click", e => { const b = e.target.closest(".sug"); if (!b) return; tagIn.value = b.dataset.t; takeTags(); tagIn.focus(); showSugs(); });
  tagIn.addEventListener("input", () => { if (tagIn.value.includes(",")) takeTags(); else showSugs(); });   // phone keyboards don't say which key was pressed, so the comma is looked for in the box
  tagIn.addEventListener("focus", showSugs);
  tagIn.addEventListener("blur", () => { sugs.hidden = true; });
  tagIn.addEventListener("change", takeTags);
  tagIn.addEventListener("blur", takeTags);
  fsel = new Set(fids(d)); // a private link can't go on the reading list, so that switch is put away
  bindFSummary(q("#eFolders"), fsel, () => { const t = q("#eLater"); if (t) (t.closest(".sw") || t).style.display = fsel.has(PRIV) ? "none" : ""; hint(); if (ready) drawLine(); });
  bindToggle(m.body, "ePin", on => { d.pin = on; });
  bindToggle(m.body, "eLater", on => { d.later = on; });
  m.body.addEventListener("click", async e => {
    const b = e.target.closest("[data-cp]"); if (!b) return;
    const el = q("#" + b.dataset.for); if (!el) return;
    if (b.dataset.cp === "copy") { if (el.value.trim()) copyText(el.value, "Copied"); else toast("Nothing to copy"); return; }
    const t = await readClip();
    if (!t) { toast("The clipboard is empty"); return; }
    if (el.id === "eNote") { const a = el.selectionStart == null ? el.value.length : el.selectionStart, z = el.selectionEnd == null ? a : el.selectionEnd; el.value = el.value.slice(0, a) + t + el.value.slice(z); el.selectionStart = el.selectionEnd = a + t.length; }
    else el.value = el.id === "eUrl" ? pullUrl(t) : t.trim().replace(/\s+/g, " ");
    el.dispatchEvent(new Event("input")); el.dispatchEvent(new Event("change"));
  });
  // ---- the line under the address: always there and one row high, so nothing below it moves ----
  const pageSays = (u, r) => ({ k: normKey(u), got: true, title: String(r.title || "").slice(0, 300), desc: String(r.desc || "").slice(0, 600), img: String(r.img || ""), icon: String(r.icon || ""), final: String(r.final || "") });
  let tried = false, wasKey = keyNow(), autoTitle = null, offered = "", lineFn = null, typing = false;
  const titleWas = titleIn.value;
  const nameOf = l => "“" + (l.title || domain(l.url)) + "”";
  // the same address saved already. A link that keeps its address is never stopped by a copy that was there before
  function twinOf(u){
    const priv = fsel.has(PRIV), k = normKey(u);
    if (link && normKey(link.url) === k && isPrivLink(link) === priv) return null;
    return db.links.find(l => l !== link && l.id !== (link && link.id) && isPrivLink(l) === priv && normKey(l.url) === k) || null;
  }
  function goTo(l){
    const now0 = JSON.parse(state()), was0 = JSON.parse(asOpened);
    if (autoTitle !== null && titleIn.value === autoTitle) now0[1] = was0[1];
    now0[0] = was0[0];   // the address is what brought us here
    const go = () => { m.close(); setTimeout(() => { if (byId(l.id)) openEditor(l); }, 0); };
    if (JSON.stringify(now0) !== JSON.stringify(was0)) askDiscard().then(ok => { if (ok) go(); }); else go();
  }
  function drawLine(){
    const raw = urlIn.value.trim(), u = cleanUrl(raw), p = pgHas();
    let text = "", kind = "", act = "", fn = null;
    const dup = u && twinOf(u);
    const fwd = !dup && p && /^https?:/i.test(p.final) && normKey(p.final) !== p.k ? twinOf(p.final) : null;
    if (dup || fwd) { const t = dup || fwd; text = (dup ? "Already saved as " : "Same page as ") + nameOf(t); kind = dup && !typing ? "bad" : ""; act = "Edit that one"; fn = () => goTo(t); }
    else if (!u && tried) { text = raw ? "That isn’t a web address" : "Type or paste an address first"; kind = "bad"; }
    else if (u && looking === u) { text = "Reading the page…"; kind = "busy"; }
    else if (p && p.failed) text = "The page can’t be read, but you can save it";
    else if (p && link && p.title && p.title !== titleIn.value.trim() && !sameUrl()) { text = "Page title: " + p.title; act = "Use it"; fn = () => { titleIn.value = autoTitle = p.title; titleIn.dispatchEvent(new Event("input")); drawLine(); }; }
    else if (p && !sameUrl()) text = p.img ? "Title and picture found" : p.title ? "Title found, the page has no picture" : "The page gives no title or picture";
    else if (link && sameUrl()) text = "Added " + ago(link.added) + ", " + (link.n ? "opened " + plural(link.n, "time") : "not opened yet");
    else if (offered && !raw) { text = domain(offered) + " is on your clipboard"; act = "Use it"; fn = () => { urlIn.value = offered; offered = ""; urlIn.dispatchEvent(new Event("input")); urlIn.dispatchEvent(new Event("change")); }; }
    else text = u ? "Ready to save" : "Type or paste a web address";
    if (kind !== "bad") tried = tried && !u;
    line.className = "el-line" + (kind ? " el-" + kind : "");
    line.firstChild.textContent = text; line.lastChild.hidden = !act; line.lastChild.textContent = act; lineFn = fn;
  }
  line.lastChild.onclick = () => { if (lineFn) lineFn(); };
  // another address: what was removed or found for the last one no longer counts
  function moved(){
    const k = keyNow(); if (k === wasKey) return false;
    wasKey = k; noPg = sameUrl() && !!d.noimg;
    if (autoTitle !== null && titleIn.value === autoTitle) { titleIn.value = titleWas; autoTitle = null; dimCopy(); }   // the last page's title doesn't belong to this one
    return true;
  }
  async function look(){
    const u = cleanUrl(urlIn.value);
    if (!u || !NATIVE || looking === u || sameUrl() || (pgHas() && !pg.failed) || twinOf(u)) { drawLine(); return; }
    looking = u; drawLine();
    const r = await unbroken(() => ask("fetchMeta", [u], null, 20000), r => r && !r.err, () => m.closed);
    if (looking === u) looking = "";
    if (m.closed || cleanUrl(urlIn.value) !== u) return;
    pg = !r || r.err ? { k: normKey(u), failed: true, title: "", desc: "", img: "", icon: "", final: "" } : pageSays(u, r);
    // a title is only put in where there is none, or where the last page looked up put one
    if (pg.title && (!titleIn.value.trim() || (autoTitle !== null && titleIn.value === autoTitle))) { titleIn.value = autoTitle = pg.title; dimCopy(); }
    drawIco(); loadPre(); drawLine();
  }
  const dimCopy = () => m.body.querySelectorAll('[data-cp="copy"]').forEach(b => { b.disabled = !q("#" + b.dataset.for).value.trim(); });
  ["input", "change"].forEach(t => m.body.addEventListener(t, dimCopy, true));
  dimCopy();
  urlIn.addEventListener("input", () => { typing = true; drawLine(); drawIco(); });
  urlIn.addEventListener("paste", () => setTimeout(() => urlIn.dispatchEvent(new Event("change"))));
  urlIn.addEventListener("change", () => {
    typing = false;
    if (!cleanUrl(urlIn.value) && urlIn.value.trim()) { const u = pullUrl(urlIn.value); if (cleanUrl(u)) urlIn.value = u; else tried = true; }
    if (moved()) { drawIco(); loadPre(); }
    look();
  });
  if (isNew && !d.url && clipOffer && !findByUrl(clipOffer)) offered = clipOffer;
  // everything Save would keep, to tell whether Back would lose something
  const state = () => JSON.stringify([urlIn.value, titleIn.value, link ? "" : q("#eNote").value, d.tags.concat(tagIn.value.trim()).filter(Boolean), [...fsel], !!d.pin, !!d.later, openIn, d.hue, d.pic || "", d.ico || "", noPg, pg && pg.got ? pg.img : ""]);
  const asOpened = state();
  m.dirty = () => state() !== asOpened && !(isNew && autoOnly());
  // a title the page filled in by itself is nothing to ask about
  const autoOnly = () => { if (autoTitle === null || titleIn.value !== autoTitle) return false; const s = JSON.parse(state()); s[1] = titleWas; s[s.length - 1] = ""; return JSON.stringify(s) === asOpened; };
  ready = true;
  if (isNew && d.url) look(); else drawLine();   // a shared link is read straight away
  if (link) { ntRows(q("#eNotes"), link); m.again = () => ntRows(q("#eNotes"), link); }
  m.link = link || null;
  m.secret = () => !!(link && isPrivLink(link)) || fsel.has(PRIV);
  function save(){
    takeTags();
    const u = cleanUrl(urlIn.value);
    if (!u || twinOf(u)) { tried = true; typing = false; drawLine(); m.body.scrollTo({ top: 0, behavior: "smooth" }); return false; }
    moved();
    const p = pgHas() && !pg.failed ? pg : null;
    const fl = [...fsel], fid = fl[0] || null;
    const fields = { url: u, title: titleIn.value.trim(), ...(link ? {} : { note: q("#eNote").value.trim() }), tags: d.tags, folder: fid, xf: fl.slice(1), pin: d.pin, openIn, hue: d.hue, pic: d.pic, ico: d.ico || "", noimg: noPg };
    if (p && !fields.title) fields.title = p.title;
    if (link) {
      const urlChanged = normKey(link.url) !== normKey(u), later = d.later && fid !== PRIV;
      Object.assign(link, fields);
      if (later !== !!link.later) rlSet(link, later);
      if (urlChanged) { link.st = null; link.img = ""; link.icon = ""; link.desc = ""; }
      if (p) Object.assign(link, { img: p.img, icon: p.icon || link.icon, desc: p.desc || link.desc });
      if (noPg) link.img = "";
      // deleted while it was open (an Undo, say): what was typed is not thrown away
      if (!byId(link.id)) { db.links.unshift(link); db.trash = (db.trash || []).filter(t => t.l.id !== link.id); }
      persist(); render(); toast("Saved");
      if ((urlChanged && !p) || !link.title) enrich(link);
    } else {
      const l = newLink(u, fields);
      if (p) Object.assign(l, { img: noPg ? "" : p.img, icon: p.icon, desc: p.desc });
      if (d.later && fid !== PRIV) rlSet(l, true);
      if (fid !== PRIV) db.settings.lastFolder = fid;   // the next shared link never starts in the Private folder by itself
      db.links.unshift(l); persist(); render(); toast("Link added");
      if (!p) enrich(l, false, true);
    }
  }
  return m;
}

// ---- folder helpers ----
// Resolves to a folder id, null for "no folder", or undefined when cancelled.
// A list of folders with tick boxes. A link can be in several at once. The Private folder (when it is open) can't be mixed with the others.
const folderRows = (sel, k) => folderTree().filter(({ f }) => !k || fold(f.id === PRIV ? "Private folder" : folderPath(f.id)).includes(k)).map(({ f, depth }) =>
  '<button type="button" class="fck' + (sel.has(f.id) ? " on" : "") + '" data-f="' + esc(f.id) + '" role="checkbox" aria-checked="' + sel.has(f.id) + '" style="padding-left:' + (k ? 10 : folderPad(depth)) + 'px"><i>' + IC.check + '</i>' + (f.id === PRIV ? IC.lock : IC.folder) + '<span class="nm">' + esc(f.id === PRIV ? "Private folder" : f.name) + (k && f.parent ? '<small>in ' + esc(folderPath(f.parent)) + '</small>' : "") + '</span>' + (sel.size > 1 && [...sel][0] === f.id ? "<em>Main</em>" : "") + '</button>').join("");
// The Private folder while it is locked: tapping it asks to unlock, then picks it.
const lockedRow = (k, one) => !privReady() || k && !fold("Private folder").includes(k) ? "" : '<button type="button" class="fck' + (one ? " slx-one" : "") + '" data-unlock="1" style="padding-left:10px"><i></i>' + IC.lock + '<span class="nm">Private folder</span><em>Locked</em></button>';
function bindFChecks(root, sel, made, changed){
  root.innerHTML = (db.folders.length > 8 ? '<div class="fdx-bar"><input class="field" type="search" placeholder="Search folders" aria-label="Search folders" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search"></div>' : "") +
    '<div class="fchecks fdx-list"></div><button type="button" class="fck new" data-new="1"><i>+</i><span class="nm">New folder…</span></button>';
  const list = root.querySelector(".fchecks"), find = root.querySelector("input");
  const draw = () => {
    const top = list.scrollTop;
    const k = find ? fold(find.value).trim() : "";
    list.innerHTML = folderRows(sel, k) + lockedRow(k) || '<p class="muted fdx-none">' + (db.folders.length ? "No folders found" : "No folders yet") + '</p>';
    list.scrollTop = top;
    if (changed) changed();
  };
  draw(); kdsGrip(list);
  requestAnimationFrame(() => { const on = list.querySelector(".fck.on"); if (on) list.scrollTop = on.offsetTop - list.offsetTop - 52; });   // what is ticked already is in sight
  if (find) { find.addEventListener("input", () => { draw(); list.scrollTop = 0; }); find.addEventListener("keydown", e => { if (e.key === "Enter") find.blur(); }); requestAnimationFrame(() => { list.style.minHeight = list.offsetHeight + "px"; }); }
  root.addEventListener("click", async e => {
    const b = e.target.closest(".fck"); if (!b) return;
    if (b.dataset.new) {
      const f = await newFolderFlow(); if (!f) return;
      made.push(f.id); sel.delete(PRIV); sel.add(f.id);
      if (find) find.value = "";
      draw();
      const row = list.querySelector('[data-f="' + f.id + '"]'); if (row) row.scrollIntoView({ block: "nearest" });
      return;
    }
    if (b.dataset.unlock && !(await privLetIn() && root.isConnected)) return;
    const id = b.dataset.unlock ? PRIV : b.dataset.f;
    if (sel.has(id)) sel.delete(id);
    else { if (id === PRIV) sel.clear(); else sel.delete(PRIV); sel.add(id); }
    draw();
  });
}
// The edit window only shows the folders a link is in, with a button for the full list, so it stays short however many folders there are
function bindFSummary(root, sel, changed){
  const draw = () => {
    const ch = [...sel].map(id => { const f = id === PRIV ? { name: "Private folder" } : db.folders.find(x => x.id === id); return f ? '<span class="fchip">' + (id === PRIV ? IC.lock : IC.folder) + esc(f.name) + '</span>' : ""; }).join("");
    root.innerHTML = '<div class="fsum">' + (ch || '<span class="muted">No folder</span>') + '<button type="button" class="fchoose">' + (sel.size ? "Change…" : "Choose folders…") + '</button></div>';
    if (changed) changed();
  };
  draw();
  root.addEventListener("click", async e => {
    if (!e.target.closest(".fchoose")) return;
    const out = await pickFolders("Folders", [...sel]);
    if (out) { sel.clear(); out.forEach(x => sel.add(x)); draw(); }
  });
}
// a folder made in a window that was then cancelled goes again, unless something is in it already
function unmake(made){
  const n = db.folders.length;
  db.folders = db.folders.filter(f => !made.includes(f.id) || db.links.some(l => fids(l).includes(f.id)) || db.folders.some(x => x.parent === f.id && !made.includes(x.id)));
  if (db.folders.length !== n) { persist(); render(); }
}
function pickFolders(title, current){
  return new Promise(res => {
    const sel = new Set(current || []), made = []; let out;
    const m = modal({ title, body: '<div id="pfChecks"></div>', onClose: () => { if (!out) unmake(made); res(out); },
      over: true, actions: [{ label: "Cancel" }, { id: "pfOk", label: "Done", cls: "pri", fn: () => { out = [...sel]; } }] });
    // it goes away when the Private folder locks: a link put in there while it is locked would be saved nowhere
    m.shows = () => privOpen;
    bindFChecks(m.body.querySelector("#pfChecks"), sel, made);
  });
}
// Moving the ticked links. Move takes them out of the folders they are in, Add leaves them there too. The same two words as dropping a card on a folder.
function moveDialog(L){
  const made = [], n = L.length, NONE = "-";
  const priv = L.some(isPrivLink);   // the Private folder can't be mixed with other folders, so then there is only moving
  let add = false, to = "", also = new Set(), done = false;
  const has = id => L.filter(l => id === NONE ? !l.folder : fids(l).includes(id)).length;
  const only = id => L.filter(l => id === NONE ? !l.folder : fids(l).join() === id).length;   // in that one and no other
  const m = modal({ title: "Move " + plural(n, "link"), icon: IC.moveto, onClose: () => { if (!done) unmake(made); }, body:
    (priv ? "" : '<div class="seg full txt slx-how"><button type="button" class="on" data-how="move">Move</button><button type="button" data-how="add">Add</button></div>') +
    '<p class="slx-say"></p>' +
    (db.folders.length > 8 ? '<div class="fdx-bar"><input class="field" type="search" placeholder="Search folders" aria-label="Search folders" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search"></div>' : "") +
    '<div class="fchecks fdx-list"></div><button type="button" class="fck new" data-new="1"><i>+</i><span class="nm">New folder…</span></button>',
    actions: [{ label: "Cancel" }, { id: "slxOk", label: "Move", cls: "pri", fn: save }] });
  m.shows = () => privOpen;   // as in pickFolders
  const q = s => m.body.querySelector(s), list = q(".fchecks"), find = q("input"), ok = m.foot.querySelector("#slxOk");
  const row = (id, ic, name, pad, sub) => {
    const c = has(id), stay = add ? c === n || id === NONE : only(id) === n, on = add ? id !== NONE && stay || also.has(id) : to === id;
    return '<button type="button" class="fck' + (on ? " on" : "") + (stay ? " slx-stay" : "") + (add ? "" : " slx-one") + '" data-f="' + esc(id) + '" role="' + (add ? "checkbox" : "radio") + '" aria-checked="' + on + '"' + (stay ? " disabled" : "") + ' style="padding-left:' + pad + 'px"><i>' + IC.check + '</i>' + ic +
      '<span class="nm">' + esc(name) + (sub ? '<small>in ' + esc(sub) + '</small>' : "") + '</span>' + (c ? '<em>' + (c === n ? n === 1 ? "In here" : "All in here" : c + " in here") + '</em>' : "") + '</button>';
  };
  function draw(){
    const k = find ? fold(find.value).trim() : "", top = list.scrollTop;
    q(".slx-say").textContent = (add ? "Keeps " : "Takes ") + (n === 1 ? "it" : "them") + (add ? " in the old folders too." : " out of the old folders.");
    const name = f => f.id === PRIV ? "Private folder" : f.name, path = f => f.id === PRIV ? "Private folder" : folderPath(f.id);
    list.innerHTML = (!k ? row(NONE, IC.inbox, "No folder", 10) : "") +
      folderTree().filter(({ f }) => (!add || f.id !== PRIV) && (!k || fold(path(f)).includes(k))).map(({ f, depth }) => row(f.id, f.id === PRIV ? IC.lock : IC.folder, name(f), k ? 10 : folderPad(depth), k && f.parent ? folderPath(f.parent) : "")).join("") + (add ? "" : lockedRow(k, true)) ||
      '<p class="muted fdx-none">' + (k ? "No folders found" : "No folders yet") + '</p>';
    list.scrollTop = top;
    ok.querySelector("span").textContent = add ? "Add" : "Move";
    ok.disabled = add ? !also.size : !to;
  }
  function save(){
    const ids = add ? [...also].filter(folderById) : to === NONE ? [] : [to];
    if (add ? !ids.length : !to || ids.length && !folderById(to)) return false;
    done = true;
    const ch = L.filter(l => db.links.includes(l) && (add ? ids.some(i => !fids(l).includes(i)) : fids(l).join() !== ids.join()));
    clearSel();
    withUndo((add ? "Added " : "Moved ") + plural(ch.length, "link") + " to " + (!ids.length ? "No folder" : ids.length > 1 ? ids.length + " folders" : placeName(ids[0])), () => ch.forEach(l => setFolders(l, add ? fids(l).concat(ids) : ids)));
  }
  const pick = id => { if (!add) to = to === id ? "" : id; else if (also.has(id)) also.delete(id); else also.add(id); };
  m.body.addEventListener("click", async e => {
    const how = e.target.closest("[data-how]");
    if (how) {
      const next = how.dataset.how === "add"; if (next === add) return;
      // what was picked goes along to the other side when it can be picked there
      if (next) also = new Set(to && to !== NONE && to !== PRIV && has(to) < n ? [to] : []);
      else { const x = [...also]; to = x.length === 1 && only(x[0]) < n ? x[0] : ""; }
      add = next; m.body.querySelectorAll("[data-how]").forEach(b => b.classList.toggle("on", b === how)); draw(); return;
    }
    const b = e.target.closest(".fck"); if (!b || b.disabled) return;
    if (b.dataset.new) {
      const f = await newFolderFlow(); if (!f || m.closed) return;
      made.push(f.id); if (add) also.add(f.id); else to = f.id;
      if (find) find.value = "";
      draw();
      const r = list.querySelector('[data-f="' + f.id + '"]'); if (r) r.scrollIntoView({ block: "nearest" });
      return;
    }
    if (b.dataset.unlock) { if (!await privLetIn() || m.closed) return; to = PRIV; draw(); return; }
    pick(b.dataset.f); draw();
  });
  if (find) { find.addEventListener("input", () => { draw(); list.scrollTop = 0; }); find.addEventListener("keydown", e => { if (e.key === "Enter") find.blur(); }); }
  draw(); kdsGrip(list);
  requestAnimationFrame(() => { list.style.minHeight = list.offsetHeight + "px"; });   // the window keeps its size, whatever is searched
}
const folderClash = (name, parent) => "“" + name + "” is already in " + (parent ? "“" + folderName(parent) + "”" : "the top level");
// One window for a new folder, a new name and a move. It says straight away when that place has a folder with the same name.
function folderBox(o){
  return new Promise(res => {
    let out = null;
    const own = o.f ? o.f.id : "", bad = own ? folderIds(own) : new Set();
    const places = o.place ? folderTree().filter(x => x.f.id !== PRIV && !bad.has(x.f.id)) : [], at = o.f ? o.f.parent || null : o.parent || null;
    const m = modal({ title: o.title, icon: o.icon, sub: o.sub, body:
      (o.name ? '<div class="fld kw-fld"><label for="pbIn">Folder name</label><input class="field" id="pbIn" maxlength="80" autocomplete="off" autocapitalize="sentences" enterkeyhint="done" placeholder="Untitled folder" value="' + esc(o.f ? o.f.name : "") + '"></div>' : "") +
      (places.length ? '<div class="fld"><label for="mfSel">Put it inside</label><select class="field" id="mfSel"><option value="">Top level</option>' + places.map(({ f, depth }) => '<option value="' + esc(f.id) + '"' + (f.id === at ? " selected" : "") + '>' + "\u00a0\u00a0\u00a0".repeat(Math.min(depth, 6)) + esc(f.name) + '</option>').join("") + '</select></div>' : "") +
      '<div class="fdx-line" id="pbLine"></div>',
      onClose: () => res(out), actions: [{ label: "Cancel" }, { id: "pbOk", label: o.ok, cls: "pri", fn: () => { if (!good()) return false; out = { name: name(), parent: place() }; } }] });
    const inp = m.body.querySelector("#pbIn"), pick = m.body.querySelector("#mfSel"), ok = m.foot.querySelector("#pbOk");
    const name = () => inp ? inp.value.replace(/\s+/g, " ").trim() : o.f.name, place = () => pick ? pick.value || null : at;
    const same = () => !!o.f && name() === o.f.name && place() === at;
    const twin = () => !!name() && !same() && !!folderTwin(name(), place(), own);
    const good = () => !!name() && !same() && !twin();
    const say = () => { const at1 = m.body.querySelector("#pbLine"); at1.classList.toggle("fdx-bad", twin()); at1.textContent = twin() ? folderClash(folderTwin(name(), place(), own).name, place()) : ""; ok.disabled = !good(); };
    if (inp) { inp.addEventListener("input", say); inp.addEventListener("keydown", e => { if (e.key === "Enter") { e.preventDefault(); if (good()) ok.click(); } }); }
    if (pick) pick.addEventListener("change", say);
    say();
  });
}
async function newFolderFlow(parentId){
  const r = await folderBox({ title: parentId ? "New subfolder" : "New folder", name: true, place: true, parent: parentId, ok: "Create" });
  if (!r) return null;
  const f = { id: uid(), name: r.name.slice(0, 80), parent: r.parent && folderById(r.parent) ? r.parent : null };
  db.folders.push(f); if (f.parent) toggleShut(f.parent, true); persist(); render();
  return f;
}
// Undo for a folder that was moved. An order that only became your own by moving it goes back to A to Z
function offerFolderBack(before, mine, label){
  const back = undoer(before), was = JSON.parse(before).folders.map(f => f.id);
  toast(label, { action: "Undo", fn: () => { back(); if (!mine) { const n = f => (was.indexOf(f.id) + 1) || 1e6; db.folders.sort((x, y) => n(x) - n(y)); db.settings.folderMine = mine; } persist(); render(); } });
}
async function folderAct(f, what){
  if (f.id === PRIV) { toast("The private folder can’t be changed"); return; }
  if (what === "sub") { await newFolderFlow(f.id); }
  else if (what === "mov") {
    const r = await folderBox({ title: "Move folder", sub: "“" + f.name + "”", f, place: true, ok: "Move" }); if (!r) return;
    if (r.parent) toggleShut(r.parent, true);
    withUndo(r.parent ? "Moved into " + folderName(r.parent) : "Moved to the top level", () => { f.parent = r.parent; });
  }
  else if (what === "ren") {
    const r = await folderBox({ title: "Rename folder", f, name: true, ok: "Save" });
    if (r) withUndo("Folder renamed", () => { f.name = r.name.slice(0, 80); });
  }
  else if (what === "del") {
    const L = db.links.filter(l => fids(l).includes(f.id)), n = L.length, only = L.filter(l => fids(l).length === 1).length;
    const subs = db.folders.filter(x => x.parent === f.id).length, up = f.parent ? folderById(f.parent) : null, dest = up ? "“" + up.name + "”" : "";
    const say = [];
    if (only) say.push("Keep " + (only === 1 ? "its link " : "its " + only + " links ") + (up ? "in " + dest : "without a folder") + ", or move " + (only === 1 ? "it" : "them") + " to Trash?");
    if (n > only) say.push((only ? (n - only === 1 ? "1 more link is" : n - only + " more links are") : n === 1 ? "Its link is" : "Its " + n + " links are") + " in another folder too and " + (n - only === 1 ? "stays" : "stay") + " there.");
    if (subs) say.push((subs === 1 ? "Its subfolder moves" : "Its " + subs + " subfolders move") + (up ? " to " + dest : " to the top level") + (subs === 1 ? " with everything in it." : " with everything in them."));
    if (!say.length) say.push("The folder is empty.");
    const how = await new Promise(res => modal({ title: "Delete folder?", sub: "“" + f.name + "”", body: '<p class="muted" style="margin:6px 0 8px">' + esc(say.join(" ")) + '</p>', onClose: () => res(""),
      actions: only ? [{ label: "Cancel" }, { label: only === 1 ? "Keep link" : "Keep links", fn: () => res("keep") }, { label: only === 1 ? "Trash link" : "Trash links", cls: "danger", fn: () => res("trash") }] : [{ label: "Cancel" }, { label: "Delete folder", cls: "danger", fn: () => res("keep") }] }));
    if (!how) return;
    const from = { ...view }, here = view.t === "folder" && view.id === f.id;
    withUndo("Folder deleted", () => {
      if (how === "trash") {
        const gone = db.links.filter(l => fids(l).length === 1 && l.folder === f.id);
        trashLinks(gone);
        const ids = new Set(gone.map(l => l.id)); db.links = db.links.filter(l => !ids.has(l.id));
      }
      db.folders.forEach(x => { if (x.parent === f.id) x.parent = f.parent; });
      // a link that is in another folder too just leaves this one, the others go up with it
      db.links.forEach(l => { const at = fids(l); if (at.includes(f.id)) setFolders(l, at.length > 1 ? at.filter(i => i !== f.id) : [f.parent]); });
      db.folders = db.folders.filter(x => x.id !== f.id);
      if (here) view = up ? { t: "folder", id: up.id } : { t: "all", id: "" };
    }, () => { if (here) { view = from; render(); } });
  }
}

// ---- private folder: unlock and lock ----
// whether it can be offered as a place while it is locked: shown in the side menu, and with its password made
const privReady = () => !privOpen && db.settings.showPriv !== false && (NATIVE || !!window.__DEMO) && vaultExists();
let privAsk = null;   // a second tap waits for the same question
function privLetIn(){
  if (privOpen) return Promise.resolve(true);
  return privAsk = privAsk || ask("unlock", [], () => ({ ok: true }), 300000).then(r => { privAsk = null; return !!(r && r.ok) && unlockPriv(); });
}
async function openPrivate(){
  if ((NATIVE || window.__DEMO) && !vaultExists()) {   // the first visit makes the password, and is let straight in
    VAULT.page = "home"; setView("vault"); VAULT.forPriv = true;   // the same page as Passwords, which goes on to the folder once it is made
    return;
  }
  if (await privLetIn()) setView("folder", PRIV);
}
const privLooked = new Set();   // a page without a title or icon is asked once, not at every unlock
// Gives back whether it is open. "anyway" is for a restore, which replaces what can't be read.
function unlockPriv(anyway){
  if (privOpen) return true;
  const notes = loadPrivNotes(), list = loadPriv();
  if (privBad && !anyway) { privStuck(); return false; }
  privOpen = true; guardRecents();
  if (window.syStamp) setTimeout(syStamp);
  if (!folderById(PRIV)) db.folders.push({ id: PRIV, name: "Private", parent: null });
  const have = new Set(db.links.map(l => l.id));
  list.forEach(l => { if (!have.has(l.id)) db.links.push(l); });
  { const had = new Set(db.notes.map(n => n.id)); notes.forEach(n => { if (had.has(n.id)) n.id = ntId(); db.notes.push(n); }); privNotes = null; ntSweep(); }
  db.links.filter(l => isPrivLink(l) && (!l.title || !l.icon) && !privLooked.has(l.id)).slice(0, 30).forEach(l => { privLooked.add(l.id); enrich(l); });
  showParked();
  render();
  return true;
}
// Its links are there but can't be read. The folder stays shut and nothing is written over them until he has chosen.
function privStuck(){
  const sync = syOn();
  const m = modal({ title: "Private folder can’t be read", icon: IC.lock, body: '<p class="muted" style="margin:6px 0 8px">Your private links are still here, but this device can’t unlock them. It happens when KlickDock was reinstalled or moved from another device. Nothing has been changed.</p><p class="muted" style="margin:6px 0 8px">Restore an encrypted backup to bring them back, or start with an empty folder.' + (sync ? " Drive sync then puts back the links it has." : "") + '</p>',
    actions: [{ label: "Start empty", fn: async () => {
      if (!(await confirmBox("Delete the unreadable links?", "The private links on this device are gone for good after this." + (sync ? " Drive sync puts back the ones it has." : ""), "Delete", true))) return false;
      privBad = false; privClear(); if (window.syForgetPriv) syForgetPriv();
      m.close(); unlockPriv(); setView("folder", PRIV);
    } }, { label: "Restore", fn: () => { m.close(); backupDialog(); } },
    { label: "Try again", cls: "pri", fn: () => { loadPriv(); if (privBad) { toast("It still can’t be read"); return false; } m.close(); unlockPriv(); setView("folder", PRIV); } }] });
}
// Windows that show private links go away when the folder locks. An editor with unsaved typing waits, unseen, and comes back when it opens again.
let parked = [];
function hidePrivate(){
  modals.filter(m => m.shows && m.shows()).reverse().forEach(m => m.close());
  const i = modals.findIndex(m => m.secret && m.secret()); if (i < 0) return;
  if (modals[i].dirty && modals[i].dirty()) { parked = modals.splice(i); parked.forEach(m => m.el.remove()); }
  else modals.slice(i).reverse().forEach(m => m.close());
}
function showParked(){
  const list = parked; parked = []; if (!list.length) return;
  const l = list[0].link;
  if (l) {
    // the editor holds the link as it was before the lock, so that one takes its place in the list again
    const i = db.links.findIndex(x => x.id === l.id);
    if (i < 0) { toast("The link you were editing has been deleted"); return; }
    db.links[i] = Object.assign(l, db.links[i]);
  }
  list.forEach(m => { $("layer").appendChild(m.el); modals.push(m); });
  toast("Your unsaved changes are back");
}
function lockPriv(){
  if (!privOpen) return;
  ntCommit(); flush();
  const inside = inPriv() || view.t === "vault" || ntPrivView();
  if (clipOffer && db.links.some(l => isPrivLink(l) && normKey(l.url) === normKey(clipOffer))) clipOffer = "";
  hidePrivate();
  document.querySelectorAll("#toasts .toast[data-priv]").forEach(t => t.remove());
  db.links = db.links.filter(l => !isPrivLink(l)); db.notes = db.notes.filter(n => !n.priv);
  db.folders = db.folders.filter(f => f.id !== PRIV);
  privOpen = false; guardRecents();
  if (inPriv()) { view = { t: "all", id: "" }; reordering = false; searchHere = searchFrom = null; }
  if (ntPrivView()) view = { t: "notes", id: "" };
  if (inside) { clearSel(); query = ""; }   // a search or ticks in the library have nothing to do with it and stay
  render(); pushHues(); picForget();
}
// the Lock buttons: the next way in asks again
function lockNow(){ lockPriv(); nat("privForget"); closeDrawer(); }
window.__lock = () => { lockPriv(); };
window.KD.privateNotes = () => privOpen ? db.notes.filter(isPrivNote).length : loadPrivNotes().length;
window.KD.privateCount = () => (privOpen ? db.links.filter(isPrivLink) : loadPriv()).length;
