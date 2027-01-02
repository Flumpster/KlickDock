"use strict";
// The app's own pages come from klickdock://app (the library, straight out of web/) and klickdock://ui (the bar, menus and new tab page).
// What the library has saved belongs to the address klickdock://app, so that name must never change.
const fs = require("fs"), path = require("path");
const NAME = "klickdock";
const TYPES = { html: "text/html", js: "text/javascript", css: "text/css", json: "application/json", svg: "image/svg+xml", png: "image/png", webp: "image/webp", jpg: "image/jpeg", ico: "image/x-icon", woff2: "font/woff2", mp3: "audio/mpeg", txt: "text/plain" };
const PRIVILEGES = [{ scheme: NAME, privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, codeCache: true } }];

// The desktop's extra panels are put into the library here, so web/ stays exactly what the phone gets
const EXTRA_HEAD = '<link rel="stylesheet" href="desk/desk.css">\n</head>';
const EXTRA_END = '<script src="desk/desk.js"></script>\n</body>';
const withPanels = html => html.replace("</head>", () => EXTRA_HEAD).replace("</body>", () => EXTRA_END);

function fileFor(url, roots){
  const u = new URL(url); let p;
  try { p = decodeURIComponent(u.pathname); } catch (e) { return null; }
  if (p === "/") p = "/index.html";
  let root = roots[u.hostname]; if (!root) return null;
  if (u.hostname === "app" && p.startsWith("/desk/")) { root = roots.desk; p = p.slice(5); }
  const f = path.join(root, p);
  return f.startsWith(path.resolve(root) + path.sep) ? f : null;
}
function serve(session, roots){
  session.protocol.handle(NAME, async req => {
    const f = fileFor(req.url, roots);
    if (!f) return new Response("Not here", { status: 404 });
    try {
      let body = await fs.promises.readFile(f);
      if (f === path.join(roots.app, "index.html")) body = withPanels(body.toString("utf8"));
      return new Response(body, { headers: { "Content-Type": (TYPES[path.extname(f).slice(1).toLowerCase()] || "application/octet-stream") + (/\.(html|js|css|json|svg|txt)$/.test(f) ? "; charset=utf-8" : ""), "X-Content-Type-Options": "nosniff" } });
    } catch (e) { return new Response("Not here", { status: 404 }); }
  });
}
module.exports = { NAME, PRIVILEGES, serve, fileFor, withPanels };
