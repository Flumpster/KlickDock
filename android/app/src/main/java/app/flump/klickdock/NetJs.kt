package app.flump.klickdock

/** The page side of two kinds of filter rule: "csp", which limits what a page may load or run, and "replace", which edits what a site sends to the page's own requests. */
object NetJs {
    val JS = """(function(){try{
var k=window.kdab;if(!k||!k.csp||!location.hostname)return;
var csp=[],rep=[];
try{csp=JSON.parse(k.csp(location.href))}catch(e){}
try{rep=JSON.parse(k.repl(location.hostname))}catch(e){}
if(csp.length){
 var put=function(){var head=document.head;if(!head)return false;csp.forEach(function(v){var m=document.createElement('meta');m.httpEquiv='Content-Security-Policy';m.content=v;head.insertBefore(m,head.firstChild)});return true};
 if(!put()){var mo=new MutationObserver(function(){if(put())mo.disconnect()});mo.observe(document,{childList:true,subtree:true})}
}
var rules=[];
rep.forEach(function(r){try{rules.push({url:new RegExp(r[0],'i'),find:new RegExp(r[1],r[2]),put:r[3]})}catch(e){}});
if(!rules.length)return;
function forUrl(u){try{u=new URL(u,location.href).href}catch(e){return[]}return rules.filter(function(r){return r.url.test(u)})}
function edit(t,l){for(var i=0;i<l.length;i++)t=t.replace(l[i].find,l[i].put);return t}
if(window.fetch)window.fetch=new Proxy(window.fetch,{apply:function(f,me,a){
 var i=a[0],l=forUrl(i&&i.url?i.url:String(i)),p=Reflect.apply(f,me,a);
 if(!l.length)return p;
 return p.then(function(r){return r.clone().text().then(function(t){var v=edit(t,l);if(v===t)return r;var out=new Response(v,{status:r.status,statusText:r.statusText,headers:r.headers});Object.defineProperty(out,'url',{value:r.url});return out}).catch(function(){return r})});
}});
var X=window.XMLHttpRequest&&XMLHttpRequest.prototype;
if(X){
 var found=new WeakMap();
 X.open=new Proxy(X.open,{apply:function(f,me,a){found.set(me,forUrl(String(a[1])));return Reflect.apply(f,me,a)}});
 ['response','responseText'].forEach(function(n){
  var d=Object.getOwnPropertyDescriptor(X,n);if(!d||!d.get)return;
  Object.defineProperty(X,n,{configurable:true,enumerable:true,get:function(){var v=d.get.call(this),l=found.get(this);return l&&l.length&&this.readyState===4&&typeof v==='string'?edit(v,l):v}});
 });
}
}catch(e){}})();""".trimIndent()
}
