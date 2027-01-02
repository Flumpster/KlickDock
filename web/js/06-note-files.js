"use strict";
// ---- notes from and to files ----
// Google Keep (the zip from Google Takeout, or its .json files), Quillpad's backup zip, markdown and text files, and zips of those.

// ---- zip ----
// Just enough to read one: the list at the end says where each file is, and the browser itself unpacks it.
async function ntUnzip(buf){
  const d = new DataView(buf.buffer, buf.byteOffset, buf.byteLength), bad = () => new Error("That zip file is damaged or cut short.");
  let e = -1; for (let i = buf.length - 22; i >= 0 && i > buf.length - 66000; i--) if (d.getUint32(i, true) === 0x06054b50) { e = i; break; }
  if (e < 0) throw bad();
  const n = d.getUint16(e + 10, true); let p = d.getUint32(e + 16, true); const out = [], td = new TextDecoder();
  if (p === 0xffffffff || n === 0xffff) throw new Error("That zip file is too big to open here.");
  for (let i = 0; i < n; i++) {
    if (p + 46 > buf.length || d.getUint32(p, true) !== 0x02014b50) throw bad();
    const how = d.getUint16(p + 10, true), size = d.getUint32(p + 20, true), real = d.getUint32(p + 24, true), a = d.getUint16(p + 28, true), x = d.getUint16(p + 30, true), c = d.getUint16(p + 32, true), at = d.getUint32(p + 42, true), lock = d.getUint16(p + 8, true) & 1;
    const name = td.decode(buf.subarray(p + 46, p + 46 + a)); p += 46 + a + x + c;
    if (name.endsWith("/")) continue;
    out.push({ name, size: real, bytes: async () => {
      if (lock) throw new Error("That zip file has a password.");
      if (at + 30 > buf.length || d.getUint32(at, true) !== 0x04034b50) throw bad();
      const from = at + 30 + d.getUint16(at + 26, true) + d.getUint16(at + 28, true), raw = buf.subarray(from, from + size);
      if (how === 0) return raw;
      if (how !== 8) throw bad();
      return new Uint8Array(await new Response(new Blob([raw]).stream().pipeThrough(new DecompressionStream("deflate-raw"))).arrayBuffer());
    } });
  }
  return out;
}
let ntCrcT = null;
function ntCrc(u){ if (!ntCrcT) ntCrcT = Array.from({ length: 256 }, (_, n) => { for (let k = 0; k < 8; k++) n = n & 1 ? 0xedb88320 ^ (n >>> 1) : n >>> 1; return n >>> 0; }); let c = ~0; for (let i = 0; i < u.length; i++) c = ntCrcT[(c ^ u[i]) & 255] ^ (c >>> 8); return ~c >>> 0; }
// files: [name, bytes, time]. Nothing is squeezed, text is small and photos already are
function ntZip(files){
  const te = new TextEncoder(), parts = [], dir = []; let at = 0;
  files.forEach(([name, u, t]) => {
    const nm = te.encode(name), d = new Date(t || now()), h = new DataView(new ArrayBuffer(30)), c = new DataView(new ArrayBuffer(46)), crc = ntCrc(u);
    const time = d.getHours() << 11 | d.getMinutes() << 5 | d.getSeconds() >> 1, day = Math.max(0, d.getFullYear() - 1980) << 9 | d.getMonth() + 1 << 5 | d.getDate();
    h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint16(6, 0x800, true); h.setUint16(10, time, true); h.setUint16(12, day, true); h.setUint32(14, crc, true); h.setUint32(18, u.length, true); h.setUint32(22, u.length, true); h.setUint16(26, nm.length, true);
    c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint16(8, 0x800, true); c.setUint16(12, time, true); c.setUint16(14, day, true); c.setUint32(16, crc, true); c.setUint32(20, u.length, true); c.setUint32(24, u.length, true); c.setUint16(28, nm.length, true); c.setUint32(42, at, true);
    parts.push(new Uint8Array(h.buffer), nm, u); dir.push(new Uint8Array(c.buffer), nm); at += 30 + nm.length + u.length;
  });
  const size = dir.reduce((n, x) => n + x.length, 0), e = new DataView(new ArrayBuffer(22));
  e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true); e.setUint32(12, size, true); e.setUint32(16, at, true);
  const all = parts.concat(dir, new Uint8Array(e.buffer)), out = new Uint8Array(all.reduce((n, x) => n + x.length, 0)); let p = 0; all.forEach(x => { out.set(x, p); p += x.length; });
  return out;
}

