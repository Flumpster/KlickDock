"use strict";
// Note reminders while the app is open. One that came due while it was closed rings at the next start, for up to a day.
// The list is the one ntAlarms in 06-notes.js sends: id, at, rep, title, text.
const DAY = 864e5;
function nextAt(n, from){
  if (!n.at) return 0;
  if (!n.rep || n.at > from) return n.at;
  const a = new Date(n.at), at = k => {
    const d = new Date(a);
    if (n.rep === "day") d.setDate(a.getDate() + k); else if (n.rep === "week") d.setDate(a.getDate() + 7 * k);
    else { const mo = a.getMonth() + (n.rep === "month" ? k : 12 * k); d.setDate(1); d.setMonth(mo); d.setDate(Math.min(a.getDate(), new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate())); }
    return d.getTime();
  };
  let k = Math.max(0, Math.floor((from - n.at) / { day: DAY, week: 7 * DAY, month: 31 * DAY, year: 366 * DAY }[n.rep]) - 1);
  while (at(k) <= from) k++;
  return at(k);
}
class Alarms {
  constructor(store, ring){
    this.store = store; this.ring = ring; this.timer = null;
    const s = store.get("alarms", {}) || {};
    this.pub = s.pub || []; this.priv = s.priv || []; this.seen = Math.max(s.seen || Date.now(), Date.now() - DAY);
    this.plan();
  }
  set(kind, json){ let L; try { L = JSON.parse(json); } catch (e) { return; } this[kind === "priv" ? "priv" : "pub"] = Array.isArray(L) ? L : []; this.save(); this.plan(); }
  save(){ this.store.set("alarms", { pub: this.pub, priv: this.priv, seen: this.seen }); }
  // what has come due since the last look. A repeating one that was missed several times rings once
  due(now){ return this.pub.concat(this.priv).filter(n => { const t = nextAt(n, this.seen); return t > this.seen && t <= now; }); }
  plan(){
    clearTimeout(this.timer);
    const now = Date.now(), L = this.due(now);
    if (L.length || now - this.seen > 6e4) { this.seen = now; this.save(); }
    L.forEach(n => this.ring(n));
    // the clock can be changed and the computer can sleep, so it looks again at least every half minute while there is one to wait for
    const next = Math.min(...this.pub.concat(this.priv).map(n => nextAt(n, this.seen)).filter(t => t > now));
    if (next < Infinity) this.timer = setTimeout(() => this.plan(), Math.min(3e4, Math.max(50, next - now + 20)));
  }
}
module.exports = { Alarms, nextAt };
