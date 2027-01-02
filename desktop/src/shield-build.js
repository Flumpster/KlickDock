"use strict";
// Runs in a worker: fetches the lists, builds the engine and writes it to disk. A list that can't be had is left out this time,
// and with too little fetched the one from before stays.
const { workerData: W, parentPort } = require("worker_threads"), fs = require("fs");
const { FiltersEngine } = require("@ghostery/adblocker");
const get = async u => { try { const r = await fetch(u, { signal: AbortSignal.timeout(30000) }); return r.ok ? await r.text() : ""; } catch (e) { return ""; } };
(async () => {
  try {
    const [extras, ...texts] = await Promise.all([W.extras, ...W.lists].map(get)), had = texts.filter(Boolean).length;
    if (!had || (had < W.lists.length / 2 && fs.existsSync(W.file))) return parentPort.postMessage({ err: "Couldn’t fetch the lists" });
    const e = FiltersEngine.parse(texts.join("\n"), { enableCompression: true });
    if (extras) e.updateResources(extras, String(extras.length));
    fs.writeFileSync(W.file + ".tmp", e.serialize()); fs.renameSync(W.file + ".tmp", W.file);
    parentPort.postMessage({ ok: true, lists: had });
  } catch (e) { parentPort.postMessage({ err: e.message }); }
})();
