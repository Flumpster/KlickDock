package app.flump.klickdock

/**
 * While the browser's bars are showing, the bottom of the page is off the bottom of the screen by the height of the bars. This lifts
 * whatever a page has stuck to its bottom edge (a cookie box, a menu, a round button) by the same amount, so it stays on the edge
 * of the screen as the bars come and go. __kdb(r, s) takes the height of the page on screen over its width, and 1 for s once all is still.
 */
object BarLift {
    const val JS = """(function(){
if(window.__kdb)return;
var ratio=0,rest=1,list=[],due=0;
function lift(){var n=ratio?Math.round((innerHeight-ratio*innerWidth)*100)/100:0;return n<1?0:n}
function keep(e,p){return[p,e.style.getPropertyValue(p),e.style.getPropertyPriority(p)]}
function back(o){for(var i=0;i<o.was.length;i++){var w=o.was[i];if(i)o.e.getBoundingClientRect();if(w[1])o.e.style.setProperty(w[0],w[1],w[2]);else o.e.style.removeProperty(w[0])}}
function calm(e,o){var c=getComputedStyle(e),t=c.translate&&c.translate!='none'?c.translate.split(' '):[];
o.x=t[0]||'0px';o.y=t[1]||'0px';o.z=t[2]?' '+t[2]:'';o.was=[keep(e,'translate'),keep(e,'box-shadow'),keep(e,'transition')];
if(!/^(none|all) 0s/.test(c.transition)&&c.transition!='all')e.style.setProperty('transition',c.transition+', translate 0s, box-shadow 0s','important');
o.sh='';if(o.edge){var b=c.backgroundColor;for(var k=e.firstElementChild,d=0;k&&d<3&&!/^rgb\(/.test(b);k=k.firstElementChild,d++)if(k.offsetWidth>=e.offsetWidth-2)b=getComputedStyle(k).backgroundColor;
if(/^rgb\(/.test(b))o.sh=(c.boxShadow&&c.boxShadow!='none'?c.boxShadow+', ':'')+'0 '+Math.min(Math.round(e.offsetHeight*.9),90)+'px 0 0 '+b}}
function put(){var n=lift();for(var i=list.length-1;i>=0;i--){var o=list[i],s=o.e.style;
if(!o.e.isConnected){list.splice(i,1);continue}
if(!n&&rest){if(o.on){o.on=0;back(o)}continue}
if(!o.on){o.on=1;if(o.k==1)calm(o.e,o);else o.was=[keep(o.e,o.k==2?'bottom':'max-height')]}
if(o.k==1){s.setProperty('translate',o.x+' calc('+o.y+' - '+n+'px)'+o.z,'important');
if(o.sh){if(rest)s.removeProperty('box-shadow');else s.setProperty('box-shadow',o.sh,'important');if(rest&&o.was[1][1])s.setProperty('box-shadow',o.was[1][1],o.was[1][2])}}
else if(o.k==2)s.setProperty('bottom',(o.b+n)+'px','important');
else if(!n)s.removeProperty('max-height');else if(rest)s.setProperty('max-height',Math.max(0,innerHeight-n-o.t-o.p)+'px','important')}}
function take(e){for(var i=0;i<list.length;i++)if(list[i].e===e)return;
var c=getComputedStyle(e),r=e.getBoundingClientRect(),h=innerHeight;if(!r.width||!r.height)return;
if(c.position=='sticky'){if(c.bottom!='auto'&&r.bottom<=h+1&&r.bottom>=h-parseFloat(c.bottom)-2)list.push({e:e,k:2,b:parseFloat(c.bottom)||0});return}
var under=h-r.bottom;
if(r.height>h*.6||r.top<=under){
if(r.bottom<=h-lift()||c.pointerEvents=='none'||!(parseInt(c.zIndex)>0)||/^(CANVAS|IMG|VIDEO|SVG)$/i.test(e.tagName))return;
var p=c.boxSizing=='border-box'?0:parseFloat(c.paddingTop)+parseFloat(c.paddingBottom)+parseFloat(c.borderTopWidth)+parseFloat(c.borderBottomWidth);
list.push({e:e,k:3,t:Math.max(0,r.top),p:p});return}
if(under>h*.35)return;
list.push({e:e,k:1,edge:under<2})}
function look(root,x,y,deep){var l=root.elementsFromPoint(x,y);for(var i=0;i<l.length&&i<12;i++){var e=l[i],f=null;
if(e.shadowRoot&&deep<4&&e.shadowRoot!==root)look(e.shadowRoot,x,y,deep+1);
for(var a=e;a&&a.nodeType==1;a=a.assignedSlot||a.parentElement||(a.getRootNode().host)){var p=getComputedStyle(a).position;if(p=='fixed'||(p=='sticky'&&!f))f=a}
if(f)take(f)}}
function scan(){due=0;if(!lift()||!document.body){put();return}
var ys=[3,24,60,110,180,260],xs=[.04,.25,.5,.75,.96];
for(var i=0;i<ys.length;i++){if(ys[i]>innerHeight*.5)break;for(var j=0;j<xs.length;j++)look(document,innerWidth*xs[j],innerHeight-ys[i],0)}
put()}
function soon(){if(!due)due=setTimeout(scan,120)}
window.__kdb=function(r,s){var first=rest&&!s;ratio=r;rest=s;if(s||first)scan();else put();return list.length};
addEventListener('resize',function(){scan();soon()});
new MutationObserver(function(){if(lift())soon()}).observe(document,{childList:true,subtree:true});
['transitionend','animationend','click'].forEach(function(n){document.addEventListener(n,function(){if(lift())soon()},true)});
})()"""
}
