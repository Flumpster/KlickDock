"use strict";
// The menus and the address suggestions, on a see-through page over everything else
const body = document.body, mac = UI.os === "darwin";
let sug = false;
UI.on("menu", (items, at) => {
  sug = false;
  const s = el("div", "sheet"); s.setAttribute("role", "menu");
  items.forEach((it, i) => {
    if (!it) { if (s.lastChild && s.lastChild.localName !== "hr") s.append(el("hr")); return; }
    const b = el("button", "mi" + (it.danger ? " bad" : ""), '<span class="ic">' + ico(it.icon) + "</span><b></b>"); b.setAttribute("role", "menuitem"); b.disabled = !!it.off; b.children[1].textContent = it.label;
    if (it.on) b.insertAdjacentHTML("beforeend", ico("tick")); else if (it.hint) { const h = el("i"); h.textContent = mac ? it.hint.replace("Ctrl ", "⌘").replace("Shift ", "⇧") : it.hint; b.append(h); }
    b.onclick = () => UI.send("choose", i); s.append(b);
  });
  if (s.lastChild && s.lastChild.localName === "hr") s.lastChild.remove();
  body.replaceChildren(s);
  const w = s.offsetWidth, h = s.offsetHeight, x = at.right ? at.x - w : at.x, y = at.y + h > innerHeight - 8 ? Math.max(8, at.right ? innerHeight - h - 8 : at.y - h > 8 ? at.y - h : innerHeight - h - 8) : at.y;
  s.style.left = Math.max(8, Math.min(innerWidth - w - 8, x)) + "px"; s.style.top = y + "px";
});
UI.on("suggest", (L, sel) => {
  sug = true;
  const s = el("div", "sug");
  L.forEach((x, i) => {
    const b = el("button", "sr" + (i === sel ? " on" : "") + (x.saved ? " kept" : ""), ico(x.saved ? "star" : "globe") + "<b></b><span></span>"); b.children[1].textContent = x.title || x.url; b.children[2].textContent = x.title ? x.url.replace(/^https?:\/\/(www\.)?/, "") : "";
    b.onpointerdown = e => { e.preventDefault(); UI.send("choose", i); }; s.append(b);
  });
  body.replaceChildren(s);
});
addEventListener("pointerdown", e => { if (!sug && !e.target.closest(".sheet")) UI.send("choose", -1); });
addEventListener("contextmenu", e => e.preventDefault());
addEventListener("blur", () => { if (!sug) UI.send("choose", -1); });
addEventListener("keydown", e => {
  if (sug) return;
  const L = [...document.querySelectorAll(".mi:not(:disabled)")], i = L.indexOf(document.activeElement);
  if (e.key === "Escape") UI.send("choose", -1);
  else if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); const n = L[(i + (e.key === "ArrowDown" ? 1 : i < 0 ? 0 : -1) + L.length) % L.length]; if (n) n.focus(); }
});
UI.send("hello");
