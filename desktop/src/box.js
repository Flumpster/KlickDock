"use strict";
// Locks the Private folder's saved links on this computer, like PrivBox.kt does on the phone. The same "k1.iv.data" shape.
// The key is random and kept locked by the system itself: DPAPI on Windows, the Keychain on a Mac, the desktop's keyring on Linux.
const crypto = require("crypto"), fs = require("fs"), path = require("path");
const TAG = "k1.";

class Box {
  constructor(root, safe, linux){ this.file = path.join(root, "box.key"); this.safe = safe; this.linux = linux; this.k = null; }
  // A Linux desktop without a keyring only hides the key with a fixed password, which protects nothing. The page is then told "couldn't"
  // and keeps working as it does on a phone without a key store.
  ready(){ try { return this.safe.isEncryptionAvailable() && !(this.linux && this.safe.getSelectedStorageBackend() === "basic_text"); } catch (e) { return false; } }
  key(make){
    if (this.k) return this.k;
    if (!this.ready()) return null;
    // a key that is there but can't be read is never replaced, that would lock the private folder for good
    if (fs.existsSync(this.file)) return this.k = Buffer.from(this.safe.decryptString(fs.readFileSync(this.file)), "base64");
    if (!make) return null;
    const k = crypto.randomBytes(32);
    fs.writeFileSync(this.file, this.safe.encryptString(k.toString("base64")), { mode: 0o600, flush: true });
    return this.k = k;
  }
  seal(plain){
    try {
      const k = this.key(true); if (!k) return "";
      const iv = crypto.randomBytes(12), c = crypto.createCipheriv("aes-256-gcm", k, iv);
      return TAG + iv.toString("base64") + "." + Buffer.concat([c.update(String(plain), "utf8"), c.final(), c.getAuthTag()]).toString("base64");
    } catch (e) { return ""; }
  }
  open(blob){
    try {
      blob = String(blob); if (!blob.startsWith(TAG)) return "";
      const p = blob.slice(TAG.length).split("."), k = this.key(false); if (p.length !== 2 || !k) return "";
      const d = Buffer.from(p[1], "base64"), c = crypto.createDecipheriv("aes-256-gcm", k, Buffer.from(p[0], "base64"), { authTagLength: 16 });
      c.setAuthTag(d.subarray(-16));
      return Buffer.concat([c.update(d.subarray(0, -16)), c.final()]).toString("utf8");
    } catch (e) { return ""; }
  }
}
module.exports = { Box };
