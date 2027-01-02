// Makes web/js/06-logos.js, the logos the authenticator shows for sites that use codes.
// In an empty folder: npm i simple-icons @iconify-json/simple-icons @iconify-json/logos @iconify-json/token-branded, and clone github.com/2factorauth/twofactorauth into tfa.
// Then: node tools/logo-list.cjs <that folder> . web/js/06-logos.js
// The sets are CC0, the two from token-branded MIT. Icons marked hidden were taken out of their set at the owner's wish, so they are left out here too.
const fs=require("fs"),path=require("path"),zlib=require("zlib"),from=path.resolve(process.argv[2]),pick=x=>JSON.parse(fs.readFileSync(path.join(from,x)));
const S=pick("node_modules/@iconify-json/simple-icons/icons.json"),D=pick("node_modules/simple-icons/data/simple-icons.json"),L=pick("node_modules/@iconify-json/logos/icons.json"),TFA=path.join(from,"tfa/entries");
// Only a long word, too small to read on a tile. These keep their colour and show their first letter
const WORDS=new Set("samsung qnap sony veeam sumologic kaspersky kinsta intuit asus caldotcom wyze zoom egnyte 500px britishairways synology activision ifttt okx g2a ionos odoo adyen gmx datto lenovo allegro uber".split(" "));
// Full colour ones that are too dark for a dark theme. They get a light tile there
const DARK=new Set("assembla-icon blossom bubble-icon bugsnag-icon deployhq-icon dreamhost heap-icon heroku-icon launchdarkly-icon luma-icon openai-icon survicate-icon unbounce-icon".split(" "));
const B=pick("node_modules/@iconify-json/token-branded/icons.json"),SYMBOL={"coinbase.com":"coinbase","gate.io":"gate-io"};
const nz=s=>String(s).toLowerCase().normalize("NFD").replace(/[^a-z0-9]/g,"");
const T={};(Array.isArray(D)?D:D.icons).forEach(i=>{T[i.slug||nz(i.title.replace(/\+/g,"plus").replace(/\./g,"dot").replace(/&/g,"and"))]=i});
const E=[];for(const d of fs.readdirSync(TFA))for(const f of fs.readdirSync(path.join(TFA,d))){const j=JSON.parse(fs.readFileSync(path.join(TFA,d,f)));for(const n in j)if((j[n].tfa||[]).includes("totp"))E.push({n,...j[n]})}
const by=new Map();for(const k in T)if(S.icons[k]&&!S.icons[k].hidden){by.set(nz(T[k].title),k);by.set(k,k)}
const bad=new Set(["bitcoin.de","fi.google.com","files.com","go.wepay.com","kit.edu","osu.edu","vapor.laravel.com"]);
const colour=new Set("microsoft-icon assembla-icon microsoft-azure balena bitbar blossom bubble-icon bugsnag-icon google-cloud-platform deployhq-icon dreamhost engine-yard-icon envoyer google-fit fogbugz-icon heap-icon heroku-icon kraken launchdarkly-icon linkedin-icon luma-icon mailjet-icon metamask-icon mist monday-icon onesignal openai-icon optimizely-icon podio poeditor rackspace-icon section-icon segment-icon slack-icon survicate-icon tableau-icon microsoft-teams teamwork-icon twilio-icon unbounce-icon xplenty zeplin".split(" "));
const mono={},col={},names={};const add=(e,k)=>{names[nz(e.n)]=k;names[e.domain]=k;(e["additional-domains"]||[]).forEach(d=>{names[d]=k})};
E.push(...["Gate.io|gate.io","Activision|activision.com","Sony|sony.com","Microsoft|microsoft.com","Meta|meta.com","Instagram|instagram.com","Google|google.com","Gmail|gmail.com","Xbox|xbox.com","Steam|steampowered.com","Apple|apple.com","X|x.com","Twitch|twitch.tv"].map(x=>({n:x.split("|")[0],domain:x.split("|")[1]})));
for(const e of E){if(SYMBOL[e.domain]){const c=SYMBOL[e.domain],i=B.icons[c];col[c]=[i.width||B.width||24,i.height||B.height||24,i.body];add(e,c);continue}const base=e.domain.split(".")[0];let k=by.get(nz(e.n))||by.get(nz(e.domain))||(!bad.has(e.domain)&&by.get(nz(base)));
 if(k){mono[k]=WORDS.has(k)?[T[k].hex]:[T[k].hex,(S.icons[k].body.match(/ d="([^"]+)"/)||[])[1]];add(e,k);continue}
 const c=[e.n.toLowerCase().replace(/[^a-z0-9]+/g,"-"),base].flatMap(x=>[x+"-icon",x]).find(x=>colour.has(x));if(c){const i=L.icons[c];col[c]=[i.width||L.width,i.height||L.height,i.body];add(e,c)}}
// the plain name of each brand too, as the list has some under a longer one
for(const k in mono){const t=nz(T[k].title);if(!(t in names))names[t]=k}for(const k in col){const t=nz(k.replace(/-icon$/,""));if(!(t in names))names[t]=k}
for(const k in col)if(DARK.has(k))col[k].push(1);
const out='"use strict";window.kdLogos='+JSON.stringify({mono,col,names});fs.writeFileSync(path.resolve(process.argv[3],process.argv[4]),out);
console.log("mono",Object.keys(mono).length,"colour",Object.keys(col).length,"file KB",(out.length/1024).toFixed(0),"zipped KB",(zlib.deflateRawSync(out,{level:9}).length/1024).toFixed(0));
