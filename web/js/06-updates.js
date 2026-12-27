"use strict";
// ---- version and update check (looks at the newest release on GitHub) ----
const REPO = "Flumpster/KlickDock";
const RELEASES_PAGE = "https://github.com/" + REPO + "/releases/latest";
let appVersion = "";
const verParts = v => { const m = String(v).trim().replace(/^v/i, "").match(/^(\d+)\.(\d+)(?:\.(\d+))?/); return m ? [+m[1], +m[2], +(m[3] || 0)] : null; };
function isNewer(a, b){
  const x = verParts(a), y = verParts(b);
  if (!x || !y) return false;
  for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] > y[i];
  return false;
}
function getAppVersion(){
  try { if (NATIVE && typeof Android.appVersion === "function") return Promise.resolve(Android.appVersion()).then(v => String(v || ""), () => ""); } catch (e) {}
  return Promise.resolve("");
}
// the newest test build sits on a branch of its own, and the message on that commit is its version
async function fetchTest(headers, signal){
  const api = "https://api.github.com/repos/" + REPO, opt = { headers, signal, cache: "no-store" };
  const get = async url => {
    const r = await fetch(url, opt);
    // no such branch yet
    if (r.status === 404 || r.status === 422) return null;
    if (!r.ok) {
      const e = new Error("http " + r.status);
      if ((r.status === 403 || r.status === 429) && r.headers.get("x-ratelimit-remaining") === "0") e.until = +r.headers.get("x-ratelimit-reset") * 1000;
      throw e;
    }
    return r.json();
  };
  const head = await get(api + "/commits/builds");
  if (!head) return { none: true };
  const tag = String((head.commit && head.commit.message) || "").trim();
  if (!verParts(tag)) throw new Error("bad tag");
  const assets = ["KlickDock.apk", "SHA256SUMS-android.txt"].map(name => ({ name, url: "https://raw.githubusercontent.com/" + REPO + "/" + head.sha + "/" + name }));
  return { tag, version: tag.replace(/^v/i, ""), page: "https://github.com/" + REPO + "/tree/builds", assets };
}
// the newest release, or with test set the newest test build
async function fetchLatest(test){
  const ctl = new AbortController(), timer = setTimeout(() => ctl.abort(), 9000);
  try {
    const headers = { Accept: "application/vnd.github+json" };
    if (test) return await fetchTest(headers, ctl.signal);
    const r = await fetch("https://api.github.com/repos/" + REPO + "/releases/latest", { headers, signal: ctl.signal, cache: "no-store" });
    if (r.status === 404) return { none: true };
    if (!r.ok) throw new Error("http " + r.status);
    const j = await r.json(), tag = String(j.tag_name || "");
    if (!verParts(tag)) throw new Error("bad tag");
    const page = String(j.html_url || "").startsWith("https://github.com/") ? String(j.html_url) : RELEASES_PAGE;
    const assets = (Array.isArray(j.assets) ? j.assets : []).map(a => ({ name: String(a.name || ""), url: String(a.browser_download_url || "") })).filter(a => a.url.startsWith("https://github.com/") || a.url.startsWith("https://api.github.com/"));
    return { tag, version: tag.replace(/^v/i, ""), page, assets };
  } finally { clearTimeout(timer); }
}
const hasApk = rel => rel.assets.some(a => /\.apk$/i.test(a.name));
const canSelfUpdate = () => !!(NATIVE && typeof Android.updateStart === "function" && typeof Android.updateStatus === "function");

