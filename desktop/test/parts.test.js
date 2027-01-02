"use strict";
const test = require("node:test"), assert = require("node:assert"), fs = require("fs"), os = require("os"), path = require("path");
const L = require("../src/layout"), { Store } = require("../src/store"), { Box } = require("../src/box"), { toUrl } = require("../src/address"), N = require("../src/net");
const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), "kd-"));

test("every window size is filled exactly, nothing overlaps and no page is too narrow", () => {
  for (let w = 480; w <= 7680; w += 53) for (const dock of [null, true, false]) for (let n = 1; n <= 4; n++) for (const shares of [[], [1, 9, 1, 1], [50, 1, 1, 1]]) for (const dockW of [0, 100, 900, 5000]) {
    const panes = ["a", "b", "c", "d"].slice(0, n), active = panes[n - 1], r = L.layout(w, 900, { view: "pages", panes, active, dock, dockW, shares });
    const cols = [r.library, ...r.pages].filter(Boolean), why = JSON.stringify({ w, dock, n, shares, dockW, r });
    assert(r.pages.some(p => p.id === active), "the page in use is gone " + why);
    cols.forEach((c, i) => assert.equal(c.x, i ? cols[i - 1].x + cols[i - 1].w + L.GAP : 0, why));
    assert.equal(cols.at(-1).x + cols.at(-1).w, w, why);
    assert.equal(r.grips.length, cols.length - 1, why);
    if (r.pages.length > 1 || r.library) r.pages.forEach(p => assert(p.w >= L.PAGE_MIN - 2, why));
    if (r.library) assert(r.library.w >= L.DOCK_MIN, why);
  }
});
test("the library stays beside the page by itself only on very wide windows", () => {
  const at = (w, dock) => L.layout(w, 1000, { view: "pages", panes: ["a"], active: "a", dock });
  assert.equal(at(1366, null).library, null); assert.equal(at(1920, null).library, null);
  assert(at(2560, null).library); assert(at(1920, true).library); assert.equal(at(3440, false).library, null);
  assert.equal(at(700, true).library, null, "no room");
  assert(at(5120, null).library.w >= 900, "room for its side menu");
});
test("how many pages fit", () => {
  const room = w => L.roomFor(w, { dock: null });
  assert.deepEqual([900, 1366, 1920, 2560, 3440, 5120].map(room), [1, 2, 3, 4, 4, 4]);
});
test("a page on the whole screen", () => {
  const r = L.layout(1920, 1080, { view: "pages", panes: ["a", "b"], active: "a", full: "b" });
  assert.deepEqual(r.pages, [{ id: "b", x: 0, y: 0, w: 1920, h: 1080 }]); assert.equal(r.bar, 0);
});

