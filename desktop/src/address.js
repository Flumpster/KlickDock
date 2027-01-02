"use strict";
// What was typed in the address box: an address or something to search for. The same rules as toUrl in BrowserView.kt.
function toUrl(input, search){
  const t = String(input || "").trim(); if (!t) return "";
  if (/^[a-z][a-z0-9+.-]*:\/\/./i.test(t)) return /^https?:/i.test(t) ? t : "";
  const host = t.split("/")[0].split("?")[0], find = () => String(search).replace("%s", encodeURIComponent(t));
  if (/^\d{1,3}(\.\d{1,3}){3}(:\d+)?$/.test(host) || /^localhost(:\d+)?$/i.test(host)) return "http://" + t;
  if (/^[a-z][a-z0-9-]*:\d{1,5}$/i.test(host)) return "http://" + t;   // a device on your own network, like nas:8080
  if (/^[^\s@/]+@[^\s@/]+$/.test(t) || /^[\d.,]+$/.test(host)) return find();   // an email address or a plain number
  return !t.includes(" ") && host.includes(".") && !/^\.|\.$|[:"'<>]/.test(host.replace(/:\d+$/, "")) ? "https://" + t : find();
}
const webUrl = u => { try { const x = new URL(u); return x.protocol === "http:" || x.protocol === "https:"; } catch (e) { return false; } };
const hostOf = u => { try { return new URL(u).hostname.replace(/^www\./, ""); } catch (e) { return ""; } };
module.exports = { toUrl, webUrl, hostOf };
