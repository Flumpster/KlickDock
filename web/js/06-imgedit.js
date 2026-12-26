// ---- picture editor: move, zoom, rotate, flip, colour and text on a picture ----
function loadImg(src){
  return new Promise((ok, no) => { const im = new Image(); im.onload = () => ok(im); im.onerror = no; im.src = src; });
}
// o: { src, ratio (width / height), outW, mime, title, clear (keep see-through parts) }. Resolves with a data URL, or null when cancelled.
// name, label, width and height (as parts of the picture's height), starting colour, room for words, words nudged down
const SHAPES = [
  ["box", "Box", .6, .36, "#1f6feb", .86], ["round", "Rounded box", .6, .34, "#7c4dff", .84], ["pill", "Pill", .65, .24, "#ffb224", .78], ["circle", "Circle", .42, .42, "#e5383b", .74],
  ["seal", "Seal", .46, .46, "#1fa35b", .66], ["star", "Star", .48, .46, "#ffb224", .44, .05], ["ribbon", "Ribbon", .72, .24, "#e5383b", .7], ["tag", "Price tag", .66, .26, "#0e9aa7", .66],
  ["bubble", "Speech box", .6, .42, "#ffffff", .84, -.1], ["heart", "Heart", .46, .42, "#e0447c", .6, -.08], ["shield", "Shield", .4, .46, "#27348b", .72, -.06], ["arrowr", "Block arrow", .62, .32, "#1fa35b", .6],
  ["burst", "Burst", .5, .5, "#e5383b", .56], ["talk", "Speech oval", .6, .42, "#ffffff", .7, -.09], ["cloud", "Cloud", .62, .4, "#ffffff", .62, .06], ["triangle", "Triangle", .48, .42, "#ffb224", .46, .16],
  ["diamond", "Diamond", .48, .46, "#4cc9f0", .52], ["pentagon", "Pentagon", .44, .43, "#7c4dff", .66, .05], ["hexagon", "Hexagon", .52, .44, "#1f6feb", .72], ["octagon", "Octagon", .44, .44, "#e5383b", .8],
  ["banner", "Flag", .68, .26, "#27348b", .76], ["slant", "Slant", .66, .26, "#111318", .7], ["trapezoid", "Trapezium", .62, .3, "#475569", .66], ["chevron", "Chevron", .6, .28, "#ffb224", .56],
  ["arrow2", "Double arrow", .68, .28, "#7c4dff", .56], ["bolt", "Lightning", .3, .52, "#ffd60a", .4], ["cross", "Plus", .42, .42, "#1fa35b", .34], ["line", "Line", .6, 0, "#ff5a5f"], ["arrow", "Arrow", .6, 0, "#ff5a5f"]
];
const shapeOf = k => SHAPES.find(x => x[0] === k) || SHAPES[0];
// the outline of a shape, w by h round the middle
function shapePath(ctx, k, w, h){
  const x = w / 2, y = h / 2, m = Math.min(w, h);
  const poly = pts => { ctx.beginPath(); pts.forEach((p, i) => ctx[i ? "lineTo" : "moveTo"](p[0] * w, p[1] * h)); ctx.closePath(); };
  const ring = (n, inner, turn) => poly(Array.from({ length: inner ? n * 2 : n }, (_, i) => { const a = -Math.PI / 2 + (turn || 0) + i * Math.PI / (inner ? n : n / 2), q = (inner && i % 2 ? inner : 1) * 0.5; return [q * Math.cos(a), q * Math.sin(a)]; }));
  const box = (t, b, r) => { ctx.beginPath(); ctx.moveTo(-x + r, t); ctx.arcTo(x, t, x, b, r); ctx.arcTo(x, b, -x, b, r); ctx.arcTo(-x, b, -x, t, r); ctx.arcTo(-x, t, x, t, r); ctx.closePath(); };
  if (k === "box") box(-y, y, m * 0.04);
  else if (k === "round") box(-y, y, m * 0.26);
  else if (k === "pill") box(-y, y, m / 2);
  else if (k === "circle") { ctx.beginPath(); ctx.ellipse(0, 0, x, y, 0, 0, Math.PI * 2); }
  else if (k === "seal") ring(20, 0.87);
  else if (k === "burst") ring(14, 0.68);
  else if (k === "star") poly(Array.from({ length: 10 }, (_, i) => { const a = -Math.PI / 2 + i * Math.PI / 5, q = i % 2 ? 0.27 : 0.53; return [q * Math.cos(a), 0.05 + q * Math.sin(a)]; }));
  else if (k === "pentagon") ring(5);
  else if (k === "hexagon") ring(6, 0, Math.PI / 2);
  else if (k === "octagon") ring(8, 0, Math.PI / 8);
  else if (k === "ribbon") poly([[-.5, -.5], [.5, -.5], [.39, 0], [.5, .5], [-.5, .5], [-.39, 0]]);
  else if (k === "banner") poly([[-.5, -.5], [.5, -.5], [.38, 0], [.5, .5], [-.5, .5]]);
  else if (k === "tag") poly([[-.5, 0], [-.3, -.5], [.5, -.5], [.5, .5], [-.3, .5]]);
  else if (k === "triangle") poly([[0, -.5], [.5, .5], [-.5, .5]]);
  else if (k === "diamond") poly([[0, -.5], [.5, 0], [0, .5], [-.5, 0]]);
  else if (k === "arrowr") poly([[-.5, -.28], [.12, -.28], [.12, -.5], [.5, 0], [.12, .5], [.12, .28], [-.5, .28]]);
  else if (k === "arrow2") poly([[-.5, 0], [-.26, -.5], [-.26, -.28], [.26, -.28], [.26, -.5], [.5, 0], [.26, .5], [.26, .28], [-.26, .28], [-.26, .5]]);
  else if (k === "chevron") poly([[-.5, -.5], [.3, -.5], [.5, 0], [.3, .5], [-.5, .5], [-.3, 0]]);
  else if (k === "slant") poly([[-.36, -.5], [.5, -.5], [.36, .5], [-.5, .5]]);
  else if (k === "trapezoid") poly([[-.34, -.5], [.34, -.5], [.5, .5], [-.5, .5]]);
  else if (k === "cross") poly([[-.17, -.5], [.17, -.5], [.17, -.17], [.5, -.17], [.5, .17], [.17, .17], [.17, .5], [-.17, .5], [-.17, .17], [-.5, .17], [-.5, -.17], [-.17, -.17]]);
  else if (k === "bolt") poly([[-.02, -.5], [.4, -.5], [.1, -.12], [.5, -.12], [-.3, .5], [-.06, .04], [-.5, .04]]);
  else if (k === "shield") { ctx.beginPath(); ctx.moveTo(0, -y); ctx.lineTo(x, -y * 0.68); ctx.bezierCurveTo(x, y * 0.3, x * 0.55, y * 0.75, 0, y); ctx.bezierCurveTo(-x * 0.55, y * 0.75, -x, y * 0.3, -x, -y * 0.68); ctx.closePath(); }
  else if (k === "heart") { ctx.beginPath(); ctx.moveTo(0, -y * 0.55); ctx.bezierCurveTo(x * 0.2, -y * 1.15, x, -y * 1.15, x, -y * 0.3); ctx.bezierCurveTo(x, y * 0.25, x * 0.35, y * 0.65, 0, y); ctx.bezierCurveTo(-x * 0.35, y * 0.65, -x, y * 0.25, -x, -y * 0.3); ctx.bezierCurveTo(-x, -y * 1.15, -x * 0.2, -y * 1.15, 0, -y * 0.55); ctx.closePath(); }
  else if (k === "bubble") { const b = y - h * 0.2, r = m * 0.16; ctx.beginPath(); ctx.moveTo(-x + r, -y); ctx.arcTo(x, -y, x, b, r); ctx.arcTo(x, b, -x, b, r); ctx.lineTo(-w * 0.1, b); ctx.lineTo(-w * 0.3, y); ctx.lineTo(-w * 0.27, b); ctx.arcTo(-x, b, -x, -y, r); ctx.arcTo(-x, -y, x, -y, r); ctx.closePath(); }
  else if (k === "talk") { ctx.beginPath(); ctx.ellipse(0, -h * 0.09, x, h * 0.41, 0, Math.PI * 0.68, Math.PI * 0.58 + Math.PI * 2); ctx.lineTo(-w * 0.32, y); ctx.closePath(); }
  else if (k === "cloud") { ctx.beginPath(); ctx.moveTo(-w * .3, y); ctx.bezierCurveTo(-w * .54, y, -w * .56, h * .02, -w * .34, -h * .02); ctx.bezierCurveTo(-w * .36, -h * .38, -w * .08, -h * .48, w * .02, -h * .24); ctx.bezierCurveTo(w * .12, -h * .62, w * .44, -h * .4, w * .36, -h * .06); ctx.bezierCurveTo(w * .56, -h * .04, w * .54, y, w * .3, y); ctx.closePath(); }
}