// One dialog that is redrawn as the update moves along, so the progress bar fills in place and never jumps.
let updM = null;
function updView(o){
  if (!updM || updM.closed) {
    updM = modal({ title: "", sticky: true, focus: false, body: '<p id="uText" class="muted" style="margin:6px 0 8px"></p><div class="pgrow" id="uBarRow"><div class="bar" id="uBar"><i></i></div></div>', actions: [] });
  }
  const m = updM;
  m.el.querySelector("h2").textContent = o.title;
  m.body.querySelector("#uText").textContent = o.text;
  const row = m.body.querySelector("#uBarRow"), bar = m.body.querySelector("#uBar");
  row.hidden = o.pct == null;
  bar.classList.toggle("ind", o.pct != null && o.pct < 0);
  bar.firstElementChild.style.width = o.pct != null && o.pct >= 0 ? Math.min(100, o.pct) + "%" : "";
  const sig = JSON.stringify([o.ok, o.no]);
  if (m._sig !== sig) {
    m._sig = sig;
    const acts = [];
    if (o.no && o.no !== "Close") acts.push({ label: o.no, keep: true, fn: () => { if (o.onNo) o.onNo(); } });
    if (o.ok) acts.push({ label: o.ok, cls: "pri", keep: true, fn: () => { if (o.onOk) o.onOk(); } });
    m.setActions(acts);
  }
  m._o = o;
  // the cross does what this view's Close would have, so an install carrying on doesn't bring the window back
  m.el.querySelector("[data-x]").onclick = () => { const cur = m._o; if (cur.onNo) cur.onNo(); else m.close(); };
  // the buttons call whichever handlers belong to the latest view
  [...m.foot.children].forEach((b, i) => { const isOk = o.ok && i === m.foot.children.length - 1; b.onclick = () => { const cur = m._o; if (isOk) { if (cur.onOk) cur.onOk(); } else if (cur.onNo) cur.onNo(); }; });
}
function updHide(){ if (updM && !updM.closed) updM.close(); updM = null; }
async function runUpdate(rel){
  const file = rel.assets.find(a => /\.apk$/i.test(a.name));
  if (!canSelfUpdate()) { openExternal(rel.page); return; }
  if (!file) { updHide(); modal({ title: "Not ready yet", body: '<p class="muted" style="margin:6px 0 8px">' + esc("The Android file for version " + rel.version + " isn’t on the release yet. Try again in a few minutes.") + '</p>', actions: [{ label: "OK", cls: "pri" }] }); return; }
  const sums = rel.assets.find(a => a.name.toLowerCase() === "sha256sums-android.txt");
  const mb = n => (n / 1048576).toFixed(1) + " MB";
  const status = async () => { const r = await Promise.resolve(Android.updateStatus()); return typeof r === "string" ? JSON.parse(r) : r; };
  const fail = msg => view({ title: "Update failed", text: msg, ok: "Try again", no: "Close", onOk: start, onNo: hide });
  const ready = () => view({ title: "Ready to install", text: "Version " + rel.version + " has been downloaded and checked.", ok: "Install now", no: "Later", onOk: install, onNo: hide });
  // Close really closes: the loops below stop, so the box does not come back by itself
  let dead = false;
  const view = o => { if (!dead) updView(o); };
  const hide = () => { dead = true; updHide(); };
  const cancel = () => { try { Android.updateCancel(); } catch (e) {} };
  // One bar for the whole update, from nothing to full. The download takes the first part, then installing carries on
  // from where it stopped. It never goes back and never turns into a scanning bar.
  let shown = 0;
  const go = (o, pct) => { shown = Math.max(shown, Math.min(100, pct)); view({ ...o, pct: shown }); };
  async function start(){
    if (!sums) { fail("This release has no fingerprint file for the download yet, so it can’t be checked. Try again in a few minutes."); return; }
    dead = false;
    shown = 0;
    go({ title: "Downloading update", text: "Starting…", no: "Cancel", onNo: cancel }, 0);
    try { await Promise.resolve(Android.updateStart(file.url, sums.url, file.name)); } catch (e) { fail(String(e && e.message || e)); return; }
    for (;;) {
      await sleep(250);
      if (dead) return;
      let s;
      try { s = await status(); } catch (e) { fail("The update stopped unexpectedly."); return; }
      if (s.phase === "downloading") go({ title: "Downloading update", text: s.total ? mb(s.received) + " of " + mb(s.total) : mb(s.received), no: "Cancel", onNo: cancel }, s.total ? s.received / s.total * 88 : 88 * (1 - Math.exp(-s.received / 2e7)));   // the download is the first 88 percent
      else if (s.phase === "done") { go({ title: "Installing update", text: "Checked. Handing it to Android…", no: "Close", onNo: hide }, 90); install(); return; }   // the download passed its check, so go straight to installing
      else if (s.phase === "idle") { hide(); return; }   // cancelled
      else { fail(s.error || "The download didn’t work."); return; }
    }
  }
  async function install(){
    dead = false;
    let r;
    try { r = String(await Promise.resolve(Android.updateInstall())); } catch (e) { r = "error:" + e; }
    if (r === "permission") view({ title: "One more step", text: "Android needs your OK first. Switch on “Allow from this source” in the screen that opened, then come back and tap Install now.", ok: "Install now", no: "Close", onOk: install, onNo: hide });
    else if (r.startsWith("error")) fail(r.slice(6) || "The update couldn’t be installed.");
    else if (r === "none") ready();
    else {
      go({ title: "Installing update", text: "Waiting for Android…", no: "Close", onNo: hide }, 92);
      for (let i = 0; i < 2400; i++) {   // up to 10 minutes; Android replaces and restarts the app when the install finishes
        await sleep(250);
        if (dead) return;
        let s; try { s = await status(); } catch (e) { return; }
        if (s.phase === "prompt") go({ title: "Installing update", text: "Follow the Android screen to finish installing.", no: "Close", onNo: hide }, shown);
        else if (s.phase === "done") { ready(); return; }   // the install screen was cancelled
        else if (s.phase === "error") { fail(s.error || "Android couldn’t install the update."); return; }
        else if (s.phase === "installed") { go({ title: "Updated", text: "The new version is installed.", no: "Close", onNo: hide }, 100); return; }
        else go({ title: "Installing update", text: "Waiting for Android…", no: "Close", onNo: hide }, shown + 0.15);   // creeps on slowly so it never looks stuck
      }
    }
  }
  start();
}

