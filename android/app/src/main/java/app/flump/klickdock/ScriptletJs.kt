package app.flump.klickdock

/** Runs uBlock Origin style scriptlets (set-constant, abort-on-property-read and so on) at the start of a page. The list of calls for the site comes from AdBlock.js through the kdab bridge. */
object ScriptletJs {
    const val JS = """(function(){
if(window.__kdsl)return;
var cfg;try{cfg=JSON.parse(window.kdab&&kdab.js?kdab.js(location.hostname):"[]")}catch(e){cfg=[]}
if(!cfg||!cfg.length)return;
try{Object.defineProperty(window,"__kdsl",{value:1})}catch(e){window.__kdsl=1}
var noop=function(){},tf=function(){return true},ff=function(){return false};
function val(s){
 switch(s){case"undefined":return undefined;case"false":case"no":return s==="no"?"no":false;case"true":return true;case"yes":return"yes";case"null":return null;
 case"noopFunc":return noop;case"trueFunc":return tf;case"falseFunc":return ff;case"throwFunc":return function(){throw 0};
 case"emptyStr":case"":return"";case"emptyArr":return[];case"emptyObj":return{};case"noopPromiseResolve":return function(){return Promise.resolve({})};}
 if(/^-?\d+(\.\d+)?$/.test(s)){var n=+s;if(Math.abs(n)<=32767)return n}
 return s;
}
function rx(p){
 if(p===undefined||p==="")return null;
 var neg=false;if(p[0]==="!"){neg=true;p=p.slice(1)}
 var m=/^\/(.+)\/([gimsu]*)$/.exec(p),r;
 try{r=m?new RegExp(m[1],m[2].replace("g","")):null}catch(e){r=null}
 return{t:function(s){s=String(s);var ok=r?r.test(s):s.indexOf(p)>=0;return neg?!ok:ok}};
}
// walks a.b.c and calls leaf(owner,prop) as soon as the owner exists (waits with a setter when a link in the chain isn't there yet)
function chain(o,parts,i,leaf){
 var p=parts[i];
 if(i===parts.length-1){leaf(o,p);return}
 var cur;try{cur=o[p]}catch(e){}
 if(cur&&(typeof cur==="object"||typeof cur==="function")){chain(cur,parts,i+1,leaf);return}
 var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;
 var held=cur,was=d&&d.set,get=d&&d.get?d.get:function(){return held};
 try{Object.defineProperty(o,p,{configurable:true,enumerable:true,get:get,set:function(v){if(was)was.call(o,v);else held=v;var n=get.call(o);if(n&&(typeof n==="object"||typeof n==="function"))chain(n,parts,i+1,leaf)}})}catch(e){}
}
function prop(path,leaf){try{chain(window,path.split("."),0,leaf)}catch(e){}}
var S={};
S.setconstant=function(a){
 var v=val(a[1]===undefined?"":a[1]);
 prop(a[0],function(o,p){
  var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;
  try{Object.defineProperty(o,p,{configurable:true,enumerable:true,get:function(){return v},set:function(x){}})}catch(e){}
 });
};
S.aopr=function(a){
 var id="kd"+Math.random().toString(36).slice(2);
 prop(a[0],function(o,p){
  var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;
  var held=o[p];
  try{Object.defineProperty(o,p,{configurable:true,enumerable:true,get:function(){throw new ReferenceError(id)},set:function(v){held=v}})}catch(e){}
 });
 var oe=window.onerror;window.onerror=function(m){if(typeof m==="string"&&m.indexOf(id)>=0)return true;if(typeof oe==="function")return oe.apply(this,arguments)};
};
S.aopw=function(a){
 var id="kd"+Math.random().toString(36).slice(2);
 prop(a[0],function(o,p){
  var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;
  var held=o[p];
  try{Object.defineProperty(o,p,{configurable:true,enumerable:true,get:function(){return held},set:function(v){throw new ReferenceError(id)}})}catch(e){}
 });
 var oe=window.onerror;window.onerror=function(m){if(typeof m==="string"&&m.indexOf(id)>=0)return true;if(typeof oe==="function")return oe.apply(this,arguments)};
};
S.acs=function(a){
 var needle=rx(a[1]),ctx=rx(a[2]),id="kd"+Math.random().toString(36).slice(2);
 prop(a[0],function(o,p){
  var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;
  var held=o[p];
  function chk(){
   var s=document.currentScript;if(!s)return;
   var txt=s.textContent||"";if(s.src&&!txt)txt="";
   if(needle&&!needle.t(txt+" "+(s.src||"")))return;
   if(ctx&&!ctx.t(s.src||txt))return;
   throw new ReferenceError(id);
  }
  try{Object.defineProperty(o,p,{configurable:true,enumerable:true,get:function(){chk();return held},set:function(v){chk();held=v}})}catch(e){}
 });
 var oe=window.onerror;window.onerror=function(m){if(typeof m==="string"&&m.indexOf(id)>=0)return true;if(typeof oe==="function")return oe.apply(this,arguments)};
};
function timer(name){return function(a){
 // the delay is one number, not that number with a ! in front, or "from-to" with either end left out
 var needle=rx(a[0]),orig=window[name],dm=/^(!?)(\d*)(-?)(\d*)$/.exec(String(a[1]===undefined?"":a[1]).trim());
 function late(d){if(!dm||(!dm[2]&&!dm[4]))return true;d=+d||0;var ok=dm[3]?d>=+(dm[2]||0)&&(!dm[4]||d<=+dm[4]):d===+dm[2];return dm[1]?!ok:ok}
 window[name]=function(fn,d){
  try{var s=typeof fn==="function"?Function.prototype.toString.call(fn):String(fn);
   if((!needle||needle.t(s))&&late(d))return 0}catch(e){}
  return orig.apply(this,arguments);
 };
}}
S.nostif=timer("setTimeout");S.nosiif=timer("setInterval");
S.aeld=function(a){
 var type=rx(a[0]),needle=rx(a[1]),orig=EventTarget.prototype.addEventListener;
 EventTarget.prototype.addEventListener=function(t,h){
  try{var s=typeof h==="function"?Function.prototype.toString.call(h):(h&&h.handleEvent?Function.prototype.toString.call(h.handleEvent):"");
   if((!type||type.t(t))&&(!needle||needle.t(s)))return}catch(e){}
  return orig.apply(this,arguments);
 };
};
S.nowoif=function(a){
 var needle=rx(a[0]),orig=window.open;
 window.open=function(u){if(!needle||needle.t(u))return null;return orig.apply(this,arguments)};
};
function onDom(f){if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",f,{once:true});else f()}
function watch(f){onDom(function(){f();try{new MutationObserver(f).observe(document.documentElement,{childList:true,subtree:true,attributes:true})}catch(e){}})}
S.rc=function(a){var cls=(a[0]||"").split("|"),sel=a[1]||"."+cls[0];watch(function(){try{document.querySelectorAll(sel).forEach(function(e){cls.forEach(function(c){e.classList.remove(c)})})}catch(e){}})};
S.ra=function(a){var at=(a[0]||"").split("|"),sel=a[1]||"["+at[0]+"]";watch(function(){try{document.querySelectorAll(sel).forEach(function(e){at.forEach(function(c){e.removeAttribute(c)})})}catch(e){}})};
// writing text into scripts before they run, or emptying them
function nodeText(tag,needle,edit){
 var want=String(tag).toLowerCase();
 function one(n){
  try{var t=n.nodeType===3?"#text":n.nodeName.toLowerCase();if(t!==want||n===document.currentScript)return;
   var s=n.textContent;if(!s||(needle&&!needle.t(s)))return;var v=edit(s);if(v!==null&&v!==s)n.textContent=v}catch(e){}
 }
 function all(root){if(root.nodeType!==1&&root.nodeType!==3)return;one(root);if(root.querySelectorAll&&want!=="#text")root.querySelectorAll(want).forEach(one)}
 try{if(document.documentElement)all(document.documentElement);
  var mo=new MutationObserver(function(ms){for(var i=0;i<ms.length;i++)for(var j=0;j<ms[i].addedNodes.length;j++)all(ms[i].addedNodes[j])});
  mo.observe(document,{childList:true,subtree:true});
  addEventListener("load",function(){setTimeout(function(){mo.disconnect()},3000)},{once:true});
 }catch(e){}
}
function words(s){return String(s||"").split(/\s+/).filter(Boolean)}
function extra(a,from){var o={};for(var i=from;i+1<a.length;i+=2)o[a[i]]=a[i+1];return o}
S.rmnt=function(a){var o=extra(a,2),c=rx(o.condition);nodeText(a[0],rx(a[1]),function(s){return c&&!c.t(s)?null:""})};
S.rpnt=function(a){var o=extra(a,3),c=rx(o.condition),m=/^\/(.+)\/([gimsu]*)$/.exec(a[1]||""),p;
 try{p=m?new RegExp(m[1],m[2]):a[1]==="."?/^[\s\S]*$/:a[1]}catch(e){return}
 nodeText(a[0],null,function(s){if(c&&!c.t(s))return null;return s.replace(p,a[2]||"")})};
// "url:x method:GET" or a bare piece of the address
function reqTest(spec){
 var parts=words(spec).map(function(w){var m=/^(url|method|mode|type|credentials|body|cache|redirect|referrer):(.*)$/.exec(w);return m?{k:m[1],r:rx(m[2])}:{k:"url",r:rx(w==="*"?"":w)}});
 return function(q){for(var i=0;i<parts.length;i++){var p=parts[i];if(p.r&&!p.r.t(q[p.k]===undefined?"":q[p.k]))return false}return true};
}
function fetchInfo(args){var i=args[0],o=args[1]||{},q={url:String(i&&i.url!==undefined?i.url:i),method:"GET"};
 ["method","mode","credentials","cache","redirect","referrer","body"].forEach(function(k){var v=o[k]!==undefined?o[k]:i&&i[k];if(typeof v==="string")q[k]=v});return q}
S.nofetchif=function(a){
 if(!window.fetch||a[0]===undefined||a[0]==="")return;var hit=reqTest(a[0]),kind=a[1]||"";
 window.fetch=new Proxy(window.fetch,{apply:function(f,me,args){
  try{var q=fetchInfo(args);if(hit(q)){
   var body=kind==="emptyArr"?"[]":kind==="emptyObj"?"{}":"";
   var r=new Response(body,{status:200,statusText:"OK"});Object.defineProperty(r,"url",{value:q.url});return Promise.resolve(r)}}catch(e){}
  return Reflect.apply(f,me,args)}});
};
var xhrHooks=[];
function xhrHook(h){
 if(!xhrHooks.length){
  var X=XMLHttpRequest.prototype,open=X.open,send=X.send,info=new WeakMap();
  X.open=function(m,u){info.set(this,{method:String(m),url:String(u)});return open.apply(this,arguments)};
  X.send=function(){var q=info.get(this);if(q)for(var i=0;i<xhrHooks.length;i++){try{if(xhrHooks[i](this,q))return}catch(e){}}return send.apply(this,arguments)};
 }
 xhrHooks.push(h);
}
function give(x,k,v){Object.defineProperty(x,k,{configurable:true,get:function(){return v}})}
S.noxhrif=function(a){
 if(a[0]===undefined||a[0]==="")return;var hit=reqTest(a[0]);
 xhrHook(function(x,q){if(!hit(q))return false;
  setTimeout(function(){var empty=x.responseType==="json"?{}:"";give(x,"readyState",4);give(x,"status",200);give(x,"statusText","OK");give(x,"responseURL",q.url);give(x,"response",empty);if(x.responseType===""||x.responseType==="text")give(x,"responseText","");
   ["readystatechange","load","loadend"].forEach(function(t){x.dispatchEvent(new Event(t))})},1);
  return true});
};
S.aost=function(a){
 var needle=rx(a[1]),id="kd"+Math.random().toString(36).slice(2),busy=false;
 function chk(){if(busy)return;busy=true;var hit=false;try{var s=String(new Error().stack).split("\n").slice(2).join("\n");hit=!needle||needle.t(s)}finally{busy=false}if(hit)throw new ReferenceError(id)}
 prop(a[0],function(o,p){var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;var held=o[p];
  try{Object.defineProperty(o,p,{configurable:true,get:function(){chk();return held},set:function(v){chk();held=v}})}catch(e){}});
};
function booster(name,defDelay){return function(a){
 var needle=a[0]==="*"?null:rx(a[0]),want=a[1]===undefined||a[1]===""?defDelay:a[1]==="*"?null:+a[1],by=parseFloat(a[2]);if(!(by>=0.001&&by<=50))by=0.05;
 window[name]=new Proxy(window[name],{apply:function(f,me,args){
  try{if((want===null||+args[1]===want)&&(!needle||needle.t(String(args[0]))))args[1]=args[1]*by}catch(e){}
  return Reflect.apply(f,me,args)}});
}}
S.nanosib=booster("setInterval",1000);S.nanostb=booster("setTimeout",1000);
S.noevalif=function(a){var needle=rx(a[0]);window.eval=new Proxy(window.eval,{apply:function(f,me,args){if(!needle||needle.t(String(args[0])))return;return Reflect.apply(f,me,args)}})};
S.noeval=function(){S.noevalif([])};
// "a.b.[].c" style paths, * stands for any key and [] for any item of a list
function prune(obj,drop,need){
 if(!obj||typeof obj!=="object")return obj;
 function walk(o,p,i,fn){if(!o||typeof o!=="object")return false;var k=p[i];
  if(k==="*"||k==="[]"){var any=false;Object.keys(o).forEach(function(n){if(i===p.length-1){any=fn(o,n)||any}else any=walk(o[n],p,i+1,fn)||any});return any}
  if(i===p.length-1)return Object.prototype.hasOwnProperty.call(o,k)?fn(o,k):false;
  return walk(o[k],p,i+1,fn)}
 for(var n=0;n<need.length;n++)if(!walk(obj,need[n].split("."),0,function(){return true}))return obj;
 for(var d=0;d<drop.length;d++)walk(obj,drop[d].split("."),0,function(o,k){delete o[k];return true});
 return obj;
}
S.jsonprune=function(a){var drop=words(a[0]),need=words(a[1]);if(!drop.length)return;
 JSON.parse=new Proxy(JSON.parse,{apply:function(f,me,args){return prune(Reflect.apply(f,me,args),drop,need)}});
 if(window.Response)Response.prototype.json=new Proxy(Response.prototype.json,{apply:function(f,me,args){return Reflect.apply(f,me,args).then(function(o){return prune(o,drop,need)})}});
};
function pruned(text,drop,need){try{return JSON.stringify(prune(JSON.parse(text),drop,need))}catch(e){return text}}
S.jsonprunefetch=function(a){var drop=words(a[0]),need=words(a[1]),o=extra(a,2),hit=reqTest(o.propsToMatch||"*");if(!drop.length||!window.fetch)return;
 window.fetch=new Proxy(window.fetch,{apply:function(f,me,args){var p=Reflect.apply(f,me,args);
  try{if(!hit(fetchInfo(args)))return p}catch(e){return p}
  return p.then(function(r){return r.clone().text().then(function(t){var v=pruned(t,drop,need);if(v===t)return r;var out=new Response(v,{status:r.status,statusText:r.statusText,headers:r.headers});Object.defineProperty(out,"url",{value:r.url});return out}).catch(function(){return r})})}});
};
S.jsonprunexhr=function(a){var drop=words(a[0]),need=words(a[1]),o=extra(a,2),hit=reqTest(o.propsToMatch||"*");if(!drop.length)return;
 xhrHook(function(x,q){if(hit(q))x.addEventListener("readystatechange",function(){if(x.readyState!==4)return;try{
   if(x.responseType==="json"){var j=prune(x.response,drop,need);give(x,"response",j)}
   else if(x.responseType===""||x.responseType==="text"){var v=pruned(x.responseText,drop,need);give(x,"response",v);give(x,"responseText",v)}}catch(e){}});return false});
};
// only the harmless yes/no values, the trusted form takes any
function plainValue(v){return /^(|true|false|yes|no|ok|on|off|y|n|accept|accepted|reject|rejected|allow|allowed|deny|denied|enable|enabled|disable|disabled|hide|hidden|essential|necessary|\d{1,5})$/i.test(v)}
function stamp(v){return v==="${'$'}now$"?String(Date.now()):v==="${'$'}currentDate$"?new Date().toUTCString():v==="${'$'}currentISODate$"?new Date().toISOString():v}
function cookie(a,trusted){var n=a[0],v=a[1]===undefined?"":a[1];if(!n)return;
 if(trusted){v=stamp(v)}else if(!plainValue(v))return;
 var path=trusted?(a[3]===undefined?"/":a[3]):(a[2]===undefined?"/":a[2]),age="";
 if(trusted&&a[2]){var secs=a[2]==="1year"?31536000:a[2]==="1day"?86400:parseInt(a[2],10);if(secs>0)age="; max-age="+secs}
 try{document.cookie=encodeURIComponent(n)+"="+(trusted?v:encodeURIComponent(v))+age+(path==="none"||!path?"":"; path="+path)}catch(e){}
}
S.setcookie=function(a){cookie(a,false)};S.tsetcookie=function(a){cookie(a,true)};
S.removecookie=function(a){var needle=rx(a[0]);
 function run(){try{document.cookie.split(";").forEach(function(c){var n=c.split("=")[0].trim();if(!n||(needle&&!needle.t(n)))return;
   var h=location.hostname.split("."),gone="="+"; max-age=0; path=/";document.cookie=n+gone;
   for(var i=0;i<h.length-1;i++)document.cookie=n+gone+"; domain=."+h.slice(i).join(".")})}catch(e){}}
 run();addEventListener("beforeunload",run);onDom(run);
};
function store(name,a,trusted){var k=a[0],v=a[1]===undefined?"":a[1];if(!k)return;
 try{var s=window[name];
  if(v==="${'$'}remove$"){s.removeItem(k);return}
  if(trusted)v=stamp(v);else if(v==="emptyArr")v="[]";else if(v==="emptyObj")v="{}";else if(v==="emptyStr")v="";else if(v!=="undefined"&&v!=="null"&&!plainValue(v))return;
  s.setItem(k,v)}catch(e){}
}
S.localitem=function(a){store("localStorage",a,false)};S.tlocalitem=function(a){store("localStorage",a,true)};
S.sessionitem=function(a){store("sessionStorage",a,false)};S.tsessionitem=function(a){store("sessionStorage",a,true)};
S.nowebrtc=function(){var F=function(){};F.prototype={close:noop,createDataChannel:noop,createOffer:noop,setRemoteDescription:noop,addEventListener:noop};
 ["RTCPeerConnection","webkitRTCPeerConnection"].forEach(function(n){if(window[n])window[n]=F})};
// waits for each element in turn and clicks it, "a >>> b" goes into a shadow root
S.click=function(a){
 var steps=String(a[0]||"").split(/\s*,\s*/).filter(Boolean),need=String(a[1]||"").split(/\s*,\s*/).filter(Boolean),wait=parseInt(a[2],10)||0,i=0;
 if(!steps.length)return;
 for(var n=0;n<need.length;n++){var m=/^(!?)(cookie|localStorage):(.*)$/.exec(need[n]);if(!m)continue;var has=false;
  try{var r=rx(m[3]);has=m[2]==="cookie"?document.cookie.split(";").some(function(c){return !r||r.t(c.trim())}):localStorage.getItem(m[3])!==null}catch(e){}
  if(has===(m[1]==="!"))return}
 function find(q){var p=q.split(/\s*>>>\s*/),root=document,e=null;for(var k=0;k<p.length;k++){e=root.querySelector(p[k]);if(!e)return null;root=e.shadowRoot||e}return e}
 onDom(function(){var end=Date.now()+10000+wait;
  (function next(){if(i>=steps.length||Date.now()>end)return;var e=null;try{e=find(steps[i])}catch(x){return}
   if(!e){setTimeout(next,200);return}i++;try{e.click()}catch(x){}setTimeout(next,300)});
  setTimeout(function(){var go=function(){var e=null;try{e=find(steps[i])}catch(x){return}if(e){i++;try{e.click()}catch(x){}}if(i<steps.length&&Date.now()<end)setTimeout(go,250)};go()},wait)});
};
S.hrefsan=function(a){var sel=a[0],src=a[1]||"text";if(!sel)return;
 watch(function(){try{document.querySelectorAll(sel).forEach(function(e){if(e.tagName!=="A")return;var v="";
  if(src==="text")v=e.textContent.trim();else if(src[0]==="[")v=e.getAttribute(src.slice(1,-1))||"";else if(src[0]==="?")v=new URL(e.href).searchParams.get(src.slice(1))||"";
  if(/^https?:\/\//.test(v)&&v!==e.href)e.href=v})}catch(x){}})};
// the part of JSONPath the lists use: a.b, *, /regex/ keys, ..key and [?.name]
S.editonset=function(a){
 var segs=String(a[1]||"").replace(/^\$/,"").match(/\.\.|\[\?\.[\w-]+\]|\/(?:\\.|[^\/])+\/|[^.\[\]]+/g);if(!a[0]||!segs)return;
 function pick(o,s){if(!o||typeof o!=="object")return[];
  if(s.charAt(0)==="["){var f=s.slice(3,-1);return Object.keys(o).filter(function(k){return o[k]&&typeof o[k]==="object"&&o[k][f]!==undefined})}
  if(s==="*")return Object.keys(o);
  if(s.length>2&&s.charAt(0)==="/"){var r=new RegExp(s.slice(1,-1));return Object.keys(o).filter(function(k){return r.test(k)})}
  return Object.prototype.hasOwnProperty.call(o,s)?[s]:[]}
 function run(o,i,deep,seen){if(!o||typeof o!=="object"||seen>12)return;var s=segs[i];
  if(s===".."){run(o,i+1,true,seen);return}
  var ks=pick(o,s);
  if(i===segs.length-1){if(Array.isArray(o))ks.map(Number).sort(function(x,y){return y-x}).forEach(function(k){o.splice(k,1)});else ks.forEach(function(k){delete o[k]})}
  else ks.forEach(function(k){run(o[k],i+1,false,seen+1)});
  if(deep)Object.keys(o).forEach(function(k){run(o[k],i,true,seen+1)})}
 prop(a[0],function(o,p){var d=Object.getOwnPropertyDescriptor(o,p);if(d&&d.configurable===false)return;var held=o[p];
  // several rules often name the same object, so an earlier rule's setter is passed on to, not replaced
  var was=d&&d.set,get=d&&d.get?d.get:function(){return held};
  try{run(held,0,false,0);Object.defineProperty(o,p,{configurable:true,enumerable:true,get:get,set:function(v){try{run(v,0,false,0)}catch(e){}if(was)was.call(o,v);else held=v}})}catch(e){}});
};
var ALIAS={"set-constant":"setconstant","set":"setconstant","abort-on-property-read":"aopr","aopr":"aopr","abort-on-property-write":"aopw","aopw":"aopw",
"abort-current-script":"acs","acs":"acs","abort-current-inline-script":"acs","acis":"acs","no-setTimeout-if":"nostif","nostif":"nostif","setTimeout-defuser":"nostif","prevent-setTimeout":"nostif",
"no-setInterval-if":"nosiif","nosiif":"nosiif","setInterval-defuser":"nosiif","prevent-setInterval":"nosiif","addEventListener-defuser":"aeld","aeld":"aeld","prevent-addEventListener":"aeld",
"no-window-open-if":"nowoif","nowoif":"nowoif","window.open-defuser":"nowoif","remove-class":"rc","rc":"rc","remove-attr":"ra","ra":"ra",
"rmnt":"rmnt","remove-node-text":"rmnt","trusted-rmnt":"rmnt","rpnt":"rpnt","replace-node-text":"rpnt","trusted-rpnt":"rpnt","trusted-replace-node-text":"rpnt",
"no-fetch-if":"nofetchif","prevent-fetch":"nofetchif","no-xhr-if":"noxhrif","prevent-xhr":"noxhrif","aost":"aost","abort-on-stack-trace":"aost",
"nano-sib":"nanosib","nano-setInterval-booster":"nanosib","adjust-setInterval":"nanosib","nano-stb":"nanostb","nano-setTimeout-booster":"nanostb","adjust-setTimeout":"nanostb",
"noeval-if":"noevalif","prevent-eval-if":"noevalif","noeval":"noeval","silent-noeval":"noeval","json-prune":"jsonprune","json-prune-fetch-response":"jsonprunefetch","json-prune-xhr-response":"jsonprunexhr",
"set-cookie":"setcookie","set-cookie-reload":"setcookie","trusted-set-cookie":"tsetcookie","trusted-set-cookie-reload":"tsetcookie","remove-cookie":"removecookie","cookie-remover":"removecookie",
"set-local-storage-item":"localitem","set-session-storage-item":"sessionitem","trusted-set-local-storage-item":"tlocalitem","trusted-set-session-storage-item":"tsessionitem",
"nowebrtc":"nowebrtc","trusted-click-element":"click","href-sanitizer":"hrefsan","edit-object-on-setter":"editonset"};
for(var i=0;i<cfg.length;i++){
 try{var c=cfg[i],n=String(c[0]).replace(/\.js$/,""),f=S[ALIAS[n]];if(f)f(c.slice(1))}catch(e){}
}
})();
"""
}

