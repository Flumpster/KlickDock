package app.flump.klickdock

/** Runs the uBlock Origin style hiding rules that need more than CSS, such as :has-text, :upward, :xpath and :matches-css. KlickDock's own code. */
object ProcJs {
    val JS = """(function(){try{
if(!window.kdab||!kdab.proc)return;
var h=location.hostname;if(!h)return;
var list;try{list=JSON.parse(kdab.proc(h))}catch(e){return}
if(!list||!list.length)return;
var OP=/^:(has-text|upward|remove|remove-attr|remove-class|xpath|matches-attr|matches-path|matches-media|matches-css|matches-css-before|matches-css-after|others|watch-attr|min-text-length|has|not)\(/;
var INNER=/:(has-text|upward|xpath|matches-attr|matches-path|matches-media|matches-css|matches-css-before|matches-css-after|others|min-text-length)\(/;
var watch=false;
// splits a selector into plain CSS pieces and operators
function parse(s){
 var out=[],css='',depth=0,quote='',i=0;
 while(i<s.length){
  var c=s.charAt(i);
  if(c==='\\'){css+=s.substr(i,2);i+=2;continue}
  if(quote){if(c===quote)quote='';css+=c;i++;continue}
  if(depth===0&&c===':'){
   var m=OP.exec(s.slice(i));
   if(m){
    var d=1,p=i+m[0].length;
    while(p<s.length&&d>0){var x=s.charAt(p);if(x==='\\'){p+=2;continue}if(x==='(')d++;else if(x===')')d--;p++}
    if(d)return null;
    var name=m[1],arg=s.slice(i+m[0].length,p-1);
    if((name==='has'||name==='not')&&!INNER.test(arg)){css+=s.slice(i,p);i=p;continue}
    if(css){out.push(['css',css]);css=''}
    if(name==='has'||name==='not'){var sub=parse(arg);if(!sub)return null;out.push([name,sub])}else out.push([name,arg]);
    if(name==='watch-attr'||name==='matches-attr'||name==='matches-css')watch=true;
    i=p;continue;
   }
  }
  if(c==='"'||c==="'")quote=c;else if(c==='('||c==='[')depth++;else if(c===')'||c===']')depth--;
  css+=c;i++;
 }
 if(css)out.push(['css',css]);
 return out;
}
function bare(a){return a.length>1&&(a.charAt(0)==='"'||a.charAt(0)==="'")&&a.charAt(a.length-1)===a.charAt(0)?a.slice(1,-1):a}
function matcher(a,whole){
 a=bare(a);
 var m=/^\/(.*)\/([a-z]*)$/.exec(a);
 if(m){var re;try{re=new RegExp(m[1],m[2].replace('g',''))}catch(e){return function(){return false}}return function(t){return re.test(t)}}
 if(whole)return function(t){return t===a};
 return function(t){return t.indexOf(a)>=0};
}
function uniq(a){return a.filter(function(e,i){return a.indexOf(e)===i})}
function query(root,q){try{return Array.prototype.slice.call(root.querySelectorAll(q))}catch(e){return[]}}
// a CSS piece that comes after an operator, or inside :has(), is read from each element found so far
function follow(els,css){
 var out=[],first=css.trim().charAt(0);
 els.forEach(function(e){
  if(first==='+'||first==='~'){var p=e.parentElement;if(!p)return;var n=Array.prototype.indexOf.call(p.children,e)+1;out=out.concat(query(p,':scope > :nth-child('+n+')'+css))}
  else if(first==='>')out=out.concat(query(e,':scope'+css));
  else if(css.charAt(0)===' ')out=out.concat(query(e,':scope'+css));
  else{try{if(e.matches(css))out.push(e)}catch(z){}}
 });
 return uniq(out);
}
function step(els,op){
 var name=op[0],arg=op[1];
 if(name==='css')return follow(els,arg);
 if(name==='has-text'){var t=matcher(arg);return els.filter(function(e){var x=e.textContent||'';return x.length<20000&&t(x)})}
 if(name==='has')return els.filter(function(e){return chain([e],arg,true).length>0});
 if(name==='not')return els.filter(function(e){return chain([e],arg,true).length===0});
 if(name==='upward'){
  var n=parseInt(arg,10),num=String(n)===arg;
  return uniq(els.map(function(e){if(num){var x=e,k=n;while(k-->0&&x)x=x.parentElement;return x}try{return e.parentElement&&e.parentElement.closest(arg)}catch(z){return null}}).filter(Boolean));
 }
 if(name==='xpath'){
  var out=[];els.forEach(function(e){try{var r=document.evaluate(arg,e,null,XPathResult.UNORDERED_NODE_SNAPSHOT_TYPE,null);for(var i=0;i<r.snapshotLength;i++){var x=r.snapshotItem(i);if(x&&x.nodeType!==1)x=x.parentElement;if(x)out.push(x)}}catch(z){}});return uniq(out);
 }
 if(name==='matches-path'){var neg=arg.charAt(0)==='!',p=matcher(neg?arg.slice(1):arg);return p(location.pathname+location.search)!==neg?els:[]}
 if(name==='matches-media')return window.matchMedia&&matchMedia(arg).matches?els:[];
 if(name==='min-text-length'){var min=+arg;return els.filter(function(e){return(e.textContent||'').length>=min})}
 if(name.indexOf('matches-css')===0){
  var k=arg.indexOf(':');if(k<0)return[];
  var prop=arg.slice(0,k).trim(),val=arg.slice(k+1).trim(),pseudo=name==='matches-css-before'?'::before':name==='matches-css-after'?'::after':null;
  var vm=/^\//.test(val)?matcher(val):function(v){return v===val};
  return els.filter(function(e){try{return vm(getComputedStyle(e,pseudo).getPropertyValue(prop))}catch(z){return false}});
 }
 if(name==='matches-attr'){
  var eq=arg.indexOf('='),an=matcher(eq<0?arg:arg.slice(0,eq),true),av=eq<0?null:matcher(arg.slice(eq+1),true);
  return els.filter(function(e){return Array.prototype.some.call(e.attributes,function(a){return an(a.name)&&(!av||av(a.value))})});
 }
 if(name==='others'){
  if(!els.length||!document.body)return[];
  return query(document.body,'*').filter(function(e){return !/^(SCRIPT|STYLE|LINK|META)$/.test(e.tagName)&&els.every(function(k){return !k.contains(e)&&!e.contains(k)})});
 }
 return els;
}
function chain(els,ops,relative){
 for(var i=0;i<ops.length&&els.length;i++){
  var o=ops[i];
  if(relative&&i===0&&o[0]==='css'&&!/^[\s>+~]/.test(o[1]))o=['css',' '+o[1]];
  els=step(els,o);
 }
 return els;
}
var rules=[];
for(var i=0;i<list.length;i++){var r=parse(list[i]);if(r&&r.length)rules.push(r)}
if(!rules.length)return;
function run(ops){
 var rest=ops,els;
 if(ops[0][0]==='css'){var base=ops[0][1];if(/[\s>+~]$/.test(base))base+='*';els=query(document,base);rest=ops.slice(1)}
 else els=ops[0][0]==='xpath'?[document]:query(document,'*');
 var act=null;
 rest=rest.filter(function(o){if(o[0]==='remove'||o[0]==='remove-attr'||o[0]==='remove-class'){act=o;return false}return o[0]!=='watch-attr'});
 els=chain(els,rest,false);
 els.forEach(function(e){
  if(e===document.body||e===document.documentElement||e===document)return;
  if(act&&act[0]==='remove'){try{e.remove()}catch(z){}}
  else if(act){var m=matcher(act[1],true);if(act[0]==='remove-class'){Array.from(e.classList).forEach(function(c){if(m(c))e.classList.remove(c)})}else Array.from(e.attributes).forEach(function(a){if(m(a.name))e.removeAttribute(a.name)})}
  else if(e.style&&e.style.display!=='none'){e.style.setProperty('display','none','important')}
 });
}
var tm=0,runs=0;
function all(){tm=0;runs++;for(var i=0;i<rules.length;i++)run(rules[i])}
function later(){if(tm||runs>400)return;tm=setTimeout(all,350)}
function start(){
 all();
 try{new MutationObserver(later).observe(document.documentElement,watch?{childList:true,subtree:true,attributes:true}:{childList:true,subtree:true})}catch(e){}
}
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',start);else start();
}catch(e){}})();""".trimIndent()
}
