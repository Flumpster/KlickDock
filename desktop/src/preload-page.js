"use strict";
// Runs before every page and frame, in a world of its own that the page can't see into. It only hides ads and runs the rules' small scripts.
const { ipcRenderer, webFrame } = require("electron");
if (/^https?:$/.test(location.protocol)) {
  const first = ipcRenderer.sendSync("shield:first", location.href);
  if (first) {
    // one that fails must not take the others with it
    first.js.forEach(s => webFrame.executeJavaScript("try{" + s + "\n}catch(e){}").catch(() => {}));
    if (first.css) webFrame.insertCSS(first.css, { cssOrigin: "user" });
    const seen = { c: new Set(), i: new Set(), h: new Set() }; let more = { c: [], i: [], h: [] }, soon = 0;
    const add = (k, v) => { if (v && !seen[k].has(v)) { seen[k].add(v); more[k].push(v); } };
    const look = el => { if (el.nodeType !== 1) return; add("i", el.id); el.classList.forEach(c => add("c", c)); if (el.localName === "a") add("h", el.getAttribute("href")); };
    const ask = async () => {
      soon = 0; if (!more.c.length && !more.i.length && !more.h.length) return;
      const m = more; more = { c: [], i: [], h: [] };
      const r = await ipcRenderer.invoke("shield:rules", location.href, m).catch(() => null);
      if (r && r.css) webFrame.insertCSS(r.css, { cssOrigin: "user" });
    };
    const later = () => { if (!soon) soon = setTimeout(ask, 60); };
    const all = n => { look(n); if (n.querySelectorAll) n.querySelectorAll("[id],[class],a[href]").forEach(look); };
    const go = () => {
      all(document.documentElement); ask();
      new MutationObserver(L => { L.forEach(x => x.type === "attributes" ? look(x.target) : x.addedNodes.forEach(all)); later(); }).observe(document, { subtree: true, childList: true, attributes: true, attributeFilter: ["class", "id"] });
    };
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", go, { once: true }); else go();
  }
}
