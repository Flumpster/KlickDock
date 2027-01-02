"use strict";
// The app's own files: the second copy of the library, own pictures, the locked private folder and the passwords.
// The same names and the same rules as MainActivity.kt and Vault.kt, so both can be compared side by side.
const fs = require("fs"), path = require("path");

const PIC_OK = /^[a-z0-9]{6,60}$/;
const LINKS = '"links":[{', NOTES = '"notes":[{';
const wait = ms => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms);

class Store {
  constructor(root){
    this.dir = path.join(root, "library"); this.pics = path.join(this.dir, "pics");
    fs.mkdirSync(this.pics, { recursive: true });
    this.jobs = []; this.soon = null;
  }
  at(n){ return path.join(this.dir, n); }

  // One at a time, in the order asked. What the page doesn't wait for is done a moment later, and anything that reads does the waiting ones first.
  later(kind, job){
    if (kind) this.jobs = this.jobs.filter(j => j.kind !== kind);   // only the newest copy of the library is worth writing
    this.jobs.push({ kind, job });
    if (!this.soon) this.soon = setImmediate(() => this.drain());
  }
  drain(){
    if (this.soon) { clearImmediate(this.soon); this.soon = null; }
    while (this.jobs.length) { const j = this.jobs.shift(); try { j.job(); } catch (e) { console.error("store", e.message); } }
  }

  // Written beside the old one and only then put in its place, so a power cut leaves one of the two whole.
  write(file, text){
    const tmp = file + ".tmp", fd = fs.openSync(tmp, "w");
    try { fs.writeFileSync(fd, text, "utf8"); fs.fsyncSync(fd); } finally { fs.closeSync(fd); }
    this.move(tmp, file);
  }
  // On Windows a virus scanner can hold a file for a moment
  move(from, to){
    for (let i = 0; ; i++) try { fs.renameSync(from, to); return; } catch (e) { if (i >= 5 || !["EPERM", "EACCES", "EBUSY"].includes(e.code)) { try { fs.unlinkSync(from); } catch (x) {} throw e; } wait(20 * (i + 1)); }
  }
  read(file){ try { return fs.readFileSync(file, "utf8"); } catch (e) { return ""; } }
  drop(file){ try { fs.unlinkSync(file); } catch (e) {} }

  // ---- the library ----
  saveMirror(json, allowEmpty){
    json = String(json);
    // an empty library never takes the place of a full one unless that was asked for. One with notes but no links is fine, as long as no links go with it
    if (!allowEmpty && !json.includes(LINKS) && (!json.includes(NOTES) || this.loadMirror().includes(LINKS))) return false;
    this.later("lib", () => this.writeMirror(json, allowEmpty));
    return true;
  }
  saveMirrorNow(json){ this.drain(); try { this.writeMirror(String(json), false); return true; } catch (e) { return false; } }
  writeMirror(json, allowEmpty){
    const cur = this.at("lib.json"), prev = this.at("lib.prev.json");
    const had = (() => { try { return fs.statSync(cur).size > 0; } catch (e) { return false; } })();
    if (had) fs.copyFileSync(cur, prev);
    this.write(cur, json);
    if (allowEmpty) this.drop(prev);
  }
  loadMirror(){
    this.drain();
    for (const n of ["lib.json", "lib.prev.json"]) { const t = this.read(this.at(n)); if (t) try { JSON.parse(t); return t; } catch (e) {} }
    return "";
  }
  keepCopy(json){ this.later("kept", () => json ? this.write(this.at("lib.kept.json"), String(json)) : this.drop(this.at("lib.kept.json"))); }
  keptCopy(){ this.drain(); return this.read(this.at("lib.kept.json")); }

  // ---- own pictures, recordings and files of notes, one file each ----
  picSave(name, text){
    if (!PIC_OK.test(name) || !text) return false;
    this.drain();
    try { this.write(path.join(this.pics, name), String(text)); return true; } catch (e) { return false; }
  }
  picLoad(names){
    this.drain();
    try {
      return String(names).split("\n").filter(n => PIC_OK.test(n) && fs.existsSync(path.join(this.pics, n))).map(n => n + "\t" + fs.readFileSync(path.join(this.pics, n), "utf8") + "\n").join("");
    } catch (e) { return "!"; }   // there, but it can't be read
  }
  picHas(names){ this.drain(); return String(names).split("\n").filter(n => PIC_OK.test(n) && fs.existsSync(path.join(this.pics, n))).join("\n"); }
  picTidy(keep){
    this.later("", () => {
      const names = new Set(String(keep).split("\n"));
      for (const n of ["lib.json", "lib.prev.json", "lib.kept.json"]) for (const m of this.read(this.at(n)).matchAll(/kp:([a-z0-9]+)/g)) names.add(m[1]);
      for (const f of fs.readdirSync(this.pics)) if (!names.has(f) && !(f.startsWith("p") && names.has("*"))) this.drop(path.join(this.pics, f));
    });
  }

  // ---- the private folder and the passwords, both already locked when they get here ----
  privMirror(sealed){ this.later("priv", () => sealed ? this.write(this.at("priv.txt"), String(sealed)) : this.drop(this.at("priv.txt"))); }
  privLoad(){ this.drain(); return this.read(this.at("priv.txt")); }
  vaultMirror(json){ this.drain(); try { if (json) this.write(this.at("vault.json"), String(json)); else this.drop(this.at("vault.json")); } catch (e) {} }
  vaultLoad(){ return this.read(this.at("vault.json")); }

  // ---- small things the app itself remembers ----
  get(name, other){ this.drain(); try { return JSON.parse(this.read(path.join(this.dir, "..", name + ".json"))); } catch (e) { return other; } }
  set(name, value){ this.later("set:" + name, () => this.write(path.join(this.dir, "..", name + ".json"), JSON.stringify(value))); }
}
module.exports = { Store };
