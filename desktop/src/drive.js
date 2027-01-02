"use strict";
// Google sign-in for Drive sync on a computer: the person's own browser opens, and Google sends the answer back to a door on this
// computer that is only open for that moment. Like DriveAuth.kt it only ever asks for the app's own hidden Drive folder.
// It needs a client of the type "Desktop app" from the same Google Cloud project as the phone's, or both would see different folders.
// Google treats the secret of such a client as not secret, but it stays out of the repository all the same: the build writes drive.json.
const crypto = require("crypto"), http = require("http"), fs = require("fs"), path = require("path");
const SCOPE = "https://www.googleapis.com/auth/drive.appdata";
const b64u = b => b.toString("base64url");

class Drive {
  constructor(root, box, openOutside){
    this.file = path.join(root, "drive.txt"); this.box = box; this.openOutside = openOutside; this.now = null; this.busy = null;
    try { this.id = JSON.parse(fs.readFileSync(path.join(__dirname, "drive.json"), "utf8")); } catch (e) { this.id = null; }
  }
  saved(){ try { return this.box.open(fs.readFileSync(this.file, "utf8")); } catch (e) { return ""; } }
  clear(token){ if (this.now && this.now.t === token) this.now = null; }
  async token(interactive){
    if (!this.id || !this.id.id) return { err: "Google sign-in isn’t set up on computers yet" };
    if (this.now && this.now.until > Date.now() + 60000) return { t: this.now.t };
    const keep = this.saved() || this.refresh;
    if (keep) { const r = await this.trade({ grant_type: "refresh_token", refresh_token: keep }); if (r.t || r.net) return r.t ? { t: r.t } : { err: "timeout" }; }
    if (!interactive) return { err: "signin" };
    this.busy = this.busy || this.signIn().finally(() => { this.busy = null; });
    return this.busy;
  }
  async trade(what){
    let r, j = {};
    try { r = await fetch("https://oauth2.googleapis.com/token", { method: "POST", body: new URLSearchParams({ client_id: this.id.id, client_secret: this.id.secret || "", ...what }), signal: AbortSignal.timeout(15000) }); j = await r.json(); } catch (e) { return { net: true }; }
    if (!r.ok) return r.status >= 500 ? { net: true } : {};
    this.now = { t: j.access_token, until: Date.now() + (j.expires_in || 3600) * 1000 };
    if (j.refresh_token) {
      this.refresh = j.refresh_token;   // without a keyring it is only kept until the app closes
      const s = this.box.seal(j.refresh_token); if (s) fs.writeFileSync(this.file, s, { mode: 0o600 });
    }
    return { t: j.access_token };
  }
  signIn(){
    return new Promise(done => {
      const verifier = b64u(crypto.randomBytes(48)), state = b64u(crypto.randomBytes(18));
      let back = "", timer = null;
      const srv = http.createServer(async (req, res) => {
        const u = new URL(req.url, "http://127.0.0.1");
        if (u.pathname !== "/" || u.searchParams.get("state") !== state) { res.writeHead(404); res.end(); return; }
        res.writeHead(200, { "Content-Type": "text/html; charset=utf-8", Connection: "close" });
        res.end("<!doctype html><title>KlickDock</title><body style='font:18px system-ui;background:#0f1115;color:#eef1f6;display:grid;place-items:center;height:90vh'>You can close this page and go back to KlickDock.");
        finish(u.searchParams.get("code") ? await this.trade({ grant_type: "authorization_code", code: u.searchParams.get("code"), code_verifier: verifier, redirect_uri: back }) : { err: "cancelled" });
      });
      const finish = r => { clearTimeout(timer); srv.close(); done(r.t ? { t: r.t } : { err: r.err || (r.net ? "timeout" : "Google sign-in failed") }); };
      srv.on("error", () => finish({ err: "Google sign-in failed" }));
      srv.listen(0, "127.0.0.1", () => {
        back = "http://127.0.0.1:" + srv.address().port;
        timer = setTimeout(() => finish({ err: "cancelled" }), 280000);
        this.openOutside("https://accounts.google.com/o/oauth2/v2/auth?" + new URLSearchParams({ client_id: this.id.id, redirect_uri: back, response_type: "code", scope: SCOPE, state, access_type: "offline", prompt: "consent", code_challenge_method: "S256", code_challenge: b64u(crypto.createHash("sha256").update(verifier).digest()) }));
      });
    });
  }
}
module.exports = { Drive };