// a test build counts as newer than the release it is numbered from, and by its test number after that
const testNo = v => +((String(v).match(/-test\.(\d+)/) || [])[1] || 0);
const isNewerTest = (a, b) => isNewer(a, b) || (!isNewer(b, a) && testNo(a) > testNo(b));
async function newerTest(){
  try { const t = await fetchLatest(true); return !t.none && isNewerTest(t.version, appVersion) && hasApk(t) ? t : null; } catch (e) { return null; }
}
// a release numbered above the test goes straight on, so there is one install and not two
const releaseWins = (rel, test) => !rel.none && hasApk(rel) && isNewer(rel.version, test.version);
let latestRel = null;
let dvDemo = false;
function dvOn(){ try { return NATIVE ? !!Android.devMode() : dvDemo; } catch (e) { return false; } }
function dvSet(on){ dvDemo = on; if (NATIVE) nat("setDevMode", on); toast(on ? "Developer mode on" : "Developer mode off"); }
function dvBind(box){
  const sw = box.querySelector("#dvSwitch"), tog = sw.querySelector(".toggle");
  const show = on => { sw.classList.remove("dv-out"); sw.hidden = !on; tog.classList.toggle("on", on); sw.setAttribute("aria-checked", on); };
  let on = dvOn(), taps = 0, hide = 0;
  show(on);
  box.querySelector(".aboutHead > svg").addEventListener("click", () => { if (on || ++taps < 10) return; taps = 0; on = true; clearTimeout(hide); dvSet(true); show(true); });
  sw.onclick = () => {
    if (!on) return;
    on = false; dvSet(false);
    tog.classList.remove("on"); sw.setAttribute("aria-checked", false); sw.classList.add("dv-out");
    hide = setTimeout(() => show(false), 1300);
  };
}
function aboutSection(box){
  box.innerHTML = '<div class="aboutCard"><div class="aboutHead">' + LOGO + '<div class="aboutName"><b>KlickDock</b><span>' + esc(appVersion ? "Version " + appVersion : "Version unknown") + '</span></div><button class="dv-switch" id="dvSwitch" role="switch" hidden><span>Developer mode</span><i class="toggle"></i></button></div><div class="aboutUpd"><span id="verMsg">' + esc(updateNote()) + '</span><div class="aboutBtns"><button class="btn sm" id="verCheck">Check for updates</button><button class="btn sm pri" id="verGet"' + (latestRel ? "" : " hidden") + '>Update</button><span class="ab-when" id="abWhen" hidden></span></div></div></div>' +
    '<button class="btn" id="aboutTour" style="width:100%;margin-top:12px;justify-content:center;gap:8px">' + IC.star + 'Welcome tour</button>' +
    '<p class="muted ab-foot" style="font-size:13px;margin:14px 2px 0">Your links stay on this device unless you turn on <span class="ab-end">sync<span class="ab-stop ab-stop-p">.</span></span> <span class="ab-noads">No ads, no <span class="ab-end">tracking<span class="ab-stop">.</span></span></span><span class="ab-sign">Made by <button type="button" class="ab-link ab-who" id="abWho">Flump</button> with love &middot; <button type="button" class="ab-link ab-quiet" id="abCredits">Credits</button></span></p>';
  box.querySelector("#abCredits").onclick = showCredits;
  box.querySelector("#abWho").onclick = () => openExternal("https://flumpster.github.io/");
  const msg = box.querySelector("#verMsg"), chk = box.querySelector("#verCheck"), get = box.querySelector("#verGet");
  get.onclick = () => { if (latestRel) runUpdate(latestRel); };
  const when = box.querySelector("#abWhen");
  dvBind(box);
  box.querySelector("#aboutTour").onclick = () => { closeTopModal(); startIntro(); };
  chk.onclick = async () => {
    msg.textContent = "Checking…"; chk.disabled = true; when.hidden = true;
    try {
      let test = dvOn() && appVersion ? await newerTest() : null, full = null;
      if (test) { try { full = await fetchLatest(); } catch (e) {} if (full && releaseWins(full, test)) test = null; }
      const rel = test || full || await fetchLatest();
      if (test) { latestRel = test; msg.textContent = "Version " + test.version + " is available."; get.hidden = false; }
      else if (rel.none) msg.textContent = "No release has been published yet.";
      else if (!appVersion) { latestRel = rel; msg.textContent = "The newest release is " + rel.tag + "."; get.hidden = false; }
      else if (isNewer(rel.version, appVersion)) { if (canSelfUpdate() && !hasApk(rel)) { msg.textContent = "Version " + rel.version + " is being built. Try again in a few minutes."; } else { latestRel = rel; msg.textContent = "Version " + rel.version + " is available."; get.hidden = false; } }
      else { msg.textContent = "You’re up to date."; when.textContent = "Last checked " + checkedText(now()); when.hidden = false; }
    } catch (e) { msg.textContent = "Couldn’t reach GitHub. Check your internet connection and try again."; }
    chk.disabled = false;
  };
  chk.click();   // a quick check as soon as About opens
}
// "today at 23:12", for the About page
function checkedText(t){
  const d = new Date(t), two = n => String(n).padStart(2, "0");
  return "today at " + two(d.getHours()) + ":" + two(d.getMinutes());
}
// who made the built-in stickers
function showCredits(){
  const link = (u, t) => '<button type="button" class="ab-link" data-u="' + u + '">' + t + "</button>";
  const m = modal({ title: "Credits", over: true, tuck: true, body: '<p class="muted ab-credits">Stickies and Hand drawn stickers: ' + link("https://streamlinehq.com", "Free icons from Streamline") + ", " + link("https://creativecommons.org/licenses/by/4.0/", "CC BY 4.0") + ".<br><span class=\"ab-changed\">Colours and edges changed.</span></p>", actions: [{ label: "Done", cls: "pri" }] });
  m.body.querySelectorAll(".ab-link").forEach(b => { b.onclick = () => openExternal(b.dataset.u); });
}
function updateNote(){ return latestRel ? "Version " + latestRel.version + " is available." : "Checks GitHub for newer versions."; }
const LATER = "kd.updlater";
// Looks quietly a little after the app starts and again when it comes back to the front after an hour away.
let lastUpdCheck = 0;
async function atStart(attempt){
  attempt = attempt || 1;
  if (!NATIVE || !appVersion) return;
  const testing = dvOn();
  if (!testing && /-test/i.test(appVersion)) return;   // a test build never offers a release, the About page still checks on request
  let rel = testing ? await newerTest() : null;
  let isTest = !!rel;
  if (rel) { try { const full = await fetchLatest(); if (releaseWins(full, rel)) { rel = full; isTest = false; } } catch (e) {} }
  if (!rel) try { rel = await fetchLatest(); } catch (e) { if (attempt < 4) setTimeout(() => atStart(attempt + 1), 3000 * attempt); return; }   // the network may not be up yet
  lastUpdCheck = now();
  if (!isTest && (rel.none || !isNewer(rel.version, appVersion))) return;
  if (!hasApk(rel)) return;   // the release is up but the Android file isn't built yet, so say nothing until it is
  latestRel = rel;
  try { const l = JSON.parse(lsGet(LATER, "{}")); if (l.v === rel.version && now() - l.t < 864e5) return; } catch (e) {}
  for (let k = 0; modals.length && k < 120; k++) await sleep(1000);   // wait for any open box (like the copied link offer) to close
  if (modals.length) return;
  nat("hideBrowser");   // the box lives in the library, so a browser covering it steps aside (its tabs stay)
  // only tapping Later snoozes it, so a box that gets closed by something else doesn't hide the update
  const ans = await new Promise(res => modal({ title: "Update available", body: '<p class="muted" style="margin:6px 0 8px">' + esc("Version " + rel.version + " is ready. You have " + appVersion + ". Download it now?") + '</p>', cancelValue: false, onClose: v => res(v),
    actions: [{ label: "Later", value: "later" }, { label: "Download", cls: "pri", value: true }] }));
  if (ans === true) runUpdate(rel); else if (ans === "later") lsSet(LATER, JSON.stringify({ v: rel.version, t: now() }));
}
let hiddenAt = 0;
document.addEventListener("visibilitychange", () => {
  if (document.hidden) hiddenAt = now();
  else { const wait = dvOn() ? 6e4 : 36e5; if (hiddenAt && now() - hiddenAt > wait && now() - lastUpdCheck > wait && !(updM && !updM.closed)) atStart(); }
});
