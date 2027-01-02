"use strict";
// Where everything in the window goes. Only sums, no Electron in here, so every window size can be checked by a test.
//
// The window is one row of columns under the bar:
//
//   library | page | page ...
//
// The library is the same page everywhere. Given the whole width it is the full library, given a narrow column it lays itself out
// like the phone, so "the library beside a page" needs no second version of anything.

const TABS_H = 42;      // the row with the tabs, also the window's title bar
const ADDR_H = 44;      // the address row, only there when a page is
const GAP = 6;          // between two columns, where they can be dragged
const MARK = 2;         // the line over the page in use, when there are several
const PAGE_MIN = 520;   // no page gets narrower than this because of a split
const DOCK_MIN = 340, DOCK_TOP = 1100;
const DOCK_FROM = 2200; // from this width the library stays beside the page unless it was closed
const MOST = 4;

const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

// How wide the library is beside a page before anyone has dragged it. From 3000 it has room for its tablet look, from 4600 for its side menu as well.
function dockWidth(w, wanted){
  const own = w >= 4600 ? 960 : w >= 3000 ? 620 : 420;
  return Math.round(clamp(wanted || own, DOCK_MIN, Math.max(DOCK_MIN, Math.min(DOCK_TOP, w - PAGE_MIN - GAP))));
}
// dock: true or false once it was chosen, null while it follows the window's width
const dockShown = (w, dock) => w >= DOCK_MIN + GAP + PAGE_MIN && (dock === true || (dock == null && w >= DOCK_FROM));
// how many pages fit side by side
function roomFor(w, o){
  const left = w - (dockShown(w, o.dock) ? dockWidth(w, o.dockW) + GAP : 0);
  return clamp(Math.floor((left + GAP) / (PAGE_MIN + GAP)), 1, MOST);
}

/*
  o.view    "library" or "pages"
  o.panes   the ids of the pages side by side, o.active the one in use
  o.shares  how wide each of them is against the others, same order as panes
  o.full    the id of a page (a video) that has asked for the whole screen
*/
function layout(w, h, o){
  const panes = (o.panes || []).slice(), at = Math.max(0, panes.indexOf(o.active));
  if (o.full && panes.includes(o.full)) return { bar: 0, library: null, pages: [{ id: o.full, x: 0, y: 0, w, h }], grips: [], room: 1, docked: false };
  if (o.view !== "pages" || !panes.length) return { bar: TABS_H, library: { x: 0, y: TABS_H, w, h: Math.max(0, h - TABS_H) }, pages: [], grips: [], room: roomFor(w, o), docked: false };
  const top = TABS_H + ADDR_H, high = Math.max(0, h - top), docked = dockShown(w, o.dock), room = roomFor(w, o), grips = [];
  let x = 0, library = null;
  if (docked) {
    const dw = dockWidth(w, o.dockW);
    library = { x: 0, y: top, w: dw, h: high }; x = dw + GAP;
    grips.push({ kind: "dock", x: dw, w: GAP });
  }
  // A narrower window shows fewer of them, always with the one in use. The others are only out of sight and come back with the room.
  let first = 0;
  if (panes.length > room) first = clamp(at - room + 1, 0, panes.length - room);
  const show = panes.slice(first, first + room), n = show.length, left = w - x - GAP * (n - 1);
  const raw = show.map((id, i) => { const s = (o.shares || [])[first + i]; return s > 0 ? s : 1; }), sum = raw.reduce((a, b) => a + b, 0);
  let ws = raw.map(s => left * s / sum);
  // one dragged very narrow takes its least from the widest ones
  if (left >= PAGE_MIN * n) for (let k = 0; k < n; k++) {
    const need = ws.map(v => Math.max(0, PAGE_MIN - v)), short = need.reduce((a, b) => a + b, 0);
    if (short < .5) break;
    const spare = ws.map(v => Math.max(0, v - PAGE_MIN)), all = spare.reduce((a, b) => a + b, 0);
    ws = ws.map((v, i) => need[i] ? PAGE_MIN : v - short * spare[i] / all);
  }
  const mark = n > 1 ? MARK : 0, pages = [];
  let end = x;
  show.forEach((id, i) => {
    const from = Math.round(end); end += ws[i];
    const to = i === n - 1 ? w : Math.round(end);
    pages.push({ id, x: from, y: top + mark, w: Math.max(0, to - from), h: Math.max(0, high - mark) });
    if (i < n - 1) { grips.push({ kind: "page", at: first + i, x: to, w: GAP }); end = to + GAP; }
  });
  return { bar: top, library, pages, grips, room, docked };
}

module.exports = { layout, dockWidth, dockShown, roomFor, TABS_H, ADDR_H, GAP, PAGE_MIN, DOCK_MIN, DOCK_TOP, DOCK_FROM, MOST };
