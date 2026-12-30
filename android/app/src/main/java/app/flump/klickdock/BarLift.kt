package app.flump.klickdock

/**
 * While the browser's bars are showing, the bottom of the page is off the bottom of the screen by the height of the bars. This lifts
 * whatever a page has stuck to its bottom edge (a cookie box, a menu, a round button) by the same amount, so it stays on the edge
 * of the screen as the bars come and go. __kdb(r, s) takes the height of the page on screen over its width, and 1 for s once all is still.
 */
object BarLift {
    const val JS = """(function(){
if(window.__kdb)return;
var ratio=0,rest=1,cov=0,list=[],due=0;
function lift(){var n=ratio?Math.round((innerHeight-ratio*innerWidth)*100)/100:0;return n<1?0:n}
function keep(e,p){return[p,e.style.getPropertyValue(p),e.style.getPropertyPriority(p)]}
function back(o){for(var i=0;i<o.was.length;i++){var w=o.was[i];if(i)o.e.getBoundingClientRect();if(w[1])o.e.style.setProperty(w[0],w[1],w[2]);else o.e.style.removeProperty(w[0])}}
function calm(e,o){var c=getComputedStyle(e),t=c.translate&&c.translate!='none'?c.translate.split(' '):[];
o.x=t[0]||'0px';o.y=t[1]||'0px';o.z=t[2]?' '+t[2]:'';o.was=[keep(e,'translate'),keep(e,'box-shadow'),keep(e,'opacity'),keep(e,'transition')];
if(!/^(none|all) 0s/.test(c.transition)&&c.transition!='all')e.style.setProperty('transition',c.transition+', translate 0s, box-shadow 0s, opacity 0s','important');
o.sh='';if(o.edge){var b=c.backgroundColor;for(var k=e.firstElementChild,d=0;k&&d<3&&!/^rgb\(/.test(b);k=k.firstElementChild,d++)if(k.offsetWidth>=e.offsetWidth-2)b=getComputedStyle(k).backgroundColor;
if(/^rgb\(/.test(b))o.sh=(c.boxShadow&&c.boxShadow!='none'?c.boxShadow+', ':'')+'0 '+Math.min(Math.round(e.offsetHeight*.9),130)+'px 0 0 '+b}}
function put(){var n=lift();for(var i=list.length-1;i>=0;i--){var o=list[i],s=o.e.style;
if(!o.e.isConnected){list.splice(i,1);continue}
if(!n&&rest&&!(cov&&o.k==1)){if(o.on){o.on=0;back(o)}continue}
if(!o.on){o.on=1;if(o.k==1)calm(o.e,o);else o.was=[keep(o.e,o.k==2?'bottom':'max-height')]}
if(o.k==1){if(cov)s.setProperty('opacity','0','important');else if(o.was[2][1])s.setProperty('opacity',o.was[2][1],o.was[2][2]);else s.removeProperty('opacity');s.setProperty('translate',o.x+' calc('+o.y+' - '+n+'px)'+o.z,'important');
if(o.sh)s.setProperty('box-shadow',o.sh,'important')}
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
function scan(){due=0;if(!ratio||!document.body){put();return}
var ys=[3,24,60,110,180,260],xs=[.04,.25,.5,.75,.96];
for(var i=0;i<ys.length;i++){if(ys[i]>innerHeight*.5)break;for(var j=0;j<xs.length;j++)look(document,innerWidth*xs[j],innerHeight-ys[i],0)}
put()}
function soon(){if(!due)due=setTimeout(scan,120)}
function boxes(){var l=[];list.forEach(function(o){if(o.k!=1)return;var r=o.e.getBoundingClientRect(),h=innerHeight-lift();if(r.width<2||r.height<2||r.top>=h||r.bottom<=0)return;
var c=getComputedStyle(o.e);if(c.visibility=='hidden'||(!cov&&c.opacity==0))return;l.push([r.left/innerWidth,r.top/innerWidth,r.right/innerWidth,Math.min(r.bottom,h)/innerWidth,(parseFloat(c.borderTopLeftRadius)||0)/innerWidth])});return l}
window.__kdb=function(r,s,c){var first=rest&&!s;ratio=r;rest=s;cov=c?1:0;if(s||first)scan();else put();return s?boxes():0};
addEventListener('resize',function(){scan();soon()});
new MutationObserver(function(){if(ratio)soon()}).observe(document,{childList:true,subtree:true});
['transitionend','animationend','click'].forEach(function(n){document.addEventListener(n,function(){if(ratio)soon()},true)});
})()"""
}
