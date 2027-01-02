// ---- picture editor: move, zoom, rotate, flip, colour and text on a picture ----
function loadImg(src){
  return new Promise((ok, no) => { const im = new Image(); im.onload = () => ok(im); im.onerror = no; im.src = src; });
}
// o: { src, ratio (width / height), outW, mime, title, clear (keep see-through parts), blank (made from nothing) }. Resolves with a data URL, or null when cancelled.
// name, label, width and height (as parts of the picture's height), starting colour, room for words, words nudged down
const SHAPES = [
  ["box", "Box", .6, .36, "#1f6feb", .86], ["round", "Rounded box", .6, .34, "#7c4dff", .84], ["pill", "Pill", .65, .24, "#ffb224", .78], ["circle", "Circle", .42, .42, "#e5383b", .74],
  ["seal", "Seal", .46, .46, "#1fa35b", .66], ["star", "Star", .48, .46, "#ffb224", .5, .05], ["ribbon", "Ribbon", .72, .24, "#e5383b", .7], ["tag", "Price tag", .66, .26, "#0e9aa7", .66],
  ["bubble", "Speech box", .6, .42, "#ffffff", .84, -.1], ["heart", "Heart", .46, .42, "#e0447c", .6, -.08], ["shield", "Shield", .4, .46, "#27348b", .72, -.06], ["arrowr", "Block arrow", .62, .32, "#1fa35b", .6],
  ["burst", "Burst", .5, .5, "#e5383b", .56], ["talk", "Speech oval", .6, .42, "#ffffff", .7, -.09], ["cloud", "Cloud", .62, .4, "#ffffff", .62, .06], ["triangle", "Triangle", .48, .42, "#ffb224", .46, .16],
  ["diamond", "Diamond", .48, .46, "#4cc9f0", .52], ["pentagon", "Pentagon", .44, .43, "#7c4dff", .66, .05], ["hexagon", "Hexagon", .52, .44, "#1f6feb", .72], ["octagon", "Octagon", .44, .44, "#e5383b", .8],
  ["banner", "Flag", .68, .26, "#27348b", .76], ["slant", "Slant", .66, .26, "#111318", .7], ["trapezoid", "Trapezium", .62, .3, "#475569", .66], ["chevron", "Chevron", .6, .28, "#ffb224", .56],
  ["arrow2", "Double arrow", .68, .28, "#7c4dff", .56], ["bolt", "Lightning", .3, .52, "#ffd60a", .4], ["cross", "Plus", .42, .42, "#1fa35b", .86], ["line", "Line", .6, 0, "#ff5a5f"], ["arrow", "Arrow", .6, 0, "#ff5a5f"]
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

// the brushes: id, label, and the colour its button is drawn in
const BRUSHES = [["pen", "Pen", "#f2f4f8"], ["marker", "Highlighter", "#ffd60a"], ["neon", "Neon", "#2ee6c8"], ["calli", "Calligraphy", "#c9a7ff"],
  ["dash", "Dashed", "#4cc9f0"], ["dots", "Dotted", "#7bd88f"], ["spray", "Spray", "#ff5a8a"], ["eraser", "Eraser", "#ffb224"]];
// one stroke, w by h being the picture it lies on. Draws at full strength, the caller fades it
function strokeInk(x, k, w, h, scale){
  const P = k.pts.map(p => [p[0] * w, p[1] * h]), a = P[0], b = P[P.length - 1];
  const lw = k.tool === "marker" || k.tool === "eraser" ? k.w * 2.5 : k.w;
  let paths = [P.length > 1 ? P : [a, [a[0] + 0.1, a[1]]]];
  if (P.length > 1 && (k.how === "line" || k.how === "arrow")) {
    paths = [[a, b]];
    if (k.how === "arrow") {
      const t = Math.atan2(b[1] - a[1], b[0] - a[0]), n = Math.max(12, lw * 3), side = d => [b[0] - n * Math.cos(t + d), b[1] - n * Math.sin(t + d)];
      paths.push([side(0.6), b, side(-0.6)]);
    }
  } else if (P.length > 1 && k.how === "box") paths = [[a, [b[0], a[1]], b, [a[0], b[1]], a, [b[0], a[1]]]];
  else if (P.length > 1 && k.how === "oval") paths = [Array.from({ length: 74 }, (_, i) => { const t = i / 72 * Math.PI * 2; return [(a[0] + b[0]) / 2 + Math.abs(b[0] - a[0]) / 2 * Math.cos(t), (a[1] + b[1]) / 2 + Math.abs(b[1] - a[1]) / 2 * Math.sin(t)]; })];
  const curved = (!k.how || k.how === "free") && P.length > 2;
  const trace = pts => {
    x.beginPath(); x.moveTo(pts[0][0], pts[0][1]);
    // a finger gives points, so the line bends from middle to middle or a quick scribble has corners
    if (curved) { for (let i = 1; i < pts.length - 1; i++) x.quadraticCurveTo(pts[i][0], pts[i][1], (pts[i][0] + pts[i + 1][0]) / 2, (pts[i][1] + pts[i + 1][1]) / 2); x.lineTo(pts[pts.length - 1][0], pts[pts.length - 1][1]); }
    else pts.slice(1).forEach(p => x.lineTo(p[0], p[1]));
    x.stroke();
  };
  x.save();
  x.lineCap = x.lineJoin = "round"; x.strokeStyle = x.fillStyle = k.c; x.lineWidth = lw;
  if (k.tool === "spray") {
    // the same scatter every time it is redrawn
    let n = 0;
    const rnd = () => { const v = Math.sin(++n * 12.9898) * 43758.5453; return v - Math.floor(v); };
    const puff = (px, py) => { for (let i = 0; i < 9; i++) { const d = rnd() * lw * 1.8, t = rnd() * Math.PI * 2, r = Math.max(0.7, lw * 0.11), ax = px + d * Math.cos(t), ay = py + d * Math.sin(t); x.moveTo(ax + r, ay); x.arc(ax, ay, r, 0, Math.PI * 2); } };
    x.beginPath();
    paths.forEach(pts => pts.slice(1).forEach((q, i) => { const p = pts[i], steps = Math.max(1, Math.round(Math.hypot(q[0] - p[0], q[1] - p[1]) / Math.max(3, lw * 0.5))); for (let j = 0; j < steps; j++) puff(p[0] + (q[0] - p[0]) * j / steps, p[1] + (q[1] - p[1]) * j / steps); }));
    x.fill();
  } else if (k.tool === "calli") {
    // a flat nib held at a slant
    x.lineWidth = Math.max(1, lw * 0.35);
    for (let i = -5; i <= 5; i++) { x.save(); x.translate(i * lw * 0.15, -i * lw * 0.15); paths.forEach(trace); x.restore(); }
  } else if (k.tool === "neon") {
    x.shadowColor = k.c; x.shadowBlur = lw * 2.5 * scale; paths.forEach(trace); paths.forEach(trace);
    x.shadowBlur = 0; x.strokeStyle = "rgba(255,255,255,.85)"; x.lineWidth = Math.max(1, lw * 0.4); paths.forEach(trace);
  } else paths.forEach((pts, i) => {
    if (!i && k.tool === "dash") x.setLineDash([lw * 2.2, lw * 2]);
    else if (!i && k.tool === "dots") x.setLineDash([0.01, lw * 2]);
    else x.setLineDash([]);
    trace(pts);
  });
  x.restore();
}

// The sticker packs are the largest part of the page and only the picture editor shows them, so they are fetched when it opens.
let packsWait = null;
function needPacks(){
  if (typeof PACKS !== "undefined") return null;
  return packsWait || (packsWait = new Promise(done => {
    const s = document.createElement("script"); s.src = "js/06-stickers.js";
    s.onload = done; s.onerror = () => { window.PACKS = []; done(); };
    document.head.appendChild(s);
  }));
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

// the icons beside the advanced editor's tabs
const IEX_ICONS = Object.fromEntries(Object.entries({
  Picture: '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M3 16l5-5 5 5 3-3 5 5"/>',
  Text: '<path d="M5 6h14M12 6v13"/>',
  Shapes: '<circle cx="8" cy="8" r="4.5"/><rect x="11" y="11" width="9" height="9" rx="2"/>',
  Draw: '<path d="M4 20l1-4L16 5l3 3L8 19z"/>',
  Stickers: '<path d="M12 3l2.6 5.6 6 .7-4.5 4.1 1.2 6-5.3-3-5.3 3 1.2-6L3.4 9.3l6-.7z"/>',
  Adjust: '<path d="M4 7h10M18 7h2M4 17h2M10 17h10"/><circle cx="16" cy="7" r="2"/><circle cx="8" cy="17" r="2"/>'
}).map(([k, d]) => [k, '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + d + "</svg>"]));
// undo and redo, drawn, as the text arrows come out very thin on Android
const pceTurn = flip => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><g' + (flip ? ' transform="matrix(-1 0 0 1 24 0)"' : "") + '><path d="M20 17a8 8 0 0 0-16 0"/><path d="M2.5 11.5L4 17.5l6-1.5"/></g></svg>';
// faint grain laid over the gradient behind the picture, so it doesn't break into bands
let iexNoise = "";
function iexGrain(){
  if (iexNoise) return iexNoise;
  const c = document.createElement("canvas"); c.width = c.height = 128;
  const x = c.getContext("2d"), px = x.createImageData(128, 128);
  for (let i = 0; i < px.data.length; i += 4) { px.data[i] = px.data[i + 1] = px.data[i + 2] = 255; px.data[i + 3] = Math.floor(Math.random() * 6); }
  x.putImageData(px, 0, 0);
  return (iexNoise = 'url("' + c.toDataURL("image/png") + '")');
}
// ---- custom colour: a wheel, a light slider and RGB / hex boxes (cw-) ----
// o: { colours: [one] or [start, end], dir, onLive(colours, dir) }. Resolves true when kept
function pickColour(o){
  return new Promise(res => {
    const two = o.colours.length > 1, cols = o.colours.slice();
    let dir = o.dir || 0, i = 0, hsv = [0, 0, 0];
    const rgb = c => [1, 3, 5].map(n => parseInt(c.slice(n, n + 2), 16));
    const hex = a => "#" + a.map(v => Math.round(Math.min(255, Math.max(0, v))).toString(16).padStart(2, "0")).join("");
    const toHsv = c => {
      const [r, g, b] = rgb(c).map(v => v / 255), v = Math.max(r, g, b), d = v - Math.min(r, g, b);
      const h = !d ? 0 : v === r ? ((g - b) / d + 6) % 6 : v === g ? (b - r) / d + 2 : (r - g) / d + 4;
      return [h * 60, v ? d / v : 0, v];
    };
    const fromHsv = (h, s, v) => hex([5, 3, 1].map(n => { const k = (n + h / 60) % 6; return 255 * (v - v * s * Math.max(0, Math.min(k, 4 - k, 1))); }));
    const stops = two ? '<div class="cw-bar"></div><div class="cw-stops"><button type="button" data-stop="0"><i></i>Start</button><button type="button" data-stop="1"><i></i>End</button></div>' +
      '<div class="cw-dirs">' + [["↘", "Corner to corner"], ["→", "Left to right"], ["↓", "Top to bottom"], ["↗", "Bottom corner up"]].map((d, n) => '<button type="button" data-dir="' + n + '" aria-label="' + d[1] + '">' + d[0] + "</button>").join("") + "</div>" : "";
    const box = (k, label) => '<label><input type="number" inputmode="numeric" min="0" max="255" data-rgb="' + k + '"><span>' + label + "</span></label>";
    const body = '<div class="cw' + (two ? " cw-two" : "") + '">' + stops + '<div class="cw-wheel"><canvas width="480" height="480"></canvas><i class="cw-dot"></i></div>' +
      '<input type="range" class="cw-v" min="0" max="100" aria-label="Light">' +
      '<div class="cw-nums"><label class="cw-hex"><input type="text" maxlength="7" autocomplete="off" spellcheck="false" data-hex><span>Hex</span></label>' + box(0, "R") + box(1, "G") + box(2, "B") + "</div></div>";
    let kept = false;
    const palette = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3a9 9 0 1 0 0 18c1.5 0 2-1 1.5-2.200c-.6-1.4.2-2.8 1.8-2.8H18a3 3 0 0 0 3-3c0-5.500-4-10-9-10z"/><circle cx="7.500" cy="11" r="1"/><circle cx="11" cy="7.500" r="1"/><circle cx="15.500" cy="8.500" r="1"/></svg>';
    const m = modal({ title: two ? "Custom gradient" : "Custom colour", icon: palette, body, sticky: true, onClose: () => res(kept),
      actions: [{ label: "Cancel", value: false }, { label: two ? "Use gradient" : "Use colour", cls: "pri", value: true, fn: () => { kept = true; } }] });
    m.el.classList.add("cw-pop");
    const q = s => m.body.querySelector(s), cv = q("canvas"), g = cv.getContext("2d"), dot = q(".cw-dot"), val = q(".cw-v");
    // hue round the wheel, strength out from the middle
    const R = 240, img = g.createImageData(480, 480);
    for (let y = 0; y < 480; y++) for (let x = 0; x < 480; x++) {
      const dx = x - R + 0.5, dy = y - R + 0.5, d = Math.hypot(dx, dy), n = (y * 480 + x) * 4;
      if (d > R) continue;
      const c = rgb(fromHsv((Math.atan2(dy, dx) * 180 / Math.PI + 360) % 360, d / R, 1));
      img.data[n] = c[0]; img.data[n + 1] = c[1]; img.data[n + 2] = c[2]; img.data[n + 3] = Math.min(1, R - d) * 255;
    }
    g.putImageData(img, 0, 0);
    function show(skip){
      const c = cols[i], a = hsv[0] * Math.PI / 180, full = fromHsv(hsv[0], hsv[1], 1);
      dot.style.left = (50 + Math.cos(a) * hsv[1] * 50) + "%"; dot.style.top = (50 + Math.sin(a) * hsv[1] * 50) + "%"; dot.style.background = c;
      cv.style.filter = "brightness(" + Math.max(0.25, hsv[2]) + ")";
      val.style.background = "linear-gradient(90deg,#000," + full + ")"; if (skip !== val) val.value = Math.round(hsv[2] * 100);
      if (skip !== q("[data-hex]")) q("[data-hex]").value = c.toUpperCase();
      m.body.querySelectorAll("[data-rgb]").forEach(x => { if (skip !== x) x.value = rgb(c)[+x.dataset.rgb]; });
      if (two) {
        q(".cw-bar").style.background = "linear-gradient(" + [135, 90, 180, 45][dir] + "deg," + cols.join(",") + ")";
        m.body.querySelectorAll("[data-stop]").forEach(x => { const n = +x.dataset.stop; x.classList.toggle("on", n === i); x.firstChild.style.background = cols[n]; });
        m.body.querySelectorAll("[data-dir]").forEach(x => x.classList.toggle("on", +x.dataset.dir === dir));
      }
    }
    const set = (c, skip) => { cols[i] = c; show(skip); o.onLive(cols, dir); };
    const fromHex = (c, skip) => { hsv = toHsv(c); set(c, skip); };
    function spot(e){
      const r = cv.getBoundingClientRect(), dx = e.clientX - r.left - r.width / 2, dy = e.clientY - r.top - r.height / 2;
      // a black colour has no hue to show, so picking on the wheel lights it up
      hsv = [(Math.atan2(dy, dx) * 180 / Math.PI + 360) % 360, Math.min(1, Math.hypot(dx, dy) / (r.width / 2)), hsv[2] < 0.15 ? 1 : hsv[2]];
      set(fromHsv(...hsv));
    }
    cv.addEventListener("pointerdown", e => { e.preventDefault(); try { cv.setPointerCapture(e.pointerId); } catch (x) {} spot(e); });
    cv.addEventListener("pointermove", e => { if (cv.hasPointerCapture(e.pointerId)) spot(e); });
    m.body.addEventListener("input", e => {
      const t = e.target;
      if (t === val) { hsv[2] = val.value / 100; set(fromHsv(...hsv), val); }
      else if (t.hasAttribute("data-hex")) { let v = t.value.trim().replace(/^#?/, "#"); if (v.length === 4) v = "#" + [...v.slice(1)].map(x => x + x).join(""); if (/^#[0-9a-f]{6}$/i.test(v)) fromHex(v.toLowerCase(), t); }
      else if (t.dataset.rgb !== undefined && t.value !== "") { const a = rgb(cols[i]); a[+t.dataset.rgb] = +t.value; fromHex(hex(a), t); }
    });
    m.body.addEventListener("focusout", () => show());
    m.body.addEventListener("click", e => {
      const s = e.target.closest("[data-stop]"), d = e.target.closest("[data-dir]");
      if (s) { i = +s.dataset.stop; hsv = toHsv(cols[i]); show(); }
      else if (d) { dir = +d.dataset.dir; show(); o.onLive(cols, dir); }
    });
    hsv = toHsv(cols[0]); show();
  });
}
function openImageEditor(o){
  return new Promise(async res => {
    let im;
    try { im = await loadImg(o.src); } catch (e) { toast("That picture can’t be opened"); res(null); return; }
    const W0 = 360, H0 = Math.round(W0 / o.ratio), PW = 720, PH = Math.round(PW / o.ratio);
    // items are everything laid on the picture, in the order added. strokes are finger drawing, kept under them
    const S = { rot: 0, flip: false, zoom: 1, ox: 0, oy: 0, bri: 100, con: 100, sat: 100, fit: "fill", fitc: "#111318", filter: "none", fade: "none", fadeStr: 85, fadeLen: 65, fadec: "#000000", bg: -1, bgc: "#7c4dff", bgg: ["#ff5a8a", "#4a3fbf", 0], items: [], strokes: [], sel: -1, pv: null, vz: 1, vx: 0, vy: 0, vr: 0, vf: false, abri: 100, acon: 100, asat: 100, afilter: "none" };
    if (o.blank && !o.clear) S.bg = o.under ? -1 : o.paper || 0;   // something to start on. An icon starts see-through
    const snap = { x: false, y: false }; // which middle lines to show while dragging
    const imgs = new Map(); // added pictures by id, outside S so undo steps stay small
    const wet = document.createElement("canvas"), ink = document.createElement("canvas"), whole = document.createElement("canvas");
    const COLS = ["#ffffff", "#000000", "#ffb224", "#ff5a5f", "#4cc9f0", "#7bd88f"];
    const ROW_COLS = ["#ffffff", "#000000", "#ffb224", "#ff5a5f", "#ff5a8a", "#7c4dff", "#4cc9f0", "#7bd88f"];   // with the plus, one full line of nine
    const MORE_INKS = ["#ffd60a", "#ff6a00", "#ff5a8a", "#7c4dff", "#1f6feb", "#1fa35b", "#8a93a6"];
    const bar = (cls) => '<div class="ied-row ied-item ' + cls + '">' + [["cp", "Copy"], ["up", "To front"], ["dn", "To back"], ["rm", "Delete"]].map(a => '<button class="btn sm" type="button" data-o="' + a[0] + '">' + a[1] + "</button>").join("") + "</div>";
    const html =
      '<div class="ied"><div class="ied-view"><canvas id="iedC" style="--ar:' + (PW / PH) + '" width="' + PW + '" height="' + PH + '"></canvas></div>' +
      '<div class="ied-row ied-turn"><button class="btn sm" type="button" data-i="rl">↺ Left</button><button class="btn sm" type="button" data-i="rr">↻ Right</button><button class="btn sm" type="button" data-i="fl">⇋ Flip</button><button class="btn sm" type="button" data-i="rs">Reset</button></div>' + bar("ied-picked") +
      '<label class="ied-sl"><span>Zoom</span><input type="range" id="iedZ" min="100" max="600" value="100"><output data-u="%"></output></label>' +
      '<label class="ied-sl"><span>Brightness</span><input type="range" id="iedB" min="40" max="180" value="100"><output data-u="%"></output></label>' +
      '<label class="ied-sl"><span>Contrast</span><input type="range" id="iedK" min="40" max="180" value="100"><output data-u="%"></output></label>' +
      '<label class="ied-sl"><span>Colour</span><input type="range" id="iedS" min="0" max="200" value="100"><output data-u="%"></output></label>' +
      '<div class="ied-row"><button class="btn sm" type="button" data-i="addt">+ Add text</button><span class="pce-steps"><button class="btn sm" type="button" data-i="undo" aria-label="Undo" title="Undo">' + pceTurn() + '</button><button class="btn sm" type="button" data-i="redo" aria-label="Redo" title="Redo">' + pceTurn(true) + '</button></span><button class="btn sm iex-go" type="button" data-i="adv">Advanced</button></div>' +
      '<div class="ied-text" id="iedT" hidden><textarea class="field iex-ta" id="iedTx" rows="2" autocomplete="off" placeholder="Your text"></textarea>' +
      '<label class="ied-sl"><span>Size</span><input type="range" id="iedTs" min="8" max="' + Math.round(H0 * 0.7) + '" value="40"><output></output></label>' +
      '<div class="ied-cols" id="iedCols">' + COLS.map(c => '<button type="button" class="ied-c" data-c="' + c + '" style="background:' + c + '" aria-label="Text colour ' + c + '"></button>').join("") + '<button type="button" class="ied-c cw-add" aria-label="Any text colour"><i>+</i></button></div>' +
      '<div class="ied-row"><button class="btn sm" type="button" data-i="tb">Bold</button><button class="btn sm" type="button" data-i="to">Outline</button><button class="btn sm ied-back" type="button" data-i="tx">Back to picture</button></div>' + bar("") + '</div>' +
      '<div class="muted pce-hint"></div></div>';
    let out = null;
    const m = modal({ title: o.title || "Edit picture", body: html, sticky: true, over: true, ownSlide: true, onClose: v => res(v ? out : null),
      actions: [{ label: "Cancel", value: false, fn: () => { m.leave(); return false; } }, { label: "Done", cls: "pri", value: true, fn: () => { out = render(); } }] });
    if (o.fade && !o.blank) {   // straight from the photo picker: slides up, and away again when it closes
      m.el.classList.add("ep-in");
      slideShut(m);
    }
    let at = 0, adv = null, drag = null, behind = null; const hist = [];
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
    const pinch = () => { const a = [...ptr.values()]; return { d: Math.hypot(a[0].x - a[1].x, a[0].y - a[1].y), a: Math.atan2(a[1].y - a[0].y, a[1].x - a[0].x) * 180 / Math.PI, mid: { x: (a[0].x + a[1].x) / 2, y: (a[0].y + a[1].y) / 2 } }; };
    const FONTS = { def: "system-ui, sans-serif", serif: "serif", mono: "monospace", cond: "sans-serif-condensed, sans-serif", casual: "casual, cursive",
      round: "v-round, sans-serif", script: "v-script, cursive", poster: "v-poster, sans-serif-condensed, sans-serif" };
    const BGS = [["#111318"], ["#f2efe8"], ["#ffb224", "#ff5a5f"], ["#4cc9f0", "#4a3fbf"], ["#7bd88f", "#0a5c38"], ["#ffffff"], ["#000000"], ["#e5383b"], ["#1f6feb"], ["#1fa35b"], ["#7c4dff"],
      ["#ff5a8a", "#7c4dff"], ["#ffd60a", "#ff6a00"], ["#232a3f", "#05060a"], ["#2ee6c8", "#1f6feb"], ["#e5383b", "#3b0a45"],
      ["#c9ced8"], ["#8b93a3"], ["#ff7a1a"], ["#ffb224"], ["#14b8a6"], ["#38bdf8"], ["#ff5a8a"], ["#8b5a3c"], ["#1e2f6b"],
      ["#ffb199", "#ff3d77"], ["#f3b0fc", "#b321c9"], ["#9b6bff", "#2f2a7d"], ["#38bdf8", "#1e3a8a"], ["#a7f3d0", "#0c9a99"], ["#dcf24f", "#22a35a"], ["#f7dcae", "#a8602c"], ["#f8fafc", "#a3aec0"], ["#8a94a6", "#2b3242"]];
    // three rows of six with the first square and the plus. A card picture has no first square, so it gets a light grey as well
    const SOLIDS = [5, 1, 17, 0, 6, 7, 18, 19, 9, 20, 21, 8, 10, 22, 23, 24], GRADS = [12, 2, 25, 15, 11, 26, 27, 3, 14, 28, 29, 4, 30, 31, 32, 33, 13];
    const FILTERS = { none: "", mono: "grayscale(1)", warm: "sepia(.4) saturate(1.3)", cool: "sepia(.35) hue-rotate(165deg) saturate(1.2)", soft: "blur", vivid: "saturate(1.6) contrast(1.12)", sepia: "sepia(.9)", faded: "contrast(.8) brightness(1.15) saturate(.75)" };
    const fontOf = t => (t.b ? "800 " : "500 ") + t.size + "px " + FONTS[t.font || "def"];
    const light = c => { const n = parseInt(c.slice(1), 16); return (n >> 16) * 0.3 + (n >> 8 & 255) * 0.59 + (n & 255) * 0.11 > 140; };
    const lines = s => String(s).split("\n");
    // a text still waiting for its words shows faintly while it is picked, and is never kept or saved
    const empty = t => t.type === "text" && !String(t.s).trim(), wordsOf = t => empty(t) ? "Your text" : t.s;
    const widest = (ctx, s) => Math.max(...lines(s).map(l => ctx.measureText(l).width));
    // text, one line under another, centred on y
    const writeAt = (ctx, s, size, y, how) => lines(s).forEach((l, i, a) => ctx[how](l, 0, y + (i - (a.length - 1) / 2) * size * 1.2));
    // the unturned box round an item, in frame units
    function sizeOf(t){
      if (t.type === "text") { g.save(); g.font = fontOf(t); const w = widest(g, wordsOf(t)); g.restore(); return [w + (t.box ? t.size * 0.8 : 8), t.size * ((t.box ? 1.5 : 1.25) + (lines(wordsOf(t)).length - 1) * 1.2)]; }
      if (t.type === "line" || t.type === "arrow") return [t.w, Math.max(t.th * 3, 20)];
      return [t.w, t.h];
    }
    // words shrink as they are typed so they stay in the frame, until a size is chosen by hand
    function fitText(t){
      if (t.own || empty(t)) return;
      t.base = t.base || t.size; t.size = t.base;
      const [w, h] = sizeOf(t);
      t.size = Math.max(10, Math.floor(t.base * Math.min(1, W0 * 0.95 / w, H0 * 0.95 / h)));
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
    // made from nothing, zoom, turn and flip move everything laid on the background, which always fills the frame
    function viewOn(ctx){ if (!o.blank) return; ctx.translate(W0 / 2 + S.vx, H0 / 2 + S.vy); ctx.rotate(S.vr * Math.PI / 2); ctx.scale(S.vf ? -S.vz : S.vz, S.vz); ctx.translate(-W0 / 2, -H0 / 2); }
    // where a spot in the frame falls on what has been laid down
    function unview(p){
      if (!o.blank) return p;
      const [x, y] = turnBy(p.x - W0 / 2 - S.vx, p.y - H0 / 2 - S.vy, -S.vr);
      return { x: W0 / 2 + x / (S.vf ? -S.vz : S.vz), y: H0 / 2 + y / S.vz };
    }
    function viewClamp(){ const mx = Math.abs(S.vz - 1) * W0 / 2, my = Math.abs(S.vz - 1) * H0 / 2; S.vx = Math.min(mx, Math.max(-mx, S.vx)); S.vy = Math.min(my, Math.max(-my, S.vy)); }
    function viewZoom(z, at, to){
      z = Math.min(3, Math.max(0.5, z)); to = to || at;
      const f = z / S.vz;
      S.vx = to.x - W0 / 2 - (at.x - W0 / 2 - S.vx) * f;
      S.vy = to.y - H0 / 2 - (at.y - H0 / 2 - S.vy) * f;
      S.vz = z; viewClamp();
    }
    // a quarter turn and a flip go about the middle of the frame, so what was in view stays in view
    function turnPic(n){
      if (o.blank) { S.vr = (S.vr + n + 4) % 4; [S.vx, S.vy] = turnBy(S.vx, S.vy, n); viewClamp(); return; }
      const was = kk(); S.rot = (S.rot + n + 4) % 4;
      const f = kk() / was; [S.ox, S.oy] = turnBy(S.ox * f, S.oy * f, n); clamp();
    }
    // always left to right as seen, also when it stands on its side
    function flipPic(){
      if (o.blank) { S.vf = !S.vf; S.vr = (4 - S.vr) % 4; S.vx = -S.vx; }
      else { S.flip = !S.flip; S.rot = (4 - S.rot) % 4; S.ox = -S.ox; }
    }
    const PIC0 = { rot: 0, flip: false, zoom: 1, ox: 0, oy: 0, bri: 100, con: 100, sat: 100, fit: "fill", filter: "none", fade: "none", fadeStr: 85, fadeLen: 65, fadec: "#000000", bg: -1 };
    const ALL0 = { abri: 100, acon: 100, asat: 100, afilter: "none" }, VIEW0 = { vz: 1, vx: 0, vy: 0, vr: 0, vf: false, bri: 100, con: 100, sat: 100, filter: "none" };
    const isAt = z => Object.keys(z).every(k => typeof z[k] === "number" ? Math.abs(S[k] - z[k]) < 0.001 : S[k] === z[k]);
    // a background lies over the photo, so the photo's own controls have nothing to work on
    const covered = () => !o.blank && S.bg !== -1;
    const softCv = document.createElement("canvas"), layer = document.createElement("canvas");
    // draws a frame-sized picture with a filter. Blurring would fade its edges to black, so they are carried on outwards first
    function filtered(ctx, src, scale, f, soft){
      const p = soft ? Math.ceil(6 * scale) : 0, W = src.width, H = src.height;
      ctx.save(); ctx.setTransform(1, 0, 0, 1, 0, 0);
      try { ctx.filter = f.trim(); } catch (e) {}
      if (!p) ctx.drawImage(src, 0, 0);
      else {
        softCv.width = W + p * 2; softCv.height = H + p * 2;
        const x = softCv.getContext("2d"), cuts = [[0, 1, 0, p], [0, W, p, W], [W - 1, 1, W + p, p]], downs = [[0, 1, 0, p], [0, H, p, H], [H - 1, 1, H + p, p]];
        cuts.forEach(a => downs.forEach(b => x.drawImage(src, a[0], b[0], a[1], b[1], a[2], b[2], a[3], b[3])));
        ctx.drawImage(softCv, -p, -p);
      }
      ctx.restore();
    }
    const toned = (scale, bri = S.bri, con = S.con, sat = S.sat, fil = S.filter) => "brightness(" + bri + "%) contrast(" + con + "%) saturate(" + sat + "%) " + (fil === "soft" ? "blur(" + (1.6 * scale) + "px)" : FILTERS[fil]);
    function drawPicture(ctx, scale){
      const c0 = ctx;
      if (S.bg !== -1) {
        // -2 is a custom colour, -3 a custom gradient
        const c = S.bg === -2 ? [S.bgc] : S.bg === -3 ? [S.bgg[0], S.bgg[1]] : BGS[S.bg], d = S.bg === -3 ? S.bgg[2] : 0;
        if (c.length > 1) { const gr = ctx.createLinearGradient(0, d === 3 ? H0 : 0, d === 2 ? 0 : W0, d === 1 || d === 3 ? 0 : H0); gr.addColorStop(0, c[0]); gr.addColorStop(1, c[1]); ctx.fillStyle = gr; } else ctx.fillStyle = c[0];
        ctx.fillRect(0, 0, W0, H0); return;
      }
      // drawing on a picture that is there already: it moves along with what is drawn on it
      if (o.under) { ctx.fillStyle = "#111318"; ctx.fillRect(0, 0, W0, H0); ctx.save(); viewOn(ctx); ctx.drawImage(im, 0, 0, W0, H0); ctx.restore(); return; }
      const f = toned(scale);
      const put = (k, x, y, on) => { const ctx = on || c0; ctx.save(); ctx.translate(W0 / 2 + x, H0 / 2 + y); ctx.rotate(S.rot * Math.PI / 2); if (S.flip) ctx.scale(-1, 1); ctx.scale(k, k); ctx.drawImage(im, -im.naturalWidth / 2, -im.naturalHeight / 2); ctx.restore(); };
      if (S.fit === "colour") { ctx.fillStyle = S.fitc; ctx.fillRect(0, 0, W0, H0); }
      if (S.fit === "blur") { const [w, h] = dims(); ctx.save(); try { ctx.filter = "blur(" + (10 * scale) + "px) brightness(65%)"; } catch (e) {} put(Math.max(W0 / w, H0 / h) * 1.15, 0, 0); ctx.restore(); }
      if (S.filter === "soft" && S.fit === "fill") {
        layer.width = ctx.canvas.width; layer.height = ctx.canvas.height;
        const x = layer.getContext("2d"); x.scale(scale, scale); put(kk(), S.ox, S.oy, x); filtered(ctx, layer, scale, f, true); return;
      }
      ctx.save(); try { ctx.filter = f.trim(); } catch (e) {} put(kk(), S.ox, S.oy); ctx.restore();
    }
    function inkOn(x, k, scale){
      const alpha = (k.tool === "marker" ? 0.4 : 1) * (k.op || 100) / 100;
      x.save();
      x.globalCompositeOperation = k.tool === "eraser" ? "destination-out" : "source-over";
      if (alpha >= 1) strokeInk(x, k, W0, H0, scale);
      else {
        // a faded stroke is drawn whole first, so it doesn't darken where it crosses itself
        wet.width = x.canvas.width; wet.height = x.canvas.height;
        const y = wet.getContext("2d"); y.setTransform(x.getTransform()); strokeInk(y, k, W0, H0, scale);
        x.setTransform(1, 0, 0, 1, 0, 0); x.globalAlpha = alpha; x.drawImage(wet, 0, 0);
      }
      x.restore();
    }
    // finished strokes stay on a picture of their own, only the one being drawn is done again each time
    const dry = { cv: document.createElement("canvas"), key: "", had: [] };
    function drawInk(ctx, scale){
      if (!S.strokes.length) return;
      const sheet = c => { c.width = Math.round(W0 * scale); c.height = Math.round(H0 * scale); const x = c.getContext("2d"); x.scale(scale, scale); viewOn(x); return x; };
      const live = drag && drag.type === "d" ? drag.k : null, done = live ? S.strokes.filter(k => k !== live) : S.strokes;
      const key = [scale, S.vx, S.vy, S.vz, S.vr, S.vf].join();
      let x = dry.cv.getContext("2d");
      if (dry.key !== key || dry.had.length > done.length || dry.had.some((k, i) => k !== done[i])) { x = sheet(dry.cv); dry.had = []; dry.key = key; }
      done.slice(dry.had.length).forEach(k => inkOn(x, k, scale));
      dry.had = done.slice();
      if (!live) { ctx.drawImage(dry.cv, 0, 0, W0, H0); return; }
      const y = sheet(ink); y.save(); y.setTransform(1, 0, 0, 1, 0, 0); y.drawImage(dry.cv, 0, 0); y.restore();
      inkOn(y, live, scale); ctx.drawImage(ink, 0, 0, W0, H0);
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
    // true when a box of words (half width, half height, centred at cy) sits wholly inside a badge's fine line
    const probe = document.createElement("canvas").getContext("2d");
    function clearOfLine(sh, w, h, hw, hh, cy, band){
      shapePath(probe, sh, w, h); probe.lineWidth = band; probe.lineJoin = "round";
      for (let i = 0; i <= 8; i++) {
        const x = hw * (i / 4 - 1), y = cy + hh * (i / 4 - 1);
        for (const [px, py] of [[x, cy - hh], [x, cy + hh], [-hw, y], [hw, y]])
          if (!probe.isPointInPath(px, py) || probe.isPointInStroke(px, py)) return false;
      }
      return true;
    }
    function drawShape(ctx, scale, t){
      const w = t.w, h = t.h, pale = light(t.c), info = shapeOf(t.sh), look = t.look || "badge", path = () => shapePath(ctx, t.sh, w, h);
      ctx.lineJoin = "round";
      if (look === "line") { path(); ctx.strokeStyle = t.c; ctx.lineWidth = t.th; ctx.stroke(); }
      else {
        ctx.save();
        if (look === "badge") { const m = Math.min(w, h); ctx.shadowColor = "rgba(0,0,0,.45)"; ctx.shadowBlur = m * 0.1 * scale; ctx.shadowOffsetY = m * 0.035 * scale; }
        ctx.fillStyle = t.c; path(); ctx.fill(); ctx.restore();
      }
      // the words shrink to stay inside their shape, and arms and arrows leave them less height
      let z = 0, words = null, line = true;
      const at = h * (info[6] || 0);
      if (t.s) {
        z = t.ts || wordSize(t);
        const many = lines(t.s).length, tall = t.sh === "cross" ? 0.32 : t.sh === "arrowr" || t.sh === "arrow2" ? 0.52 : 0.82;
        ctx.font = fontOf({ b: true, size: z, font: t.font });
        const fits = Math.min(1, w * (info[5] || 0.8) / widest(ctx, t.s), Math.abs(h) * tall / (z * (1 + (many - 1) * 1.2)));
        if (fits < 1) { z *= fits; ctx.font = fontOf({ b: true, size: z, font: t.font }); }
        words = [widest(ctx, t.s) / 2 + z * 0.16, z * (0.46 + (many - 1) * 0.6)];
      }
      if (words && look === "badge") {
        // the words give up a little size to sit inside the fine line, and where that isn't enough the line goes
        const m = Math.min(w, h), band = (Math.max(3, m * 0.075) + Math.max(1, m * 0.022)) * 2;
        const k = [1, 0.95, 0.9, 0.85, 0.8, 0.75, 0.7].find(k => clearOfLine(t.sh, w, h, words[0] * k, words[1] * k, at, band));
        if (k) z *= k; else line = false;
      }
      if (look === "badge") {
        // a fine line that follows the edge (left out where it would run through the words), then a soft shine from the top
        const m = Math.min(w, h), gap = Math.max(3, m * 0.075), fine = Math.max(1, m * 0.022);
        ctx.save(); path(); ctx.clip();
        if (line) {
          path(); ctx.strokeStyle = pale ? "rgba(17,19,24,.45)" : "rgba(255,255,255,.62)"; ctx.lineWidth = (gap + fine) * 2; ctx.stroke();
          path(); ctx.strokeStyle = t.c; ctx.lineWidth = gap * 2; ctx.stroke();
        }
        const sh = ctx.createLinearGradient(0, -h / 2, 0, h / 2); sh.addColorStop(0, "rgba(255,255,255,.28)"); sh.addColorStop(0.55, "rgba(255,255,255,0)"); sh.addColorStop(1, "rgba(0,0,0,.18)");
        ctx.fillStyle = sh; path(); ctx.fill(); ctx.restore();
      }
      if (!t.s) return;
      ctx.font = fontOf({ b: true, size: z, font: t.font });
      ctx.fillStyle = t.tc || (look === "line" ? t.c : pale ? "#111318" : "#ffffff");
      ctx.textAlign = "center"; ctx.textBaseline = "middle"; writeAt(ctx, t.s, z, at + z * 0.04, "fillText");
    }
    function drawItem(ctx, scale, t, ghost){
      if (t.type === "blur") { drawBlur(ctx, scale, t); return; }
      if (empty(t) && !ghost) return;
      const [w, h] = sizeOf(t);
      ctx.save(); ctx.translate(t.x * W0, t.y * H0); ctx.rotate((t.rot || 0) * Math.PI / 180);
      if (t.type === "text") {
        ctx.font = fontOf(t);
        const say = wordsOf(t); if (empty(t)) ctx.globalAlpha = 0.5;
        if (t.box) { ctx.fillStyle = light(t.c) ? "rgba(0,0,0,.7)" : "rgba(255,255,255,.85)"; round(ctx, -w / 2, -h / 2, w, h, t.size * 0.25); ctx.fill(); }
        if (t.o && !t.box) { ctx.lineWidth = Math.max(2, t.size / 6); ctx.strokeStyle = light(t.c) ? "#000" : "#fff"; writeAt(ctx, say, t.size, 0, "strokeText"); }
        ctx.fillStyle = t.c; writeAt(ctx, say, t.size, 0, "fillText");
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
    let small = 1;   // over 1 when the picture is shown so small that its handles would be hard to hit
    const grip = () => small / (o.blank ? S.vz : 1);   // handles keep their size on screen when zoomed
    const inFrame = p => ({ x: Math.min(W0 - 8, Math.max(8, p.x)), y: Math.min(H0 - 8, Math.max(8, p.y)) });
    const spot = (t, x, y) => { const a = (t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180; return { x: t.x * W0 + x * Math.cos(a) - y * Math.sin(a), y: t.y * H0 + x * Math.sin(a) + y * Math.cos(a) }; };
    const isLine = t => t.type === "line" || t.type === "arrow";
    const handleOf = t => { const [w, h] = sizeOf(t); return inFrame(spot(t, w / 2 + 4 * grip(), isLine(t) ? 0 : h / 2 + 4 * grip())); };
    // a line turns by its end, and a blur stays level
    function knobOf(t){
      if (isLine(t) || t.type === "blur") return null;
      const h = sizeOf(t)[1], far = h / 2 + 26 * grip(), up = spot(t, 0, -far), top = up.y >= 8 && up.y <= H0 - 8 && up.x >= 8 && up.x <= W0 - 8;
      return { from: spot(t, 0, (top ? -1 : 1) * (h / 2 + 4 * grip())), at: inFrame(top ? up : spot(t, 0, far)) };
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
      ctx.save(); viewOn(ctx);
      S.items.forEach((t, i) => drawItem(ctx, scale, t, guides && i === S.sel));
      ctx.restore();
      // the Adjust sliders and filters change the finished picture, background, words and all. A photo has its own besides
      const all = o.blank ? [S.bri, S.con, S.sat, S.filter] : [S.abri, S.acon, S.asat, S.afilter];
      if (all[0] !== 100 || all[1] !== 100 || all[2] !== 100 || all[3] !== "none") {
        whole.width = ctx.canvas.width; whole.height = ctx.canvas.height; whole.getContext("2d").drawImage(ctx.canvas, 0, 0);
        ctx.save(); ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, whole.width, whole.height); ctx.restore();
        filtered(ctx, whole, scale, toned(scale, ...all), all[3] === "soft");
      }
      viewOn(ctx);
      const t = S.items[S.sel];
      if (guides && (snap.x || snap.y)) {
        ctx.save(); ctx.lineWidth = 1; ctx.strokeStyle = "#4cc9f0";
        ctx.beginPath(); if (snap.x) { ctx.moveTo(W0 / 2, 0); ctx.lineTo(W0 / 2, H0); } if (snap.y) { ctx.moveTo(0, H0 / 2); ctx.lineTo(W0, H0 / 2); } ctx.stroke(); ctx.restore();
      }
      if (guides && t) {
        const [w, h] = sizeOf(t), p = handleOf(t), z = grip();
        ctx.save(); ctx.translate(t.x * W0, t.y * H0); if (t.type !== "blur") ctx.rotate((t.rot || 0) * Math.PI / 180);
        ctx.setLineDash([5 * z, 4 * z]); ctx.lineWidth = 1.5 * z; ctx.strokeStyle = "#ffb224"; ctx.strokeRect(-w / 2 - 4 * z, -h / 2 - 4 * z, w + 8 * z, h + 8 * z); ctx.restore();
        const dot = (q2, rad) => { ctx.beginPath(); ctx.arc(q2.x, q2.y, rad * z, 0, Math.PI * 2); ctx.fillStyle = "#ffb224"; ctx.fill(); ctx.lineWidth = 1.5 * z; ctx.strokeStyle = "#000"; ctx.stroke(); };
        dot(p, 6);
        const k = knobOf(t);
        if (k) {
          ctx.beginPath(); ctx.moveTo(k.from.x, k.from.y); ctx.lineTo(k.at.x, k.at.y); ctx.lineWidth = 1.5 * z; ctx.strokeStyle = "#ffb224"; ctx.stroke();
          dot(k.at, 8);
          // a round arrow on the knob, so it reads as turn
          ctx.save(); ctx.translate(k.at.x, k.at.y); ctx.scale(z, z); ctx.translate(-k.at.x, -k.at.y);
          ctx.beginPath(); ctx.arc(k.at.x, k.at.y, 4, -0.2 * Math.PI, 1.35 * Math.PI); ctx.lineWidth = 1.4; ctx.strokeStyle = "#111318"; ctx.stroke();
          ctx.beginPath(); ctx.moveTo(k.at.x + 1.4, k.at.y - 2); ctx.lineTo(k.at.x + 5.4, k.at.y - 4.4); ctx.lineTo(k.at.x + 5.2, k.at.y + 0.2); ctx.closePath(); ctx.fillStyle = "#111318"; ctx.fill();
          ctx.restore();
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
      q("#iedTs").value = t.size; showVals(m.body);
      q("#iedCols").querySelectorAll("button[data-c]").forEach(b => b.classList.toggle("on", b.dataset.c === t.c));
      const own = !COLS.includes(t.c), any = q("#iedCols .cw-add");
      any.classList.toggle("on", own); any.firstChild.style.background = own ? t.c : ""; any.firstChild.textContent = own ? "" : "+";
      q('[data-i="tb"]').classList.toggle("on", !!t.b); q('[data-i="to"]').classList.toggle("on", !!t.o);
    }
    function syncBar(el){
      const i = S.sel, has = !!S.items[i];
      el.querySelectorAll("[data-o]").forEach(b => { const a = b.dataset.o; b.disabled = !has || (a === "up" && i === S.items.length - 1) || (a === "dn" && !i); });
    }
    // the first place with nothing on it yet, so a new item never lands on top of the last one
    function freeSpot(up){
      const side = [[0, 0], [.25, 0], [-.25, 0]], down = [[0, 0], [0, .28], [0, -.28]], rest = [[.25, .28], [-.25, .28], [.25, -.28], [-.25, -.28]];
      const all = (up ? down.concat(side.slice(1)) : side.concat(down.slice(1))).concat(rest);
      const at = all.find(p => !S.items.some(t => { if (empty(t)) return false; const [w, h] = sizeOf(t); return Math.abs(t.x - 0.5 - p[0]) < Math.max(0.1, w / W0 / 2) && Math.abs(t.y - 0.5 - p[1]) < Math.max(0.1, h / H0 / 2); }));
      const n = S.items.length % 6 * 0.03;
      return at ? { x: 0.5 + at[0], y: 0.5 + at[1] } : { x: 0.5 + n, y: 0.5 + n };
    }
    // copy, reorder or remove the picked item
    function act(a){
      const t = S.items[S.sel]; if (!t) return;
      if (a === "cp") { S.items.push({ ...t, x: t.x > 0.85 ? t.x - 0.07 : t.x + 0.07, y: t.y > 0.85 ? t.y - 0.09 : t.y + 0.09 }); S.sel = S.items.length - 1; return; }
      S.items.splice(S.sel, 1);
      if (a === "up") S.sel = S.items.push(t) - 1; else if (a === "dn") { S.items.unshift(t); S.sel = 0; } else S.sel = -1;
    }
    const sel = () => S.items[S.sel], selText = () => sel() && sel().type === "text" ? sel() : null;
    // the number at the end of each slider
    const showVals = root => root.querySelectorAll(".ied-sl").forEach(l => { const i = l.querySelector("input"), n = l.querySelector("output"), v = i.value + (n.dataset.u || ""); if (n.textContent !== v) n.textContent = v; });
    const syncSl = () => {
      q("#iedZ").value = Math.round(S.zoom * 100); q("#iedB").value = S.bri; q("#iedK").value = S.con; q("#iedS").value = S.sat; showVals(m.body);
      const off = covered();
      ["#iedZ", "#iedB", "#iedK", "#iedS", '[data-i="rl"]', '[data-i="rr"]', '[data-i="fl"]'].forEach(x => { q(x).disabled = off; });
      q('[data-i="rs"]').disabled = isAt(PIC0) && isAt(ALL0);
      q('[data-i="undo"]').disabled = !at; q('[data-i="redo"]').disabled = at >= hist.length - 1;
      q(".pce-hint").textContent = off ? "Your photo is covered by a background. Reset takes it away." : "Drag the picture to move it. Pinch or use Zoom to resize. Drag text to place it.";
    };
    m.body.addEventListener("input", () => showVals(m.body));
    q("#iedZ").oninput = e => { zoomAt(e.target.value / 100, centre); draw(); };
    q("#iedB").oninput = e => { S.bri = +e.target.value; draw(); };
    q("#iedK").oninput = e => { S.con = +e.target.value; draw(); };
    q("#iedS").oninput = e => { S.sat = +e.target.value; draw(); };
    q("#iedTx").oninput = e => { const t = selText(); if (t) { t.s = e.target.value; fitText(t); q("#iedTs").value = t.size; draw(); } };
    q("#iedTs").oninput = e => { const t = selText(); if (t) { t.size = +e.target.value; t.own = 1; draw(); } };
    q("#iedCols").onclick = e => {
      const b = e.target.closest("button"), t = selText(); if (!b || !t) return;
      if (b.dataset.c) { t.c = b.dataset.c; syncText(); draw(); return; }
      const was = t.c, put = c => { t.c = c; draw(); };
      pickColour({ colours: [was], onLive: c => put(c[0]) }).then(kept => { if (!kept) put(was); syncText(); commit(); });
    };
    m.body.addEventListener("click", e => {
      const o2 = e.target.closest(".ied-picked [data-o], .ied-text [data-o]"); if (o2) { act(o2.dataset.o); syncText(); draw(); return; }
      const b = e.target.closest("[data-i]"); if (!b) return;
      const a = b.dataset.i, t = selText();
      if (a === "rl") turnPic(-1);
      else if (a === "rr") turnPic(1);
      else if (a === "fl") flipPic();
      else if (a === "undo" || a === "redo") { step(a === "undo" ? -1 : 1); return; }
      else if (a === "rs") Object.assign(S, PIC0, ALL0);
      else if (a === "addt") { addText(); q("#iedTx").value = ""; }
      else if (a === "adv") { openAdvanced(); return; }
      else if (a === "tb" && t) t.b = !t.b;
      else if (a === "to" && t) t.o = !t.o;
      else if (a === "tx") S.sel = -1;
      syncText(); draw();
    });
    // moving the picture or a text, pinching to zoom
    const ptr = new Map();
    const at0 = e => { const r = cv.getBoundingClientRect(); return { x: (e.clientX - r.left) / r.width * W0, y: (e.clientY - r.top) / r.height * H0 }; };
    const pos = e => unview(at0(e));
    const addItem = t => { S.items.push(Object.assign(freeSpot(t.type === "text"), { rot: 0 }, t)); S.sel = S.items.length - 1; };
    const addText = extra => { addItem(Object.assign({ type: "text", s: "", size: Math.round(H0 * 0.22), c: "#ffffff", b: true, o: true, font: "def" }, extra)); syncText(); };
    function hit(p){
      for (let i = S.items.length - 1; i >= 0; i--) {
        const t = S.items[i], [w, h] = sizeOf(t), a = -(t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180;
        const dx = p.x - t.x * W0, dy = p.y - t.y * H0, x = dx * Math.cos(a) - dy * Math.sin(a), y = dx * Math.sin(a) + dy * Math.cos(a);
        if (Math.abs(x) <= w / 2 + 8 && Math.abs(y) <= h / 2 + 6) return i;
      }
      return -1;
    }
    // the finger as the item sees it: from its middle, along its own sides
    const within = (t, p) => { const a = -(t.type === "blur" ? 0 : t.rot || 0) * Math.PI / 180, dx = p.x - t.x * W0, dy = p.y - t.y * H0; return [dx * Math.cos(a) - dy * Math.sin(a), dx * Math.sin(a) + dy * Math.cos(a)]; };
    const asIs = (t, p) => { const [x, y] = within(t, p); return { x, y, d: Math.hypot(x, y), a: Math.atan2(p.y - t.y * H0, p.x - t.x * W0), rot: t.rot || 0, size: t.size, w: t.w, h: t.h }; };
    // drag the corner: from is the item and the finger as they were, so nothing changes until the finger moves
    function resize(t, p, from){
      const dx = p.x - t.x * W0, dy = p.y - t.y * H0, d = Math.hypot(dx, dy);
      if (isLine(t)) { t.w = Math.max(20, from.w + (d - from.d) * 2); t.rot = ((Math.round(from.rot + (Math.atan2(dy, dx) - from.a) * 180 / Math.PI) % 360) + 540) % 360 - 180; }
      else if (t.type === "shape" || t.type === "blur") { const [x, y] = within(t, p); t.w = Math.max(16, from.w + (x - from.x) * 2); t.h = Math.max(16, from.h + (y - from.y) * 2); }
      else grow(t, d / Math.max(8, from.d), from);
    }
    function grow(t, k, from){
      if (t.type === "text") t.own = 1, t.size = Math.round(Math.min(H0 * 0.7, Math.max(8, from.size * k)));
      else { t.w = Math.max(16, from.w * k); t.h = t.type === "line" || t.type === "arrow" ? 0 : Math.max(16, from.h * k); }
    }
    let penOn = () => false, pen = { tool: "pen", c: o.pen || "#ff5a5f", w: 5, op: 100, how: "free" };
    cv.addEventListener("pointerdown", e => {
      e.preventDefault(); try { cv.setPointerCapture(e.pointerId); } catch (x) {}
      const p = pos(e); ptr.set(e.pointerId, at0(e));
      if (ptr.size === 1) {
        if (penOn()) { S.sel = -1; const k = { tool: pen.tool, c: pen.c, w: pen.w, op: pen.op, how: pen.how, pts: [[p.x / W0, p.y / H0]] }; S.strokes.push(k); drag = { type: "d", k }; draw(); return; }
        const t = sel(), c = t && handleOf(t);
        const k = t && knobOf(t), turned = q2 => Math.atan2(q2.y - t.y * H0, q2.x - t.x * W0) * 180 / Math.PI;
        if (k && Math.hypot(p.x - k.at.x, p.y - k.at.y) <= 18 * grip()) drag = { type: "o", off: (t.rot || 0) - turned(p), turned };
        else if (t && Math.hypot(p.x - c.x, p.y - c.y) <= Math.min(18 * grip(), Math.hypot(p.x - t.x * W0, p.y - t.y * H0))) drag = { type: "r", from: asIs(t, p) };
        // the layout only changes on lift (up), or the picture would move from under the finger
        else { const i = hit(p); if (i >= 0) { S.sel = i; drag = { type: "t", x: S.items[i].x, y: S.items[i].y, at: p }; } else drag = { type: "i", tap: p }; }
        draw();
      } else {
        if (drag && drag.type === "d") S.strokes.splice(S.strokes.indexOf(drag.k), 1);
        const t = sel(), n = pinch(); drag = { type: "z", ...n, from: t && { size: t.size, w: t.w, h: t.h, rot: t.rot || 0 }, d0: n.d, a0: n.a };
      }
    });
    cv.addEventListener("pointermove", e => {
      if (!ptr.has(e.pointerId)) return;
      const p = pos(e), here = at0(e), was = ptr.get(e.pointerId), old = unview(was); ptr.set(e.pointerId, here);
      if (ptr.size > 1 && drag && drag.type === "z") {
        const n = pinch();
        // a pinch resizes the picked item, or else the picture
        if (sel() && drag.from) {
          const t = sel(); if (drag.d0 > 0) grow(t, n.d / drag.d0, drag.from);
          // twisting turns it, once the twist is clearly meant
          const by = (n.a - drag.a0 + 540) % 360 - 180;
          if (t.type !== "blur" && (drag.twist || Math.abs(by) > 12)) { drag.twist = true; let a = ((drag.from.rot + by) % 360 + 540) % 360 - 180; const near = Math.round(a / 90) * 90; if (Math.abs(a - near) < 5) a = near; t.rot = Math.round(a); }
        }
        else if (drag.d > 0) { if (o.blank) viewZoom(S.vz * n.d / drag.d, drag.mid, n.mid); else if (!covered()) zoomAt(S.zoom * n.d / drag.d, drag.mid, n.mid); }
        drag.d = n.d; drag.mid = n.mid; syncSl(); draw(); if (adv) adv.live(); return;
      }
      if (!drag) return;
      const t = sel();
      if (drag.type === "d") {
        const spotAt = q2 => [q2.x / W0, q2.y / H0].map(v => Math.round(v * 1e4) / 1e4), pts = drag.k.pts;
        if (drag.k.how === "free") {
          // every place the finger was since the last frame, or a quick curve loses its shape
          const all = e.getCoalescedEvents ? e.getCoalescedEvents() : [];
          (all.length ? all : [e]).forEach(c => { const n = spotAt(pos(c)), l = pts[pts.length - 1]; if (Math.hypot((n[0] - l[0]) * W0, (n[1] - l[1]) * H0) > 0.6) pts.push(n); });
        } else drag.k.pts = [pts[0], spotAt(p)];
      }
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
      else if (drag.type === "i") { if (drag.tap && Math.hypot(p.x - drag.tap.x, p.y - drag.tap.y) > 6) drag.tap = null; if (o.blank) { S.vx += here.x - was.x; S.vy += here.y - was.y; viewClamp(); } else if (!covered()) { S.ox += p.x - old.x; S.oy += p.y - old.y; } }
      draw();
    });
    const up = e => { ptr.delete(e.pointerId); if (!ptr.size) { if (drag && drag.tap && e.type === "pointerup") S.sel = -1; snap.x = snap.y = false; drag = null; syncText(); draw(); commit(); } else if (ptr.size === 1) drag = drag && drag.type === "z" && drag.from ? null : { type: "i" }; };   // the finger left after resizing an item doesn't drag the photo off
    cv.addEventListener("pointerup", up); cv.addEventListener("pointercancel", up);
    cv.addEventListener("wheel", e => { e.preventDefault(); const f = Math.exp(-e.deltaY * 0.0015); if (o.blank) viewZoom(S.vz * f, at0(e)); else if (!covered()) zoomAt(S.zoom * f, at0(e)); syncSl(); draw(); if (adv) adv.sync(); clearTimeout(wheelT); wheelT = setTimeout(commit, 300); }, { passive: false });
    let wheelT = 0;
    // every finished change is one step for undo
    const state = () => JSON.stringify({ ...S, items: S.items.filter(t => !empty(t)), sel: 0 });
    setTimeout(needPacks, 500);   // on their way before they are asked for, but not while the window is still sliding
    function commit(){
      if (m.closed) return;
      const keep = sel(); S.items = S.items.filter(t => t === keep || !empty(t)); S.sel = S.items.indexOf(keep);
      const now = state();
      if (now !== hist[at]) { hist.length = at + 1; hist.push(now); if (hist.length > 60) hist.shift(); at = hist.length - 1; }
      syncSl(); if (adv) adv.sync();
    }
    function step(d){
      const was = S.sel, t = sel();
      // a text with no words yet is not a step, so Undo only takes that away
      if (d < 0 && t && empty(t)) { S.items.splice(was, 1); S.sel = -1; }
      else {
        if (!hist[at + d]) return;
        at += d; Object.assign(S, JSON.parse(hist[at]));
        S.sel = t && S.items[was] && S.items[was].type === t.type ? was : -1;   // still picked, so its sliders stay
      }
      syncSl(); syncText(); draw(); if (adv) adv.sync();
    }
    m.body.addEventListener("change", commit);
    m.body.addEventListener("click", commit);

    let advAsked = false;
    function openAdvanced(){
      const wait = needPacks();
      if (wait) { if (!advAsked) { advAsked = true; wait.then(() => { advAsked = false; if (!m.closed) openAdvanced(); }); } return; }
      const view = q(".ied-view"), done = () => { saved = true; const none = o.draw && !w.dirty() || o.blank && o.clear && S.bg === -1 && !S.items.some(t => !empty(t)) && !S.strokes.length && S.fade === "none"; out = none ? null : render(); adv.close(); m.el._in = Date.now(); m.close(!none); };   // the basic editor goes with it, unseen, so it must not slide
      // the built-in fonts load on first use, so fetch them now and redraw once they are in
      if (document.fonts) Promise.all(["500 20px v-round", "800 20px v-round", "20px v-script", "20px v-poster"].map(f => document.fonts.load(f))).then(() => draw()).catch(() => {});
      const b = (a, label, v) => '<button class="btn sm" type="button" data-a="' + a + '"' + (v !== undefined ? ' data-v="' + v + '"' : "") + ">" + label + "</button>";
      const row = (...x) => '<div class="iex-chips">' + x.join("") + "</div>";
      const sl = (k, label, min, max) => '<label class="ied-sl" data-row="' + k + '"><span>' + label + '</span><input type="range" data-k="' + k + '" min="' + min + '" max="' + max + '"><output data-u="' + (k === "rot" ? "°" : /^(zoom|a?(bri|con|sat)|fade.*|op)$/.test(k) ? "%" : "") + '"></output></label>';
      const head = t => "<h4>" + t + "</h4>";
      const anyDot = what => '<button type="button" class="ied-c cw-add iex-any" data-a="any"' + (what ? ' data-v="' + what + '"' : "") + ' aria-label="Any colour"><i>+</i></button>';
      const dot = (a, v, css, label) => '<button type="button" class="ied-c" data-a="' + a + '" data-v="' + v + '" style="background:' + css + '" aria-label="' + label + '"></button>';
      const colours = () => '<div class="iex-colours"><div class="iex-chips iex-nine">' + ROW_COLS.map(c => dot("c", c, c, "Colour " + c)).join("") + anyDot() + "</div></div>";
      const grid = SHAPES.map((p, i) => '<button type="button" class="iex-bdg' + (i >= 12 ? " iex-extra" : "") + '" data-a="shape" data-v="' + p[0] + '" aria-label="' + p[1] + '"><canvas width="220" height="150"></canvas></button>').join("");
      const thumb = (k, i) => { const c = k.startsWith("cut/") ? CUTS[i % CUTS.length] : ""; return '<button type="button" data-a="sticker" data-v="' + k + '" data-c="' + c + '" aria-label="' + k.split("/")[1].replace(/-fill$/, "").replace(/-/g, " ") + '"><img alt="" loading="lazy" src="' + stickerUrl(k, c) + '"></button>'; };
      const packed = (p, from, to) => Object.keys(p.items).slice(from, to).map((n, i) => thumb(p.id + "/" + n, from + i)).join("");
      const more = what => '<button class="btn sm iex-more" type="button" data-a="more" data-v="' + what + '" aria-expanded="false">+ More ' + what + "</button>";
      const swatches = (list, kind) => '<div class="iex-chips cw-row">' + (kind !== "solid" ? "" : !o.blank || o.clear || o.under ? '<button type="button" class="ied-c ' + (o.blank && !o.under ? "iex-clear" : "iex-own") + '" data-a="bg" data-v="-1" aria-label="' + (o.blank && !o.under ? "See-through" : "Your photo") + '"></button>' : dot("bg", 16, BGS[16][0], "Light grey")) +
        list.map((n, i) => dot("bg", n, BGS[n].length > 1 ? "linear-gradient(135deg," + BGS[n].join(",") + ")" : BGS[n][0], (kind === "solid" ? "Colour " : "Gradient ") + (i + 1))).join("") +
        '<button type="button" class="ied-c cw-add" data-a="cw" data-v="' + kind + '" aria-label="' + (kind === "solid" ? "Custom colour" : "Custom gradient") + '"><i>+</i></button></div>';
      const words = () => '<span class="iex-lab">Text colour</span>' + row(b("tc", "Auto", "") + ["#ffffff", "#111318", "#ffb224", "#ff5a5f", "#4cc9f0", "#7bd88f"].map(c => dot("tc", c, c, "Text colour " + c)).join(""));
      // a pencil and a heading beside the box, so it reads as the place to type
      const say = (label, hint, cls) => '<label class="iex-say' + cls + '"><i>' + IC.edit + "</i><span><b>" + label + '</b><textarea class="field iex-ta" data-k="s" rows="2" autocomplete="off" placeholder="' + hint + '"></textarea></span></label>';
      // the text tab's own box, with the add button under the pencil. A button inside a label would take the label's taps, so only the pencil and title are labels
      const sayAdd = '<div class="iex-say"><div class="iex-addcol"><label for="iexSayT"><i>' + IC.edit + '</i></label><button class="btn sm iex-plus" type="button" data-a="text" aria-label="Add text" title="Add text">+</button></div><span><label for="iexSayT"><b>Your text</b></label><textarea class="field iex-ta" id="iexSayT" data-k="s" rows="2" autocomplete="off" placeholder="Tap to type"></textarea></span></div>';
      const tabs = {
        Picture: '<div class="iex-photo pce-photo"><div class="pce-cover" hidden><span>Your photo is covered</span><button class="btn sm" type="button" data-a="bg" data-v="-1">Show photo</button></div>' + row(b("p-rl", "↺ Left"), b("p-rr", "↻ Right"), b("p-fl", "⇋ Flip"), b("p-rs", "Reset")) +
          head("Shape to frame") + row(b("fit", "Fill", "fill"), b("fit", "Fit with blur", "blur"), b("fit", "Fit with colour", "colour")) +
          '<div class="iex-chips" data-row="fitc">' + ["#111318", "#ffffff", "#ffb224", "#4a3fbf", "#0a5c38"].map(c => dot("fitc", c, c, "Side colour " + c)).join("") + anyDot("fitc") + "</div>" +
          sl("zoom", "Zoom", 100, 600) + sl("bri", "Brightness", 40, 180) + sl("con", "Contrast", 40, 180) + sl("sat", "Colour", 0, 200) +
          head("Filters") + '<div class="iex-chips iex-filt">' + [b("filter", "None", "none"), b("filter", "Mono", "mono"), b("filter", "Warm", "warm"), b("filter", "Cool", "cool"), b("filter", "Soft", "soft"), b("filter", "Vivid", "vivid"), b("filter", "Sepia", "sepia"), b("filter", "Fade", "faded")].join("") + "</div>" +
          "</div>" + head("Shade for text") + '<div class="iex-chips pce-five">' + [b("fade", "None", "none"), b("fade", "Top", "top"), b("fade", "Bottom", "bottom"), b("fade", "Both", "both"), b("fade", "All over", "all")].join("") + "</div>" +
          '<div class="iex-sel iex-fadeopts">' + sl("fadeStr", "Strength", 10, 100) + sl("fadeLen", "Reach", 20, 100) +
          row(["#000000", "#ffffff", "#0b1f4d", "#3b0a45", "#063a24"].map(c => dot("fadec", c, c, "Shade colour " + c)).join("") + anyDot("fadec")) + "</div>" +
          head("Solid colour") + swatches(SOLIDS, "solid") + head("Gradient") + swatches(GRADS, "grad") +
          '<div class="iex-photo">' + head("Hide something") + row(b("blur", "+ Blur an area")) +
          '<div class="iex-sel" data-for="blur">' + row(b("mode", "Blocks", "blocks"), b("mode", "Frosted", "frost"), b("mode", "Solid cover", "solid")) +
          row(b("shape2", "Box", "box"), b("shape2", "Oval", "oval")) + sl("str", "Strength", 1, 10) +
          '<div class="iex-chips iex-nine" data-row="bc">' + ROW_COLS.map(c => dot("bc", c, c, "Cover colour " + c)).join("") + anyDot("bc") + "</div>" +  "</div></div>",
        Text: '<div class="iex-sel" data-for="text">' + sayAdd +
          sl("size", "Size", 8, Math.round(H0 * 0.7)) + sl("rot", "Rotate", -180, 180) + colours() +
          head("Font") + '<div class="iex-chips iex-fonts">' + [["Default", "def"], ["Serif", "serif"], ["Mono", "mono"], ["Narrow", "cond"], ["Casual", "casual"], ["Rounded", "round"], ["Script", "script"], ["Poster", "poster"]].map(f => b("font", '<span style="font-family:' + FONTS[f[1]] + '">' + f[0] + "</span>", f[1])).join("") + "</div>" +
          head("Style") + row(b("b", "Bold"), b("o", "Outline"), b("box", "Background")) + "</div>",
        Shapes: '<div class="iex-sel" data-for="shape">' + say("Add text", "Tap to type", " iex-inner") +
          '<div class="iex-sel iex-wordopts">' + sl("ts", "Text size", 8, Math.round(H0 * 0.5)) + words() + "</div>" +
          '<div class="iex-sel iex-solid"><span class="iex-lab">Look</span>' + row(b("look", "Badge", "badge"), b("look", "Flat", "flat"), b("look", "Outline", "line")) + sl("iw", "Width", 16, Math.round(W0)) + sl("ih", "Height", 16, Math.round(H0)) + "</div>" +
          sl("th", "Thickness", 1, 24) + sl("rot", "Rotate", -180, 180) + '<span class="iex-lab">Colour</span>' + colours() + "</div>" +
          '<div class="iex-sel" data-for="image">' + sl("rot", "Rotate", -180, 180) + "</div>" +
          head("Shapes") + '<div class="iex-badges">' + grid + "</div>" + more("shapes") +
          head("Another picture") + row(b("pic", o.draw ? "+ Picture" : "+ Logo or icon")) + '<input type="file" class="iex-file" accept="image/*" hidden>',
        Draw: head("Brush") + '<div class="iex-brushes">' + BRUSHES.map(p => '<button type="button" class="iex-brush" data-a="tool" data-v="' + p[0] + '"><canvas width="200" height="100"></canvas><span>' + p[1] + "</span></button>").join("") + "</div>" +
          head("Draw") + '<div class="iex-chips iex-hows">' + [b("how", "Freehand", "free"), b("how", "Line", "line"), b("how", "Arrow", "arrow"), b("how", "Box", "box"), b("how", "Oval", "oval")].join("") + "</div>" +
          head("Size") + sl("w", "Thickness", 1, 40) + sl("op", "Strength", 10, 100) +
          head("Colour") + '<div class="iex-chips iex-inks">' + COLS.concat(MORE_INKS).map(c => dot("c", c, c, "Colour " + c)).join("") + anyDot() + "</div>" + row(b("wipe", "Clear drawing")),
        Stickers: '<input class="field iex-find" type="search" autocomplete="off" placeholder="Search stickers"><div class="iex-stk iex-found" hidden></div><div class="muted iex-none" hidden>No stickers found</div><div class="iex-sel iex-picked" data-for="sticker">' + sl("sz", "Size", 16, Math.round(W0)) + sl("rot", "Rotate", -180, 180) + '<div class="iex-stc">' + colours() + '</div></div>' + PACKS.map(p => head(p.name) + '<div class="iex-stk" data-pack="' + p.id + '">' + packed(p, 0, 8) + '</div><button class="btn sm iex-more" type="button" data-a="pack" data-v="' + p.id + '" aria-expanded="false">+ All ' + Object.keys(p.items).length + "</button>").join("")
      };
      if (o.blank) tabs.Adjust = row(b("p-rl", "↺ Left"), b("p-rr", "↻ Right"), b("p-fl", "⇋ Flip"), b("p-rs", "Reset")) +
        head("Zoom and colour") + sl("zoom", "Zoom", 50, 300) + sl("bri", "Brightness", 40, 180) + sl("con", "Contrast", 40, 180) + sl("sat", "Colour", 0, 200) +
        head("Filters") + '<div class="iex-chips iex-filt">' + [b("filter", "None", "none"), b("filter", "Mono", "mono"), b("filter", "Warm", "warm"), b("filter", "Cool", "cool"), b("filter", "Soft", "soft"), b("filter", "Vivid", "vivid"), b("filter", "Sepia", "sepia"), b("filter", "Fade", "faded")].join("") + "</div>";
      else tabs.Adjust = head("Whole picture") + sl("abri", "Brightness", 40, 180) + sl("acon", "Contrast", 40, 180) + sl("asat", "Colour", 0, 200) +
        head("Filters") + '<div class="iex-chips iex-filt">' + [b("afilter", "None", "none"), b("afilter", "Mono", "mono"), b("afilter", "Warm", "warm"), b("afilter", "Cool", "cool"), b("afilter", "Soft", "soft"), b("afilter", "Vivid", "vivid"), b("afilter", "Sepia", "sepia"), b("afilter", "Fade", "faded")].join("") + "</div>" +
        row(b("a-rs", "Reset"));
      const names = Object.keys(tabs);
      const body = '<div class="iex-main"><div class="iex-stage"></div><div class="iex-side">' +
        names.map((n, i) => '<div class="iex-panel" data-tab="' + n + '">' + tabs[n] + "</div>").join("") +
        '<div class="iex-tabs">' + names.map(n => '<button type="button" data-go="' + n + '">' + IEX_ICONS[n] + "<span>" + (o.blank && n === "Picture" ? "Background" : n) + "</span></button>").join("") + "</div></div></div>";
      let tab = o.draw ? "Draw" : "Picture", seen = null, saved = false;
      const hide = { mode: "blocks", shape: "box", str: 4, c: "#000000" };
      const w = modal({ title: o.blank ? o.title : "Advanced", body, sticky: true, over: true, ownSlide: true, onClose: () => { removeEventListener("resize", lay); if (watch) watch.disconnect(); penOn = () => false; adv = null; view.prepend(cv); syncSl(); syncText(); draw(); if (o.blank && !saved) m.close(false); } });
      w.el.classList.add("iex-wrap");
      // starting from nothing, the background is the first thing to choose
      if (o.blank) { const hs = [...w.body.querySelectorAll('[data-tab="Picture"] h4')].filter(x => /^(Solid|Gradient)/.test(x.textContent)); hs[0].parentNode.prepend(...hs.flatMap(h => [h, h.nextElementSibling])); }
      // the first background square is the photo itself
      const own = w.body.querySelector(".iex-own");
      if (own) { const c = document.createElement("canvas"), k = Math.max(92 / im.naturalWidth, 92 / im.naturalHeight); c.width = c.height = 92;
        try { c.getContext("2d").drawImage(im, 46 - im.naturalWidth * k / 2, 46 - im.naturalHeight * k / 2, im.naturalWidth * k, im.naturalHeight * k); own.style.backgroundImage = "url(" + c.toDataURL("image/jpeg", 0.8) + ")"; } catch (e) {} }
      // each heading and what belongs to it sits in its own card
      w.body.querySelectorAll(".iex-panel h4").forEach(h => {
        const card = document.createElement("div"); card.className = "iex-grp";
        h.before(card); card.appendChild(h);
        while (card.nextElementSibling && !card.nextElementSibling.matches("h4, .iex-photo, .iex-grp")) card.appendChild(card.nextElementSibling);
      });
      w.el.style.setProperty("--iex-grain", iexGrain());
      // made from nothing: there is no basic editor to go back to, so closing leaves straight away
      if (o.blank) { w.el.classList.add("iex-blank");
        const was = state(); w.dirty = () => state() !== was; }
      // the tallest seen at this width, so a keyboard opening doesn't count as turning the screen
      const tall = {};
      function lay(){ const wd = innerWidth; tall[wd] = Math.max(tall[wd] || 0, innerHeight); w.el.classList.toggle("iex-wide", wd >= 800 && wd > tall[wd]);
        // the tools stand down the left side when there is room, and lie along the bottom when not
        const tools = w.body.querySelector(".iex-tabs"), main = w.body.querySelector(".iex-main"), side = w.body.querySelector(".iex-side");
        if (w.el.classList.contains("iex-wide")) { if (tools.parentNode !== main) main.prepend(tools); } else if (tools.parentNode !== side) side.appendChild(tools);
        // upright, the item buttons head the tools, so no empty strip is held for them under the picture
        const item = w.body.querySelector(".iex-bar"), home = w.el.classList.contains("iex-wide") ? w.body.querySelector(".iex-stage") : side;
        if (item && item.parentNode !== home) { if (home === side) side.prepend(item); else home.appendChild(item); }
      }
      lay(); addEventListener("resize", lay);
      const hd = w.el.querySelector(".sh-head"), tb = (cls, label, title, fn) => { const x = document.createElement("button"); x.type = "button"; x.className = "btn sm " + cls; x.textContent = label; x.title = title; x.onclick = fn; return x; };
      const bUndo = tb("iex-undo", "", "Undo", () => step(-1)), bRedo = tb("iex-redo", "", "Redo", () => step(1));
      bUndo.innerHTML = pceTurn(); bRedo.innerHTML = pceTurn(true);
      bUndo.setAttribute("aria-label", "Undo"); bRedo.setAttribute("aria-label", "Redo");
      if (o.blank) hd.prepend(tb("iex-basic", "Cancel", "Leave without saving", () => { if (w.dirty()) askDiscard().then(ok => { if (ok) w.close(); }); else w.close(); }));
      else hd.prepend(tb("iex-basic", "‹ Basic", "Back to the basic editor", () => w.close()));
      hd.append(bUndo, bRedo, tb("iex-done pri", "Done", "Save the picture", done));
      const $ = x => w.body.querySelector(x), $$ = x => [...w.body.querySelectorAll(x)];
      // the picture itself moves in here, so a copy holds its place in the basic editor while that can still be seen
      const copy = o.blank ? null : cv.cloneNode();
      if (copy) { copy.removeAttribute("id"); copy.getContext("2d").drawImage(cv, 0, 0); cv.after(copy); }
      fullFade(w, o.blank ? (behind ? [behind] : []) : [m.el], () => { if (copy) copy.remove(); });
      $(".iex-stage").appendChild(cv);
      $(".iex-stage").insertAdjacentHTML("beforeend", bar("iex-bar"));
      lay();
      // an empty new card or icon says what can be added, until something is. A drawing needs no such help
      let start = null, watch = null;
      if (o.blank && !o.draw) {
        $(".iex-stage").insertAdjacentHTML("beforeend", '<div class="iex-start' + (o.clear ? " iex-sq" : "") + '"><div><b>Start your ' + (o.clear ? "icon" : "card") + '</b><i>Pick a background, then add something</i><p>' +
          [["Text", "Text"], ["Shapes", "Shape"], ["Stickers", "Sticker"], ["Draw", "Draw"]].map(a => '<button type="button" data-st="' + a[0] + '">' + IEX_ICONS[a[0]] + "<span>" + a[1] + "</span></button>").join("") + "</p></div></div>");
        start = $(".iex-start");
        start.onclick = e => { const x = e.target.closest("[data-st]"); if (!x) return; $('[data-go="' + x.dataset.st + '"]').click(); if (x.dataset.st === "Text") $('[data-a="text"]').click(); };
        // kept over the picture whatever size it is
        watch = new ResizeObserver(() => { if (cv.parentNode === start.parentNode) Object.assign(start.style, { left: cv.offsetLeft + "px", top: cv.offsetTop + "px", width: cv.offsetWidth + "px", height: cv.offsetHeight + "px" }); });
        watch.observe(cv); watch.observe($(".iex-stage"));
      }
      $(".iex-bar").onclick = e => { const x = e.target.closest("[data-o]"); if (!x) return; act(x.dataset.o); seen = sel() || null; sync(); draw(); commit(); };
      penOn = () => tab === "Draw";
      const kind = t => !t ? "" : t.type === "text" ? "text" : t.type === "sticker" ? "sticker" : t.type === "image" || t.type === "blur" ? t.type : "shape";
      const tabFor = { text: "Text", sticker: "Stickers", shape: "Shapes", image: "Shapes", blur: "Picture" };
      // the Text tab is open from the start, so with no words picked its controls set up the next ones
      const nt = { size: Math.round(H0 * 0.22), c: "#ffffff", b: true, o: true, box: false, font: "def", rot: 0 };
      const ahead = () => !sel() && tab === "Text";
      function sync(){
        const t = sel();
        // picking something on the picture opens the tab that edits it
        const fresh = t && t !== seen;
        if (fresh && tab !== "Draw") tab = tabFor[kind(t)];
        seen = t || null;
        $$(".iex-panel").forEach(p => p.classList.toggle("on", p.dataset.tab === tab));
        $$("[data-go]").forEach(x => x.classList.toggle("on", x.dataset.go === tab));
        $$(".iex-sel[data-for]").forEach(x => x.hidden = x.dataset.for !== kind(t) && !(x.dataset.for === "text" && tab === "Text"));
        const u = t || (ahead() ? nt : null);
        $(".iex-fadeopts").hidden = S.fade === "none";
        if (start) start.hidden = !!(S.items.length || S.strokes.length) || tab === "Draw";
        const boxed = !!t && t.type === "shape";
        $(".iex-stc").hidden = !t || t.type !== "sticker" || !t.k.startsWith("cut/");
        $(".iex-solid").hidden = !boxed; $('[data-row="th"]').hidden = boxed && t.look !== "line";
        $(".iex-inner").hidden = !boxed; $(".iex-wordopts").hidden = !boxed || !t.s;
        $('[data-row="fadeLen"]').hidden = S.fade === "all";
        $('[data-row="fitc"]').hidden = S.fit !== "colour";
        const bl = kind(t) === "blur" ? t : null;
        $('[data-row="bc"]').hidden = !bl || bl.mode !== "solid";
        $('[data-row="str"]').hidden = !!bl && bl.mode === "solid";
        const now = { afilter: S.afilter, fit: S.fit, fitc: S.fitc, filter: S.filter, look: boxed ? t.look || "badge" : null, tc: t ? t.tc || "" : null, fade: S.fade, fadec: S.fadec, bg: S.bg, mode: bl && bl.mode, shape2: bl && bl.shape, bc: bl && bl.c, tool: pen.tool, how: pen.how, font: u && u.font };
        $$("[data-a]").forEach(x => { const a = x.dataset.a; if (a in now) x.classList.toggle("on", String(now[a]) === x.dataset.v); else if (a === "b" || a === "o" || a === "box") x.classList.toggle("on", !!(u && u[a])); else if (a === "c") x.classList.toggle("on", x.dataset.v === (tab === "Draw" ? pen.c : u && u.c)); });
        const val = { abri: S.abri, acon: S.acon, asat: S.asat, fadeStr: S.fadeStr, fadeLen: S.fadeLen, zoom: Math.round((o.blank ? S.vz : S.zoom) * 100), bri: S.bri, con: S.con, sat: S.sat, w: pen.w, op: pen.op, size: u && u.size, th: t && t.th, rot: u && u.rot, sz: t && t.type === "sticker" ? Math.round(t.w) : null, s: u ? u.s || "" : "", ts: boxed ? t.ts || wordSize(t) : null, iw: boxed ? Math.round(t.w) : null, ih: boxed ? Math.round(t.h) : null, str: bl && bl.str };
        $$("[data-k]").forEach(x => { const v = val[x.dataset.k]; if (v !== undefined && v !== null && document.activeElement !== x) x.value = v; });
        $$(".iex-any").forEach(x => {
          const c = inUse(x.dataset.v), own = !!c && ![...x.parentNode.children].some(p => p !== x && p.dataset.v === c);
          x.classList.toggle("on", own); x.firstChild.style.background = own ? c : ""; x.firstChild.textContent = own ? "" : "+";
        });
        $$('.cw-add[data-a="cw"]').forEach(x => {
          const grad = x.dataset.v === "grad", on = S.bg === (grad ? -3 : -2);
          x.classList.toggle("on", on);
          x.firstChild.style.background = on ? (grad ? "linear-gradient(" + [135, 90, 180, 45][S.bgg[2]] + "deg," + S.bgg[0] + "," + S.bgg[1] + ")" : S.bgc) : "";
          x.firstChild.textContent = on ? "" : "+";
        });
        syncBar($(".iex-bar")); live();
        bUndo.disabled = !at && !(t && empty(t)); bRedo.disabled = at >= hist.length - 1;
        // the blur choices are at the foot of their tab
        if (fresh && bl) $('.iex-sel[data-for="blur"]').scrollIntoView({ block: "nearest" });
        else if (fresh && (tabFor[kind(t)] === "Shapes" || kind(t) === "sticker")) $('.iex-panel[data-tab="' + tabFor[kind(t)] + '"]').scrollTop = 0;
      }
      // what changes while a finger is still moving
      function live(){
        $$('[data-k="zoom"]').forEach(z => { if (document.activeElement !== z || drag) z.value = Math.round((o.blank ? S.vz : S.zoom) * 100); });
        const off = covered();
        if (!o.blank) { $(".pce-cover").hidden = !off; $$(".iex-photo > :not(.pce-cover)").forEach(x => { x.inert = off; }); }
        $$('[data-a="p-rs"]').forEach(x => { x.disabled = isAt(o.blank ? VIEW0 : PIC0); });
        const w2 = $('[data-a="a-rs"]'); if (w2) w2.disabled = isAt(ALL0);
        $('[data-a="wipe"]').disabled = !S.strokes.length;
        showVals(w.body);
      }
      const colour = c => { if (tab === "Draw") { pen.c = c; if (pen.tool === "eraser") pen.tool = "pen"; } else if (sel()) sel().c = c; else if (ahead()) nt.c = c; };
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
        if (k === "zoom") { if (o.blank) viewZoom(v / 100, centre); else zoomAt(v / 100, centre); }
        else if (["bri", "con", "sat", "abri", "acon", "asat", "fadeStr", "fadeLen"].includes(k)) S[k] = +v;
        else if (k === "w" || k === "op") pen[k] = +v;
        else if (k === "s") { if (!t && v && tab === "Text") addText(Object.assign({}, nt)); const u = sel(); if (u) { u.s = v; if (u.type === "text") { fitText(u); } } }
        else if (ahead() && (k === "size" || k === "rot")) nt[k] = +v;
        else if (t && k === "sz") t.w = t.h = +v;
        else if (t) { t[k === "iw" ? "w" : k === "ih" ? "h" : k] = +v; if (k === "str") hide.str = +v; if (k === "size") t.own = 1; }
        draw();
        // the word choices show as soon as there are words, so nothing moves under the next tap
        if (k === "s") sync(); else live();
      });
      w.body.addEventListener("change", e => { if (e.target.classList.contains("iex-file")) addPicture(e.target); else commit(); });
      // the colour in use where this plus sits: a side, shade or cover colour, or else the pen or the picked item
      const inUse = what => what === "bc" ? (sel() && sel().type === "blur" ? sel().c : hide.c) : what ? S[what] : tab === "Draw" ? pen.c : sel() ? sel().c : ahead() ? nt.c : null;
      function customColour(what){
        const t = sel(), was = inUse(what) || "#7c4dff", tool = pen.tool;
        const put = c => { if (what === "bc") { hide.c = c; if (t) t.c = c; } else if (what) S[what] = c; else colour(c); draw(); };
        pickColour({ colours: [was], onLive: c => put(c[0]) }).then(kept => { if (!kept) { put(was); pen.tool = tool; } sync(); draw(); commit(); });
      }
      // the wheel shows its colour on the picture as it is picked, and Cancel puts the old one back
      function customBg(grad){
        const was = [S.bg, S.bgc, S.bgg.slice()], now = S.bg === -2 ? [S.bgc] : S.bg === -3 ? S.bgg.slice(0, 2) : BGS[S.bg];
        const from = grad ? (now && now.length > 1 ? now.slice(0, 2) : S.bgg.slice(0, 2)) : [now && now.length === 1 ? now[0] : S.bgc];
        const live = (c, d) => { if (grad) { S.bg = -3; S.bgg = [c[0], c[1], d]; } else { S.bg = -2; S.bgc = c[0]; } draw(); };
        live(from, S.bgg[2]);
        pickColour({ colours: from, dir: S.bgg[2], onLive: live }).then(kept => { if (!kept) [S.bg, S.bgc, S.bgg] = was; draw(); commit(); });
      }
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
        if (go) { tab = go.dataset.go; const k = kind(sel()); if (tab === "Draw" || (k && tabFor[k] !== tab)) S.sel = -1; commit(); seen = sel() || null; sync(); draw(); return; }
        const x = e.target.closest("[data-a]"); if (!x) return;
        const a = x.dataset.a, v = x.dataset.v, t = sel();
        if (a === "cw") { customBg(v === "grad"); return; }
        if (a.startsWith("p-")) {
          const c = a.slice(2);
          if (c === "rl" || c === "rr") turnPic(c === "rl" ? -1 : 1);
          else if (c === "fl") flipPic();
          else Object.assign(S, o.blank ? VIEW0 : PIC0);
        }
        else if (a === "fit") { S.fit = v; S.ox = S.oy = 0; S.zoom = 1; S.bg = -1; }
        else if (a === "fitc" || a === "filter" || a === "afilter" || a === "fade" || a === "fadec") S[a] = v;
        else if (a === "a-rs") Object.assign(S, ALL0);
        else if (a === "bg") S.bg = +v;
        else if (a === "blur") addItem(Object.assign({ type: "blur", w: W0 * 0.3, h: H0 * 0.2 }, hide));
        // the last choice is used for the next one too
        else if (a === "mode" || a === "shape2" || a === "bc") { const key = a === "mode" ? "mode" : a === "bc" ? "c" : "shape"; if (t) t[key] = hide[key] = v; }
        else if (a === "text") addText(Object.assign({}, nt));
        else if (a === "shape") {
          const [sh, , w, h, c] = shapeOf(v);
          addItem(h ? { type: "shape", sh, w: H0 * w, h: H0 * h, c, th: 6, look: "badge", s: "" } : { type: sh, w: W0 * 0.3, h: 0, th: 6, c, rot: sh === "arrow" ? -25 : 0 });
        }
        else if (a === "look") { if (t) t.look = v; }
        else if (a === "tc") { if (t) t.tc = v; }
        else if (a === "more") {
          const open = x.getAttribute("aria-expanded") !== "true";
          x.setAttribute("aria-expanded", open); x.textContent = (open ? "− Fewer " : "+ More ") + v; x.closest(".iex-panel").classList.toggle("iex-all", open); return;
        }
        else if (a === "sticker") {
          const add = () => { addItem({ type: "sticker", k: v, c: x.dataset.c, w: H0 * 0.34, h: H0 * 0.34 }); draw(); commit(); };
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
        else if (a === "how") pen.how = v;
        else if (a === "wipe") S.strokes = [];
        else if (a === "any") { customColour(v); return; }
        else if (a === "c") colour(v);
        else if (a === "font") { if (t) t.font = v; else if (ahead()) nt.font = v; }
        else if (a === "b" || a === "o" || a === "box") { const u = t || (ahead() ? nt : null); if (u) u[a] = !u[a]; }
        draw(); commit();
      });
      // each brush button shows a stroke made with it
      [...w.body.querySelectorAll(".iex-brush")].forEach(btn => {
        const id = btn.dataset.v, x = btn.firstChild.getContext("2d"), c = BRUSHES.find(p => p[0] === id)[2];
        const pts = Array.from({ length: 25 }, (_, i) => [(24 + i * 152 / 24) / 200, (50 - Math.sin(i / 24 * Math.PI * 2) * 24) / 100]);
        const wide = { pen: 9, marker: 10, neon: 8, calli: 14, dash: 9, dots: 12, spray: 10, eraser: 7 }[id];
        if (id === "marker") x.globalAlpha = 0.55;
        strokeInk(x, { tool: id === "eraser" ? "pen" : id, c, w: id === "marker" ? wide : id === "eraser" ? 22 : wide, pts }, 200, 100, 1);
        // the eraser shows a gap rubbed through its stroke
        if (id === "eraser") { x.globalCompositeOperation = "destination-out"; strokeInk(x, { tool: "pen", c: "#000", w: 20, pts: [[0.56, 0.1], [0.44, 0.9]] }, 200, 100, 1); }
      });
      // each shape button shows the shape itself
      [...w.body.querySelectorAll(".iex-bdg")].forEach(btn => {
        const [sh, , bw, bh, c] = shapeOf(btn.dataset.v), x = btn.firstChild.getContext("2d"), k = Math.min(196 / (bw * 100), 122 / ((bh || 0.3) * 100));
        const t = bh ? { type: "shape", sh, w: bw * 100 * k, h: bh * 100 * k, c, look: "badge", th: 6 } : { type: sh, w: 170, h: 0, c, th: 12, rot: sh === "arrow" ? -25 : 0 };
        x.translate(110, 75); drawItem(x, 1, Object.assign({ x: 0, y: 0 }, t));
      });
      adv = { sync, live, close: () => w.close() };
      sync(); draw();
    }
    draw();
    // handles are drawn bigger on a small picture
    const sized = new ResizeObserver(() => { if (!cv.isConnected) { if (m.closed) sized.disconnect(); return; } const n = Math.max(1, W0 / (cv.clientWidth || W0)); if (Math.abs(n - small) > 0.02) { small = n; draw(); } });
    sized.observe(cv);
    hist[0] = state(); syncSl();   // as first drawn, or a tap that changed nothing would count as a change
    const asOpened = hist[0];
    m.dirty = () => state() !== asOpened;
    if (o.blank) {   // unseen, but it still takes the taps while the stickers are fetched
      m.el.style.opacity = 0; m.el.querySelector(".sheet").style.visibility = "hidden";
      behind = modals.length > 1 ? modals[modals.length - 2].el : null; if (behind) behind.classList.add("fpf-see");
      openAdvanced();
    }
  });
}
