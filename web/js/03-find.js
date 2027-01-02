"use strict";
// ---- finding a card picture or an icon online: the site's own, icon sets, a search engine's pictures ----
const FIND_SETS = "logos,skill-icons,devicon,fluent-emoji-flat,flat-color-icons";   // the colourful sets
let findNow = null;   // the window that is open, which hears what was tapped in the results
const FIND_PICS = {   // each engine's picture results
  ddg: "https://duckduckgo.com/?iax=images&ia=images&q=",
  brave: "https://search.brave.com/images?q=",
  google: "https://www.google.com/search?udm=2&q=",
  bing: "https://www.bing.com/images/search?q=",
  startpage: "https://www.startpage.com/do/search?cat=images&q="
};

async function fpJson(url){
  const r = await fetch(url, { referrerPolicy: "no-referrer" });
  if (!r.ok) throw new Error("Answered " + r.status);
  return r.json();
}
const fpDataUrl = blob => new Promise((ok, no) => { const fr = new FileReader(); fr.onload = () => ok(String(fr.result)); fr.onerror = no; fr.readAsDataURL(blob); });
// a picture from another site as a data URL, so it can be cut and kept
async function fpFetch(url){
  if (NATIVE) { const r = await ask("fetchImage", [url], null, 30000); return r && r.data ? String(r.data) : ""; }
  try { const r = await fetch(url, { referrerPolicy: "no-referrer" }); return r.ok ? await fpDataUrl(await r.blob()) : ""; } catch (e) { return ""; }
}
// a card picture is saved as a JPEG, which would turn see-through parts black, so they get a plain backing first
async function fpBack(src){
  const im = await loadImg(src), w = im.naturalWidth || 512, h = im.naturalHeight || 512, pad = Math.round(Math.max(w, h) * .12);
  const c = document.createElement("canvas"); c.width = Math.max(w + pad * 2, Math.round((h + pad * 2) * 16 / 9)); c.height = h + pad * 2;
  const g = c.getContext("2d"); g.fillStyle = "#1e222b"; g.fillRect(0, 0, c.width, c.height);
  g.drawImage(im, (c.width - w) / 2, pad, w, h);
  return c.toDataURL("image/png");
}

