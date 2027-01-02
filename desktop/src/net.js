"use strict";
// Network jobs the library can't do itself because of cross-site limits. The same answers as Net.kt.
const TITLE = /^(404\s*($|[-–—|:])|404 not found|page not found|not found|error 404)|\b(error 404|404 (not found|error|page))\b|page not found|not found\s*\(#?404\)/i;
const TEXT = /(domain (name )?(is|may be) for sale|buy this domain|this domain (has expired|is parked)|parked (free|domain)|account (has been )?suspended|page (can(no|’|')t|could not) be found|page not found|site not found|there isn't a github pages site here|this page (isn(’|')t|is not) (available|found)|lost your way|this paste has been (deemed|removed)|not found \(#?404\))/i;
const NAMED = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " ", ndash: "–", mdash: "—", lsquo: "‘", rsquo: "’", ldquo: "“", rdquo: "”", hellip: "…", middot: "·", bull: "•", laquo: "«", raquo: "»", copy: "©", reg: "®", trade: "™", pound: "£", euro: "€", eacute: "é", egrave: "è", uuml: "ü", ouml: "ö", auml: "ä", szlig: "ß", ntilde: "ñ" };
const plain = s => String(s || "").replace(/<[^>]*>/g, "").replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e) => {
  if (e[0] !== "#") return NAMED[e] || NAMED[e.toLowerCase()] || m;
  const n = /^#x/i.test(e) ? parseInt(e.slice(2), 16) : +e.slice(1);
  try { return n ? String.fromCodePoint(n) : m; } catch (x) { return m; }
}).replace(/\s+/g, " ").trim();
function attr(tag, name){ const m = new RegExp("\\b" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", "i").exec(tag); return m ? m[2] || m[3] || m[4] || "" : null; }
const own = h => { h = h.toLowerCase(); if (h === "localhost" || /\.(local|lan|home\.arpa)$/.test(h) || (!h.includes(".") && !h.includes(":"))) return true; return /^(10|127)\.|^192\.168\.|^169\.254\.|^172\.(1[6-9]|2\d|3[01])\.|^100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\./.test(h); };
function abs(base, ref){
  if (!ref || !ref.trim()) return "";
  try { const u = new URL(ref.trim(), base); if (u.protocol === "http:" && !own(u.hostname)) u.protocol = "https:"; return /^https?:$/.test(u.protocol) ? u.href : ""; } catch (e) { return ""; }
}
const tags = (html, name) => html.match(new RegExp("<" + name + "\\s[^>]*>", "gi")) || [];
const titleOf = html => plain((/<title[^>]*>([\s\S]*?)<\/title>/i.exec(html) || [])[1]);

// pure: what a page says about itself
function metaFrom(html, url){
  const metas = tags(html, "meta"), of = (...keys) => { for (const k of keys) for (const m of metas) if (((attr(m, "property") || attr(m, "name") || "").toLowerCase()) === k) { const v = attr(m, "content"); if (v && v.trim()) return v; } return ""; };
  const rels = tags(html, "link").map(l => [(attr(l, "rel") || "").toLowerCase(), plain(attr(l, "href"))]).filter(x => x[0] && x[1]);
  const icon = rels.find(r => r[0].includes("apple-touch-icon")) || rels.find(r => r[0].split(/\s+/).includes("icon"));
  return { title: (plain(of("og:title", "twitter:title")) || titleOf(html)).slice(0, 300), desc: plain(of("og:description", "description", "twitter:description")).slice(0, 600),
    img: abs(url, plain(of("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src"))), icon: abs(url, icon && icon[1]) || abs(url, "/favicon.ico"), final: url };
}
function picturesFrom(html, url){
  const icons = new Set(), images = new Set(), add = (s, r) => { const u = abs(url, plain(r)); if (u && !/\.svg$/i.test(u.split("?")[0])) s.add(u); };
  tags(html, "link").forEach(l => { if (/icon/i.test(attr(l, "rel") || "")) add(icons, attr(l, "href")); });
  add(icons, "/apple-touch-icon.png"); add(icons, "/favicon.ico");
  tags(html, "meta").forEach(m => { const k = (attr(m, "property") || attr(m, "name") || "").toLowerCase(); if (/^og:image($|.*url$)|^twitter:image(:src)?$/.test(k)) add(images, attr(m, "content")); });
  for (const i of tags(html, "img")) {
    if (images.size >= 40) break;
    const w = parseInt(attr(i, "width"), 10); if (w < 48) continue;
    const src = attr(i, "src");
    add(images, attr(i, "data-src") || (src && !src.startsWith("data:") ? src : "") || (attr(i, "srcset") || "").trim().split(" ")[0].replace(/,$/, ""));
  }
  return { icons: [...icons].slice(0, 12), images: [...images].slice(0, 40) };
}
function readsAsGone(html){
  const text = plain(html.replace(/<(script|style|head|noscript)\b[\s\S]*?<\/\1>/gi, " ").replace(/<[^>]*>/g, " "));
  return TITLE.test(titleOf(html)) || (text.length <= 2000 && TEXT.test(text));
}

// request is Electron's net.request, handed in so this file can be tested without it
function makeNet(request, ua){
  function get(url, { ms = 10000, most = 300000, tooBig = false } = {}){
    return new Promise((ok, no) => {
      let now = url, moved = "", lasting = true, hops = 0, over = false;
      const r = request({ url, redirect: "manual", useSessionCookies: false });
      const end = (f, v) => { if (over) return; over = true; clearTimeout(t); try { r.abort(); } catch (e) {} f(v); };
      const t = setTimeout(() => end(no, new Error("Timed out")), ms + 4000);
      r.setHeader("User-Agent", ua()); r.setHeader("Accept", "text/html,application/xhtml+xml,*/*;q=0.8"); r.setHeader("Accept-Language", "en");
      r.on("redirect", (code, method, to) => {
        if (!/^https?:/i.test(to) || ++hops > 6) return end(no, new Error("Too many redirects"));
        now = to; if (code !== 301 && code !== 308) lasting = false; if (lasting) moved = to;
        r.followRedirect();
      });
      r.on("error", e => end(no, e));
      r.on("response", res => {
        const head = n => { const v = res.headers[n]; return String(Array.isArray(v) ? v[0] : v || ""); }, parts = []; let size = 0;
        const done = () => end(ok, { url: now, code: res.statusCode, moved, type: head("content-type"), body: Buffer.concat(parts) });
        res.on("data", c => { parts.push(c); size += c.length; if (size >= most) { if (tooBig) end(no, new Error("Picture too big")); else done(); } });
        res.on("end", done); res.on("error", e => end(no, e));
      });
      r.end();
    });
  }
  const words = r => {
    const cs = (/charset\s*=\s*["']?([\w-]+)/i.exec(r.type) || /<meta[^>]+charset\s*=\s*["']?([\w-]+)/i.exec(r.body.subarray(0, 4096).toString("latin1")) || [])[1];
    try { return new TextDecoder(cs || "utf-8").decode(r.body); } catch (e) { return r.body.toString("utf8"); }
  };
  const good = r => r.code >= 200 && r.code < 300, say = e => ({ err: String(e && e.message || "failed").slice(0, 80) });
  return {
    async fetchMeta(url){ try { const r = await get(url); if (!good(r)) return { err: "Answered " + r.code }; if (r.type && !/html|xml/i.test(r.type)) return { final: r.url, icon: abs(r.url, "/favicon.ico") }; return metaFrom(words(r), r.url); } catch (e) { return say(e); } },
    async fetchPictures(url){ try { const r = await get(url, { most: 800000 }); return good(r) ? picturesFrom(words(r), r.url) : { err: "Answered " + r.code }; } catch (e) { return say(e); } },
    async fetchImage(url){
      try {
        const r = await get(url, { ms: 12000, most: 6000000, tooBig: true }), type = r.type.split(";")[0].trim().toLowerCase();
        return !good(r) ? { err: "Answered " + r.code } : !type.startsWith("image/") ? { err: "Not a picture" } : { data: "data:" + type + ";base64," + r.body.toString("base64") };
      } catch (e) { return say(e); }
    },
    async checkLink(url){
      const t0 = Date.now();
      try {
        const r = await get(url, { ms: 6000, most: 200000 }), o = { code: r.code, final: r.url, ms: Date.now() - t0 };
        if (r.moved) o.moved = r.moved;
        if (r.code === 200 && /html/i.test(r.type) && readsAsGone(words(r))) o.doubt = true;
        return o;
      } catch (e) {
        const m = String(e && e.message || "");
        return /CERT|SSL/.test(m) ? { code: 0, cert: true, err: "Certificate problem" } : { code: 0, err: /NAME_NOT_RESOLVED/.test(m) ? "No such site" : /TIMED? ?_?OUT/i.test(m) ? "Timed out" : "Couldn’t connect" };
      }
    },
    async pwnedRange(prefix){
      if (!/^[0-9a-f]{5}$/i.test(prefix)) return { err: "bad" };
      try { const r = await fetchRange(request, prefix.toUpperCase()); return r.code === 200 ? { t: r.text } : { err: "code" }; } catch (e) { return say(e); }
    }
  };
}
// the 5 characters are all that is sent, padded replies hide how many match
function fetchRange(request, prefix){
  return new Promise((ok, no) => {
    const r = request({ url: "https://api.pwnedpasswords.com/range/" + prefix, useSessionCookies: false }), parts = [];
    const t = setTimeout(() => { r.abort(); no(new Error("Timed out")); }, 12000);
    r.setHeader("User-Agent", "KlickDock"); r.setHeader("Add-Padding", "true");
    r.on("error", e => { clearTimeout(t); no(e); });
    r.on("response", res => { res.on("data", c => parts.push(c)); res.on("end", () => { clearTimeout(t); ok({ code: res.statusCode, text: Buffer.concat(parts).toString("utf8") }); }); });
    r.end();
  });
}
module.exports = { makeNet, metaFrom, picturesFrom, readsAsGone, plain };