// a sticker as one picture: a white copy behind for the cut edge, then the sticker itself
const CUTS = ["#1f6feb", "#e5383b", "#7c4dff", "#ffb224", "#e0447c", "#0e9aa7", "#ff6b35", "#1fa35b"];
const stickerSeen = new Map();
function stickerUrl(k, c){
  const [pid, name] = k.split("/"), [body, w, h, l, t] = PACKS.find(x => x.id === pid).items[name], pad = Math.max(w, h) * 0.11;
  const edge = body.replace(/ stroke-width="[^"]*"/g, "").replace(/(fill|stroke)="(?!none)[^"]*"/g, '$1="#fff"').replace(/ (id|mask|clip-path)="[^"]*"/g, "");
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="480" height="480" viewBox="' + [l - pad, t - pad, w + pad * 2, h + pad * 2].join(" ") + '">' +
    '<g fill="#fff" stroke="#fff" stroke-width="' + Math.max(w, h) * 0.13 + '" stroke-linejoin="round" stroke-linecap="round">' + edge + "</g>" + body.replace(/currentColor/g, c || "#1f6feb") + "</svg>";
  return "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);
}
function stickerImg(k, c){
  const key = k + "|" + c;
  let im = stickerSeen.get(key);
  if (!im) { im = new Image(); im.src = stickerUrl(k, c); stickerSeen.set(key, im); }
  return im;
}

