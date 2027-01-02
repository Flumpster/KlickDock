"use strict";
// ---- writing a note ----
// The text is kept as markdown and shown formatted while it is typed. In the page every line is a div of its own (.nl) whose data-k says what it is:
// p text, h heading (data-l its level), ul bullet, ol number, ck tick box (data-on), q quote, code. Bullets, numbers and boxes are drawn by the
// style sheet, so the browser and the keyboard only ever deal with plain lines. One line on screen is one line of markdown.

// ---- markdown ----
const NT_URL = /^https?:\/\/[^\s<>]+/i, NT_WORD = /[\p{L}\p{N}]/u, NT_PUNCT = /[!-\/:-@\[-`{-~]/;
// the web address that starts here, without the punctuation after it
function ntUrlAt(s, i){
  if ((s[i] !== "h" && s[i] !== "H") || (i && NT_WORD.test(s[i - 1]))) return "";
  const m = NT_URL.exec(s.slice(i, i + 4000)); if (!m) return "";
  let u = m[0].replace(/[.,;:!?'"*_~`\\\]]+$/, "");
  while (u.endsWith(")") && (u.match(/\(/g) || []).length < (u.match(/\)/g) || []).length) u = u.slice(0, -1).replace(/[.,;:!?'"*_~`\\\]]+$/, "");
  return /^https?:\/\/[^\/?#]/i.test(u) ? u : "";
}
function ntTicks(s, i){ let n = 0; while (s[i + n] === "`") n++; return n; }
function ntCodeEnd(s, i, n){ for (let j = i; (j = s.indexOf("`", j)) >= 0; ) { const k = ntTicks(s, j); if (k === n) return j; j += k; } return -1; }
// where the mark that was opened before "from" closes again, or -1
function ntClose(s, from, tok){
  const c = tok[0];
  for (let j = from; j < s.length; ) {
    if (s[j] === "\\") { j += 2; continue; }
    if (s[j] === "`") { const n = ntTicks(s, j), e = ntCodeEnd(s, j + n, n); j = e < 0 ? j + n : e + n; continue; }
    const u = ntUrlAt(s, j); if (u) { j += u.length; continue; }
    if (s[j] !== c) { j++; continue; }
    let n = 1; while (s[j + n] === c) n++;
    const before = s[j - 1], good = j > from && !/\s/.test(before);
    if (tok.length === 2 && n >= 2) { if (good) return j + n - 2; j += n; continue; }
    if (tok.length === 1 && n % 2) { if (good && (c !== "_" || !s[j + n] || !NT_WORD.test(s[j + n]))) return j + n - 1; }
    j += n;
  }
  return -1;
}
// one line's words as HTML. o.a false leaves links as plain coloured words, for the cards
function ntInline(s, o){
  let h = "", i = 0, t = "";
  const out = () => { if (t) { h += o.mark ? mark(t) : esc(t); t = ""; } };
  const link = (u, body) => o.a === false ? '<span class="nte-u">' + body + '</span>' : '<a href="' + esc(u) + '">' + body + '</a>';
  while (i < s.length) {
    const c = s[i];
    if (c === "\\" && i + 1 < s.length && NT_PUNCT.test(s[i + 1])) { t += s[i + 1]; i += 2; continue; }
    if (c === "`") {
      const n = ntTicks(s, i), e = ntCodeEnd(s, i + n, n);
      if (e < 0) { t += s.slice(i, i + n); i += n; continue; }
      let x = s.slice(i + n, e); if (x.length > 2 && x[0] === " " && x[x.length - 1] === " " && x.trim()) x = x.slice(1, -1);
      out(); h += "<code>" + esc(x) + "</code>"; i = e + n; continue;
    }
    const u = ntUrlAt(s, i);
    if (u) { out(); h += link(u, esc(u)); i += u.length; continue; }
    if (c === "*" || c === "_" || c === "~") {
      let n = 1; while (s[i + n] === c) n++;
      const tok = n >= 2 ? c + c : c === "~" ? "" : c, next = s[i + tok.length];
      if (tok && next && !/\s/.test(next) && !(c === "_" && i && NT_WORD.test(s[i - 1]))) {
        const e = ntClose(s, i + tok.length, tok);
        if (e > i) { const g = c === "~" ? "s" : tok.length === 2 ? "b" : "i"; out(); h += "<" + g + ">" + ntInline(s.slice(i + tok.length, e), o) + "</" + g + ">"; i = e + tok.length; continue; }
      }
      t += s.slice(i, i + n); i += n; continue;
    }
    if (c === "[") {
      const m = /^\[((?:\\.|[^\[\]\\])+)\]\((https?:\/\/[^\s()]*(?:\([^\s()]*\)[^\s()]*)*|mailto:[^\s()]+)\)/i.exec(s.slice(i, i + 5000));
      if (m) { out(); h += link(m[2], ntInline(m[1], { a: false, mark: o.mark }).replace(/<span class="nte-u">(.*?)<\/span>/g, "$1")); i += m[0].length; continue; }
    }
    t += c; i++;
  }
  out(); return h;
}
// markdown as a list of lines: { k, l, on, i: how far in, s: the words, still with their marks }
function ntLines(md){
  const out = []; let fence = 0;
  String(md).replace(/\r\n?/g, "\n").split("\n").forEach(s => {
    const f = /^(`{3,})[^`]*$/.exec(s);
    if (fence) { if (f && f[1].length >= fence && s.trim() === f[1]) { fence = 0; return; } out.push({ k: "code", s }); return; }
    if (f) { fence = f[1].length; return; }
    let m;
    const deep = w => Math.min(4, Math.floor(w.replace(/\t/g, "  ").length / 2));
    if ((m = /^(\s*)[-*+] \[([ xX])\](?: (.*))?$/.exec(s))) out.push({ k: "ck", on: m[2] !== " ", i: deep(m[1]), s: m[3] || "" });
    else if ((m = /^(\s*)[-*+] (.*)$/.exec(s))) out.push({ k: "ul", i: deep(m[1]), s: m[2] });
    else if ((m = /^(\s*)\d{1,9}[.)] (.*)$/.exec(s))) out.push({ k: "ol", i: deep(m[1]), s: m[2] });
    else if ((m = /^(#{1,6}) (.*)$/.exec(s))) out.push({ k: "h", l: Math.min(3, m[1].length), s: m[2] });
    else if ((m = /^> ?(.*)$/.exec(s))) out.push({ k: "q", s: m[1] });
    else out.push({ k: "p", s });
  });
  return out;
}
const ntLineHtml = (L, o) => '<div class="nl" data-k="' + L.k + '"' + (L.l ? ' data-l="' + L.l + '"' : "") + (L.on ? ' data-on="1"' : "") + (L.i ? ' data-in="' + L.i + '"' : "") + (L.n ? ' data-n="' + L.n + '"' : "") + '>' + ((L.k === "code" ? esc(L.s) : ntInline(L.s, o)) || "<br>") + '</div>';
// numbers for the numbered lines, each level counting for itself
function ntCount1(list, get, set){
  const at = [];
  list.forEach(x => { const { k, i } = get(x); if (k !== "ol") { if (k !== "ul" && k !== "ck") at.length = 0; else at.length = Math.min(at.length, i + 1); if (k !== "ol" && at.length > i) at[i] = 0; return; } at.length = Math.min(at.length, i + 1); at[i] = (at[i] || 0) + 1; set(x, at[i]); });
}
function ntHtml(md, o){ const L = ntLines(md); ntCount1(L, x => ({ k: x.k, i: x.i || 0 }), (x, n) => { x.n = n; }); return L.map(x => ntLineHtml(x, o || {})).join(""); }
// the start of a note on its card. Empty lines at the ends and double ones between say nothing there
function ntCardText(md){
  const L = ntLines(md); ntCount1(L, x => ({ k: x.k, i: x.i || 0 }), (x, n) => { x.n = n; });
  const some = L.filter((x, i) => x.k === "code" || x.s.trim() || (i && L[i - 1].s.trim())); while (some.length && !some[some.length - 1].s.trim()) some.pop();
  return some.slice(0, 16).map(x => /^\s*(-{3,}|\*{3,}|_{3,})\s*$/.test(x.s) && x.k === "p" ? '<hr>' : ntLineHtml({ ...x, s: x.s.slice(0, 600) }, { a: false, mark: true })).join("");
}
// just the words, for searching and the one-line previews
const ntPlains = new Map();
function ntPlain(md){
  let t = ntPlains.get(md); if (t !== undefined) return t;
  const d = document.createElement("textarea");
  d.innerHTML = ntLines(md).map(x => (x.k === "ck" ? x.on ? "\u2713 " : "" : x.k === "ul" ? "• " : "") + (x.k === "code" ? esc(x.s) : ntInline(x.s, { a: false }).replace(/<[^>]+>/g, ""))).join("\n");
  t = d.value.trim(); if (ntPlains.size > 3000) ntPlains.clear(); ntPlains.set(md, t); return t;
}

// ---- back to markdown ----
const NT_B = 1, NT_I = 2, NT_S = 4, NT_C = 8;
const ntTagBit = { B: NT_B, STRONG: NT_B, I: NT_I, EM: NT_I, S: NT_S, STRIKE: NT_S, DEL: NT_S, CODE: NT_C };
// the letters of a line with the marks on each
function ntRuns(node, on, href, out){
  node.childNodes.forEach(x => {
    if (x.nodeType === 3) { const t = x.data.replace(/\u00a0/g, " ").replace(/[\n\u200b]/g, ""); if (t) out.push({ t, m: on, a: href }); }
    else if (x.nodeType === 1 && x.tagName !== "BR") ntRuns(x, on | (ntTagBit[x.tagName] || 0), x.tagName === "A" ? x.getAttribute("href") || "" : href, out);
  });
  return out;
}
const ntEsc = (s, all) => {
  let h = "";
  for (let i = 0; i < s.length; i++) {
    const u = ntUrlAt(s, i); if (u && !all) { h += u; i += u.length - 1; continue; }
    const c = s[i], p = s[i - 1], n = s[i + 1];
    if (u) { h += "\\h"; continue; }
    if (c === "*" || c === "`" || (c === "\\" && (!n || NT_PUNCT.test(n))) || (c === "~" && (n === "~" || p === "~")) || (c === "_" && !(p && n && NT_WORD.test(p) && NT_WORD.test(n))) || (c === "[" && s.indexOf("](", i) > 0) || (all && (c === "[" || c === "]"))) h += "\\";
    h += c;
  }
  return h;
};
function ntWords(runs, k){
  if (k === "code") return runs.map(r => r.t).join("");
  // letter by letter, as a mark can't begin or end with a space in markdown
  const ch = []; runs.forEach(r => { for (const c of r.t) ch.push({ c, m: k === "h" ? r.m & ~NT_B : r.m, a: r.a }); });
  [NT_B, NT_I, NT_S].forEach(bit => {
    for (let i = 0; i < ch.length; i++) {
      if (!(ch[i].m & bit)) continue;
      let z = i; while (z + 1 < ch.length && ch[z + 1].m & bit) z++;
      for (let j = i; j <= z && /\s/.test(ch[j].c); j++) ch[j].m &= ~bit;
      for (let j = z; j >= i && /\s/.test(ch[j].c); j--) ch[j].m &= ~bit;
      i = z;
    }
  });
  const seg = []; ch.forEach(x => { const e = seg[seg.length - 1]; if (e && e.m === x.m && e.a === x.a) e.t += x.c; else seg.push({ t: x.c, m: x.m, a: x.a }); });
  const sign = { [NT_B]: "**", [NT_I]: "*", [NT_S]: "~~" }; let h = ""; const open = [];
  seg.forEach((g, n) => {
    while (open.some(b => !(g.m & b))) h += sign[open.pop()];
    // the mark that goes on for longest is opened first
    const far = b => { let j = n; while (j < seg.length && seg[j].m & b) j++; return j; };
    [NT_B, NT_S, NT_I].filter(b => g.m & b && !open.includes(b)).sort((a, b) => far(b) - far(a)).forEach(b => { open.push(b); h += sign[b]; });
    const link = g.a && /^(https?:\/\/[^\s()]*(\([^\s()]*\)[^\s()]*)*|mailto:[^\s()]+)$/i.test(g.a) ? g.a : "";
    if (g.m & NT_C) { let f = 1; (g.t.match(/`+/g) || []).forEach(x => { f = Math.max(f, x.length + 1); }); const q = "`".repeat(f), pad = /^`|`$/.test(g.t) || (/^ .* $/.test(g.t) && g.t.trim()) ? " " : ""; h += q + pad + g.t + pad + q; }
    else if (link && ntUrlAt(g.t, 0) === g.t && g.t === link && (!seg[n + 1] || /^\s/.test(seg[n + 1].t))) h += g.t;
    else if (link && g.t.trim()) h += "[" + ntEsc(g.t, true) + "](" + link + ")";
    else h += ntEsc(g.t);
  });
  while (open.length) h += sign[open.pop()];
  return h;
}
// words that would read as something else at the start of a line
const ntStart = s => s.replace(/^(\s*)([-+] |#{1,6} |>)/, "$1\\$2").replace(/^(\s*\d{1,9})([.)] )/, "$1\\$2");
function ntJoinLines(L){
  const out = []; let fence = ""; const num = [];
  ntCount1(L, x => ({ k: x.k, i: x.i || 0 }), (x, n) => { x.n = n; });
  L.forEach((x, i) => {
    const code = x.k === "code";
    if (code && !fence) { let n = 3; for (let j = i; j < L.length && L[j].k === "code"; j++) { const m = /^`{3,}/.exec(L[j].s); if (m) n = Math.max(n, m[0].length + 1); } out.push(fence = "`".repeat(n)); }
    if (!code && fence) { out.push(fence); fence = ""; }
    const pad = "  ".repeat(x.i || 0);
    out.push(code ? x.s : x.k === "ck" ? pad + "- [" + (x.on ? "x" : " ") + "] " + x.s : x.k === "ul" ? pad + "- " + x.s.replace(/^\[([ xX])\]/, "\\[$1]") : x.k === "ol" ? pad + x.n + ". " + x.s : x.k === "h" ? "#".repeat(x.l || 1) + " " + x.s : x.k === "q" ? "> " + x.s : ntStart(x.s));
  });
  if (fence) out.push(fence);
  return out.join("\n");
}
const ntLineOf = d => { const k = d.dataset.k || "p"; return { k, l: +d.dataset.l || 0, on: !!d.dataset.on, i: +d.dataset.in || 0, s: ntWords(ntRuns(d, 0, "", []), k) }; };
const ntRead = box => { const L = [...box.children].filter(d => d.classList.contains("nl")).map(ntLineOf); while (L.length > 1 && L[L.length - 1].k === "p" && !L[L.length - 1].s.trim()) L.pop(); return ntJoinLines(L).replace(/^\s+$/, ""); };
// ordinary text as markdown that shows exactly the same
const ntFromText = t => ntJoinLines(String(t).replace(/\r\n?/g, "\n").split("\n").map(s => ({ k: "p", s: ntEsc(s) })));

// ---- the editor ----
let ntOn = null;   // the open one
function ntCommit(){ if (ntOn) ntOn.save(); }
document.addEventListener("visibilitychange", () => { if (document.hidden) { ntCommit(); flush(); } });
window.addEventListener("pagehide", () => { ntCommit(); flush(); });
// What a new note starts with, as chosen in Settings, Notes: a background (k is "bg") and a colour (k is "c"), each "none", "random" or "pick".
// With several to choose from it is one that the last few notes don't have
const NT_LOOKS = { bg: { set: "noteBg", list: "noteBgs", all: () => NB, first: "random" }, c: { set: "noteCol", list: "noteCols", all: () => NT_COLOURS, first: "none" } }, ntLast = {};
const ntLookMode = k => { const v = db.settings[NT_LOOKS[k].set]; return ["none", "random", "pick"].includes(v) ? v : NT_LOOKS[k].first; };
const ntLookPicks = k => { const all = NT_LOOKS[k].all(); return String(db.settings[NT_LOOKS[k].list] || "").split(",").filter(x => x && all[x]); };
function ntLook(k){
  const mode = ntLookMode(k), every = Object.keys(NT_LOOKS[k].all()).filter(Boolean), picks = mode === "pick" ? ntLookPicks(k) : [], from = picks.length ? picks : every;
  if (mode === "none") return "";
  const near = [ntLast[k]].concat(db.notes.slice().sort((a, b) => b.added - a.added).slice(0, 4).map(n => n[k])).slice(0, Math.min(5, from.length - 1)), L = from.filter(x => !near.includes(x));
  return ntLast[k] = L[Math.floor(Math.random() * L.length)];
}
function ntNew(pre, typed){
  const tag = ntTagView(), l = pre && pre.at && byId(pre.at[0]);
  const n = fixNote(Object.assign({ id: ntId(), tags: tag ? [tag] : [], priv: l ? isPrivLink(l) ? 2 : 0 : ntPrivView() ? 1 : 0, added: now(), mt: now(), bg: ntLook("bg"), c: ntLook("c") }, pre || {}));
  ntOpen(n, typed);
}
const NT_IC = {
  big: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7"/></svg>',
  small: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M19 11h-6V5M13 11l7-7M5 13h6v6M11 13l-7 7"/></svg>',
  ck: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4.5" width="7" height="7" rx="1.6"/><path d="M4.8 8l1.5 1.5 2.4-3M14 8h7M14 17h7"/><rect x="3" y="13.5" width="7" height="7" rx="1.6"/></svg>',
  ul: IC.list,
  ol: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M10 6h11M10 12h11M10 18h11M4 4.5l1.5-.8V9M3.6 15.2c.3-1.6 3-1.5 2.7.2-.2 1-1.6 1.9-2.7 3.1h3"/></svg>',
  less: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5h16M11 10h9M11 14h9M4 19h16M7 9l-3 3 3 3"/></svg>',
  more: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M4 5h16M11 10h9M11 14h9M4 19h16M4 9l3 3-3 3"/></svg>',
  q: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M5 5v14M10 8h10M10 12h10M10 16h6"/></svg>',
  code: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M8 7l-5 5 5 5M16 7l5 5-5 5"/></svg>',
  pic: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3.5" y="5" width="17" height="14" rx="2"/><circle cx="9" cy="10" r="1.6"/><path d="M4 17l5-4 3.5 2.5L16 12l4.5 4"/></svg>'
};
function ntOpen(n, typed){
  if (!n) return;
  if (ntOn) ntOn.m.close();
  let md = false, t0 = 0, done = false;
  const m = modal({ title: n.priv ? "Private note" : "Note", icon: IC.note, body:
    '<div class="nte-s"><div class="nte-pics"></div><textarea class="nte-t" rows="1" maxlength="300" placeholder="Title" aria-label="Title" autocapitalize="sentences" enterkeyhint="next"></textarea><div class="nte-d"></div>' +
    '<div class="nte-e nte-x" contenteditable="true" role="textbox" aria-multiline="true" aria-label="Note" data-ph="Write a note" autocapitalize="sentences" spellcheck="true"></div>' +
    '<textarea class="nte-md" aria-label="Note as markdown" spellcheck="false" autocapitalize="off" hidden></textarea><div class="nq-l nq-fl"></div><div class="nq-l nq-wl"></div><div class="nte-ls"></div><div class="nte-tags"></div></div>' +
    '<div class="nte-bar"><button type="button" class="nq-add" data-t="add" aria-label="Add" title="Add">' + NQ_IC.plus + '</button><div class="nte-tools">' + [["ck", NT_IC.ck, "Tick boxes"], ["ul", NT_IC.ul, "Bullets"], ["ol", NT_IC.ol, "Numbers"], ["h", "H", "Heading"], ["b", "<b>B</b>", "Bold"], ["i", "<i>I</i>", "Italic"], ["s", "<s>S</s>", "Strike through"], ["less", NT_IC.less, "Less indent"], ["more", NT_IC.more, "More indent"], ["q", NT_IC.q, "Quote"], ["code", NT_IC.code, "Code"]].map(([k, ic, nm]) => '<button type="button" data-t="' + k + '" aria-label="' + nm + '" title="' + nm + '">' + ic + '</button>').join("") + '</div>' +
    '<button type="button" data-t="undo" aria-label="Undo" title="Undo" disabled>' + IC.undo + '</button><button type="button" data-t="redo" aria-label="Redo" title="Redo" disabled>' + IC.undo.replace("<svg", '<svg style="transform:scaleX(-1)"') + '</button><button type="button" class="nte-mdb" data-t="md" aria-label="Show as markdown" title="Show as markdown" aria-pressed="false">MD</button></div><input type="file" class="nq-in" accept="image/*" multiple hidden><input type="file" class="nq-cam" accept="image/*" capture="environment" hidden><input type="file" class="nq-any" multiple hidden>' });
  m.el.classList.add("nte-win"); m.note = n.id; m.shows = () => !!n.priv;
  const q = s => m.body.querySelector(s), box = q(".nte-e"), title = q(".nte-t"), raw = q(".nte-md"), sc = q(".nte-s"), bar = q(".nte-bar");
  const sheet = m.el.querySelector(".sheet"), xBtn = m.el.querySelector(".sh-head [data-x]");
  const top = (k, ic, nm) => { const b = document.createElement("button"); b.className = "icon-btn nte-top"; b.type = "button"; b.dataset.h = k; b.innerHTML = ic; b.setAttribute("aria-label", nm); b.title = nm; xBtn.before(b); return b; };
  const bPin = top("pin", IC.pin, "Pin"), bBell = top("bell", NT_BELL, "Remind me"), bLink = top("link", IC.link, "Put on a link"), bTag = top("tag", IC.tag, "Tags"), bMenu = top("menu", IC.dots, "More"), bFull = top("full", "", "");
  // the whole screen for the note, kept for the next one. Narrow screens give it all of it anyway
  const fullOn = () => { const on = !!db.settings.noteFull; m.el.classList.toggle("nte-full", on); bFull.innerHTML = on ? NT_IC.small : NT_IC.big; bFull.title = on ? "Smaller window" : "Full screen"; bFull.setAttribute("aria-label", bFull.title); };
  fullOn();

  // ---- saving ----
  const here = () => db.notes.includes(n);
  const text = () => md ? raw.value.replace(/\s+$/, "") : ntRead(box);
  let was = n.x;   // what the text was when it was last read or saved, so only looking at a note never changes it
  function save(){
    clearTimeout(t0); t0 = 0; if (done) return;
    const t = title.value.replace(/\s*\n\s*/g, " "), x = text().slice(0, NT_MAX); let ch = false;
    if (t !== n.t) { n.t = t; ch = true; }
    if (x !== was) { n.x = was = x; ch = true; }
    touch(ch);
    if (ch) webSoon();
  }
  function touch(ch){
    if (!here()) { if (ntEmpty(n)) return; if (!ch && !typed) return; db.notes.push(n); ch = true; typed = false; }
    if (ch) { n.mt = now(); drawDate(); persist(); }
  }
  const soon = () => { clearTimeout(t0); t0 = setTimeout(save, 400); if (find) find.again(); };
  const changed = fn => { save(); fn(); if (here()) { n.mt = now(); persist(); } else touch(true); draw(); };

  // ---- what is around the text ----
  function drawDate(){ q(".nte-d").textContent = !here() ? "New note" : "Edited " + (now() - n.mt < 60000 ? "just now" : ntDay(n.mt).replace(/^(Today|Yesterday)/, s => s.toLowerCase()) + ", " + ntClock(n.mt)); }
  function draw(){
    sheet.dataset.c = n.c; nbPut(sheet, n.bg); noteTone(); m.el.querySelector(".sh-head h2").textContent = n.priv ? "Private note" : "Note"; m.el.querySelector(".kw-tile").innerHTML = n.priv ? IC.lock : IC.note;
    bPin.classList.toggle("on", n.pin); bPin.setAttribute("aria-label", n.pin ? "Unpin" : "Pin"); bBell.classList.toggle("on", !!n.rem); bLink.classList.toggle("on", ntLinks(n).length > 0); bTag.classList.toggle("on", n.tags.length > 0);
    q(".nte-pics").innerHTML = n.pics.map((p, i) => '<button type="button" data-p="' + i + '" aria-label="Picture ' + (i + 1) + '"><img src="' + esc(p) + '" alt=""></button>').join(""); q(".nte-pics").dataset.n = Math.min(3, n.pics.length);
    { const F = flOf(n), box = q(".nq-fl"), key = F.map(f => f.r + f.n).join(); if (box._key !== key) { box._key = key; box.innerHTML = F.map(nqRow).join(""); if (nqOn && !F.some(f => f.r === nqOn.f.r)) nqStop(); } }
    drawWeb();
    q(".nte-ls").innerHTML = ntLinks(n).map(ntChip).join("");
    q(".nte-tags").innerHTML = (n.rem ? '<button type="button" class="nte-rem' + (!n.rep && n.rem < now() ? " past" : "") + '" data-h="bell">' + NT_BELL + esc(ntWhen(n)) + (n.rep ? ", " + NT_REPS[n.rep].toLowerCase() : "") + '</button>' : "") + n.tags.map(t => '<button type="button" data-h="tag">' + esc(t) + '</button>').join("");
    drawDate();
  }
  // the previews follow the addresses in the text, a little after the typing stops
  let webT = 0;
  function drawWeb(){ const W = q(".nq-wl"), L = nwOf(n), key = JSON.stringify(L.map(([u, e]) => [u, e.t, okPic(e.i), okPic(e.s)])); if (W._key === key) return; W._key = key; W.innerHTML = L.map(nwRow).join(""); }
  function webSoon(ms){ clearTimeout(webT); webT = setTimeout(() => { if (done) return; drawWeb(); nwFetch(n, () => { if (!done) drawWeb(); }); }, ms || 1200); }
  const fitTitle = () => { title.style.height = "auto"; title.style.height = title.scrollHeight + "px"; };
  const fitRaw = () => { const y = sc.scrollTop; raw.style.height = "auto"; raw.style.height = raw.scrollHeight + 4 + "px"; sc.scrollTop = y; };

  // ---- lines and the cursor ----
  const lineOf = x => { while (x && x !== box && !(x.nodeType === 1 && x.classList.contains("nl"))) x = x.parentNode; return x === box ? null : x; };
  const kind = (d, k, l) => { d.dataset.k = k; if (k === "h") d.dataset.l = l || 1; else delete d.dataset.l; if (k !== "ck") delete d.dataset.on; if (!["ck", "ul", "ol"].includes(k)) delete d.dataset.in; };
  const empty = d => !d.textContent.replace(/[\u200b\n]/g, "");
  const count = () => { const L = [...box.children]; ntCount1(L, d => ({ k: d.dataset.k, i: +d.dataset.in || 0 }), (d, v) => { if (d.dataset.n !== String(v)) d.dataset.n = v; }); box.classList.toggle("nte-none", L.length <= 1 && (!L[0] || L[0].dataset.k === "p" && empty(L[0]))); };
  const lineHtml = s => '<div class="nl" data-k="p">' + (s ? esc(s) : "<br>") + '</div>';
  // the cursor as line number and letters into it
  function caret(){
    const s = getSelection(); if (!s.rangeCount || !box.contains(s.anchorNode)) return null;
    const spot = (node, off) => { const d = lineOf(node); if (!d) return node === box ? [Math.min(off, box.children.length - 1), 0] : null; const r = document.createRange(); r.selectNodeContents(d); r.setEnd(node, off); return [[...box.children].indexOf(d), r.toString().length]; };
    const a = spot(s.anchorNode, s.anchorOffset), f = spot(s.focusNode, s.focusOffset); return a && f ? [a, f] : null;
  }
  function spotAt([i, off]){
    const d = box.children[Math.max(0, Math.min(i, box.children.length - 1))]; if (!d) return [box, 0];
    const w = document.createTreeWalker(d, NodeFilter.SHOW_TEXT); let x; let last = null;
    while ((x = w.nextNode())) { if (off <= x.data.length) return [x, off]; off -= x.data.length; last = x; }
    return last ? [last, last.data.length] : [d, 0];
  }
  function setCaret(c){ if (!c) return; const a = spotAt(c[0]), f = spotAt(c[1]); getSelection().setBaseAndExtent(a[0], a[1], f[0], f[1]); }
  // every child of the box has to be a line. Deleting everything, or a keyboard with its own ideas, can leave loose words
  function tidy(){
    const keep = [...box.childNodes].some(x => !(x.nodeType === 1 && x.classList.contains("nl"))) || [...box.querySelectorAll(".nl .nl")].length;
    if (keep || !box.firstChild) {
      const c = box.firstChild ? caret() : [[0, 0], [0, 0]], s = getSelection(), at = s.rangeCount ? [s.anchorNode, s.anchorOffset] : null;
      box.querySelectorAll(".nl .nl").forEach(x => { const up = lineOf(x.parentNode); if (up) { let t = up; while (t.parentNode !== box) t = t.parentNode; t.after(x); } });
      let run = null;
      [...box.childNodes].forEach(x => {
        if (x.nodeType === 1 && x.classList.contains("nl")) { run = null; return; }
        if (x.nodeType === 1 && /^(DIV|P)$/.test(x.tagName)) { const d = document.createElement("div"); d.className = "nl"; d.dataset.k = "p"; while (x.firstChild) d.appendChild(x.firstChild); x.replaceWith(d); run = null; return; }
        if (!run) { run = document.createElement("div"); run.className = "nl"; run.dataset.k = "p"; x.before(run); }
        run.appendChild(x);
      });
      if (!box.firstChild) box.innerHTML = lineHtml("");
      if (document.activeElement === box) { if (at && at[0] !== box && box.contains(at[0])) getSelection().collapse(at[0], at[1]); else setCaret(c || [[0, 0], [0, 0]]); }
    }
    box.querySelectorAll(".nl").forEach(d => { if (!d.firstChild) d.innerHTML = "<br>"; });
    count();
  }
  const picked = () => { const c = caret(); if (!c) return []; const a = Math.min(c[0][0], c[1][0]), z = Math.max(c[0][0], c[1][0]); return [...box.children].slice(a, z + 1); };

  // ---- undo ----
  // Android's own can't follow lines changing kind, so each pause in typing is a step here
  let steps = [], at = -1, lastT = 0, lastK = "";
  const look = () => { bar.querySelector('[data-t="undo"]').disabled = at < 1; bar.querySelector('[data-t="redo"]').disabled = at >= steps.length - 1; };
  function step(k){
    const x = md ? raw.value : ntRead(box); if (at >= 0 && steps[at].x === x && steps[at].md === md) return;
    const c = md ? [raw.selectionStart, raw.selectionEnd] : caret();
    const join = k && k === lastK && now() - lastT < 900 && at > 0 && at === steps.length - 1;
    steps = steps.slice(0, join ? at : at + 1); steps.push({ x, c, md }); if (steps.length > 200) steps.shift();
    at = steps.length - 1; lastT = now(); lastK = k || ""; look();
  }
  function goStep(d){
    const s = steps[at + d]; if (!s) return; at += d; lastK = "";
    const on = [box, raw].includes(document.activeElement);
    if (md) { raw.value = s.x; fitRaw(); if (on && s.c && typeof s.c[0] === "number") raw.setSelectionRange(s.c[0], s.c[1]); }
    else { box.innerHTML = ntHtml(s.x) || lineHtml(""); count(); if (on) setCaret(Array.isArray(s.c && s.c[0]) ? s.c : [[999999, 1e9], [999999, 1e9]]); }
    look(); soon(); lit();
  }

  // ---- typing ----
  let enter = null, busy = false;
  box.addEventListener("beforeinput", e => {
    const k = e.inputType;
    if (k === "historyUndo" || k === "historyRedo") { e.preventDefault(); goStep(k === "historyUndo" ? -1 : 1); return; }
    if (/^format/.test(k)) { e.preventDefault(); const w = { formatBold: "b", formatItalic: "i", formatStrikeThrough: "s" }[k]; if (w) tool(w); return; }
    if (k === "insertLineBreak") { e.preventDefault(); document.execCommand("insertParagraph"); return; }
    const s = getSelection(), d = s.rangeCount ? lineOf(s.anchorNode) : null;
    if (k === "insertParagraph") {
      // Enter on an empty list line ends the list, one level at a time
      if (d && s.isCollapsed && empty(d) && d.dataset.k !== "p" && d.dataset.k !== "code" && e.cancelable) { e.preventDefault(); const i = +d.dataset.in || 0; if (i) { if (i > 1) d.dataset.in = i - 1; else delete d.dataset.in; } else kind(d, "p"); count(); step(); soon(); lit(); return; }
      enter = d; return;
    }
    if (k === "deleteContentBackward" && d && s.isCollapsed && d.dataset.k !== "p" && e.cancelable) {
      const c = caret(); if (c && c[0][1] === 0) { e.preventDefault(); const i = +d.dataset.in || 0; if (i) { if (i > 1) d.dataset.in = i - 1; else delete d.dataset.in; } else kind(d, "p"); count(); step(); soon(); lit(); }
    }
  });
  box.addEventListener("input", e => {
    if (busy) return;
    tidy();
    if (e.inputType === "insertParagraph" && enter) {
      const d = lineOf(getSelection().anchorNode), p = d && d.previousElementSibling;
      if (d && p) {
        if (d.dataset.k === "ck") delete (empty(p) && !empty(d) ? p : d).dataset.on;   // the new line isn't done yet
        if (d.dataset.k === "h") kind(empty(p) && !empty(d) ? p : empty(d) ? d : p, empty(d) || empty(p) ? "p" : "h", +p.dataset.l);
      }
      enter = null; count();
    }
    if (!e.isComposing) shape();
    step(e.inputType); soon(); lit();
  });
  box.addEventListener("compositionend", () => setTimeout(() => { if (!done && !md) { shape(); step("insertText"); soon(); } }));
  // "- ", "1. ", "[] ", "# " and "> " at the start of a line, and **bold**, `code` and ~~struck~~ words, turn into what they mean
  function shape(){
    const s = getSelection(); if (!s.rangeCount || !s.isCollapsed || s.anchorNode.nodeType !== 3) return;
    const node = s.anchorNode, d = lineOf(node); if (!d || d.dataset.k === "code") return;
    const c = caret(), head = d.textContent.slice(0, c[0][1]).replace(/\u00a0/g, " ");
    let m, k = "", l = 0, on = false;
    if (["p", "ul"].includes(d.dataset.k)) {
      if ((m = /^(?:[-*] )?\[([ xX]?)\] $/.exec(head))) { k = "ck"; on = /x/i.test(m[1]); }
      else if (d.dataset.k === "p" && /^[-*+•] $/.test(head)) k = "ul";
      else if (d.dataset.k === "p" && /^1[.)] $/.test(head)) k = "ol";
      else if (d.dataset.k === "p" && (m = /^(#{1,3}) $/.exec(head))) { k = "h"; l = m[1].length; }
      else if (d.dataset.k === "p" && head === "> ") k = "q";
    }
    if (k) {
      step();
      const r = document.createRange(), z = spotAt(c[0]); r.setStart(d, 0); r.setEnd(z[0], z[1]); r.deleteContents();
      kind(d, k, l); if (on) d.dataset.on = "1"; if (empty(d)) d.innerHTML = "<br>";
      setCaret([[c[0][0], 0], [c[0][0], 0]]); count(); return;
    }
    const left = node.data.slice(0, s.anchorOffset);
    if (node.parentNode.closest("code")) return;
    if ((m = /(^|[^*\\])\*\*([^\s*](?:[^*]*[^\s*])?)\*\*$/.exec(left)) || (m = /(^|[^`\\])`([^`]+)`$/.exec(left)) || (m = /(^|[^~\\])~~([^\s~](?:[^~]*[^\s~])?)~~$/.exec(left))) {
      const w = m[0][m[1].length], x = document.createElement(w === "*" ? "b" : w === "`" ? "code" : "s"); step();
      x.textContent = m[2];
      const r = document.createRange(); r.setStart(node, left.length - m[0].length + m[1].length); r.setEnd(node, left.length); r.deleteContents(); r.insertNode(x);
      // the cursor goes behind it, in words of its own
      const z = document.createTextNode("\u200b"); x.after(z); getSelection().collapse(z, 1);
    }
  }
  box.addEventListener("paste", e => {
    const f = [...(e.clipboardData && e.clipboardData.files || [])].filter(f => f.type.startsWith("image/"));
    const t = e.clipboardData ? e.clipboardData.getData("text/plain") : "";
    e.preventDefault(); if (f.length && !t) { addPics(f); return; }
    if (t) put(t.replace(/\r\n?/g, "\n").replace(/\u00a0/g, " "));
  });
  box.addEventListener("drop", e => e.preventDefault());
  // puts text in at the cursor, more than one line of it read as markdown
  function put(t){
    step(); const s = getSelection();
    const one = !t.includes("\n"), d0 = s.rangeCount ? lineOf(s.anchorNode) : null;
    if (one || !d0) { document.execCommand("insertText", false, t); return; }
    if (!s.isCollapsed) document.execCommand("delete");
    const d = lineOf(getSelection().anchorNode) || box.lastElementChild;
    const r = document.createRange(), c = caret() || [[0, 0]], z = spotAt(c[0]); r.setStart(z[0], z[1]); r.setEnd(d, d.childNodes.length);
    const rest = r.extractContents(), code = d.dataset.k === "code", h = document.createElement("div");
    const t1 = t.replace(/\n+$/, ""); h.innerHTML = code ? t1.split("\n").map(x => ntLineHtml({ k: "code", s: x })).join("") : ntHtml(t1);
    const L = [...h.children], first = L[0]; let last = d;
    if (empty(d)) { d.replaceWith(...L); last = L[L.length - 1]; }
    else { d.append(...first.childNodes); d.after(...L.slice(1)); last = L.length > 1 ? L[L.length - 1] : d; }
    const len = last.textContent.length; if (rest.textContent) { if (empty(last)) last.innerHTML = ""; last.append(rest); }
    tidy(); const i = [...box.children].indexOf(last); setCaret([[i, len], [i, len]]); see(); step(); soon();
  }

  // ---- taps in the text ----
  // the box in front of a line is ticked without putting the cursor there, so no keyboard comes up
  const onTick = e => { const d = e.target.closest && e.target.closest('.nl[data-k="ck"]'); return d && box.contains(d) && e.clientX < d.getBoundingClientRect().left + parseFloat(getComputedStyle(d).paddingLeft) - 2 ? d : null; };
  ["pointerdown", "mousedown"].forEach(k => box.addEventListener(k, e => { if (onTick(e)) e.preventDefault(); }));
  box.addEventListener("click", e => {
    const d = onTick(e);
    if (d) { e.preventDefault(); if (d.dataset.on) delete d.dataset.on; else d.dataset.on = "1"; step(); soon(); return; }
    const a = e.target.closest("a"); if (!a) return;
    e.preventDefault(); const u = a.getAttribute("href"), http = /^https?:/i.test(u);
    if (document.activeElement) document.activeElement.blur();
    const mm = menuSheet(a.textContent === u ? domain(u) : a.textContent, [
      http ? { icon: IC.ext, label: "Open", fn: () => { save(); openInternal(u); } } : null, { icon: IC.copy, label: "Copy address", fn: () => copyText(u, "Address copied") },
      http && !findByUrl(u) && !n.priv ? { icon: IC.plus, label: "Save this link", fn: () => openEditor(null, { url: u, folder: null }) } : null,
      a.textContent === u ? null : { icon: IC.linkoff, label: "Take the link off", fn: () => { a.replaceWith(...a.childNodes); step(); soon(); } }], u);
    if (n.priv) mm.shows = () => true;
  });
  // keeps the line being typed above the keyboard
  function see(){
    const s = getSelection(); if (document.activeElement !== box || !s.rangeCount) return;
    let r = s.getRangeAt(0).getBoundingClientRect(); if (!r.height) { const d = lineOf(s.anchorNode); if (!d) return; r = d.getBoundingClientRect(); }
    const b = sc.getBoundingClientRect(); if (r.bottom > b.bottom - 14) sc.scrollTop += r.bottom - b.bottom + 28; else if (r.top < b.top + 6) sc.scrollTop -= b.top - r.top + 20;
  }
  // KlickDock on Android makes the page shorter for the keyboard. Where the keyboard only lies over the page, the window ends above it instead
  const vv = window.visualViewport, above = () => { if (!vv || done) return; const gap = vv.scale > 1.05 ? 0 : Math.round(innerHeight - vv.height - vv.offsetTop); m.el.style.bottom = gap > 90 ? gap + "px" : ""; see(); };
  if (vv) { vv.addEventListener("resize", above); vv.addEventListener("scroll", above); above(); }
  const grown = window.ResizeObserver ? new ResizeObserver(() => { fitTitle(); see(); }) : null; if (grown) grown.observe(sc);

  // ---- the buttons ----
  function lit(){
    const L = md ? [] : picked(), k = L.length && L.every(d => d.dataset.k === L[0].dataset.k) ? L[0].dataset.k : "", bold = w => { try { return !md && document.activeElement === box && k !== "code" && document.queryCommandState(w); } catch (e) { return false; } };
    const on = { b: k !== "h" && bold("bold"), i: bold("italic"), s: bold("strikeThrough") };
    bar.querySelectorAll(".nte-tools [data-t]").forEach(b => { const t = b.dataset.t; b.classList.toggle("on", !!(t === k || on[t])); });
    // a heading is bold as it is and code takes no styles, so those buttons are greyed there. The heading button says which size
    bar.querySelector('[data-t="b"]').disabled = k === "h" || k === "code"; ["i", "s"].forEach(t => { bar.querySelector('[data-t="' + t + '"]').disabled = k === "code"; });
    const H = bar.querySelector('[data-t="h"]'), size = k === "h" ? L.every(d => (+d.dataset.l || 1) === 1) ? "H1" : "H2" : "H"; if (H.textContent !== size) H.textContent = size;
    const list = ["ck", "ul", "ol"].includes(k); ["less", "more"].forEach(t => { bar.querySelector('[data-t="' + t + '"]').disabled = md || !list; });
  }
  const selCh = () => { if (!m.closed && document.activeElement === box) lit(); };
  document.addEventListener("selectionchange", selCh);
  // Enter after bold words starts the next line bold. On an empty line that became a heading it would wait underneath and come back with the text
  function plain(L, c){
    if (L.length !== 1 || !empty(L[0])) return;
    if (L[0].querySelector("b, strong")) { L[0].querySelectorAll("b, strong").forEach(x => x.replaceWith(...x.childNodes)); if (!L[0].firstChild) L[0].innerHTML = "<br>"; setCaret(c); }
    if (L[0].dataset.k === "p" && document.queryCommandState("bold")) { busy = true; try { document.execCommand("bold"); } finally { busy = false; } }
  }
  function tool(t){
    if (t === "undo" || t === "redo") return goStep(t === "undo" ? -1 : 1);
    if (t === "add") return addMenu();
    if (t === "md") return flip();
    if (md) return rawTool(t);
    if (!caret()) { box.focus({ preventScroll: true }); const i = box.children.length - 1; setCaret([[i, 1e9], [i, 1e9]]); }
    step();
    if (t === "b" || t === "i" || t === "s") {
      const L = picked(); if (L.every(d => d.dataset.k === "code") || (t === "b" && L.every(d => d.dataset.k === "h"))) return;
      busy = true; try { document.execCommand("styleWithCSS", false, false); document.execCommand({ b: "bold", i: "italic", s: "strikeThrough" }[t]); } finally { busy = false; }
    } else if (t === "less" || t === "more") picked().forEach(d => { const i = Math.max(0, Math.min(4, (+d.dataset.in || 0) + (t === "more" ? 1 : -1))); if (i) d.dataset.in = i; else delete d.dataset.in; });
    else {
      const L = picked(), c = caret(), all = L.every(d => d.dataset.k === t);
      // the heading button goes from large to small and back to text
      if (t === "h") { const l = all ? +L[0].dataset.l || 1 : 0; L.forEach(d => l >= 2 ? kind(d, "p") : kind(d, "h", l + 1)); }
      else L.forEach(d => { if (t === "code" && !all) { const x = d.textContent; d.textContent = x; if (!x) d.innerHTML = "<br>"; } kind(d, all ? "p" : t); });
      setCaret(c);
      if (t === "h") plain(L, c);
    }
    tidy(); step(); soon(); lit();
  }
  // the same buttons on the markdown itself
  function rawTool(t){
    raw.focus({ preventScroll: true }); const a = raw.selectionStart, z = raw.selectionEnd, v = raw.value, w = { b: "**", i: "*", s: "~~" }[t];
    if (w) { raw.setRangeText(w + v.slice(a, z) + w, a, z, "end"); if (a === z) raw.setSelectionRange(a + w.length, a + w.length); }
    else {
      const from = v.lastIndexOf("\n", a - 1) + 1, to = v.indexOf("\n", z) < 0 ? v.length : v.indexOf("\n", z), L = v.slice(from, to).split("\n");
      if (t === "code") raw.setRangeText("```\n" + L.join("\n") + "\n```", from, to, "end");
      else { const sign = { ck: "- [ ] ", ul: "- ", ol: "1. ", h: "# ", q: "> " }[t]; if (!sign) return; const all = L.every(x => x.startsWith(sign)); raw.setRangeText(L.map(x => all ? x.slice(sign.length) : sign + x.replace(/^(\s*([-*+] (\[[ xX]\] )?|\d+[.)] |#{1,6} |> ))/, "")).join("\n"), from, to, "end"); }
    }
    fitRaw(); step(); soon();
  }
  function flip(){
    findEnd(); save(); const y = sc.scrollTop, typing = [box, raw].includes(document.activeElement);
    if (md) { md = false; box.innerHTML = ntHtml(raw.value.replace(/\s+$/, "")) || lineHtml(""); count(); } else { raw.value = ntRead(box); md = true; }
    box.hidden = md; raw.hidden = !md; if (md) fitRaw(); was = text(); if (here()) n.x = was;
    const b = bar.querySelector('[data-t="md"]'); b.classList.toggle("on", md); b.setAttribute("aria-pressed", String(md)); b.setAttribute("aria-label", md ? "Show formatted" : "Show as markdown");
    if (typing) { const t = md ? raw : box; t.focus({ preventScroll: true }); if (!md) { const i = box.children.length - 1; setCaret([[i, 1e9], [i, 1e9]]); } }
    steps = []; at = -1; step(); lit(); sc.scrollTop = y;
  }
  // pressing one must not take the cursor, and with it the keyboard, away
  bar.addEventListener("pointerdown", e => { if (e.target.closest("[data-t]") && e.pointerType === "mouse") e.preventDefault(); });
  bar.addEventListener("mousedown", e => e.preventDefault());
  bar.addEventListener("click", e => { const b = e.target.closest("[data-t]"); if (b && !b.disabled) tool(b.dataset.t); });

  // ---- pictures ----
  async function addPics(files){
    const room = NT_PICS - n.pics.length, L = [...files].slice(0, Math.max(0, room)); let bad = 0; const got = [];
    for (const f of L) { const p = await ntShrink(f); if (p) got.push(p); else bad++; }
    if (done && !here()) return;
    if (got.length) changed(() => { n.pics = [...new Set(n.pics.concat(got))].slice(0, NT_PICS); });
    if (got.length) sc.scrollTo({ top: 0, behavior: "smooth" });   // they stand above the title, out of sight while typing further down
    if (files.length > room) toast("A note holds up to " + NT_PICS + " pictures"); else if (bad) toast(bad === 1 ? "That picture can’t be opened" : bad + " pictures can’t be opened");
  }
  const fileIn = q(".nq-in"), camIn = q(".nq-cam"), anyIn = q(".nq-any");
  fileIn.onchange = () => { const f = [...fileIn.files]; fileIn.value = ""; if (f.length) addPics(f); };
  camIn.onchange = () => { const f = [...camIn.files]; camIn.value = ""; if (f.length) addPics(f); };

  // ---- recordings and files ----
  async function addFiles(list, o){
    const room = FL_NUM - flOf(n).length, got = []; if (list.length > room) toast("A note holds up to " + FL_NUM + " recordings and files");
    for (const f of list.slice(0, Math.max(0, room))) { const x = await flMake(f, Object.assign({ k: "f", n: f.name || "File" }, o)); if (x) got.push(x); }
    if (!got.length || !ntStays()) return false;
    changed(() => { n.files = flFix(flOf(n).concat(got)); });
    const el = q('.nq-fl .nq-r:last-child'); if (el) el.scrollIntoView({ block: "nearest", behavior: "smooth" });
    return true;
  }
  // false when the note went away while something was being fetched for it
  const ntStays = () => !done || here();
  // for Undo: the note, also when it went on closing because that was the last thing in it
  const again = () => { const o = ntById(n.id); if (o || !done || !ntEmpty(n) || n.priv && !privOpen) return o; db.notes.push(n); return n; };
  anyIn.onchange = () => { const f = [...anyIn.files]; anyIn.value = ""; if (f.length) addFiles(f); };
  async function record(){
    save(); nqStop(); if (flOf(n).length >= FL_NUM) { toast("A note holds up to " + FL_NUM + " recordings and files"); return; }
    const r = await nqRecord(!!n.priv); if (!r) return;
    const d = new Date(), name = "Recording " + d.getDate() + " " + d.toLocaleDateString([], { month: "short" }) + " " + ntClock(d.getTime()).replace(":", ".");
    if (r.text && !done) { const x = ntFromText(r.text); if (md) { raw.value = (raw.value.trim() ? raw.value.replace(/\s+$/, "") + "\n\n" : "") + x; fitRaw(); } else { const last = [...box.children].every(empty); if (last) box.innerHTML = ntHtml(x); else { while (box.children.length > 1 && empty(box.lastElementChild) && box.lastElementChild.dataset.k === "p") box.lastElementChild.remove(); box.insertAdjacentHTML("beforeend", ntHtml("\n" + x)); } tidy(); } step(); }
    await addFiles([r.blob], { k: "a", n: name, m: r.blob.type, d: r.d, w: r.w });
    if (!done) save();
  }
  async function drawing(i){ save(); const src = i === undefined ? "" : n.pics[i]; if (i === undefined && n.pics.length >= NT_PICS) { toast("A note holds up to " + NT_PICS + " pictures"); return; } const d = await nqDraw(src); if (!d || !ntStays()) return; changed(() => { const P = n.pics.slice(), k = P.indexOf(src); if (src && k >= 0) P[k] = d; else P.push(d); n.pics = [...new Set(P)]; }); sc.scrollTo({ top: 0, behavior: "smooth" }); }
  function addMenu(){
    const b = bar.querySelector(".nq-add"), up = () => b.getBoundingClientRect();
    const mm = menuSheet("Add", [
      { icon: NQ_IC.mic, label: "Recording", fn: record }, { icon: NQ_IC.cam, label: "Take a photo", fn: () => camIn.click() }, { icon: NT_IC.pic, label: "Picture", fn: () => fileIn.click() },
      { icon: NQ_IC.draw, label: "Drawing", fn: () => drawing() }, { icon: NQ_IC.file, label: "File", fn: () => anyIn.click() }], "", b);
    // it stands on the bar, and stays there when the keyboard goes away under it
    const put = () => { const r = up(); mm.el.style.setProperty("--nq-b", Math.round(innerHeight - r.top + 8) + "px"); mm.el.style.setProperty("--nq-l", Math.round(r.left) + "px"); };
    mm.el.classList.add("nq-up"); put(); const eye = new ResizeObserver(put); eye.observe(sc); addEventListener("resize", put); const shutM = mm.close; mm.close = v => { eye.disconnect(); removeEventListener("resize", put); shutM(v); };
    if (n.priv) mm.shows = () => true;
  }
  function fileAct(a, el, e){
    const f = flOf(n).find(x => x.r === el.dataset.fr); if (!f) return;
    if (a === "play") return nqPlay(f);
    if (a === "seek") { const r = el.querySelector(".nq-v").getBoundingClientRect(); return nqPlay(f, e.clientX ? Math.max(0, Math.min(.99, (e.clientX - r.left) / r.width)) : undefined); }
    if (a === "open") return nqOut(f, "open");
    const mm = nqMenu(f.n, [
      f.k === "f" ? { icon: IC.ext, label: "Open", fn: () => nqOut(f, "open") } : null, { icon: IC.edit, label: "Rename", fn: () => rename(f) }, { icon: IC.share, label: "Share", fn: () => nqOut(f, "share") }, { icon: IC.download, label: "Save to device", fn: () => nqOut(f, "save") }, "-",
      { icon: IC.trash, label: "Remove", danger: true, fn: () => { const k = flOf(n).indexOf(f); changed(() => { n.files = flOf(n).filter(x => x.r !== f.r); if (!n.files.length) delete n.files; });
        toast((f.k === "a" ? "Recording" : "File") + " removed", { action: "Undo", secret: !!n.priv, fn: () => { const o = again(); if (!o || flOf(o).some(x => x.r === f.r)) return; const F = flOf(o).slice(); F.splice(k, 0, f); o.files = F; o.mt = now(); persist(); if (!done) draw(); else render(); } }); } }], "", el.querySelector(".nq-m"));
    if (n.priv) mm.shows = () => true;
  }
  function rename(f){
    const ext = f.k === "f" ? (/\.[a-z0-9]{1,5}$/i.exec(f.n) || [""])[0] : "", m2 = modal({ title: "Rename", icon: IC.edit, body: '<div class="fld kw-fld"><label for="nqNm">Name</label><input class="field" id="nqNm" maxlength="100" autocomplete="off" value="' + esc(ext ? f.n.slice(0, -ext.length) : f.n) + '"></div>',
      actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", fn: () => { const v = m2.body.querySelector("#nqNm").value.trim(); if (!v) return false; changed(() => { n.files = flFix(flOf(n).map(x => x.r === f.r ? Object.assign({}, x, { n: v + ext }) : x)); }); } }] });
    if (n.priv) m2.shows = () => true;
  }
  function webAct(a, el){
    const u = el.dataset.wu; if (a === "open") { save(); openInternal(u); return; }
    nqMenu(domain(u), [{ icon: IC.ext, label: "Open", fn: () => { save(); openInternal(u); } }, { icon: IC.copy, label: "Copy address", fn: () => copyText(u, "Address copied") },
      !findByUrl(u) ? { icon: IC.plus, label: "Save this link", fn: () => openEditor(null, { url: u, folder: null }) } : null, "-",
      { icon: IC.trash, label: "Remove preview", danger: true, fn: () => { changed(() => { n.nw = (n.nw || []).concat(u); }); toast("Preview removed", { action: "Undo", fn: () => { const o = ntById(n.id); if (!o) return; o.nw = (o.nw || []).filter(x => x !== u); if (!o.nw.length) delete o.nw; o.mt = now(); persist(); if (!done) draw(); else render(); } }); } }], "", el.querySelector(".nq-m"));
  }
  // a picture that is gone, or an icon that won't load
  q(".nq-wl").addEventListener("error", e => { const i = e.target; if (i.tagName === "IMG") { badPic(i.getAttribute("src"), true); drawWeb(); } }, true);

  // ---- finding ----
  let find = null;
  function finding(){ if (find) { find.focus(); return; } if (md) flip(); save(); find = nqFind(m.el.querySelector(".sh-head"), box, sc); m.back = findEnd; find.el.addEventListener("click", e => { const b = e.target.closest("[data-d]"); if (!b) return; +b.dataset.d ? find.go(+b.dataset.d) : findEnd(); }); }
  function findEnd(){ if (!find) return; find.end(); find = null; m.back = null; }
  function showPic(i){
    save();
    const v = modal({ title: "Picture", icon: NT_IC.pic, wide: true, body: '<div class="nte-view"><img src="' + esc(n.pics[i]) + '" alt=""></div>', actions: [{ label: "Draw on it", icon: NQ_IC.draw, fn: () => { v.close(); drawing(i); return false; } }, { label: "Remove", cls: "danger", icon: IC.trash, fn: () => { const p = n.pics[i]; changed(() => { n.pics = n.pics.filter(x => x !== p); }); toast("Picture removed", { action: "Undo", secret: !!n.priv, fn: () => { const o = again(); if (!o || o.pics.includes(p)) return; o.pics.splice(i, 0, p); o.mt = now(); persist(); if (!done) draw(); else render(); } }); } }] });
    if (n.priv) v.shows = () => true;
  }

  // ---- the top buttons ----
  const act = {
    full: () => { db.settings.noteFull = !db.settings.noteFull; fullOn(); persist(); sheet.animate([{ opacity: .35 }, { opacity: 1 }], { duration: 180, easing: "ease-out" }); fitTitle(); if (md) fitRaw(); see(); },
    pin: () => changed(() => { n.pin = !n.pin; }),
    bell: () => ntRemind(n, (rem, rep) => changed(() => { n.rem = rem; n.rep = rep; })),
    link: () => ntPickLinks(n, ids => changed(() => { n.at = ids; if (!n.priv && ntLinks(n).some(isPrivLink)) { n.priv = 2; toast("The note is private now, like its link"); } })),
    tag: () => { save(); if (!here()) { if (ntEmpty(n)) { toast("Write something first"); return; } touch(true); } selTags([n], draw); },
    menu: () => {
      save(); const on = here();
      const mm = menuSheet("Note", [
        { icon: NT_DROP, label: "Colour and background", fn: () => ntColour(n.c, c => changed(() => { n.c = c; }), n.priv, n.bg || "", b => changed(() => { if (b) n.bg = b; else delete n.bg; })) },
        n.x.trim() ? { icon: IC.search, label: "Find in note", fn: finding } : null,
        on && SHOW_NAT ? { icon: n.priv ? IC.unlock : IC.lock, label: n.priv ? "Not private any more" : "Make private", fn: async () => { await ntPrivate([n], !n.priv, () => { if (!done) draw(); }); if (!done) draw(); } } : null,
        "-",
        on ? { icon: IC.copy, label: "Copy text", fn: () => copyText([n.t, ntPlain(n.x)].filter(Boolean).join("\n\n"), "Note copied", !!n.priv) } : null,
        on ? { icon: IC.dup, label: "Make a copy", fn: () => { const c = Object.assign(ntCopy(n), { id: ntId(), added: now(), mt: now(), pin: false, rem: 0, rep: "", t: n.t ? (n.t + " (copy)").slice(0, 300) : "" }); m.close(); db.notes.push(c); persist(); render(); ntOpen(c); toast("This is the copy"); } } : null,
        on ? { icon: IC.share, label: "Share", fn: () => { const t = [n.t, ntPlain(n.x)].filter(Boolean).join("\n\n"); if (NATIVE) nat("shareText", t, n.t || "Note"); else if (navigator.share) navigator.share({ text: t, title: n.t }).catch(() => {}); else copyText(t, "Note copied"); } } : null,
        on ? { icon: IC.download, label: "Export as markdown", fn: () => ntExport([n]) } : null,
        on ? "-" : null,
        on ? { icon: IC.trash, label: "Delete", danger: true, fn: async () => { if (await ntDelete([n])) { done = true; m.close(); } } } : null
      ], "", bMenu);
      if (n.priv) mm.shows = () => true;
    }
  };
  m.el.querySelector(".sh-head").addEventListener("click", e => { const b = e.target.closest("[data-h]"); if (b) act[b.dataset.h](); });
  sc.addEventListener("click", e => {
    const fa = e.target.closest("[data-fa]"), wa = e.target.closest("[data-wa]");
    if (fa) { fileAct(fa.dataset.fa, fa.closest(".nq-r"), e); return; } if (wa) { webAct(wa.dataset.wa, wa.closest(".nq-r")); return; }
    const h = e.target.closest("[data-h]"), p = e.target.closest("[data-p]"), l = e.target.closest("[data-nl]");
    if (h) act[h.dataset.h](); else if (p) showPic(+p.dataset.p);
    else if (l) { const x = byId(l.dataset.nl); if (x) { save(); openLink(x); } }
    else if (e.target === sc && !md) { box.focus({ preventScroll: true }); const i = box.children.length - 1; setCaret([[i, 1e9], [i, 1e9]]); }   // the empty part under the text
  });
  title.value = n.t;
  title.addEventListener("input", () => { if (title.value.includes("\n")) title.value = title.value.replace(/\s*\n\s*/g, " "); fitTitle(); soon(); });
  raw.addEventListener("input", e => { fitRaw(); step(e.inputType); soon(); });
  sc.addEventListener("keydown", e => {
    if (e.key === "Enter") { e.stopPropagation(); if (e.target === title && !e.isComposing) { e.preventDefault(); if (md) raw.focus(); else { box.focus(); setCaret([[0, 0], [0, 0]]); } } }
    if (e.key === "Tab" && e.target === box && picked().some(d => ["ck", "ul", "ol"].includes(d.dataset.k))) { e.preventDefault(); tool(e.shiftKey ? "less" : "more"); }
    if ((e.ctrlKey || e.metaKey) && !e.altKey && e.target !== title) { const k = e.key.toLowerCase(); if (k === "z" || k === "y") { e.preventDefault(); goStep(k === "y" || e.shiftKey ? 1 : -1); } else if (k === "f") { e.preventDefault(); finding(); } }
  });

  const shut = m.close;
  m.close = v => {
    if (m.closed) return;
    const y = sc.scrollTop; save(); nqStop(); findEnd(); clearTimeout(webT);
    // one that was emptied isn't worth keeping, though it can be brought back
    if (!done && here() && ntEmpty(n)) db.notes = db.notes.filter(x => x !== n);
    done = true; ntOn = ntOn === me ? null : ntOn; document.removeEventListener("selectionchange", selCh); if (grown) grown.disconnect(); if (vv) { vv.removeEventListener("resize", above); vv.removeEventListener("scroll", above); }
    try { if (m.el.contains(document.activeElement)) document.activeElement.blur(); } catch (e) {}
    shut(v);
    document.querySelectorAll("#layer .sf-gone .nte-s").forEach(g => { g.scrollTop = y; });
    persist(); if (!privOpen && n.priv) return; render();
  };
  const me = ntOn = { save, m };
  box.innerHTML = ntHtml(n.x) || lineHtml(""); count(); was = ntRead(box); step(); draw(); lit(); fitTitle();
  if (typed) touch(true);
  webSoon(500);   // once the window is up
  return m;
}
// a photo made small enough to keep: 1600 pixels at most, and smaller until it fits
async function ntShrink(f){
  let bmp; try { bmp = await createImageBitmap(f); } catch (e) { return ""; }
  for (let side = 1600, tries = 0; tries < 6; tries++, side = Math.round(side * .8)) {
    const k = Math.min(1, side / Math.max(bmp.width, bmp.height)), c = document.createElement("canvas"); c.width = Math.max(1, Math.round(bmp.width * k)); c.height = Math.max(1, Math.round(bmp.height * k));
    const g = c.getContext("2d"); g.fillStyle = "#fff"; g.fillRect(0, 0, c.width, c.height); g.drawImage(bmp, 0, 0, c.width, c.height);
    const d = c.toDataURL("image/jpeg", .84); if (d.length <= NT_PIC * .8) return d;
  }
  return "";
}

// ---- when to be reminded ----
// the hours that morning and evening stand for, from Settings
const NT_HOURS = { am: [5, 11, 9, "noteMorn"], pm: [16, 21, 18, "noteEve"] };
const ntHour = k => { const [lo, hi, usual, set] = NT_HOURS[k], v = db.settings[set]; return Number.isInteger(v) && v >= lo && v <= hi ? v : usual; };
function ntRemind(n, done){
  const p2 = v => String(v).padStart(2, "0"), day = (k, h) => { const d = new Date(); d.setDate(d.getDate() + k); d.setHours(h, 0, 0, 0); return d; }, hr = new Date().getHours(), am = ntHour("am"), pm = ntHour("pm"), mon = (8 - new Date().getDay()) % 7 || 7;
  const quick = [hr < pm - 1 ? ["This evening", day(0, pm)] : hr < 20 ? ["Tonight", day(0, 21)] : null, ["Tomorrow morning", day(1, am)], ["Tomorrow evening", day(1, pm)], mon > 1 ? ["Next Monday", day(mon, am)] : null].filter(Boolean);
  const start = n.rem ? new Date(ntNext(n) > now() ? ntNext(n) : day(1, am)) : day(1, am);
  const m = modal({ title: "Remind me", icon: NT_BELL, body: '<div class="nte-q">' + quick.map(([t, d], i) => '<button type="button" class="btn sm" data-q="' + i + '"><span>' + t + '</span><i>' + ntClock(d) + '</i></button>').join("") + '</div>' +
    '<div class="nte-when"><div class="fld"><label for="nrD">Day</label><input class="field" id="nrD" type="date"></div><div class="fld"><label for="nrT">Time</label><input class="field" id="nrT" type="time"></div></div>' +
    '<div class="fld"><label for="nrR">Repeat</label><select class="field" id="nrR">' + Object.keys(NT_REPS).map(k => '<option value="' + k + '"' + (k === n.rep ? " selected" : "") + '>' + NT_REPS[k] + '</option>').join("") + '</select></div><p class="muted nte-say"></p>',
    actions: [n.rem ? { label: "Remove", cls: "danger", fn: () => { done(0, ""); } } : { label: "Cancel" }, { label: "Save", cls: "pri", id: "nrOk", fn: ok }] });
  if (n.priv) m.shows = () => true;
  const D = m.body.querySelector("#nrD"), T = m.body.querySelector("#nrT"), R = m.body.querySelector("#nrR"), say = m.body.querySelector(".nte-say");
  const put = d => { D.value = d.getFullYear() + "-" + p2(d.getMonth() + 1) + "-" + p2(d.getDate()); T.value = p2(d.getHours()) + ":" + p2(d.getMinutes()); show(); };
  const get = () => { const a = D.value.split("-").map(Number), b = T.value.split(":").map(Number); return a.length === 3 && b.length >= 2 ? new Date(a[0], a[1] - 1, a[2], b[0], b[1]).getTime() : 0; };
  function show(){
    const t = get(), x = t && ntNext({ rem: t, rep: R.value }), past = !x || x <= now();
    say.textContent = !t ? "Pick a day and a time." : past ? "That time has passed." : "Goes off " + ntDay(x).replace(/^(Today|Tomorrow)/, s => s.toLowerCase()).replace(/^(?=[^tT\d])/, "on ") + " at " + ntClock(x) + (R.value ? ", then " + NT_REPS[R.value].toLowerCase() : "") + "." + (NATIVE ? "" : " KlickDock on your phone rings.");
    m.foot.querySelector("#nrOk").disabled = past;
    m.body.querySelectorAll("[data-q]").forEach((b, i) => b.classList.toggle("on", +quick[i][1] === t));
  }
  async function ok(){
    const t = get(); if (!t) return false;
    const r = NATIVE && typeof Android.noteAsk === "function" ? await ask("noteAsk", [], { ok: true }, 120000) : { ok: true };
    // left as it was shown, a repeating one keeps its first day, or one on the 31st would stay on the 28th after February
    done(n.rem && n.rep && R.value === n.rep && t === first ? n.rem : t, R.value);
    if (r && !r.ok) alertBox("Notifications are off", "Android doesn’t let KlickDock show notifications, so this reminder only shows in the app. You can turn them on in Android’s settings for KlickDock.");
  }
  m.body.addEventListener("click", e => { const b = e.target.closest("[data-q]"); if (b) put(quick[+b.dataset.q][1]); });
  [D, T, R].forEach(x => { x.addEventListener("input", show); x.addEventListener("change", show); });
  put(start); const first = n.rem && ntNext(n) > now() ? get() : 0;
}

// ---- which links it is on ----
function ntPickLinks(n, done){
  const on = new Set(ntLinks(n).map(l => l.id)), first = [...on], was = first.join();
  const all = db.links.filter(l => !isPrivLink(l) || n.priv || privOpen && on.has(l.id)).sort((a, b) => on.has(b.id) - on.has(a.id) || b.added - a.added);
  const m = modal({ title: "Put on a link", icon: IC.link, body: '<div class="fdx-bar"><input class="field" id="nlQ" placeholder="Find a link" aria-label="Find a link" autocomplete="off" autocapitalize="off" spellcheck="false" enterkeyhint="search"></div><div class="fchecks fdx-list nte-pick"></div>',
    actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", fn: () => { const ids = first.filter(i => on.has(i)).concat([...on].filter(i => !first.includes(i))); if (ids.join() !== was) done(ids.concat(n.at.filter(i => !byId(i)))); } }] });
  if (n.priv) m.shows = () => true;
  const Q = m.body.querySelector("#nlQ"), rows = m.body.querySelector(".nte-pick");
  const draw = () => {
    const terms = searchTerms(Q.value), paths = folderPaths(); let L = all;
    if (terms.length) { const s = new Map(); all.forEach(l => { const k = fits(l, terms, paths); if (k) s.set(l, k); }); L = [...s.keys()].sort((a, b) => s.get(b) - s.get(a)); }
    rows.innerHTML = L.slice(0, 80).map(l => '<button type="button" class="fck' + (on.has(l.id) ? " on" : "") + '" data-l="' + esc(l.id) + '" role="checkbox" aria-checked="' + on.has(l.id) + '"><i>' + IC.check + '</i><span class="nm">' + esc(l.title || domain(l.url)) + '<small>' + esc(domain(l.url)) + '</small></span></button>').join("") || '<p class="muted fdx-none">' + (all.length ? "No link fits" : "No links yet") + '</p>';
    if (L.length > 80) rows.insertAdjacentHTML("beforeend", '<p class="muted fdx-none">' + (L.length - 80) + ' more, type to find them</p>');
  };
  rows.addEventListener("click", e => { const b = e.target.closest("[data-l]"); if (!b) return; const i = b.dataset.l; if (on.has(i)) on.delete(i); else on.add(i); b.classList.toggle("on", on.has(i)); b.setAttribute("aria-checked", String(on.has(i))); });
  Q.addEventListener("input", draw); draw(); kdsGrip(rows);
  requestAnimationFrame(() => { rows.style.minHeight = Math.max(100, rows.offsetHeight) + "px"; });
}