test("the library's file copy", () => {
  const d = tmp(), s = new Store(d), full = '{"links":[{"id":1}],"notes":[]}', bare = '{"links":[],"notes":[]}', notes = '{"links":[],"notes":[{"id":1}]}';
  assert.equal(s.loadMirror(), "");
  assert(s.saveMirror(full)); assert.equal(s.loadMirror(), full);
  assert.equal(s.saveMirror(bare), false); assert.equal(s.saveMirror(notes), false); assert.equal(s.loadMirror(), full);
  assert(s.saveMirror(full.replace("1", "2"))); s.drain();
  fs.writeFileSync(path.join(d, "library/lib.json"), "{broken"); assert.equal(s.loadMirror(), full, "falls back to the one before");
  assert(s.saveMirror(bare, true)); assert.equal(s.loadMirror(), bare); assert(!fs.existsSync(path.join(d, "library/lib.prev.json")));
  assert(s.saveMirrorNow(full)); assert.equal(new Store(d).loadMirror(), full);
});
test("own pictures", () => {
  const s = new Store(tmp());
  assert(s.picSave("abc123", "data:one")); assert(s.picSave("pqr999", "two")); assert.equal(s.picSave("../../evil", "x"), false);
  assert.equal(s.picLoad("abc123\nzzz999\n../x"), "abc123\tdata:one\n"); assert.equal(s.picHas("abc123\nzzz999"), "abc123");
  s.saveMirror('{"links":[{"pic":"kp:used01"}]}'); s.picSave("used01", "x"); s.picSave("gone01", "x");
  s.picTidy("*"); assert.equal(s.picHas("abc123\nused01\ngone01\npqr999"), "used01\npqr999");
});
test("the private folder's lock", () => {
  const d = tmp(), safe = { isEncryptionAvailable: () => true, encryptString: t => Buffer.from("!" + t), decryptString: b => b.toString().slice(1), getSelectedStorageBackend: () => "gnome_libsecret" };
  const b = new Box(d, safe, true), k = b.seal("héllo");
  assert.match(k, /^k1\.[^.]+\.[^.]+$/); assert.equal(new Box(d, safe).open(k), "héllo");
  assert.equal(b.open(k.slice(0, -6) + "AAAAA="), ""); assert.equal(b.open("plain"), "");
  const bare = new Box(tmp(), { ...safe, getSelectedStorageBackend: () => "basic_text" }, true); assert.equal(bare.seal("x"), "");
  const bad = new Box(d, { ...safe, decryptString(){ throw new Error("no"); } }), was = fs.readFileSync(path.join(d, "box.key")); assert.equal(bad.seal("x"), ""); assert(was.equals(fs.readFileSync(path.join(d, "box.key"))), "a key that can't be read is left alone");
});
test("typed addresses", () => {
  const S = "https://s.test/?q=%s", u = t => toUrl(t, S);
  assert.equal(u("bbc.co.uk/news"), "https://bbc.co.uk/news"); assert.equal(u("192.168.1.5:8080"), "http://192.168.1.5:8080"); assert.equal(u("nas:8080/x"), "http://nas:8080/x");
  assert.equal(u("localhost:3000"), "http://localhost:3000"); assert.equal(u("localhosting"), "https://s.test/?q=localhosting");
  assert.equal(u("how tall is ben nevis"), "https://s.test/?q=how%20tall%20is%20ben%20nevis"); assert.equal(u("a@b.com"), "https://s.test/?q=a%40b.com"); assert.equal(u("3.14"), "https://s.test/?q=3.14");
  assert.equal(u("file:///etc/passwd"), ""); assert.equal(u("  "), "");
});
test("what a page says about itself", () => {
  const html = '<html><head><title>Plain &amp; simple</title><meta property="og:title" content="Caf&eacute; &#8211; menu"><meta content="Words" name="description"><meta property="og:image" content="/a.jpg?x=1&amp;y=2"><link rel="icon" href="i.png"><link rel="apple-touch-icon" href="/t.png"></head><body><img src="b.jpg"><img width=1 src="spacer.gif"><img src="c.svg"></body>';
  assert.deepEqual(N.metaFrom(html, "https://x.test/p/"), { title: "Café – menu", desc: "Words", img: "https://x.test/a.jpg?x=1&y=2", icon: "https://x.test/t.png", final: "https://x.test/p/" });
  const p = N.picturesFrom(html, "https://x.test/p/"); assert(p.icons.includes("https://x.test/p/i.png")); assert.deepEqual(p.images, ["https://x.test/a.jpg?x=1&y=2", "https://x.test/p/b.jpg"]);
  assert(N.readsAsGone("<title>404 Not Found</title>")); assert(!N.readsAsGone("<title>Hello</title><p>Fine</p>"));
});
test("reminders ring once, also after the computer slept through them", () => {
  const { Alarms, nextAt } = require("../src/alarms"), t = Date.UTC(2027, 0, 31, 12), day = 864e5;
  assert.equal(nextAt({ at: t }, 0), t); assert.equal(new Date(nextAt({ at: t, rep: "month" }, t + day)).getUTCDate(), 28); assert.equal(nextAt({ at: t, rep: "day" }, t + 10.5 * day), t + 11 * day);
  const s = new Store(tmp()), rang = [], now = Date.now();
  s.set("alarms", { pub: [{ id: "a", at: now - 5000, title: "A" }, { id: "old", at: now - 3 * day }, { id: "d", at: now - 9 * day - 4000, rep: "day" }], priv: [], seen: now - 3600e3 });
  const a = new Alarms(s, n => rang.push(n.id)); assert.deepEqual(rang, ["a", "d"]);
  a.set("pub", JSON.stringify([{ id: "a", at: now - 5000 }])); assert.equal(rang.length, 2, "not twice"); clearTimeout(a.timer);
});