// ---- reading other apps' notes ----
const NT_KEEP = { RED: "rose", PINK: "rose", ORANGE: "clay", BROWN: "sand", YELLOW: "sand", GREEN: "sage", TEAL: "teal", BLUE: "blue", CERULEAN: "blue", PURPLE: "stone", GRAY: "stone", GREY: "stone" };
const ntTicksMd = L => L.map(x => "- [" + (x.on ? "x" : " ") + "] " + ntEsc(String(x.t || "").replace(/\s*\n\s*/g, " "))).join("\n");
// Keep writes one .json for each note. pic(name) gives a picture that came with it
async function ntFromKeep(j, pic){
  const t = (+j.userEditedTimestampUsec || +j.createdTimestampUsec || 0) / 1000, list = Array.isArray(j.listContent) ? ntTicksMd(j.listContent.map(x => ({ t: x.text, on: x.isChecked }))) : "";
  const links = (Array.isArray(j.annotations) ? j.annotations : []).filter(a => a && /^https?:/i.test(a.url || "") && !String(j.textContent || "").includes(a.url)).map(a => a.url);
  const o = { id: ntId(), t: j.title, x: [j.textContent ? ntFromText(j.textContent) : "", list, links.join("\n")].filter(Boolean).join("\n\n"), c: NT_KEEP[j.color] || "", pin: j.isPinned, tags: (Array.isArray(j.labels) ? j.labels : []).map(l => canonTag(String(l && l.name || ""))).filter(Boolean), added: (+j.createdTimestampUsec || 0) / 1000 || t, mt: t, pics: [], files: [] };
  let lost = 0; for (const a of Array.isArray(j.attachments) ? j.attachments : []) { const im = /^image\//.test(a.mimetype || ""), p = im ? await pic(a.filePath || "") : await pic.file(a.filePath || "", a.mimetype); if (!p) lost++; else if (im) o.pics.push(p); else o.files.push(p); }
  return { n: fixNote(o), bin: !!j.isTrashed, old: !!j.isArchived, lost };
}
async function ntFromQuill(j, pic){
  const books = new Map((j.notebooks || []).map(b => [b.id, b.name])), tags = new Map((j.tags || []).map(t => [t.id, t.name])), rems = new Map((j.reminders || []).map(r => [r.noteId, r.date])), of = new Map();
  (j.joins || []).forEach(x => of.set(x.noteId, (of.get(x.noteId) || []).concat(tags.get(x.tagId))));
  const out = [];
  for (const q of j.notes || []) {
    const o = { id: ntId(), t: q.title, x: q.isList ? ntTicksMd((q.taskList || []).map(x => ({ t: x.content, on: x.isDone }))) : q.isMarkdownEnabled === false ? ntFromText(q.content || "") : q.content, c: NT_KEEP[String(q.color || "").toUpperCase()] || "", pin: q.isPinned,
      tags: [...new Set((of.get(q.id) || []).concat((q.tags || []).map(t => t && t.name), books.get(q.notebookId)).map(t => canonTag(String(t || ""))).filter(Boolean))], added: (+q.creationDate || 0) * 1000, mt: (+q.modifiedDate || 0) * 1000, rem: 0, pics: [], files: [] };
    const r = (+rems.get(q.id) || +((q.reminders || [])[0] || {}).date || 0) * 1000; if (r > now()) o.rem = r;
    let lost = 0; for (const a of q.attachments || []) { const im = !a.type || a.type === "IMAGE", p = im ? await pic(a.fileName || a.path || "") : await pic.file(a.fileName || a.path || ""); if (!p) lost++; else if (im) o.pics.push(p); else o.files.push(p); }
    out.push({ n: fixNote(o), bin: !!q.isDeleted, old: !!q.isArchived, hid: !!q.isHidden, lost });
  }
  return out;
}
// a path in a note, as written and read back. Older exports left out the percent sign, so those can't be decoded as a whole
const ntPath = s => s.replace(/[% ()]/g, c => "%" + c.charCodeAt(0).toString(16)), ntUnpath = s => { try { return decodeURIComponent(s); } catch (e) { return s.replace(/%(20|28|29)/g, (_, h) => String.fromCharCode(parseInt(h, 16))); } };
const ntBase = s => String(s).split(/[\/\\]/).pop();
async function ntFromMd(name, text, time, pic){
  let t = ntBase(name).replace(/\.(md|markdown|txt)$/i, ""), x = text.replace(/^\ufeff/, "").replace(/\r\n?/g, "\n"); const o = { tags: [], pics: [], files: [] };
  // the few lines some apps, KlickDock too, put on top
  const f = /^---\n([\s\S]*?)\n---\n?/.exec(x);
  if (f) {
    x = x.slice(f[0].length).replace(/^\n/, "");
    const get = k => { const m = new RegExp("^" + k + ":[ \\t]*(.*)$", "mi").exec(f[1]); return m ? m[1].trim().replace(/^"(.*)"$/, (_, s) => s.replace(/\\(["\\])/g, "$1")) : ""; };
    if (get("title")) t = get("title"); o.tags = get("tags").replace(/^\[|\]$/g, "").split(",").map(s => canonTag(s.replace(/^["'\s]+|["'\s]+$/g, ""))).filter(Boolean);
    const c = Date.parse(get("created")), e = Date.parse(get("edited")); if (c) o.added = c; if (e) o.mt = e; if (/^(yes|true)$/i.test(get("pinned"))) o.pin = true; if (NT_COLOURS[get("colour")]) o.c = get("colour");
  }
  // a picture on a line of its own, when the file came with it
  let lost = 0;
  for (const m of [...x.matchAll(/^!\[[^\]\n]*\]\(([^\n]+)\)[ \t]*$/gm)]) { const to = ntUnpath(m[1]), p = /^https?:/i.test(to) ? "" : await pic(to); if (p) { o.pics.push(p); x = x.replace(m[0], "\u0001"); } }
  // and so are its recordings and files
  for (const m of [...x.matchAll(/^\[([^\]\n]*)\]\((files\/[^)\n]+)\)[ \t]*$/gm)]) { const p = await pic.file(ntUnpath(m[2])); if (p) { o.files.push(p); x = x.replace(m[0], "\u0001"); } }
  x = x.replace(/\n*\u0001/g, "").replace(/^\n+/, "");
  return { n: fixNote(Object.assign({ id: ntId(), t, x: /\.txt$/i.test(name) ? ntFromText(x.trimEnd()) : x.trimEnd(), added: time, mt: time }, o)), lost };
}
// files: { name, bytes(), time }. Says what was found, and how many couldn't be read
async function ntReadFiles(files, step){
  const out = [], pics = new Map(); let bad = 0, got = 0;
  for (const f of files.slice()) if (/\.zip$/i.test(f.name)) { files.splice(files.indexOf(f), 1, ...await ntUnzip(await f.bytes())); }
  files.forEach(f => { if (/\.(jpe?g|png|gif|webp|bmp|heic|heif|3gp|amr|awb|m4a|mp4|ogg|opus)$/i.test(f.name) || /(^|\/)(media|files)\//.test(f.name)) pics.set(ntBase(f.name).toLowerCase(), f); });
  // Keep sometimes says .jpeg for a file it saved as .jpg
  const find = name => { const b = ntBase(name).toLowerCase(), k = b.replace(/\.[^.]*$/, ""); return pics.get(b) || [".jpg", ".jpeg", ".png", ".gif", ".webp", ""].map(e => pics.get(k + e)).find(Boolean); };
  const pic = async name => { const f = name && find(name); if (!f) return ""; try { return await ntShrink(new Blob([await f.bytes()])); } catch (e) { return ""; } };
  const KIND = { m4a: "audio/mp4", mp4: "video/mp4", "3gp": "audio/3gpp", amr: "audio/amr", awb: "audio/amr-wb", ogg: "audio/ogg", opus: "audio/ogg", mp3: "audio/mpeg", wav: "audio/wav", webm: "audio/webm", pdf: "application/pdf", txt: "text/plain" };
  pic.file = async (name, mime) => {
    const f = name && pics.get(ntBase(name).toLowerCase()); if (!f || f.size > FL_MAX) return null;
    try { const n = ntBase(f.name), m = mime || KIND[(/\.([a-z0-9]+)$/i.exec(n) || ["", ""])[1].toLowerCase()] || "", b = new Blob([await f.bytes()], { type: m }), a = m.startsWith("audio/"); return await flMake(b, { k: a ? "a" : "f", n, m, d: a ? await ntLong(b) : 0 }); } catch (e) { return null; }
  };
  const td = new TextDecoder(), todo = files.filter(f => /\.(json|md|markdown|txt)$/i.test(f.name) && !/(^|\/)(__MACOSX|\.)/.test(f.name) && !/(^|\/)files\//.test(f.name));
  const keep = todo.some(f => /\.json$/i.test(f.name) && /(^|\/)Keep\//i.test(f.name));
  for (const f of todo) {
    step(++got, todo.length);
    // Keep's folder has the labels as a text file too
    if (keep && !/\.json$/i.test(f.name)) continue;
    try {
      const text = td.decode(await f.bytes());
      if (!/\.json$/i.test(f.name)) { if (text.trim()) out.push(await ntFromMd(f.name, text, f.time || now(), pic)); continue; }
      const j = JSON.parse(text);
      if (Array.isArray(j.notes) && j.app === "KlickDock") { flUnpack(j.fd, j.notes); fixNotes(j.notes).forEach(n => out.push({ n: Object.assign(n, { id: ntId(), at: [] }), lost: 0 })); continue; }
      if (Array.isArray(j.notes)) { out.push(...await ntFromQuill(j, pic)); continue; }
      if (j && (j.textContent !== undefined || j.listContent || j.userEditedTimestampUsec)) out.push(await ntFromKeep(j, pic));
    } catch (e) { bad++; }
  }
  return { L: out.filter(x => x.n && !ntEmpty(x.n)), bad };
}
// how long a recording is, 0 when that can't be told
const ntLong = b => new Promise(ok => { const a = new Audio(), u = URL.createObjectURL(b), end = v => { clearTimeout(t); URL.revokeObjectURL(u); ok(isFinite(v) ? v : 0); }, t = setTimeout(() => end(0), 4000); a.onloadedmetadata = () => end(a.duration); a.onerror = () => end(0); a.src = u; });
function ntImportAsk(){
  const m = modal({ title: "Import notes", icon: IC.upload, sub: "The other app keeps its notes", body: '<p class="muted" style="margin:0 0 12px">A zip from Google Keep or Quillpad, or any markdown and text files.</p><button class="btn pri nte-go" type="button" data-f>' + IC.upload + '<span>Choose files</span></button><input type="file" multiple hidden>' +
    '<div class="nte-how"><b>Google Keep</b><p>Go to takeout.google.com, tick only Keep, and download the zip it makes.</p><b>Quillpad</b><p>Settings, Backup. It makes a zip with everything in it.</p></div><p class="muted nte-load" hidden></p>', actions: [] });
  const inp = m.body.querySelector("input"), say = m.body.querySelector(".nte-load"), btn = m.body.querySelector("[data-f]");
  btn.onclick = () => inp.click();
  inp.onchange = async () => {
    const F = [...inp.files]; inp.value = ""; if (!F.length) return;
    btn.disabled = true; say.hidden = false; say.textContent = "Reading…";
    try {
      const r = await ntReadFiles(F.map(f => ({ name: f.name, time: f.lastModified, bytes: async () => new Uint8Array(await f.arrayBuffer()) })), (i, n) => { if (i % 5 === 0 || i === n) say.textContent = "Reading " + i + " of " + n; });
      if (m.closed) return;
      if (!r.L.length) throw new Error(r.bad ? "None of it could be read as notes." : "There are no notes in there.");
      m.close(); ntImportPick(r);
    } catch (e) { btn.disabled = false; say.hidden = true; if (!m.closed) alertBox("Couldn’t import that", e.message || "The file couldn’t be opened."); }
  };
}
function ntImportPick({ L, bad }){
  const have = new Set(db.notes.map(n => n.t + "\n" + n.x)), fresh = L.filter(x => !have.has(x.n.t + "\n" + x.n.x)), dup = L.length - fresh.length, sum = k => fresh.filter(x => x[k]).length, lost = fresh.reduce((n, x) => n + x.lost, 0);
  const plain = fresh.filter(x => !x.bin && !x.old).length, old = fresh.filter(x => x.old && !x.bin).length, bin = sum("bin"), on = { plain: true, old: true, bin: false }, rows = [["plain", "Notes", plain, ""], ["old", "Archived notes", old, "They get the tag “archive”"], ["bin", "Deleted notes", bin, "They go to Trash"]].filter(r => r[2]);
  const pics = fresh.reduce((n, x) => n + x.n.pics.length, 0), fls = fresh.reduce((n, x) => n + flOf(x.n).length, 0), more = [pics && plural(pics, "picture"), fls && plural(fls, "file"), dup && dup + " already here", lost && plural(lost, "attachment") + " left out", bad && plural(bad, "file") + " couldn’t be read", sum("hid") && sum("hid") + " hidden in Quillpad will show here"].filter(Boolean);
  if (!fresh.length) { toast("All " + L.length + " are here already"); return; }
  const m = modal({ title: "Import " + plural(fresh.length, "note"), icon: IC.upload, sub: more.join(", "), body: '<div class="imp-list bk-what">' + rows.map(r => '<label class="imp-row"><input type="checkbox" data-k="' + r[0] + '"' + (on[r[0]] ? " checked" : "") + '><span class="imp-t"><b>' + r[1] + '</b><i>' + r[2] + (r[3] ? ". " + r[3] : "") + '</i></span></label>').join("") + '</div>',
    actions: [{ label: "Cancel" }, { label: "Import", cls: "pri", id: "niGo", fn: () => {
      const take = fresh.filter(x => on[x.bin ? "bin" : x.old ? "old" : "plain"]), live = take.filter(x => !x.bin);
      live.forEach(x => { if (x.old && !hasTag(x.n, "archive")) x.n.tags.push("archive"); });
      withUndo(live.length ? plural(live.length, "note") + " imported" : plural(take.length, "note") + " put in Trash", () => { db.notes = db.notes.concat(live.map(x => x.n)); ntToBin(take.filter(x => x.bin).map(x => x.n)); });
      if (view.t !== "notes") setView("notes"); else render();
    } }] });
  m.body.addEventListener("change", e => { const c = e.target.closest("[data-k]"); if (c) { on[c.dataset.k] = c.checked; m.foot.querySelector("#niGo").disabled = !rows.some(r => on[r[0]]); } });
}

// ---- export ----
const ntFileName = n => (ntName(n).replace(/[\\\/:*?"<>|#\n\r\t]+/g, " ").replace(/\s+/g, " ").replace(/^[. ]+/, "").slice(0, 60).replace(/[. ]+$/, "") || "Note");
function ntMdFile(n, pics, files){
  const q = s => '"' + String(s).replace(/(["\\])/g, "\\$1") + '"', L = ntLinks(n);
  return "---\n" + (n.t ? "title: " + q(n.t) + "\n" : "") + (n.tags.length ? "tags: [" + n.tags.map(q).join(", ") + "]\n" : "") + (n.pin ? "pinned: true\n" : "") + (n.c ? "colour: " + n.c + "\n" : "") + "created: " + new Date(n.added).toISOString() + "\nedited: " + new Date(n.mt).toISOString() + "\n---\n" +
    n.x + (L.length ? "\n\n" + L.map(l => "[" + ntEsc(l.title || domain(l.url), true) + "](" + l.url.replace(/[()\s]/g, encodeURIComponent).replace(/\(/g, "%28").replace(/\)/g, "%29") + ")").join("\n") : "") + (files && files.length ? "\n\n" + files.map(f => "[" + ntEsc(ntBase(f), true) + "](" + ntPath(f) + ")").join("\n") : "") + (pics.length ? "\n\n" + pics.map(p => "![](" + ntPath(p) + ")").join("\n") : "") + "\n";
}
async function ntExport(S){
  if (!S.length) { toast("No notes to export"); return; }
  if (S.some(isPrivNote) && !(await confirmBox("Export private notes?", "The file isn’t locked, so anyone who has it can read them.", "Export", false))) return;
  const used = new Set(), te = new TextEncoder(), files = [], here = new Set(); let gone = 0;
  for (const n of S) {
    const b = ntFileName(n); let name = b; for (let k = 2; used.has(name.toLowerCase()); k++) name = b + " " + k; used.add(name.toLowerCase());
    const pics = n.pics.map((p, i) => { const m = /^data:image\/([a-z]+)[^,]*;base64,(.*)$/s.exec(p); if (!m) return ""; const f = "pictures/" + name + (n.pics.length > 1 ? " " + (i + 1) : "") + "." + m[1].replace("jpeg", "jpg"); files.push([f, unb64(m[2]), n.mt]); return f; }).filter(Boolean);
    const own = [];
    for (const f of flOf(n)) { const d = await flRead(flName(f)); if (!d) { gone++; continue; } const e = /\.[a-z0-9]{1,5}$/i.exec(f.n), b = e ? f.n.slice(0, -e[0].length) : f.n, x = e ? e[0] : f.k === "a" ? /webm/.test(f.m) ? ".webm" : /3gp|amr/.test(f.m) ? ".3gp" : ".m4a" : ""; let t = name + " " + b + x; for (let k = 2; here.has(t.toLowerCase()); k++) t = name + " " + b + " " + k + x; here.add(t.toLowerCase()); files.push(["files/" + t, unb64(flB64(d)), n.mt]); own.push("files/" + t); }
    files.push([name + ".md", te.encode(ntMdFile(n, pics, own)), n.mt]);
  }
  if (gone) toast(plural(gone, "file") + " not on this device, so left out");
  if (files.length === 1) { if (await saveTextFile(files[0][0], "text/markdown", new TextDecoder().decode(files[0][1]))) toast("Note exported"); return; }
  const z = ntZip(files), name = S.length === 1 ? ntFileName(S[0]) + ".zip" : "KlickDock-notes-" + stamp() + ".zip";
  if (NATIVE) { if (await saveTextFile(name, "application/zip", b64(z))) toast(plural(S.length, "note") + " exported"); return; }
  const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([z], { type: "application/zip" })); a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 4000); toast(plural(S.length, "note") + " exported");
}
