"use strict";
// Every shortcut in one place. On a Mac this is also the menu along the top of the screen, elsewhere it is never seen.
const { Menu, app } = require("electron");
function appMenu(K){
  const mac = process.platform === "darwin", t = () => K.tabs, item = (label, accelerator, click) => ({ label, accelerator, click: () => click() }), also = (a, click) => ({ label: a, accelerator: a, visible: false, acceleratorWorksWhenHidden: true, click: () => click() });
  return Menu.buildFromTemplate([
    ...(mac ? [{ role: "appMenu" }] : []),
    { label: "File", submenu: [item("New tab", "CmdOrCtrl+T", () => t().blank(false)), item("New private tab", "CmdOrCtrl+Shift+N", () => t().blank(true)), item("Open the last closed tab", "CmdOrCtrl+Shift+T", () => t().again()), item("Close tab", "CmdOrCtrl+W", () => { if (t().view === "pages") t().close(t().active); else if (mac) K.win.hide(); }), { type: "separator" }, item("Print", "CmdOrCtrl+P", () => t().act("print")), ...(mac ? [] : [{ role: "quit" }])] },
    { role: "editMenu" },
    { label: "View", submenu: [item("Library", "CmdOrCtrl+Shift+L", () => t().view === "library" ? t().show() : K.showLibrary()), item("Library beside the page", "CmdOrCtrl+B", () => K.dock()), item("Another page beside this one", "CmdOrCtrl+\\", () => t().panes.length > 1 && t().panes.length >= K.room() ? t().unsplit() : t().split()), item("Only this page", "CmdOrCtrl+Shift+\\", () => { while (t().panes.length > 1) t().unsplit(t().panes.find(p => p !== t().active)); }), { type: "separator" },
      item("Reload", "CmdOrCtrl+R", () => t().act("reload")), item("Reload everything", "CmdOrCtrl+Shift+R", () => t().act("hard")), item("Bigger", "CmdOrCtrl+Plus", () => t().act("in")), item("Smaller", "CmdOrCtrl+-", () => t().act("out")), item("Normal size", "CmdOrCtrl+0", () => t().act("same")), item("Full screen", mac ? "Ctrl+Cmd+F" : "F11", () => K.fullScreen()), item("Page tools", mac ? "Alt+Cmd+I" : "Ctrl+Shift+I", () => t().act("tools")), also("F5", () => t().act("reload")), also("CmdOrCtrl+=", () => t().act("in")), also("F12", () => t().act("tools"))] },
    { label: "Go", submenu: [item("Address", "CmdOrCtrl+L", () => { if (t().view !== "pages") t().show(); K.bar("focus"); }), item("Find", "CmdOrCtrl+F", () => K.find()), item("Save this page", "CmdOrCtrl+D", () => K.bar("dostar")), item("Back", mac ? "Cmd+Left" : "Alt+Left", () => t().act("back")), item("Forward", mac ? "Cmd+Right" : "Alt+Right", () => t().act("forward")), item("Next tab", "Ctrl+Tab", () => t().step(1)), item("Tab before", "Ctrl+Shift+Tab", () => t().step(-1)),
      ...[1, 2, 3, 4, 5, 6, 7, 8].map(n => also("CmdOrCtrl+" + n, () => { const x = t().all[n - 1]; if (x) t().pick(x.id); })), also("CmdOrCtrl+9", () => { const x = t().all.at(-1); if (x) t().pick(x.id); })] },
    ...(mac ? [{ role: "windowMenu" }] : [])
  ]);
}
module.exports = { appMenu };
