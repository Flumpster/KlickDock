package app.flump.klickdock

/**
 * While the browser's bars are showing, the bottom of the page is off the bottom of the screen by the height of the bars. This lifts
 * whatever a page has stuck to its bottom edge (a cookie box, a menu, a round button) by the same amount, so it stays on the edge
 * of the screen as the bars come and go. __kdb(r, s) takes the height of the page on screen over its width, and 1 for s once all is still.
 * It answers with the parts that can be shown as a still picture meanwhile. Left out are those with something in front that can scroll,
 * such as a cookie window, as that would be in the picture too. The last number is 1 for parts that can scroll themselves.
 * While the picture is up it watches for anything that opens over the real one, such as a window, and then has the picture taken away at once.
 */
object BarLift {
    const val JS = """(function(){
if(window.__kdb)return;
var ratio=0,rest=1,cov=0,list=[],due=0,going=0,hot=0,seen=0;
function lift(){var n=ratio?Math.round((innerHeight-ratio*innerWidth)*100)/100:0;return n<1?0:Math.floor(n+.05)}
function keep(e,p){return[p,e.style.getPropertyValue(p),e.style.getPropertyPriority(p)]}
function back(o){for(var i=0;i<o.was.length;i++){var w=o.was[i];if(i)o.e.getBoundingClientRect();if(w[1])o.e.style.setProperty(w[0],w[1],w[2]);else o.e.style.removeProperty(w[0])}}
function calm(e,o){var c=getComputedStyle(e),t=c.translate&&c.translate!='none'?c.translate.split(' '):[];
o.x=t[0]||'0px';o.y=t[1]||'0px';o.z=t[2]?' '+t[2]:'';o.was=[keep(e,'translate'),keep(e,'box-shadow'),keep(e,'opacity'),keep(e,'transition')];
if(!/^(none|all) 0s/.test(c.transition)&&c.transition!='all')e.style.setProperty('transition',c.transition+', translate 0s, box-shadow 0s, opacity 0s','important');
o.sh='';if(o.edge){var b=c.backgroundColor;for(var k=e.firstElementChild,d=0;k&&d<3&&!/^rgb\(/.test(b);k=k.firstElementChild,d++)if(k.offsetWidth>=e.offsetWidth-2)b=getComputedStyle(k).backgroundColor;
if(/^rgb\(/.test(b))o.sh=(c.boxShadow&&c.boxShadow!='none'?c.boxShadow+', ':'')+'0 '+Math.min(Math.round(e.offsetHeight*.9),130)+'px 0 0 '+b}}
function put(){var n=lift();for(var i=list.length-1;i>=0;i--){var o=list[i],s=o.e.style;
if(!o.e.isConnected){list.splice(i,1);continue}
if(!n&&rest&&!(cov&&o.pin)){if(o.on){o.on=0;back(o)}continue}
if(!o.on){o.on=1;if(o.k==1)calm(o.e,o);else if(o.k==2){var q=getComputedStyle(o.e).transition;o.was=[keep(o.e,'bottom'),keep(o.e,'opacity'),keep(o.e,'transition')];if(!/^(none|all) 0s/.test(q)&&q!='all')s.setProperty('transition',q+', bottom 0s, opacity 0s','important')}else o.was=[keep(o.e,'max-height')]}
if(o.k<3){var w=o.was[o.k==1?2:1];if(cov&&o.pin)s.setProperty('opacity','0','important');else if(w[1])s.setProperty('opacity',w[1],w[2]);else s.removeProperty('opacity')}
if(o.k==1){s.setProperty('translate',o.x+' calc('+o.y+' - '+n+'px)'+o.z,'important');o.n=n;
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
if(!cov)again();
var ys=[3,24,60,110,180,260],xs=[.04,.25,.5,.75,.96,.12,.88];
for(var i=0;i<ys.length;i++){if(ys[i]>innerHeight*.5)break;for(var j=0;j<(ys[i]==60?7:5);j++)look(document,innerWidth*xs[j],innerHeight-ys[i],0)}
put()}
// what was stuck to the bottom may have grown to the whole page since, moved elsewhere or come loose. Then it is let go and looked at afresh
function fits(o){var e=o.e,r=e.getBoundingClientRect(),h=innerHeight,p=getComputedStyle(e).position;if(!r.width||!r.height)return 1;
if(o.k==2)return p=='sticky';if(p!='fixed')return 0;
var m=o.k==1&&o.on?o.n||0:0,u=h-r.bottom-m,big=r.height>h*.6||r.top+m<=u;return o.k==1?!big&&u<=h*.35:big}
function again(){for(var i=list.length-1;i>=0;i--){var o=list[i];if(!o.e.isConnected||fits(o))continue;if(o.on)back(o);list.splice(i,1)}}
function soon(){if(!due)due=setTimeout(scan,120)}
function parts(e,d,l){var r=e.getBoundingClientRect(),c=getComputedStyle(e),h=innerHeight-lift();
if(l.length>11||r.width<2||r.height<2||r.top>=h||r.bottom<=0||c.visibility=='hidden'||(d&&c.opacity==0))return;
var m=c.backgroundColor.match(/[0-9.]+/g)||[],solid=(m.length>3?+m[3]:m.length?1:0)>.4||c.backgroundImage!='none'||c.backdropFilter&&c.backdropFilter!='none'||/^(IMG|SVG|VIDEO|CANVAS|IFRAME|BUTTON)$/i.test(e.tagName);
if(!solid&&(e.shadowRoot||e).children.length){if(d<12)for(var i=0,k=(e.shadowRoot||e).children;i<k.length;i++)parts(k[i],d+1,l);return}
l.push([r.left/innerWidth,r.top/innerWidth,r.right/innerWidth,Math.min(r.bottom,h)/innerWidth,(parseFloat(c.borderTopLeftRadius)||0)/innerWidth,c.pointerEvents=='none'?-1:0])}
function up(a){return a.assignedSlot||a.parentElement||a.getRootNode().host}
function rolls(e){if(/^I?FRAME$/i.test(e.tagName))return 1;var c=getComputedStyle(e);return /auto|scroll/.test(c.overflowY)&&e.scrollHeight>e.clientHeight+1||/auto|scroll/.test(c.overflowX)&&e.scrollWidth>e.clientWidth+1?1:0}
function over(o,p){if(p[5]<0)return 0;var at=[[.5,.5],[.1,.5],[.9,.5],[.5,.15],[.5,.85]],own=0;
for(var i=0;i<5;i++){var x=(p[0]+(p[2]-p[0])*at[i][0])*innerWidth,y=(p[1]+(p[3]-p[1])*at[i][1])*innerWidth,e=document.elementFromPoint(x,y);
while(e&&e.shadowRoot){var q=e.shadowRoot.elementFromPoint(x,y);if(!q||q==e)break;e=q}
if(!e)continue;
var roll=0,held=-1,mine=0;
for(var a=e;a&&a.nodeType==1&&a!=document.body&&a!=document.documentElement;a=up(a)){if(rolls(a))roll=1;if(a==o.e){mine=1;break}if(/fixed|sticky/.test(getComputedStyle(a).position))held=roll}
if(mine)own=own||roll;else if(held)return 2}
return own}
function hit(o,x,y){var e=document.elementFromPoint(x,y);while(e&&e.shadowRoot){var q=e.shadowRoot.elementFromPoint(x,y);if(!q||q==e)break;e=q}
for(var a=e;a&&a.nodeType==1;a=up(a))if(a==o.e)return 1;
for(a=o.e;a&&a.nodeType==1;a=up(a))if(a==e)return 1;
return e?0:1}
function spots(o,m){var r=o.e.getBoundingClientRect(),l=[];m.forEach(function(p){if(p[5]<0)return;[[.5,.5],[.1,.5],[.9,.5]].forEach(function(a){
var x=(p[0]+(p[2]-p[0])*a[0])*innerWidth,y=(p[1]+(p[3]-p[1])*a[1])*innerWidth;if(hit(o,x,y))l.push([x-r.left,y-r.top])})});
var n=Math.ceil(l.length/6);o.at=l.filter(function(v,i){return i%n==0})}
function hidden(o){if(!o.at||!o.at.length||!o.e.isConnected)return 0;var c=getComputedStyle(o.e);if(c.pointerEvents=='none'||c.visibility=='hidden')return 0;
var r=o.e.getBoundingClientRect();return o.at.some(function(a){var x=r.left+a[0],y=r.top+a[1];return a[0]<r.width&&a[1]<r.height&&x>=0&&y>=0&&x<innerWidth&&y<innerHeight&&!hit(o,x,y)})}
function drop(){list.forEach(function(o){o.pin=0});cov=0;put()}
function watch(t){if(!cov){going=0;return}
if(hot||t-seen>30){hot=0;seen=t;if(list.some(function(o){return o.pin&&hidden(o)})){going=0;drop();try{kdab.loose()}catch(e){}return}}
requestAnimationFrame(watch)}
function boxes(){var l=[],loose=0;list.forEach(function(o){if(o.k>2)return;if(cov){if(o.pin){var q=[];parts(o.e,0,q);if(hidden(o)||q.some(function(p){return over(o,p)==2}))loose=1;l.push([0,0,0,0,0,0])}return}
o.pin=0;var r=o.e.getBoundingClientRect();if(o.k==2&&Math.abs(innerHeight-lift()-parseFloat(o.b)-r.bottom)>3)return;
if(getComputedStyle(o.e).opacity==0)return;var m=[],own=0;parts(o.e,0,m);if(!m.length)return;
for(var i=0;i<m.length;i++){var w=over(o,m[i]);if(w==2)return;own=own||w}
spots(o,m);m.forEach(function(p){p[5]=own?1:0;l.push(p)});o.pin=1});
if(loose){drop();return[]}
if(cov&&l.length&&!going){going=1;hot=1;requestAnimationFrame(watch)}
return l}
window.__kdb=function(r,s,c){var first=rest&&!s;ratio=r;rest=s;cov=c?1:0;if(s||first)scan();else put();return s?boxes():0};
addEventListener('resize',function(){scan();soon()});
new MutationObserver(function(){hot=1;if(ratio)soon()}).observe(document,{childList:true,subtree:true});
['transitionend','animationend','click'].forEach(function(n){document.addEventListener(n,function(){if(ratio)soon()},true)});
})()"""
}
