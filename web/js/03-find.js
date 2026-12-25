"use strict";
// ---- finding a card picture or an icon online: the site's own, icon sets, open photos or a web image search ----
const FIND_SETS = "logos,skill-icons,devicon,fluent-emoji-flat,flat-color-icons";   // the colourful sets
let findWaiting = null;   // the window that is waiting for a picture picked in the browser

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
  const words = o.priv ? { main: "", photos: "", web: "" } : { main: name, photos: title, web: title + (o.kind === "ico" ? " logo" : "") };
  const tabs = [["main", "Site & icons"], ["photos", "Photos"], ["web", "Web"]];
  let tab = "main", chosen = null, run = 0, siteFound = null, busy = false;
  // it opens over the edit window, so it takes that window's height and the edges stay where they were
  const under = modals.length ? modals[modals.length - 1].el.querySelector(".sheet").offsetHeight : 0;
  const m = modal({ title: "Find a picture", sticky: true, over: true, icon: IC.search,
    body: '<div class="seg full txt" id="fpTabs">' + tabs.map(([k, n]) => '<button type="button" data-t="' + k + '">' + n + '</button>').join("") + '</div>' +
      '<form class="fp-bar" id="fpBar"><input class="field" id="fpQ" type="search" autocomplete="off" autocapitalize="off" enterkeyhint="search" aria-label="Search words"><button class="btn" type="submit" aria-label="Search">' + IC.search + '</button></form>' +
      '<div class="fp-out" id="fpOut"></div>',
    actions: [{ label: "Use as card picture", cls: o.kind === "pic" ? "pri" : "", id: "fpPic", keep: true, fn: () => use("pic") }, { label: "Use as icon", cls: o.kind === "ico" ? "pri" : "", id: "fpIco", keep: true, fn: () => use("ico") }, { label: "Search the web", icon: IC.search, cls: "pri", id: "fpGo", keep: true, fn: () => { webGo(); return false; } }],
    onClose: () => { if (findWaiting === m) findWaiting = null; grow.disconnect(); } });
  // the window keeps one height on every tab. It grows when results need the room and stays that size
  const sheet = m.el.querySelector(".sheet"); sheet.classList.add("fp-sheet");
  let tall = 0;
  const hold = h => { if (h > tall) { tall = h; sheet.style.minHeight = "min(" + h + "px, 92dvh)"; } };
  hold(under);
  const grow = new ResizeObserver(() => hold(sheet.offsetHeight));
  grow.observe(sheet);
  const q = s => m.body.querySelector(s), out = q("#fpOut"), bar = q("#fpBar"), input = q("#fpQ");
  const lock = () => { const off = !chosen || busy; m.foot.querySelectorAll("#fpPic, #fpIco").forEach(b => { b.disabled = off; }); };
  const say = (t, into = out) => { into.innerHTML = '<p class="muted fp-say">' + esc(t) + '</p>'; };
  // each result: { show: thumbnail, get(): data URL, label }
  function group(into, heading, items, cls){
    if (!items.length) return;
    if (heading) { const h = document.createElement("div"); h.className = "fp-h"; h.textContent = heading; into.appendChild(h); }
    const g = document.createElement("div"); g.className = "fp-grid " + cls;
    items.forEach(it => {
      const b = document.createElement("button"); b.type = "button"; b.className = "fp-it";
      const im = document.createElement("img"); im.alt = it.label || "Picture"; im.loading = "lazy"; im.referrerPolicy = "no-referrer"; im.onerror = () => { b.remove(); }; im.src = it.show;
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
  // photos come from two free libraries at once, a page at a time
  const photosOpen = async (word, page) => {
    const r = await fpJson("https://api.openverse.org/v1/images/?page_size=20&mature=false&page=" + page + "&q=" + encodeURIComponent(word));
    return { more: page < (r.page_count || 0), list: (r.results || []).filter(x => x.url && x.thumbnail).map(x => ({ show: x.thumbnail, label: [x.creator, String(x.license || "").toUpperCase()].filter(Boolean).join(", "),
      get: async () => (await fpFetch(x.url)) || fpFetch(x.thumbnail) })) };
  };
  const photosWiki = async (word, page) => {
    const r = await fpJson("https://commons.wikimedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrnamespace=6&gsrlimit=40&gsroffset=" + (page - 1) * 40 + "&prop=imageinfo&iiprop=url&iiurlwidth=320&gsrsearch=" + encodeURIComponent("filetype:bitmap " + word));
    const found = Object.values((r.query && r.query.pages) || {}).sort((x, y) => x.index - y.index);
    return { more: !!r.continue, list: found.filter(x => x.imageinfo && x.imageinfo[0].thumburl).map(x => {
      const small = x.imageinfo[0].thumburl;
      return { show: small, label: String(x.title || "").replace(/^File:|\.[a-z0-9]+$/gi, ""), get: async () => (await fpFetch(small.replace("/320px-", "/960px-"))) || fpFetch(small) };
    }) };
  };
  async function loadPhotos(mine, word){
    let page = 0, grid = null, loading = false;
    let sources = [photosOpen, photosWiki];
    const more = document.createElement("p"); more.className = "muted fp-say fp-more"; more.textContent = "Loading more…";
    const near = () => m.body.scrollHeight - m.body.scrollTop - m.body.clientHeight < 400;
    const next = async () => {
      if (loading || mine !== run || !sources.length) return;
      loading = true; page++;
      if (grid) out.appendChild(more);
      const got = await Promise.allSettled(sources.map(f => f(word, page)));
      if (mine !== run) return;
      const lists = got.map(g => g.status === "fulfilled" ? g.value.list : []), list = [];
      for (let i = 0; i < Math.max(0, ...lists.map(l => l.length)); i++) lists.forEach(l => { if (l[i]) list.push(l[i]); });
      // a source with nothing further is left out of the next page
      sources = sources.filter((f, i) => got[i].status === "rejected" || got[i].value.more);
      const failed = got.length > 0 && got.every(g => g.status === "rejected");
      if (!grid) {
        if (!list.length) { say(failed ? "That search didn’t answer. Try again in a moment." : "No photos found. Try other words."); return; }
        out.innerHTML = "";
      }
      if (list.length) {
        const part = document.createElement("div"); group(part, "", list, "wide");
        if (grid) grid.append(...part.firstChild.children); else { grid = part.firstChild; out.appendChild(grid); }
      }
      more.remove(); loading = false;
      // a page that didn't answer is asked for again on the next scroll
      if (failed) page--;
      else if (near()) setTimeout(next, 0);
    };
    m.body.onscroll = () => { if (near()) next(); };
    say("Searching…");
    await next();
  }
  async function load(){
    const mine = ++run, at = tab, word = input.value.trim();
    chosen = null; lock(); out.innerHTML = ""; m.body.onscroll = null;
    if (at === "main") await loadMain(mine, word);
    else if (at === "web") say("Opens an image search in KlickDock’s browser. Press and hold a picture, then pick how to use it.");
    else {
      if (!word) { say("Type what to look for, then search."); return; }
      await loadPhotos(mine, word);
    }
  }
  function webGo(){
    const w = input.value.trim(); if (!w) { toast("Type what to look for"); return; }
    if (!NATIVE || typeof Android.pickPicture !== "function") { openExternal("https://duckduckgo.com/?iax=images&ia=images&q=" + encodeURIComponent(w)); return; }
    findWaiting = m; nat("pickPicture", w, !!o.priv);
  }
  function show(k){
    if (tab !== k) words[tab] = input.value;
    tab = k;
    q("#fpTabs").querySelectorAll("button").forEach(b => b.classList.toggle("on", b.dataset.t === k));
    input.value = words[k] || "";
    m.foot.querySelectorAll("#fpPic, #fpIco").forEach(b => { b.hidden = k === "web"; });
    m.foot.querySelector("#fpGo").hidden = k !== "web";
    bar.querySelector("button").hidden = k === "web";
    load();
  }
  async function use(kind){
    if (!chosen || busy) return false;
    busy = true; lock();
    let data = "";
    try { data = await chosen.get(); } catch (e) {}
    busy = false; if (m.closed) return false;
    lock();
    if (!data) { toast("That picture wouldn’t download. Try another"); return false; }
    m.close(); o.done(kind, data);
    return false;
  }
  m.use = (kind, data) => { m.close(); o.done(kind, data); };
  q("#fpTabs").onclick = e => { const b = e.target.closest("button"); if (b) show(b.dataset.t); };
  bar.onsubmit = e => { e.preventDefault(); input.blur(); if (tab === "web") webGo(); else load(); };
  show(tab);
  return m;
}
// the browser hands back the picture that was held and picked
function findPicked(kind, data){
  const m = findWaiting; findWaiting = null;
  if (!m || m.closed || !/^data:image\//.test(data)) { toast("The edit window was closed, so the picture wasn’t used"); return; }
  m.use(kind === "ico" ? "ico" : "pic", data);
}