// o: { kind: "pic" | "ico", url, title, priv, done(kind, dataUrl) }
function openFinder(o){
  let host = ""; try { host = new URL(o.url).hostname.replace(/^www\./, ""); } catch (e) {}
  const parts = host.split("."), name = parts.length > 2 && parts[parts.length - 2].length <= 3 ? parts[parts.length - 3] : parts.length > 1 ? parts[parts.length - 2] : host;
  const title = String(o.title || "").split(/\s[-–—|·:]\s/)[0].trim() || name;
  // a private link's name is never filled in, so nothing about it is sent anywhere unasked
  const words = o.priv ? { main: "", web: "" } : { main: name, web: title + (o.kind === "ico" ? " logo" : "") };
  const tabs = [["web", "Search"], ["main", "Site & icons"]];
  let tab = "web", chosen = null, run = 0, siteFound = null, busy = false;
  let eng = FIND_PICS[db.settings.picEngine] ? db.settings.picEngine : "ddg";   // this window's own choice, apart from the browser's
  let shownUrl = "", tapped = null, menu = null, placed = "", picked = null;
  const m = modal({ title: "Find a picture", sticky: true, over: true, icon: IC.search,
    body: '<div class="seg full txt" id="fpTabs">' + tabs.map(([k, n]) => '<button type="button" data-t="' + k + '">' + n + '</button>').join("") + '</div>' +
      '<form class="fp-bar" id="fpBar"><button class="btn fp-eng" id="fpEng" type="button" aria-haspopup="menu"></button><input class="field" id="fpQ" type="search" autocomplete="off" autocapitalize="off" enterkeyhint="search" aria-label="Search words"><button class="btn" type="submit" aria-label="Search">' + IC.search + '</button></form>' +
      '<div class="fp-out" id="fpOut"></div>',
    // the one being edited always sits on the right
    actions: (o.only ? [o.kind] : o.kind === "pic" ? ["ico", "pic"] : ["pic", "ico"]).map(k => ({ label: k === "pic" ? "Use as card picture" : "Use as icon", cls: o.kind === k ? "pri" : "", id: k === "pic" ? "fpPic" : "fpIco", keep: true, fn: () => use(k) })),
    onClose: () => { if (findNow === ctl) findNow = null; nat("findClose"); if (picked) o.done(picked[0], picked[1]); } });
  m.el.querySelector(".sheet").classList.add("fp-sheet");   // one tall size on both tabs, so it never jumps
  const q = s => m.body.querySelector(s), out = q("#fpOut"), bar = q("#fpBar"), input = q("#fpQ");
  const lock = () => { const off = !chosen || busy; m.foot.querySelectorAll("#fpPic, #fpIco").forEach(b => { b.disabled = off; }); };
  const say = (t, into = out) => { into.innerHTML = '<p class="muted fp-say">' + esc(t) + '</p>'; };
  // each result: { show: thumbnail, get(): data URL, label }
  function group(into, heading, items, cls){
    if (!items.length) return;
    const h = heading ? document.createElement("div") : null;
    if (h) { h.className = "fp-h"; h.textContent = heading; into.appendChild(h); }
    const g = document.createElement("div"); g.className = "fp-grid " + cls;
    items.forEach(it => {
      const b = document.createElement("button"); b.type = "button"; b.className = "fp-it";
      const im = document.createElement("img"); im.alt = it.label || "Picture"; im.loading = "lazy"; im.referrerPolicy = "no-referrer"; // a picture that won't load goes, and takes its heading with it if it was the only one
      im.onerror = () => { const row = b.parentElement; b.remove(); if (row && !row.children.length) { if (h) h.remove(); row.remove(); } }; im.src = it.show;
      b.appendChild(im);
      if (it.label) { const s = document.createElement("small"); s.textContent = it.label; b.appendChild(s); }
      b.onclick = () => { chosen = it; out.querySelectorAll(".fp-it").forEach(x => x.classList.toggle("on", x === b)); lock(); };
      g.appendChild(b);
    });
    into.appendChild(g);
  }
  const remote = (url, extra) => Object.assign({ show: url, get: () => fpFetch(url) }, extra || {});
  // the site's own pictures, with the icon sets between its icons and its larger pictures
  async function loadMain(mine, word){
    const part = () => out.appendChild(document.createElement("div"));
    const top = part(), sets = part(), bottom = part();
    const site = async () => {
      if (!o.url || !NATIVE) return;
      if (!siteFound) {
        say("Looking on the site…", top);
        const r = await ask("fetchPictures", [o.url], null, 30000);
        if (mine !== run) return;
        if (r && !r.err) siteFound = r;
        top.innerHTML = "";
      }
      group(top, "From this site", ((siteFound && siteFound.icons) || []).map(u => remote(u)), "small");
      group(bottom, "Pictures on this site", ((siteFound && siteFound.images) || []).map(u => remote(u)), "wide");
    };
    const library = async () => {
      if (!word) { say("Type a name, then search the icon sets.", sets); return; }
      say("Searching the icon sets…", sets);
      try {
        const r = await fpJson("https://api.iconify.design/search?limit=64&prefixes=" + FIND_SETS + "&query=" + encodeURIComponent(word));
        if (mine !== run) return;
        const list = (r.icons || []).map(id => {
          const [set, icon] = String(id).split(":"), at = "https://api.iconify.design/" + encodeURIComponent(set) + "/" + encodeURIComponent(icon) + ".svg?height=512";
          return { show: at, label: icon.replace(/-/g, " "), get: async () => { try { const x = await fetch(at, { referrerPolicy: "no-referrer" }); return x.ok ? "data:image/svg+xml;charset=utf-8," + encodeURIComponent(await x.text()) : ""; } catch (e) { return ""; } } };
        });
        if (!list.length) { say("No icons by that name. Try one plain word.", sets); return; }
        sets.innerHTML = ""; group(sets, "Icon sets", list, "small");
      } catch (e) { if (mine === run) say("The icon sets didn’t answer. Try again in a moment.", sets); }
    };
    await Promise.all([site(), library()]);
  }
  // ---- the Search tab: the engine's own picture page, drawn by the app over this box ----
  const box = () => out.querySelector(".fp-web");
  const note = t => { const b = box(); if (b) b.innerHTML = '<p class="muted fp-say">' + esc(t) + '</p>'; };
  function loadWeb(word){
    out.innerHTML = '<div class="fp-web"></div>';
    if (!word) { note("Type what to look for, then search."); return; }
    if (!NATIVE || typeof Android.findOpen !== "function") { note(ENGINES[eng][0] + "’s pictures show here in the app."); return; }
    const url = FIND_PICS[eng] + encodeURIComponent(word);
    if (url !== shownUrl) {
      const accent = getComputedStyle(m.el.querySelector(".sheet")).getPropertyValue("--accent").trim();
      if (!nat("findOpen", url, !!o.priv, accent, o.kind === "pic")) { note("Searching from a private link needs a newer Android System WebView."); return; }
      shownUrl = url; tapped = null; placed = "";
      note("Searching…");   // shows until the app has the pictures ready
    }
    chosen = tapped; lock();
  }
  // the app is told where the box is, and to hide the results whenever something else is on top of it
  function place(){
    if (m.closed) return;
    let at = null;
    const b = tab === "web" && shownUrl && !menu ? box() : null;
    if (b) {
      const r = b.getBoundingClientRect(), t = document.querySelector("#toasts .toast:last-child");
      const low = t ? Math.min(r.bottom, t.getBoundingClientRect().top - 6) : r.bottom;
      const top = document.elementFromPoint(r.left + r.width / 2, r.top + 20);
      if (r.width > 50 && low - r.top > 50 && top && b.contains(top)) at = [r.left, r.top, r.width, low - r.top, innerWidth];
    }
    const key = String(at);
    if (key !== placed) { placed = key; if (at) nat("findPlace", ...at); else nat("findHide"); }
    requestAnimationFrame(place);
  }
  // ---- the engine button and its list ----
  const engBtn = q("#fpEng");
  const engShow = () => { engBtn.innerHTML = engIcon(eng) + IC.chev; engBtn.setAttribute("aria-label", "Search engine: " + ENGINES[eng][0]); };
  function shutMenu(){ if (menu) { menu.remove(); menu = null; } }
  async function openMenu(){
    if (menu) { shutMenu(); return; }
    // the results are drawn on top of the page, so a picture of them stands in while the list is open
    const b = box();
    if (b && placed && placed !== "null") {
      const shot = await new Promise(res => { ctl.shot = res; nat("findShot"); setTimeout(() => res(""), 400); });
      if (m.closed || menu) return;
      if (shot) b.innerHTML = '<img class="fp-shot" alt="" src="' + shot + '">';
    }
    menu = document.createElement("div"); menu.className = "fp-menu"; menu.setAttribute("role", "menu");
    Object.keys(FIND_PICS).forEach(k => {
      const i = document.createElement("button"); i.type = "button"; i.setAttribute("role", "menuitem");
      i.className = k === eng ? "on" : "";
      i.innerHTML = engIcon(k) + "<span>" + esc(ENGINES[k][0]) + "</span>";
      i.onclick = () => {
        shutMenu(); if (k === eng) return;
        eng = k; db.settings.picEngine = k; persist(); engShow(); load();
      };
      menu.appendChild(i);
    });
    bar.appendChild(menu);
  }
  engBtn.onclick = openMenu;
  m.el.addEventListener("click", e => { if (menu && !e.target.closest("#fpEng, .fp-menu")) shutMenu(); });
  async function load(){
    const mine = ++run, at = tab, word = input.value.trim();
    chosen = null; lock(); out.innerHTML = "";
    if (at === "main") await loadMain(mine, word);
    else loadWeb(word);
  }
  function show(k, wait){
    if (tab !== k) words[tab] = input.value;
    tab = k;
    q("#fpTabs").querySelectorAll("button").forEach(b => b.classList.toggle("on", b.dataset.t === k));
    input.value = words[k] || "";
    shutMenu(); engBtn.hidden = k !== "web";
    // the first search waits until the window is up, starting it sooner made the slide stutter
    if (wait) { const was = run; setTimeout(() => { if (!m.closed && run === was) load(); }, wait); } else load();
  }
  async function use(kind){
    if (!chosen || busy) return false;
    busy = true; lock();
    let data = "";
    try { data = await chosen.get(); } catch (e) {}
    busy = false; if (m.closed) return false;
    lock();
    if (!data) { toast("That picture wouldn’t download. Try another"); return false; }
    picked = [kind, data]; m.close();   // handed over once the window has slid away
    return false;
  }
  // a picture tapped in the results. The full one is tried first, then the small one that was on screen
  const ctl = findNow = {
    shot: null,
    sel(src, small){
      if (m.closed || tab !== "web") return;
      const get = async u => /^data:image\//.test(u) ? u : u ? fpFetch(u) : "";
      tapped = chosen = { get: async () => (await get(src)) || get(small) }; lock();
    }
  };
  q("#fpTabs").onclick = e => { const b = e.target.closest("button"); if (b) show(b.dataset.t); };
  bar.onsubmit = e => { e.preventDefault(); input.blur(); shutMenu(); load(); };
  engShow(); show(tab, 380); place();
  return m;
}