/** Removes "ads blocker detected, please disable it" walls by what they say and how they cover the page (their class names are random, so rules can't find them). Only runs where the ad blocker is on for the site. */
object WallJs {
    const val JS = """(function(){
if(window.__kdwall)return;
try{if(!(window.kdab&&kdab.wall&&kdab.wall(location.hostname)))return}catch(e){return}
window.__kdwall=1;
var A=/\bad[s]?[\s-]*block(?:er|ers|ing)?\b|\bblock(?:ing)?\s+(?:the\s+)?ads?\b/i,B=/disabl|turn(?:ing)?\s+off|white[\s-]?list|allow|pause|deactivat|support us/i;
var found=false;
function cs(e){try{return getComputedStyle(e)}catch(x){return null}}
function scan(root){
 if(!root||!document.body)return;
 var w=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null),n,hits=[];
 while((n=w.nextNode())){var t=n.nodeValue;if(t.length>3&&t.length<400&&A.test(t))hits.push(n)}
 hits.forEach(function(n){
  var el=n.parentElement,best=null;
  for(var i=0;el&&el!==document.body&&el!==document.documentElement&&i<14;i++,el=el.parentElement){
   if((el.textContent||"").length>1500)break;
   var s=cs(el);if(!s)break;
   if(s.position==="fixed"||s.position==="absolute"||s.position==="sticky")best=el;
  }
  if(best&&B.test(best.textContent||"")){best.remove();found=true}
 });
}
function clean(){
 if(!found||!document.body)return;
 var vw=innerWidth,vh=innerHeight,list=document.body.children;
 for(var i=list.length-1;i>=0;i--){
  var e=list[i],s=cs(e);if(!s||s.position!=="fixed")continue;
  var tx=(e.textContent||"").trim(),r=e.getBoundingClientRect();
  if((!tx&&r.width>=vw*0.9&&r.height>=vh*0.9)||(tx.length<80&&/^powered\s+by/i.test(tx)))e.remove();
 }
 if(!document.getElementById("kd-wall")){
  var st=document.createElement("style");st.id="kd-wall";
  st.textContent="html,body{overflow:auto!important;filter:none!important}";
  document.documentElement.appendChild(st);
 }
}
function pass(){scan(document.body);clean()}
// first seconds of a page: look at new and changed elements the moment they appear, before the browser paints them, so the wall never flashes
function quick(el){
 if(!el||el.nodeType!==1||!document.body)return;
 var t=el.textContent;if(!t||t.length<20||t.length>1500||!A.test(t))return;
 scan(el);clean();
}
try{
 var fo=new MutationObserver(function(ms){
  for(var i=0;i<ms.length;i++){
   var m=ms[i];
   if(m.type==="attributes")quick(m.target);
   else for(var j=0;j<m.addedNodes.length;j++)quick(m.addedNodes[j]);
  }
 });
 fo.observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:["style","class","hidden"]});
 setTimeout(function(){fo.disconnect()},20000);
}catch(e){}
var ticks=0,iv=setInterval(function(){pass();if(++ticks>80)clearInterval(iv)},500);
function arm(){
 if(!document.body){setTimeout(arm,100);return}
 pass();
 var tm=0;
 new MutationObserver(function(){if(tm)return;tm=setTimeout(function(){tm=0;pass()},300)}).observe(document.body,{childList:true});
}
arm();
})();
"""
}