function openImageEditor(o){
  return new Promise(async res => {
    let im;
    try { im = await loadImg(o.src); } catch (e) { toast("That picture can’t be opened"); res(null); return; }
    const W0 = 360, H0 = Math.round(W0 / o.ratio), PW = 720, PH = Math.round(PW / o.ratio);
    // items are everything laid on the picture, in the order added. strokes are finger drawing, kept under them
    const S = { rot: 0, flip: false, zoom: 1, ox: 0, oy: 0, bri: 100, con: 100, sat: 100, fit: "fill", fitc: "#111318", filter: "none", fade: "none", fadeStr: 85, fadeLen: 65, fadec: "#000000", bg: -1, items: [], strokes: [], sel: -1, pv: null };
    const snap = { x: false, y: false }; // which middle lines to show while dragging
    const imgs = new Map(); // added pictures by id, outside S so undo steps stay small
    const ink = document.createElement("canvas");
    const COLS = ["#ffffff", "#000000", "#ffb224", "#ff5a5f", "#4cc9f0", "#7bd88f"];
    const bar = (cls) => '<div class="ied-row ied-item ' + cls + '">' + [["cp", "Copy"], ["up", "To front"], ["dn", "To back"], ["rm", "Delete"]].map(a => '<button class="btn sm" type="button" data-o="' + a[0] + '">' + a[1] + "</button>").join("") + "</div>";
    const html =
      '<div class="ied"><div class="ied-view"><canvas id="iedC" style="--ar:' + (PW / PH) + '" width="' + PW + '" height="' + PH + '"></canvas></div>' +
      '<div class="ied-row ied-turn"><button class="btn sm" type="button" data-i="rl">↺ Left</button><button class="btn sm" type="button" data-i="rr">↻ Right</button><button class="btn sm" type="button" data-i="fl">⇋ Flip</button><button class="btn sm" type="button" data-i="rs">Reset</button></div>' + bar("ied-picked") +
      '<label class="ied-sl"><span>Zoom</span><input type="range" id="iedZ" min="100" max="600" value="100"></label>' +
      '<label class="ied-sl"><span>Brightness</span><input type="range" id="iedB" min="40" max="180" value="100"></label>' +
      '<label class="ied-sl"><span>Contrast</span><input type="range" id="iedK" min="40" max="180" value="100"></label>' +
      '<label class="ied-sl"><span>Colour</span><input type="range" id="iedS" min="0" max="200" value="100"></label>' +
      '<div class="ied-row"><button class="btn sm" type="button" data-i="addt">+ Add text</button><button class="btn sm iex-go" type="button" data-i="adv">Advanced</button></div>' +
      '<div class="ied-text" id="iedT" hidden><textarea class="field iex-ta" id="iedTx" rows="2" autocomplete="off" placeholder="Your text"></textarea>' +
      '<label class="ied-sl"><span>Size</span><input type="range" id="iedTs" min="8" max="' + Math.round(H0 * 0.7) + '" value="40"></label>' +
      '<div class="ied-cols" id="iedCols">' + COLS.map(c => '<button type="button" class="ied-c" data-c="' + c + '" style="background:' + c + '" aria-label="Text colour ' + c + '"></button>').join("") + '</div>' +
      '<div class="ied-row"><button class="btn sm" type="button" data-i="tb">Bold</button><button class="btn sm" type="button" data-i="to">Outline</button><button class="btn sm ied-back" type="button" data-i="tx">Back to picture</button></div>' + bar("") + '</div>' +
      '<div class="muted" style="font-size:13px">Drag the picture to move it. Pinch or use Zoom to resize. Drag text to place it.</div></div>';
    let out = null;
    const m = modal({ title: o.title || "Edit picture", body: html, sticky: true, over: true, onClose: v => res(v ? out : null),
      actions: [{ label: "Cancel", value: false }, { label: "Done", cls: "pri", value: true, fn: () => { out = render(); } }] });
    if (o.fade) {   // straight from the photo picker: slides up, and away again when it closes
      m.el.classList.add("ep-in");
      slideShut(m);
    }
    const q = s => m.body.querySelector(s), cv = q("#iedC"), g = cv.getContext("2d");
    const dims = () => S.rot % 2 ? [im.naturalHeight, im.naturalWidth] : [im.naturalWidth, im.naturalHeight];
    const kk = () => { const [w, h] = dims(); return (S.fit === "fill" ? Math.max : Math.min)(W0 / w, H0 / h) * S.zoom; };
    function clamp(){
      const [w, h] = dims(), k = kk();
      const mx = Math.abs(w * k - W0) / 2, my = Math.abs(h * k - H0) / 2;
      S.ox = Math.min(mx, Math.max(-mx, S.ox)); S.oy = Math.min(my, Math.max(-my, S.oy));
    }
    // resize around a spot in the frame, so what is under it stays there. "to" is where that spot has moved to
    function zoomAt(z, at, to){
      z = Math.min(6, Math.max(1, z)); to = to || at;
      const f = z / S.zoom;
      S.ox = to.x - W0 / 2 - (at.x - W0 / 2 - S.ox) * f;
      S.oy = to.y - H0 / 2 - (at.y - H0 / 2 - S.oy) * f;
      S.zoom = z; clamp();
    }
    const centre = { x: W0 / 2, y: H0 / 2 };
    const pinch = () => { const a = [...ptr.values()]; return { d: Math.hypot(a[0].x - a[1].x, a[0].y - a[1].y), mid: { x: (a[0].x + a[1].x) / 2, y: (a[0].y + a[1].y) / 2 } }; };
    const FONTS = { def: "system-ui, sans-serif", serif: "serif", mono: "monospace", cond: "sans-serif-condensed, sans-serif", casual: "casual, cursive" };
    const BGS = [["#111318"], ["#f2efe8"], ["#ffb224", "#ff5a5f"], ["#4cc9f0", "#4a3fbf"], ["#7bd88f", "#0a5c38"]];
    const FILTERS = { none: "", mono: "grayscale(1)", warm: "sepia(.4) saturate(1.3)", cool: "sepia(.35) hue-rotate(165deg) saturate(1.2)", soft: "blur" };
    const fontOf = t => (t.b ? "800 " : "500 ") + t.size + "px " + FONTS[t.font || "def"];
    const light = c => { const n = parseInt(c.slice(1), 16); return (n >> 16) * 0.3 + (n >> 8 & 255) * 0.59 + (n & 255) * 0.11 > 140; };
    const lines = s => String(s).split("\n");
    const widest = (ctx, s) => Math.max(...lines(s).map(l => ctx.measureText(l).width));
    // text, one line under another, centred on y
    const writeAt = (ctx, s, size, y, how) => lines(s).forEach((l, i, a) => ctx[how](l, 0, y + (i - (a.length - 1) / 2) * size * 1.2));
    // the unturned box round an item, in frame units
    function sizeOf(t){
      if (t.type === "text") { g.save(); g.font = fontOf(t); const w = widest(g, t.s); g.restore(); return [w + (t.box ? t.size * 0.8 : 8), t.size * ((t.box ? 1.5 : 1.25) + (lines(t.s).length - 1) * 1.2)]; }
      if (t.type === "line" || t.type === "arrow") return [t.w, Math.max(t.th * 3, 20)];
      return [t.w, t.h];
    }
    // a blur hides a part of the photo, so it moves, turns and grows with the photo
    const turnBy = (x, y, n) => [[x, y], [-y, x], [-x, -y], [y, -x]][((n % 4) + 4) % 4];
    function anchor(){
      const was = S.pv, now = { k: kk(), ox: S.ox, oy: S.oy, rot: S.rot, flip: S.flip };
      S.pv = now;
      if (!was || ["k", "ox", "oy", "rot", "flip"].every(n => was[n] === now[n])) return;
      S.items.forEach(t => {
        if (t.type !== "blur") return;
        let [x, y] = turnBy(t.x * W0 - W0 / 2 - was.ox, t.y * H0 - H0 / 2 - was.oy, -was.rot);
        const f = now.k / was.k;
        x *= f * (was.flip === now.flip ? 1 : -1); y *= f;
        [x, y] = turnBy(x, y, now.rot);
        t.x = (W0 / 2 + now.ox + x) / W0; t.y = (H0 / 2 + now.oy + y) / H0;
        const side = (now.rot - was.rot) % 2, w = t.w;
        t.w = (side ? t.h : w) * f; t.h = (side ? w : t.h) * f;
      });
    }
    function drawPicture(ctx, scale){
      if (S.bg >= 0) {
        const c = BGS[S.bg];
        if (c.length > 1) { const gr = ctx.createLinearGradient(0, 0, W0, H0); gr.addColorStop(0, c[0]); gr.addColorStop(1, c[1]); ctx.fillStyle = gr; } else ctx.fillStyle = c[0];
        ctx.fillRect(0, 0, W0, H0); return;
      }
      const f = "brightness(" + S.bri + "%) contrast(" + S.con + "%) saturate(" + S.sat + "%) " + (S.filter === "soft" ? "blur(" + (1.6 * scale) + "px)" : FILTERS[S.filter]);
      const put = (k, x, y) => { ctx.save(); ctx.translate(W0 / 2 + x, H0 / 2 + y); ctx.rotate(S.rot * Math.PI / 2); if (S.flip) ctx.scale(-1, 1); ctx.scale(k, k); ctx.drawImage(im, -im.naturalWidth / 2, -im.naturalHeight / 2); ctx.restore(); };
      if (S.fit === "colour") { ctx.fillStyle = S.fitc; ctx.fillRect(0, 0, W0, H0); }
      if (S.fit === "blur") { const [w, h] = dims(); ctx.save(); try { ctx.filter = "blur(" + (10 * scale) + "px) brightness(65%)"; } catch (e) {} put(Math.max(W0 / w, H0 / h) * 1.15, 0, 0); ctx.restore(); }
      ctx.save(); try { ctx.filter = f.trim(); } catch (e) {} put(kk(), S.ox, S.oy); ctx.restore();
    }
    function drawInk(ctx, scale){
      if (!S.strokes.length) return;
      ink.width = Math.round(W0 * scale); ink.height = Math.round(H0 * scale);
      const x = ink.getContext("2d"); x.scale(scale, scale); x.lineCap = x.lineJoin = "round";
      S.strokes.forEach(k => {
        x.globalCompositeOperation = k.tool === "eraser" ? "destination-out" : "source-over";
        x.globalAlpha = k.tool === "marker" ? 0.4 : 1;
        x.strokeStyle = k.c; x.lineWidth = k.tool === "pen" ? k.w : k.w * 2.5;
        x.beginPath(); k.pts.forEach((p, i) => x[i ? "lineTo" : "moveTo"](p[0] * W0, p[1] * H0));
        if (k.pts.length === 1) x.lineTo(k.pts[0][0] * W0 + 0.1, k.pts[0][1] * H0);
        x.stroke();
      });
      ctx.drawImage(ink, 0, 0, W0, H0);
    }
    function round(ctx, x, y, w, h, rad){ ctx.beginPath(); ctx.moveTo(x + rad, y); ctx.arcTo(x + w, y, x + w, y + h, rad); ctx.arcTo(x + w, y + h, x, y + h, rad); ctx.arcTo(x, y + h, x, y, rad); ctx.arcTo(x, y, x + w, y, rad); ctx.closePath(); }
    // hides what is under it: big blocks, a frosted blur or a solid cover. Even the weakest is too coarse to read back
    function drawBlur(ctx, scale, t){
      const x = Math.max(0, t.x * W0 - t.w / 2), y = Math.max(0, t.y * H0 - t.h / 2), w = Math.min(W0 - x, t.x * W0 + t.w / 2 - x), h = Math.min(H0 - y, t.y * H0 + t.h / 2 - y);
      if (w < 1 || h < 1) return;
      ctx.save();
      if (t.shape === "oval") { ctx.beginPath(); ctx.ellipse(t.x * W0, t.y * H0, t.w / 2, t.h / 2, 0, 0, Math.PI * 2); ctx.clip(); }
      if (t.mode === "solid") { ctx.fillStyle = t.c; ctx.fillRect(x, y, w, h); ctx.restore(); return; }
      const block = 8 + t.str * 2.5, sm = document.createElement("canvas");
      sm.width = Math.max(1, Math.round(w / block)); sm.height = Math.max(1, Math.round(h / block));
      const q2 = sm.getContext("2d"); q2.imageSmoothingQuality = "high"; q2.drawImage(ctx.canvas, x * scale, y * scale, w * scale, h * scale, 0, 0, sm.width, sm.height);
      ctx.imageSmoothingEnabled = t.mode === "frost"; ctx.imageSmoothingQuality = "high";
      ctx.drawImage(sm, x, y, w, h); ctx.restore();
    }
    const wordSize = t => Math.round(Math.max(10, Math.min(Math.abs(t.h) * 0.4, H0 * 0.2)));
    function drawShape(ctx, scale, t){
      const w = t.w, h = t.h, pale = light(t.c), info = shapeOf(t.sh), look = t.look || "badge", path = () => shapePath(ctx, t.sh, w, h);
      ctx.lineJoin = "round";
      if (look === "line") { path(); ctx.strokeStyle = t.c; ctx.lineWidth = t.th; ctx.stroke(); }
      else {
        ctx.save();
        if (look === "badge") { const m = Math.min(w, h); ctx.shadowColor = "rgba(0,0,0,.45)"; ctx.shadowBlur = m * 0.1 * scale; ctx.shadowOffsetY = m * 0.035 * scale; }
        ctx.fillStyle = t.c; path(); ctx.fill(); ctx.restore();
      }
      if (look === "badge") {
        // a fine line that follows the edge, then a soft shine from the top
        const m = Math.min(w, h), gap = Math.max(3, m * 0.075), fine = Math.max(1, m * 0.022);
        ctx.save(); path(); ctx.clip();
        path(); ctx.strokeStyle = pale ? "rgba(17,19,24,.45)" : "rgba(255,255,255,.62)"; ctx.lineWidth = (gap + fine) * 2; ctx.stroke();
        path(); ctx.strokeStyle = t.c; ctx.lineWidth = gap * 2; ctx.stroke();
        const sh = ctx.createLinearGradient(0, -h / 2, 0, h / 2); sh.addColorStop(0, "rgba(255,255,255,.28)"); sh.addColorStop(0.55, "rgba(255,255,255,0)"); sh.addColorStop(1, "rgba(0,0,0,.18)");
        ctx.fillStyle = sh; path(); ctx.fill(); ctx.restore();
      }
      if (!t.s) return;
      // the words shrink to stay inside their shape
      let z = t.ts || wordSize(t);
      const wide = w * (info[5] || 0.8);
      ctx.font = fontOf({ b: true, size: z, font: t.font });
      const many = lines(t.s).length, fits = Math.min(1, wide / widest(ctx, t.s), many > 1 ? Math.abs(h) * 0.8 / (z * 1.2 * many) : 1);
      if (fits < 1) { z *= fits; ctx.font = fontOf({ b: true, size: z, font: t.font }); }
      ctx.fillStyle = t.tc || (look === "line" ? t.c : pale ? "#111318" : "#ffffff");
      ctx.textAlign = "center"; ctx.textBaseline = "middle"; writeAt(ctx, t.s, z, h * (info[6] || 0) + z * 0.04, "fillText");
    }
    function drawItem(ctx, scale, t){
      if (t.type === "blur") { drawBlur(ctx, scale, t); return; }
      const [w, h] = sizeOf(t);
      ctx.save(); ctx.translate(t.x * W0, t.y * H0); ctx.rotate((t.rot || 0) * Math.PI / 180);
      if (t.type === "text") {
        ctx.font = fontOf(t);
        if (t.box) { ctx.fillStyle = light(t.c) ? "rgba(0,0,0,.7)" : "rgba(255,255,255,.85)"; round(ctx, -w / 2, -h / 2, w, h, t.size * 0.25); ctx.fill(); }
        if (t.o && !t.box) { ctx.lineWidth = Math.max(2, t.size / 6); ctx.strokeStyle = light(t.c) ? "#000" : "#fff"; writeAt(ctx, t.s, t.size, 0, "strokeText"); }
        ctx.fillStyle = t.c; writeAt(ctx, t.s, t.size, 0, "fillText");
      } else if (t.type === "image") { const p = imgs.get(t.id); if (p) ctx.drawImage(p, -w / 2, -h / 2, w, h); }
      else if (t.type === "shape") drawShape(ctx, scale, t);
      else if (t.type === "sticker") {
        const p = stickerImg(t.k, t.c);
        if (p.complete && p.naturalWidth) { ctx.shadowColor = "rgba(0,0,0,.4)"; ctx.shadowBlur = t.w * 0.05 * scale; ctx.shadowOffsetY = t.w * 0.025 * scale; ctx.drawImage(p, -w / 2, -h / 2, w, h); }
        else p.addEventListener("load", () => draw(), { once: true });
      }
      else {
        ctx.strokeStyle = t.c; ctx.lineWidth = t.th; ctx.lineCap = "round";
        const hd = t.type === "arrow" ? Math.max(12, t.th * 3) : 0;
        ctx.beginPath(); ctx.moveTo(-t.w / 2, 0); ctx.lineTo(t.w / 2, 0);
        if (hd) { ctx.moveTo(t.w / 2 - hd, -hd * 0.7); ctx.lineTo(t.w / 2, 0); ctx.lineTo(t.w / 2 - hd, hd * 0.7); }
        ctx.stroke();
      }
      ctx.restore();
    }
    // the corner that resizes the picked item, and the knob off its edge that turns it
    const inFrame = p => ({ x: Math.min(W0 - 8, Math.max(8, p.x)), y: Math.min(H0 - 8, Math.max(8, p.y)) });
    const spot = (t, x, y) => { const a = (t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180; return { x: t.x * W0 + x * Math.cos(a) - y * Math.sin(a), y: t.y * H0 + x * Math.sin(a) + y * Math.cos(a) }; };
    const isLine = t => t.type === "line" || t.type === "arrow";
    const handleOf = t => { const [w, h] = sizeOf(t); return inFrame(spot(t, w / 2 + 4, isLine(t) ? 0 : h / 2 + 4)); };
    // a line turns by its end, and a blur stays level
    function knobOf(t){
      if (isLine(t) || t.type === "blur") return null;
      const h = sizeOf(t)[1], far = h / 2 + 26, up = spot(t, 0, -far), top = up.y >= 8 && up.y <= H0 - 8 && up.x >= 8 && up.x <= W0 - 8;
      return { from: spot(t, 0, (top ? -1 : 1) * (h / 2 + 4)), at: inFrame(top ? up : spot(t, 0, far)) };
    }
    function paint(ctx, scale, guides){
      clamp(); anchor();
      ctx.save(); ctx.setTransform(scale, 0, 0, scale, 0, 0);
      if (o.clear) ctx.clearRect(0, 0, W0, H0); else { ctx.fillStyle = "#000"; ctx.fillRect(0, 0, W0, H0); }
      drawPicture(ctx, scale);
      if (S.fade !== "none") {
        // colour with a see-through amount, as two more hex digits
        const solid = S.fadec + Math.round(S.fadeStr * 2.55).toString(16).padStart(2, "0"), clear = S.fadec + "00", len = S.fadeLen / 100;
        const band = (y0, y1) => { const gr = ctx.createLinearGradient(0, y0, 0, y1); gr.addColorStop(0, solid); gr.addColorStop(1, clear); ctx.fillStyle = gr; ctx.fillRect(0, 0, W0, H0); };
        if (S.fade === "all") { ctx.fillStyle = solid; ctx.fillRect(0, 0, W0, H0); }
        if (S.fade === "top" || S.fade === "both") band(0, H0 * len);
        if (S.fade === "bottom" || S.fade === "both") band(H0, H0 * (1 - len));
      }
      drawInk(ctx, scale);
      ctx.textAlign = "center"; ctx.textBaseline = "middle"; ctx.lineJoin = "round";
      S.items.forEach(t => drawItem(ctx, scale, t));
      const t = S.items[S.sel];
      if (guides && (snap.x || snap.y)) {
        ctx.save(); ctx.lineWidth = 1; ctx.strokeStyle = "#4cc9f0";
        ctx.beginPath(); if (snap.x) { ctx.moveTo(W0 / 2, 0); ctx.lineTo(W0 / 2, H0); } if (snap.y) { ctx.moveTo(0, H0 / 2); ctx.lineTo(W0, H0 / 2); } ctx.stroke(); ctx.restore();
      }
      if (guides && t) {
        const [w, h] = sizeOf(t), p = handleOf(t);
        ctx.save(); ctx.translate(t.x * W0, t.y * H0); if (t.type !== "blur") ctx.rotate((t.rot || 0) * Math.PI / 180);
        ctx.setLineDash([5, 4]); ctx.lineWidth = 1.5; ctx.strokeStyle = "#ffb224"; ctx.strokeRect(-w / 2 - 4, -h / 2 - 4, w + 8, h + 8); ctx.restore();
        const dot = (q2, rad) => { ctx.beginPath(); ctx.arc(q2.x, q2.y, rad, 0, Math.PI * 2); ctx.fillStyle = "#ffb224"; ctx.fill(); ctx.lineWidth = 1.5; ctx.strokeStyle = "#000"; ctx.stroke(); };
        dot(p, 6);
        const k = knobOf(t);
        if (k) {
          ctx.beginPath(); ctx.moveTo(k.from.x, k.from.y); ctx.lineTo(k.at.x, k.at.y); ctx.lineWidth = 1.5; ctx.strokeStyle = "#ffb224"; ctx.stroke();
          dot(k.at, 8);
          // a round arrow on the knob, so it reads as turn
          ctx.beginPath(); ctx.arc(k.at.x, k.at.y, 4, -0.2 * Math.PI, 1.35 * Math.PI); ctx.lineWidth = 1.4; ctx.strokeStyle = "#111318"; ctx.stroke();
          ctx.beginPath(); ctx.moveTo(k.at.x + 1.4, k.at.y - 2); ctx.lineTo(k.at.x + 5.4, k.at.y - 4.4); ctx.lineTo(k.at.x + 5.2, k.at.y + 0.2); ctx.closePath(); ctx.fillStyle = "#111318"; ctx.fill();
        }
      }
      ctx.restore();
    }
    const draw = () => paint(g, PW / W0, true);
    function render(){
      const W = o.outW, H = Math.round(W / o.ratio), c = document.createElement("canvas"); c.width = W; c.height = H;
      paint(c.getContext("2d"), W / W0, false);
      return c.toDataURL(o.mime || "image/jpeg", 0.85);
    }
    function syncText(){
      const it = S.items[S.sel], t = it && it.type === "text" ? it : null, box = q("#iedT");
      box.hidden = !t;
      // anything else that is picked gets its own buttons where Left and Right were
      q(".ied").classList.toggle("ied-has", !!it && !t);
      if (it) syncBar(q(".ied-picked"));
      // while a text is being edited the picture's own controls step aside, so the text box sits right under the picture
      const ed = q(".ied"), was = ed.classList.contains("ied-typing");
      ed.classList.toggle("ied-typing", !!t);
      if (was !== !!t) m.body.scrollTop = 0;
      if (!t) return;
      if (document.activeElement !== q("#iedTx")) q("#iedTx").value = t.s;
      q("#iedTs").value = t.size;
      q("#iedCols").querySelectorAll("button").forEach(b => b.classList.toggle("on", b.dataset.c === t.c));
      q('[data-i="tb"]').classList.toggle("on", !!t.b); q('[data-i="to"]').classList.toggle("on", !!t.o);
    }
    function syncBar(el){
      const i = S.sel, has = !!S.items[i];
      el.querySelectorAll("[data-o]").forEach(b => { const a = b.dataset.o; b.disabled = !has || (a === "up" && i === S.items.length - 1) || (a === "dn" && !i); });
    }
    // copy, reorder or remove the picked item
    function act(a){
      const t = S.items[S.sel]; if (!t) return;
      if (a === "cp") { S.items.push({ ...t, x: t.x > 0.85 ? t.x - 0.07 : t.x + 0.07, y: t.y > 0.85 ? t.y - 0.09 : t.y + 0.09 }); S.sel = S.items.length - 1; return; }
      S.items.splice(S.sel, 1);
      if (a === "up") S.sel = S.items.push(t) - 1; else if (a === "dn") { S.items.unshift(t); S.sel = 0; } else S.sel = -1;
    }
    const sel = () => S.items[S.sel], selText = () => sel() && sel().type === "text" ? sel() : null;
    const syncSl = () => { q("#iedZ").value = Math.round(S.zoom * 100); q("#iedB").value = S.bri; q("#iedK").value = S.con; q("#iedS").value = S.sat; };
    q("#iedZ").oninput = e => { zoomAt(e.target.value / 100, centre); draw(); };
    q("#iedB").oninput = e => { S.bri = +e.target.value; draw(); };
    q("#iedK").oninput = e => { S.con = +e.target.value; draw(); };
    q("#iedS").oninput = e => { S.sat = +e.target.value; draw(); };
    q("#iedTx").oninput = e => { const t = selText(); if (t) { t.s = e.target.value || " "; draw(); } };
    q("#iedTs").oninput = e => { const t = selText(); if (t) { t.size = +e.target.value; draw(); } };
    q("#iedCols").onclick = e => { const b = e.target.closest("button"), t = selText(); if (!b || !t) return; t.c = b.dataset.c; syncText(); draw(); };
    m.body.addEventListener("click", e => {
      const o2 = e.target.closest(".ied-picked [data-o], .ied-text [data-o]"); if (o2) { act(o2.dataset.o); syncText(); draw(); return; }
      const b = e.target.closest("[data-i]"); if (!b) return;
      const a = b.dataset.i, t = selText();
      if (a === "rl") S.rot = (S.rot + 3) % 4;
      else if (a === "rr") S.rot = (S.rot + 1) % 4;
      else if (a === "fl") S.flip = !S.flip;
      else if (a === "rs") { Object.assign(S, { rot: 0, flip: false, zoom: 1, ox: 0, oy: 0, bri: 100, con: 100, sat: 100, fit: "fill", filter: "none", fade: "none", fadeStr: 85, fadeLen: 65, fadec: "#000000", bg: -1 }); syncSl(); }
      else if (a === "addt") { addText(); q("#iedTx").value = "Text"; }
      else if (a === "adv") { openAdvanced(); return; }
      else if (a === "tb" && t) t.b = !t.b;
      else if (a === "to" && t) t.o = !t.o;
      else if (a === "tx") S.sel = -1;
      syncText(); draw();
    });
    // moving the picture or a text, pinching to zoom
    const ptr = new Map(); let drag = null;
    const pos = e => { const r = cv.getBoundingClientRect(); return { x: (e.clientX - r.left) / r.width * W0, y: (e.clientY - r.top) / r.height * H0 }; };
    const addItem = t => { S.items.push(Object.assign({ x: 0.5, y: 0.5, rot: 0 }, t)); S.sel = S.items.length - 1; };
    const addText = extra => { addItem(Object.assign({ type: "text", s: "Text", size: Math.round(H0 * 0.22), c: "#ffffff", b: true, o: true, font: "def" }, extra)); syncText(); };
    function hit(p){
      for (let i = S.items.length - 1; i >= 0; i--) {
        const t = S.items[i], [w, h] = sizeOf(t), a = -(t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180;
        const dx = p.x - t.x * W0, dy = p.y - t.y * H0, x = dx * Math.cos(a) - dy * Math.sin(a), y = dx * Math.sin(a) + dy * Math.cos(a);
        if (Math.abs(x) <= w / 2 + 8 && Math.abs(y) <= h / 2 + 6) return i;
      }
      return -1;
    }
    // drag the corner: p is the finger, from is the item as it was
    function resize(t, p, from){
      const dx = p.x - t.x * W0, dy = p.y - t.y * H0, d = Math.hypot(dx, dy), k = d / Math.max(1, from.d);
      if (t.type === "line" || t.type === "arrow") { t.w = Math.max(20, d * 2 - 8); t.rot = Math.round(Math.atan2(dy, dx) * 180 / Math.PI); }
      else if (t.type === "shape" || t.type === "blur") {
        const a = -(t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180;
        t.w = Math.max(16, Math.abs(dx * Math.cos(a) - dy * Math.sin(a)) * 2 - 8); t.h = Math.max(16, Math.abs(dx * Math.sin(a) + dy * Math.cos(a)) * 2 - 8);
      } else grow(t, k, from);
    }
    function grow(t, k, from){
      if (t.type === "text") t.size = Math.round(Math.min(H0 * 0.7, Math.max(8, from.size * k)));
      else { t.w = Math.max(16, from.w * k); t.h = t.type === "line" || t.type === "arrow" ? 0 : Math.max(16, from.h * k); }
    }
    let penOn = () => false, pen = { tool: "pen", c: "#ff5a5f", w: 5 };
    cv.addEventListener("pointerdown", e => {
      e.preventDefault(); try { cv.setPointerCapture(e.pointerId); } catch (x) {}
      const p = pos(e); ptr.set(e.pointerId, p);
      if (ptr.size === 1) {
        if (penOn()) { S.sel = -1; const k = { tool: pen.tool, c: pen.c, w: pen.w, pts: [[p.x / W0, p.y / H0]] }; S.strokes.push(k); drag = { type: "d", k }; draw(); return; }
        const t = sel(), c = t && handleOf(t);
        const k = t && knobOf(t), turned = q2 => Math.atan2(q2.y - t.y * H0, q2.x - t.x * W0) * 180 / Math.PI;
        if (k && Math.hypot(p.x - k.at.x, p.y - k.at.y) <= 16) drag = { type: "o", off: (t.rot || 0) - turned(p), turned };
        else if (t && Math.hypot(p.x - c.x, p.y - c.y) <= 16) drag = { type: "r", from: { d: Math.hypot(c.x - t.x * W0, c.y - t.y * H0), size: t.size, w: t.w, h: t.h } };
        // the layout only changes on lift (up), or the picture would move from under the finger
        else { const i = hit(p); if (i >= 0) { S.sel = i; drag = { type: "t", x: S.items[i].x, y: S.items[i].y, at: p }; } else drag = { type: "i", tap: p }; }
        draw();
      } else {
        if (drag && drag.type === "d") S.strokes.splice(S.strokes.indexOf(drag.k), 1);
        const t = sel(); drag = { type: "z", ...pinch(), from: t && { size: t.size, w: t.w, h: t.h }, d0: pinch().d };
      }
    });
    cv.addEventListener("pointermove", e => {
      if (!ptr.has(e.pointerId)) return;
      const p = pos(e), old = ptr.get(e.pointerId); ptr.set(e.pointerId, p);
      if (ptr.size > 1 && drag && drag.type === "z") {
        const n = pinch();
        // a pinch resizes the picked item, or else the picture
        if (sel() && drag.from) { if (drag.d0 > 0) grow(sel(), n.d / drag.d0, drag.from); }
        else if (drag.d > 0) zoomAt(S.zoom * n.d / drag.d, drag.mid, n.mid);
        drag.d = n.d; drag.mid = n.mid; syncSl(); draw(); return;
      }
      if (!drag) return;
      const t = sel();
      if (drag.type === "d") drag.k.pts.push([p.x / W0, p.y / H0]);
      else if (drag.type === "t") {
        // nothing moves until the finger clearly does, then the middle lines catch it
        if (t && (drag.moved || Math.hypot(p.x - drag.at.x, p.y - drag.at.y) > 3)) {
          drag.moved = true;
          drag.x = Math.min(1, Math.max(0, drag.x + (p.x - old.x) / W0)); drag.y = Math.min(1, Math.max(0, drag.y + (p.y - old.y) / H0));
          snap.x = Math.abs(drag.x - 0.5) * W0 < 6; snap.y = Math.abs(drag.y - 0.5) * H0 < 6;
          t.x = snap.x ? 0.5 : drag.x; t.y = snap.y ? 0.5 : drag.y;
        }
      }
      else if (drag.type === "r") { if (t) resize(t, p, drag.from); }
      else if (drag.type === "o") {
        if (t) {
          let a = ((drag.turned(p) + drag.off) % 360 + 540) % 360 - 180;
          // settles level or upright when close
          const near = Math.round(a / 90) * 90; if (Math.abs(a - near) < 5) a = near;
          t.rot = Math.round(a);
        }
      }
      else if (drag.type === "i") { if (drag.tap && Math.hypot(p.x - drag.tap.x, p.y - drag.tap.y) > 6) drag.tap = null; S.ox += p.x - old.x; S.oy += p.y - old.y; }
      draw();
    });
    const up = e => { ptr.delete(e.pointerId); if (!ptr.size) { if (drag && drag.tap && e.type === "pointerup") S.sel = -1; snap.x = snap.y = false; drag = null; syncText(); draw(); commit(); } else if (ptr.size === 1) drag = { type: "i" }; };
    cv.addEventListener("pointerup", up); cv.addEventListener("pointercancel", up);
    cv.addEventListener("wheel", e => { e.preventDefault(); zoomAt(S.zoom * Math.exp(-e.deltaY * 0.0015), pos(e)); syncSl(); draw(); }, { passive: false });
    // every finished change is one step for undo
    const state = () => JSON.stringify({ ...S, sel: 0 });
    const hist = [state()]; let at = 0, adv = null;
    function commit(){
      const now = state();
      if (now !== hist[at]) { hist.length = at + 1; hist.push(now); if (hist.length > 60) hist.shift(); at = hist.length - 1; }
      if (adv) adv.sync();
    }
    function step(d){
      if (!hist[at + d]) return;
      at += d; Object.assign(S, JSON.parse(hist[at]), { sel: -1 });
      syncSl(); syncText(); draw(); if (adv) adv.sync();
    }
    m.body.addEventListener("change", commit);
    m.body.addEventListener("click", commit);

    function openAdvanced(){
      const view = q(".ied-view"), done = () => { out = render(); adv.close(); m.close(true); };
      const b = (a, label, v) => '<button class="btn sm" type="button" data-a="' + a + '"' + (v !== undefined ? ' data-v="' + v + '"' : "") + ">" + label + "</button>";
      const row = (...x) => '<div class="iex-chips">' + x.join("") + "</div>";
      const sl = (k, label, min, max) => '<label class="ied-sl" data-row="' + k + '"><span>' + label + '</span><input type="range" data-k="' + k + '" min="' + min + '" max="' + max + '"></label>';
      const head = t => "<h4>" + t + "</h4>";
      const dot = (a, v, css, label) => '<button type="button" class="ied-c" data-a="' + a + '" data-v="' + v + '" style="background:' + css + '" aria-label="' + label + '"></button>';
      const colours = () => '<div class="iex-colours"><div class="iex-chips">' + COLS.map(c => dot("c", c, c, "Colour " + c)).join("") + '<button type="button" class="ied-c iex-any" data-a="any" aria-label="Any colour">+</button></div>' +
        '<div class="iex-mix" hidden>' + sl("hue", "Shade", 0, 359) + sl("lum", "Light", 10, 90) + "</div></div>";
      const grid = SHAPES.map((p, i) => '<button type="button" class="iex-bdg' + (i >= 12 ? " iex-extra" : "") + '" data-a="shape" data-v="' + p[0] + '" aria-label="' + p[1] + '"><canvas width="220" height="150"></canvas></button>').join("");
      const thumb = (k, i) => { const c = k.startsWith("cut/") ? CUTS[i % CUTS.length] : ""; return '<button type="button" data-a="sticker" data-v="' + k + '" data-c="' + c + '" aria-label="' + k.split("/")[1].replace(/-fill$/, "").replace(/-/g, " ") + '"><img alt="" loading="lazy" src="' + stickerUrl(k, c) + '"></button>'; };
      const packed = (p, from, to) => Object.keys(p.items).slice(from, to).map((n, i) => thumb(p.id + "/" + n, from + i)).join("");
      const more = what => '<button class="btn sm iex-more" type="button" data-a="more" data-v="' + what + '" aria-expanded="false">+ More ' + what + "</button>";
      const words = () => '<span class="iex-lab">Text colour</span>' + row(b("tc", "Auto", "") + ["#ffffff", "#111318", "#ffb224", "#ff5a5f", "#4cc9f0", "#7bd88f"].map(c => dot("tc", c, c, "Text colour " + c)).join(""));
      // a pencil and a heading beside the box, so it reads as the place to type
      const say = (label, hint, cls) => '<label class="iex-say' + cls + '"><i>' + IC.edit + "</i><span><b>" + label + '</b><textarea class="field iex-ta" data-k="s" rows="2" autocomplete="off" placeholder="' + hint + '"></textarea></span></label>';
      const tabs = {
        Picture: row(b("p-rl", "↺ Left"), b("p-rr", "↻ Right"), b("p-fl", "⇋ Flip"), b("p-rs", "Reset")) +
          head("Shape to frame") + row(b("fit", "Fill", "fill"), b("fit", "Fit with blur", "blur"), b("fit", "Fit with colour", "colour")) +
          '<div class="iex-chips" data-row="fitc">' + ["#111318", "#ffffff", "#ffb224", "#4a3fbf", "#0a5c38"].map(c => dot("fitc", c, c, "Side colour " + c)).join("") + "</div>" +
          sl("zoom", "Zoom", 100, 600) + sl("bri", "Brightness", 40, 180) + sl("con", "Contrast", 40, 180) + sl("sat", "Colour", 0, 200) +
          head("Filters") + row(b("filter", "None", "none"), b("filter", "Mono", "mono"), b("filter", "Warm", "warm"), b("filter", "Cool", "cool"), b("filter", "Soft", "soft")) +
          head("Shade for text") + row(b("fade", "None", "none"), b("fade", "Top", "top"), b("fade", "Bottom", "bottom"), b("fade", "Both", "both"), b("fade", "All over", "all")) +
          '<div class="iex-sel iex-fadeopts">' + sl("fadeStr", "Strength", 10, 100) + sl("fadeLen", "Reach", 20, 100) +
          row(["#000000", "#ffffff", "#0b1f4d", "#3b0a45", "#063a24"].map(c => dot("fadec", c, c, "Shade colour " + c)).join("")) + "</div>" +
          head("Plain or gradient background") + row(b("bg", "Picture", -1), BGS.map((c, i) => dot("bg", i, c.length > 1 ? "linear-gradient(135deg," + c.join(",") + ")" : c[0], "Background " + (i + 1))).join("")) +
          head("Hide something") + row(b("blur", "+ Blur an area")) +
          '<div class="iex-sel" data-for="blur">' + row(b("mode", "Blocks", "blocks"), b("mode", "Frosted", "frost"), b("mode", "Solid cover", "solid")) +
          row(b("shape2", "Box", "box"), b("shape2", "Oval", "oval")) + sl("str", "Strength", 1, 10) +
          '<div class="iex-chips" data-row="bc">' + COLS.map(c => dot("bc", c, c, "Cover colour " + c)).join("") + "</div>" +  "</div>",
        Text: row(b("text", "+ Add text")) + '<div class="iex-sel" data-for="text">' + say("Your text", "Tap to type", "") +
          sl("size", "Size", 8, Math.round(H0 * 0.7)) + sl("rot", "Rotate", -180, 180) + colours() +
          head("Font") + row(b("font", "Default", "def"), b("font", "Serif", "serif"), b("font", "Mono", "mono"), b("font", "Narrow", "cond"), b("font", "Casual", "casual")) +
          head("Style") + row(b("b", "Bold"), b("o", "Outline"), b("box", "Background")) + "</div>",
        Shapes: '<div class="iex-sel" data-for="shape">' + say("Add text", "Tap to type", " iex-inner") +
          '<div class="iex-sel iex-wordopts">' + sl("ts", "Text size", 8, Math.round(H0 * 0.5)) + words() + "</div>" +
          '<div class="iex-sel iex-solid"><span class="iex-lab">Look</span>' + row(b("look", "Badge", "badge"), b("look", "Flat", "flat"), b("look", "Outline", "line")) + sl("iw", "Width", 16, Math.round(W0)) + sl("ih", "Height", 16, Math.round(H0)) + "</div>" +
          sl("th", "Thickness", 1, 24) + sl("rot", "Rotate", -180, 180) + '<span class="iex-lab">Colour</span>' + colours() + "</div>" +
          '<div class="iex-sel" data-for="image">' + sl("rot", "Rotate", -180, 180) + "</div>" +
          head("Shapes") + '<div class="iex-badges">' + grid + "</div>" + more("shapes") +
          head("Another picture") + row(b("pic", "+ Logo or icon")) + '<input type="file" class="iex-file" accept="image/*" hidden>',
        Draw: row(b("tool", "Pen", "pen"), b("tool", "Highlighter", "marker"), b("tool", "Eraser", "eraser")) + sl("w", "Thickness", 1, 24) + colours() + row(b("wipe", "Clear drawing")),
        Stickers: '<input class="field iex-find" type="search" autocomplete="off" placeholder="Search stickers"><div class="iex-stk iex-found" hidden></div><div class="muted iex-none" hidden>No stickers found</div><div class="iex-sel iex-picked" data-for="sticker">' + sl("sz", "Size", 16, Math.round(W0)) + sl("rot", "Rotate", -180, 180) + '<div class="iex-stc">' + colours() + '</div></div>' + PACKS.map(p => head(p.name) + '<div class="iex-stk" data-pack="' + p.id + '">' + packed(p, 0, 8) + '</div><button class="btn sm iex-more" type="button" data-a="pack" data-v="' + p.id + '" aria-expanded="false">+ All ' + Object.keys(p.items).length + "</button>").join("")
      };
      const names = Object.keys(tabs);
      const body = '<div class="iex-main"><div class="iex-stage"></div><div class="iex-side">' +
        names.map((n, i) => '<div class="iex-panel" data-tab="' + n + '">' + tabs[n] + "</div>").join("") +
        '<div class="iex-tabs">' + names.map(n => '<button type="button" data-go="' + n + '">' + n + "</button>").join("") + "</div></div></div>";
      let tab = "Picture", seen = null;
      const hide = { mode: "blocks", shape: "box", str: 4, c: "#000000" };
      const w = modal({ title: "Advanced", body, sticky: true, over: true, onClose: () => { removeEventListener("resize", lay); penOn = () => false; adv = null; view.prepend(cv); syncSl(); syncText(); draw(); } });
      w.el.classList.add("iex-wrap");
      // the tallest seen at this width, so a keyboard opening doesn't count as turning the screen
      const tall = {};
      function lay(){ const wd = innerWidth; tall[wd] = Math.max(tall[wd] || 0, innerHeight); w.el.classList.toggle("iex-wide", wd >= 800 && wd > tall[wd]); }
      lay(); addEventListener("resize", lay);
      const hd = w.el.querySelector(".sh-head"), tb = (cls, label, title, fn) => { const x = document.createElement("button"); x.type = "button"; x.className = "btn sm " + cls; x.textContent = label; x.title = title; x.onclick = fn; return x; };
      const bUndo = tb("iex-undo", "", "Undo", () => step(-1)), bRedo = tb("iex-redo", "", "Redo", () => step(1));
      // the curved arrows drawn, as the text ones come out very thin on Android
      const turn = flip => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><g' + (flip ? ' transform="matrix(-1 0 0 1 24 0)"' : "") + '><path d="M20 17a8 8 0 0 0-16 0"/><path d="M2.5 11.5L4 17.5l6-1.5"/></g></svg>';
      bUndo.innerHTML = turn(); bRedo.innerHTML = turn(true);
      bUndo.setAttribute("aria-label", "Undo"); bRedo.setAttribute("aria-label", "Redo");
      hd.prepend(tb("iex-basic", "‹ Basic", "Back to the basic editor", () => w.close()));
      hd.append(bUndo, bRedo, tb("iex-done pri", "Done", "Save the picture", done));
      const $ = x => w.body.querySelector(x), $$ = x => [...w.body.querySelectorAll(x)];
      $(".iex-stage").appendChild(cv);
      $(".iex-stage").insertAdjacentHTML("beforeend", bar("iex-bar"));
      $(".iex-bar").onclick = e => { const x = e.target.closest("[data-o]"); if (!x) return; act(x.dataset.o); seen = sel() || null; sync(); draw(); commit(); };
      penOn = () => tab === "Draw";
      const kind = t => !t ? "" : t.type === "text" ? "text" : t.type === "sticker" ? "sticker" : t.type === "image" || t.type === "blur" ? t.type : "shape";
      const tabFor = { text: "Text", sticker: "Stickers", shape: "Shapes", image: "Shapes", blur: "Picture" };
      function sync(){
        const t = sel();
        // picking something on the picture opens the tab that edits it
        const fresh = t && t !== seen;
        if (fresh && tab !== "Draw") tab = tabFor[kind(t)];
        seen = t || null;
        $$(".iex-panel").forEach(p => p.classList.toggle("on", p.dataset.tab === tab));
        $$("[data-go]").forEach(x => x.classList.toggle("on", x.dataset.go === tab));
        $$(".iex-sel[data-for]").forEach(x => x.hidden = x.dataset.for !== kind(t));
        $(".iex-fadeopts").hidden = S.fade === "none";
        const boxed = !!t && t.type === "shape";
        $(".iex-stc").hidden = !t || t.type !== "sticker" || !t.k.startsWith("cut/");
        $(".iex-solid").hidden = !boxed; $('[data-row="th"]').hidden = boxed && t.look !== "line";
        $(".iex-inner").hidden = !boxed; $(".iex-wordopts").hidden = !boxed || !t.s;
        $('[data-row="fadeLen"]').hidden = S.fade === "all";
        $('[data-row="fitc"]').hidden = S.fit !== "colour";
        const bl = kind(t) === "blur" ? t : null;
        $('[data-row="bc"]').hidden = !bl || bl.mode !== "solid";
        $('[data-row="str"]').hidden = !!bl && bl.mode === "solid";
        const now = { fit: S.fit, fitc: S.fitc, filter: S.filter, look: boxed ? t.look || "badge" : null, tc: t ? t.tc || "" : null, fade: S.fade, fadec: S.fadec, bg: S.bg, mode: bl && bl.mode, shape2: bl && bl.shape, bc: bl && bl.c, tool: pen.tool, font: t && t.font };
        $$("[data-a]").forEach(x => { const a = x.dataset.a; if (a in now) x.classList.toggle("on", String(now[a]) === x.dataset.v); else if (a === "b" || a === "o" || a === "box") x.classList.toggle("on", !!(t && t[a])); else if (a === "c") x.classList.toggle("on", x.dataset.v === (tab === "Draw" ? pen.c : t && t.c)); });
        const val = { fadeStr: S.fadeStr, fadeLen: S.fadeLen, zoom: Math.round(S.zoom * 100), bri: S.bri, con: S.con, sat: S.sat, w: pen.w, size: t && t.size, th: t && t.th, rot: t && t.rot, sz: t && t.type === "sticker" ? Math.round(t.w) : null, s: t ? t.s || "" : "", ts: boxed ? t.ts || wordSize(t) : null, iw: boxed ? Math.round(t.w) : null, ih: boxed ? Math.round(t.h) : null, str: bl && bl.str };
        $$("[data-k]").forEach(x => { const v = val[x.dataset.k]; if (v !== undefined && v !== null && document.activeElement !== x) x.value = v; });
        syncBar($(".iex-bar"));
        bUndo.disabled = !at; bRedo.disabled = at >= hist.length - 1;
        // the blur choices are at the foot of their tab
        if (fresh && bl) $('.iex-sel[data-for="blur"]').scrollIntoView({ block: "nearest" });
        else if (fresh && (tabFor[kind(t)] === "Shapes" || kind(t) === "sticker")) $('.iex-panel[data-tab="' + tabFor[kind(t)] + '"]').scrollTop = 0;
      }
      const colour = c => { if (tab === "Draw") { pen.c = c; if (pen.tool === "eraser") pen.tool = "pen"; } else if (sel()) sel().c = c; };
      const hsl = (h, l) => { const a = 0.9 * Math.min(l, 1 - l), f = n => { const k = (n + h / 30) % 12; return Math.round(255 * (l - a * Math.max(-1, Math.min(k - 3, 9 - k, 1)))).toString(16).padStart(2, "0"); }; return "#" + f(0) + f(8) + f(4); };
      // while searching, the matches take the place of the packs
      function find(text){
        const words = text.toLowerCase().split(/\s+/).filter(Boolean), found = [];
        if (words.length) PACKS.forEach(p => Object.keys(p.items).forEach((n, i) => { const name = n.replace(/-fill$/, "").replace(/-/g, " "); if (words.every(w2 => name.split(" ").some(n2 => n2.startsWith(w2)))) found.push(thumb(p.id + "/" + n, i)); }));
        const box = $(".iex-found"), panel = $('[data-tab="Stickers"]');
        box.innerHTML = found.slice(0, 80).join(""); box.hidden = !found.length; $(".iex-none").hidden = !words.length || !!found.length;
        panel.classList.toggle("iex-finding", !!words.length);
      }
      w.body.addEventListener("input", e => {
        if (e.target.classList.contains("iex-find")) { find(e.target.value); return; }
        const k = e.target.dataset.k, v = e.target.value, t = sel();
        if (k === "zoom") zoomAt(v / 100, centre);
        else if (k === "bri" || k === "con" || k === "sat" || k === "fadeStr" || k === "fadeLen") S[k] = +v;
        else if (k === "w") pen.w = +v;
        else if (k === "s") { if (t) t.s = t.type === "text" ? v || " " : v; }
        else if (k === "hue" || k === "lum") { const box = e.target.closest(".iex-mix"); colour(hsl(+box.querySelector('[data-k="hue"]').value, box.querySelector('[data-k="lum"]').value / 100)); }
        else if (t && k === "sz") t.w = t.h = +v;
        else if (t) { t[k === "iw" ? "w" : k === "ih" ? "h" : k] = +v; if (k === "str") hide.str = +v; }
        draw();
        // the word choices show as soon as there are words, so nothing moves under the next tap
        if (k === "s") sync();
      });
      w.body.addEventListener("change", e => { if (e.target.classList.contains("iex-file")) addPicture(e.target); else commit(); });
      async function addPicture(input){
        const f = input.files && input.files[0]; input.value = ""; if (!f) return;
        try {
          const src = await new Promise((ok, no) => { const fr = new FileReader(); fr.onload = () => ok(String(fr.result)); fr.onerror = no; fr.readAsDataURL(f); });
          const p = await loadImg(src), k = Math.min(1, 600 / Math.max(p.naturalWidth, p.naturalHeight)), c = document.createElement("canvas");
          c.width = Math.max(1, Math.round(p.naturalWidth * k)); c.height = Math.max(1, Math.round(p.naturalHeight * k)); c.getContext("2d").drawImage(p, 0, 0, c.width, c.height);
          const id = "p" + Date.now(), small = await loadImg(c.toDataURL("image/png")), fit = Math.min(W0 * 0.35 / c.width, H0 * 0.5 / c.height);
          imgs.set(id, small); addItem({ type: "image", id, w: c.width * fit, h: c.height * fit }); draw(); commit();
        } catch (e) { toast("That picture can’t be opened"); }
      }
      w.body.addEventListener("click", e => {
        const go = e.target.closest("[data-go]");
        if (go) { tab = go.dataset.go; const k = kind(sel()); if (tab === "Draw" || (k && tabFor[k] !== tab)) S.sel = -1; seen = sel() || null; sync(); draw(); return; }
        const x = e.target.closest("[data-a]"); if (!x) return;
        const a = x.dataset.a, v = x.dataset.v, t = sel();
        if (a.startsWith("p-")) { const c = a.slice(2); if (c === "rl") S.rot = (S.rot + 3) % 4; else if (c === "rr") S.rot = (S.rot + 1) % 4; else if (c === "fl") S.flip = !S.flip; else Object.assign(S, { rot: 0, flip: false, zoom: 1, ox: 0, oy: 0, bri: 100, con: 100, sat: 100, fit: "fill", filter: "none", fade: "none", fadeStr: 85, fadeLen: 65, fadec: "#000000", bg: -1 }); }
        else if (a === "fit") { S.fit = v; S.ox = S.oy = 0; S.zoom = 1; S.bg = -1; }
        else if (a === "fitc" || a === "filter" || a === "fade" || a === "fadec") S[a] = v;
        else if (a === "bg") S.bg = +v;
        else if (a === "blur") addItem(Object.assign({ type: "blur", w: W0 * 0.3, h: H0 * 0.2 }, hide));
        // the last choice is used for the next one too
        else if (a === "mode" || a === "shape2" || a === "bc") { const key = a === "mode" ? "mode" : a === "bc" ? "c" : "shape"; if (t) t[key] = hide[key] = v; }
        else if (a === "text") addText();
        else if (a === "shape") {
          const [sh, , w, h, c] = shapeOf(v), n = S.items.filter(i => i.type === "shape" || i.type === "line" || i.type === "arrow").length;
          const at2 = { x: 0.5 + ((n % 3) - 1) * 0.24 * (n ? 1 : 0), y: 0.5 + (Math.floor(n / 3) % 3) * 0.14 };
          addItem(Object.assign(at2, h ? { type: "shape", sh, w: H0 * w, h: H0 * h, c, th: 6, look: "badge", s: "" } : { type: sh, w: W0 * 0.3, h: 0, th: 6, c, rot: sh === "arrow" ? -25 : 0 }));
        }
        else if (a === "look") { if (t) t.look = v; }
        else if (a === "tc") { if (t) t.tc = v; }
        else if (a === "more") {
          const open = x.getAttribute("aria-expanded") !== "true";
          x.setAttribute("aria-expanded", open); x.textContent = (open ? "− Fewer " : "+ More ") + v; x.closest(".iex-panel").classList.toggle("iex-all", open); return;
        }
        else if (a === "sticker") {
          const n = S.items.filter(i => i.type === "sticker").length, add = () => { addItem({ type: "sticker", k: v, c: x.dataset.c, w: H0 * 0.34, h: H0 * 0.34, x: 0.5 + ((n % 3) - (n ? 1 : 0)) * 0.22, y: 0.5 }); draw(); commit(); };
          const p = stickerImg(v, x.dataset.c), panel = x.closest(".iex-panel");
          // near the top the new sticker's sliders are shown, further down the list stays under the finger
          const put = () => { const far = panel.scrollTop > 200, y = x.getBoundingClientRect().top; add(); if (far) panel.scrollTop += x.getBoundingClientRect().top - y; };
          if (p.complete && p.naturalWidth) put(); else p.addEventListener("load", put, { once: true });
          return;
        }
        else if (a === "pack") {
          const open = x.getAttribute("aria-expanded") !== "true", p = PACKS.find(q2 => q2.id === v), all = Object.keys(p.items).length, box = w.body.querySelector('[data-pack="' + v + '"]');
          if (open) box.insertAdjacentHTML("beforeend", packed(p, 8, all)); else [...box.children].slice(8).forEach(n => n.remove());
          x.setAttribute("aria-expanded", open); x.textContent = open ? "− Show fewer" : "+ All " + all; return;
        }
        else if (a === "pic") { $(".iex-file").click(); return; }
        else if (a === "tool") pen.tool = v;
        else if (a === "wipe") S.strokes = [];
        else if (a === "any") { const box = x.closest(".iex-colours").querySelector(".iex-mix"); box.hidden = !box.hidden; if (!box.hidden) { box.querySelector('[data-k="hue"]').value = 200; box.querySelector('[data-k="lum"]').value = 55; } return; }
        else if (a === "c") colour(v);
        else if (a === "font") { if (t) t.font = v; }
        else if ((a === "b" || a === "o" || a === "box") && t) { t[a] = !t[a]; }
        draw(); commit();
      });
      // each shape button shows the shape itself
      [...w.body.querySelectorAll(".iex-bdg")].forEach(btn => {
        const [sh, , bw, bh, c] = shapeOf(btn.dataset.v), x = btn.firstChild.getContext("2d"), k = Math.min(196 / (bw * 100), 122 / ((bh || 0.3) * 100));
        const t = bh ? { type: "shape", sh, w: bw * 100 * k, h: bh * 100 * k, c, look: "badge", th: 6 } : { type: sh, w: 170, h: 0, c, th: 12, rot: sh === "arrow" ? -25 : 0 };
        x.translate(110, 75); drawItem(x, 1, Object.assign({ x: 0, y: 0 }, t));
      });
      adv = { sync, close: () => w.close() };
      sync(); draw();
    }
    draw();
    const asOpened = state();
    m.dirty = () => state() !== asOpened;
  });
}
