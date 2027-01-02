"use strict";
// A new tab: the search box and the pinned links. The same page says so when a page couldn't be opened.
const m = $("m"); let sig = "";
const WHY = { "-105": "There is no site with this name. Check the spelling.", "-106": "You are offline.", "-102": "The site refused the connection.", "-118": "The site took too long to answer.", "-7": "The site took too long to answer.", "-137": "There is no site with this name. Check the spelling.", "-21": "The connection changed while the page was loading." };
UI.on("start", s => {
  const now = JSON.stringify([s.id, s.priv, s.bad, s.pins.map(p => [p.d, p.t, p.u, p.h, (p.i || "").length])]); if (now === sig) return; sig = now;
  m.className = s.priv ? "priv" : "";
  const big = el("div", "big", s.bad ? "" : s.priv ? ico("mask") : LOGO);
  if (s.bad) {
    const h = el("h1"), p = el("p"), b = el("button", "go"), cert = s.bad.code <= -200 && s.bad.code > -300;
    h.textContent = s.bad.why === "crash" ? "This page stopped working" : cert ? "This site can’t be trusted" : "This page didn’t open";
    p.textContent = s.bad.why === "crash" ? "It closed by itself. Trying again usually helps." : cert ? "Its certificate isn’t right, so someone could be listening in or pretending to be this site." : WHY[s.bad.code] || "Something went wrong (" + s.bad.why + ").";
    b.textContent = "Try again"; b.onclick = () => UI.send("continue", s.id); m.replaceChildren(h, p, b); return;
  }
  const f = el("form", "", ico("find")), i = el("input"); i.placeholder = s.priv ? "Search privately" : "Search or type an address"; i.spellcheck = false; i.autocomplete = "off"; f.append(i); f.onsubmit = e => { e.preventDefault(); if (i.value.trim()) UI.send("go", i.value, s.id); };
  m.replaceChildren(big, f);
  if (s.priv) { const p = el("p"); p.style.marginTop = "26px"; p.textContent = "Pages opened here leave no history, and their cookies are gone once the last private tab is closed."; m.append(p); return; }
  const g = el("div", "pins");
  s.pins.forEach(x => {
    const b = el("button", "pin", "<span></span><b></b>"), t = b.firstChild; b.lastChild.textContent = x.t; b.title = x.u; t.style.background = "hsl(" + (+x.h || 0) + " 42% 42%)";
    const letter = () => { t.className = ""; t.textContent = x.c; };
    if (/^https?:|^data:image\//.test(x.i)) { const g = el("img"); g.alt = ""; g.onerror = letter; g.src = x.i; if (!x.o) t.className = "small"; t.append(g); } else letter();
    b.onclick = () => UI.send("go", x.u, s.id); b.onauxclick = e => { if (e.button === 1) UI.send("go", x.u); }; g.append(b);
  });
  m.append(g);
});
UI.send("hello");
