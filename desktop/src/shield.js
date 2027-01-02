"use strict";
// The ad blocker for pages. The lists are the phone's own (AdBlock.kt), the matching is done by Ghostery's engine, which reads the same
// uBlock Origin and Adblock Plus rules. Building it takes seconds, so that is done in a worker and the finished engine is kept on disk.
const { Worker } = require("worker_threads"), { ipcMain } = require("electron"), fs = require("fs"), path = require("path");
const { FiltersEngine, Request } = require("@ghostery/adblocker");
const { parse } = require("tldts-experimental");

const U = "https://ublockorigin.github.io/uAssets/filters/", H = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/";
const LISTS = [U + "filters.min.txt", U + "badware.min.txt", U + "privacy.min.txt", U + "unbreak.min.txt", U + "quick-fixes.min.txt", U + "annoyances-others.txt", U + "annoyances-cookies.txt",
  "https://easylist.to/easylist/easylist.txt", "https://easylist.to/easylist/easyprivacy.txt", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", H + "pro.txt"]
  .concat(process.platform === "win32" ? H + "native.winoffice.txt" : process.platform === "darwin" ? H + "native.apple.txt" : []);
const EXTRAS = "https://raw.githubusercontent.com/ghostery/adblocker/master/packages/adblocker/assets/ublock-origin/resources.json";
const DAY = 864e5;
// pages that check you are human break when anything in them is missing
const HUMAN = /(^|\.)(challenges\.cloudflare\.com|hcaptcha\.com|recaptcha\.net|arkoselabs\.com|funcaptcha\.com|captcha-delivery\.com)$/;

class Shield {
  constructor(root, set, keep){
    this.file = path.join(root, "shield.bin"); this.set = set; this.keep = keep; this.engine = null; this.counts = new Map(); this.onCount = () => {};
    this.ready = this.load();
    ipcMain.handle("shield:rules", (e, u, more) => this.rules(e, u, more));
    ipcMain.on("shield:first", (e, u) => { try { e.returnValue = this.rules(e, u, null); } catch (x) { e.returnValue = null; } });
  }
  get on(){ return this.set.shield !== false; }
  turn(on){ this.set.shield = on; this.keep(); }
  // a site it was switched off for
  off(host){ host = String(host || "").replace(/^www\./, ""); return (this.set.shieldOff || []).includes(host); }
  flip(host){ host = host.replace(/^www\./, ""); const L = new Set(this.set.shieldOff || []); if (!L.delete(host)) L.add(host); this.set.shieldOff = [...L]; this.keep(); }
  works(host){ return this.on && !!this.engine && !this.off(host) && !HUMAN.test(host); }

  async load(){
    let age = Infinity;
    try { const b = await fs.promises.readFile(this.file); this.engine = FiltersEngine.deserialize(b); age = Date.now() - fs.statSync(this.file).mtimeMs; } catch (e) {}   // none yet, or from another version
    if (age > DAY) setTimeout(() => this.refresh(), this.engine ? 20000 : 0);
    setInterval(() => this.refresh(), DAY).unref();
  }
  refresh(lists){
    return this.work = this.work || new Promise(done => {
      const w = new Worker(path.join(__dirname, "shield-build.js"), { workerData: { lists: lists || LISTS, extras: EXTRAS, file: this.file } });
      w.once("message", m => { if (m.ok) try { this.engine = FiltersEngine.deserialize(fs.readFileSync(this.file)); } catch (e) { m = { err: e.message }; } this.last = m; });
      w.once("error", e => { this.last = { err: e.message }; });
      w.once("exit", () => { this.work = null; done(this.last); });
    });
  }
  // pageOf: the address of the tab a request belongs to
  guard(session, pageOf){
    session.webRequest.onBeforeRequest((d, go) => {
      if (!this.on || d.resourceType === "mainFrame" || !/^(https?|wss?):/.test(d.url)) return go({});
      const page = pageOf(d.webContentsId) || d.referrer || "", host = hostOf(page);
      if (!this.works(host) || HUMAN.test(hostOf(d.url))) return go({});
      let r; try { r = this.engine.match(Request.fromRawDetails({ requestId: String(d.id), type: KIND[d.resourceType] || "other", url: d.url, sourceUrl: (d.frame && webish(d.frame.url)) || page })); } catch (e) { return go({}); }
      if (r.redirect) { this.count(d.webContentsId); return go({ redirectURL: r.redirect.dataUrl }); }
      if (r.match) { this.count(d.webContentsId); return go({ cancel: true }); }
      go({});
    });
    session.webRequest.onHeadersReceived((d, go) => {
      if ((d.resourceType !== "mainFrame" && d.resourceType !== "subFrame") || !/^https?:/.test(d.url) || !this.works(hostOf(d.resourceType === "mainFrame" ? d.url : pageOf(d.webContentsId)))) return go({});
      let add; try { add = this.engine.getCSPDirectives(Request.fromRawDetails({ type: d.resourceType === "mainFrame" ? "main_frame" : "sub_frame", url: d.url, sourceUrl: d.url })); } catch (e) {}
      if (!add) return go({});
      const h = d.responseHeaders || {}, k = Object.keys(h).find(x => x.toLowerCase() === "content-security-policy") || "content-security-policy";
      go({ responseHeaders: { ...h, [k]: (h[k] || []).concat(add) } });
    });
  }
  count(id){ const n = (this.counts.get(id) || 0) + 1; this.counts.set(id, n); this.onCount(id, n); }
  clear(id){ this.counts.delete(id); this.onCount(id, 0); }
  // what to hide and which small scripts to run in a page, asked for by preload-page.js in each of its frames
  rules(e, u, more){
    const top = e.sender.getURL(), host = hostOf(u); if (!host || !this.works(hostOf(top) || host)) return null;
    const p = parse(u), base = { url: u, hostname: p.hostname || "", domain: p.domain || "" };
    const r = this.engine.getCosmeticsFilters(more ? { ...base, classes: strs(more.c), ids: strs(more.i), hrefs: strs(more.h), getBaseRules: false, getInjectionRules: false, getExtendedRules: false, getRulesFromHostname: false, getRulesFromDOM: true }
      : { ...base, classes: [], ids: [], hrefs: [], getBaseRules: true, getInjectionRules: true, getExtendedRules: true, getRulesFromHostname: true, getRulesFromDOM: false });
    return { css: r.styles || "", js: more ? [] : r.scripts || [] };
  }
}
const strs = a => (Array.isArray(a) ? a : []).filter(x => typeof x === "string").slice(0, 5000);
const hostOf = u => { try { return new URL(u).hostname; } catch (e) { return ""; } };
const webish = u => /^https?:/.test(u || "") ? u : "";
const KIND = { mainFrame: "main_frame", subFrame: "sub_frame", stylesheet: "stylesheet", script: "script", image: "image", font: "font", object: "object", xhr: "xmlhttprequest", ping: "ping", cspReport: "csp_report", media: "media", webSocket: "websocket" };
module.exports = { Shield, LISTS };
