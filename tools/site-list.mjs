// Packs the official public suffix list into web/js/00-sites.js. Run it now and then: node tools/site-list.mjs
// Give it a file name to use a copy already downloaded.
import fs from "node:fs";
import { domainToASCII } from "node:url";

const from = "https://publicsuffix.org/list/public_suffix_list.dat";
const text = process.argv[2] ? fs.readFileSync(process.argv[2], "utf8") : await (await fetch(from)).text();
if (!text.includes("===END ICANN DOMAINS===") || !text.includes("===END PRIVATE DOMAINS===")) throw new Error("That is not the whole list");

const rules = new Set(["fritz.box"]);   // not in the list: a home router's own name, with every device in the house under it
for (const line of text.split("\n")) {
  const r = line.trim().split(/\s/)[0];
  if (!r || r.startsWith("//")) continue;
  const [, sign, name] = r.match(/^(!|\*\.)?(.+)$/);
  const a = domainToASCII(name);
  if (!a || /[^a-z0-9.-]/.test(a)) throw new Error("Odd rule: " + r);
  rules.add((sign || "") + a);
}
const back = r => r.split(".").reverse().join(".");
const list = [...rules].sort((a, b) => back(a) < back(b) ? -1 : 1).join(" ");
const day = (text.match(/VERSION: (\S+)/) || [])[1] || new Date().toISOString().slice(0, 10);
fs.writeFileSync(new URL("../web/js/00-sites.js", import.meta.url),
`// Where one site ends and the next begins, so a login goes to all of a site's addresses and never to a stranger's.
// Made by tools/site-list.mjs from the Public Suffix List (${from}), version ${day}, plus fritz.box.
// This file is subject to the terms of the Mozilla Public License, v. 2.0. You can get a copy at https://mozilla.org/MPL/2.0/
// The Android side reads what is between the quotes, so keep it as one string.
const SITE_ENDS = "${list}";
`);
console.log(rules.size + " rules, version " + day);
