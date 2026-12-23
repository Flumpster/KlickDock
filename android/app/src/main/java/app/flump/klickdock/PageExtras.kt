package app.flump.klickdock

/** Small scripts the browser adds to pages for saving files, the mouse menu and the colour behind the keyboard. */
object PageExtras {
    /**
     * Runs before the page's own scripts. Keeps hold of the files a page builds for itself (blob: addresses), because pages often
     * throw the address away straight after the tap, and remembers the name the page gave the download. A right click with a mouse
     * on a picture or a link opens the app's own menu, unless the page has a menu of its own there.
     */
    const val JS = """(function(){if(window.__kdX||/challenges\.cloudflare\.com|hcaptcha\.com/.test(location.hostname))return;
var X={blobs:new Map(),names:new Map()};Object.defineProperty(window,'__kdX',{value:X});
var make=URL.createObjectURL,click=HTMLAnchorElement.prototype.click;
URL.createObjectURL=function(o){var u=make.apply(URL,arguments);if(o instanceof Blob){X.blobs.set(u,o);if(X.blobs.size>8)X.blobs.delete(X.blobs.keys().next().value)}return u};
var note=function(a){if(a&&a.hasAttribute('download')&&a.href){X.names.set(a.href,a.getAttribute('download'));if(X.names.size>8)X.names.delete(X.names.keys().next().value)}};
HTMLAnchorElement.prototype.click=function(){note(this);return click.apply(this,arguments)};
window.addEventListener('click',function(e){note(e.target&&e.target.closest&&e.target.closest('a[download]'))},true);
var right=0;window.addEventListener('pointerdown',function(e){right=e.pointerType==='mouse'&&e.button===2?Date.now():0},true);
window.addEventListener('contextmenu',function(e){if(e.defaultPrevented||!window.kdctx||Date.now()-right>1500)return;
var t=e.composedPath?e.composedPath()[0]:e.target;if(!t||!t.closest)return;
var img=t.tagName==='IMG'?t:null,a=t.closest('a[href]'),src=img?(img.currentSrc||img.src):'',href=a&&/^https?:/.test(a.href)?a.href:'';
if(!src&&!href)return;e.preventDefault();kdctx.menu(href,src)});})();"""

    /** Hands a file the page built to the app. The quoted address and token are put in before it runs. */
    fun blobJs(url: String, token: String): String =
        "(function(u,k){var X=window.__kdX,n=X&&X.names.get(u)||'';" +
        "var send=function(b){var r=new FileReader();r.onload=function(){kdctx.file(k,n,String(r.result))};r.onerror=function(){kdctx.file(k,n,'')};r.readAsDataURL(b)};" +
        "var b=X&&X.blobs.get(u);if(b)send(b);else fetch(u).then(function(r){return r.blob()}).then(send).catch(function(){kdctx.file(k,n,'')})})(" +
        org.json.JSONObject.quote(url) + "," + org.json.JSONObject.quote(token) + ")"

    /** The colour actually seen at the bottom edge of the page, with any see-through layers (such as the shade behind a pop-up) mixed in. */
    const val BOTTOM_COLOUR_JS = "(function(){var l=document.elementsFromPoint(4,innerHeight-4),r=0,g=0,b=0,a=0;[document.body,document.documentElement].forEach(function(e){if(e&&l.indexOf(e)<0)l.push(e)});" +
        "for(var i=0;i<l.length&&a<0.99;i++){var s=getComputedStyle(l[i]),m=s.backgroundColor.match(/[0-9.]+/g);if(!m)continue;" +
        "var x=(m.length>3?+m[3]:1)*+s.opacity;if(!x)continue;var w=x*(1-a);r+=m[0]*w;g+=m[1]*w;b+=m[2]*w;a+=w}" +
        "if(!a)return '';var f=255*(1-a);return 'rgb('+Math.round(r+f)+', '+Math.round(g+f)+', '+Math.round(b+f)+')'})()"

    /** Google's translated pages refuse every form, which breaks cookie buttons. The click still reaches the site's own code, but the form itself is not sent, so Google's "can't support this form" box never opens. */
    val TRANSLATE_JS = "(function(){if(window.__kdTr)return;window.__kdTr=1;var dom=function(){" +
        "var st=document.createElement('style');st.textContent='#gt-nvframe,iframe[id^=gt-nvframe],.goog-te-banner-frame,#goog-gt-tt{display:none!important;visibility:hidden!important;height:0!important}html,body{top:0!important;margin-top:0!important}';(document.head||document.documentElement).appendChild(st);" +
        "var rm=function(){var f=document.getElementById('gt-nvframe');if(f)f.remove();var h=document.documentElement;if(h.style.marginTop&&h.style.marginTop!=='0px')h.style.setProperty('margin-top','0','important');var b=document.body;if(b&&b.style.top&&b.style.top!=='0px')b.style.setProperty('top','0','important');};rm();" +
        "new MutationObserver(rm).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['style']});};" +
        // the listeners below go on first, the page tidying waits for the page to exist
        "window.addEventListener('click',function(e){var b=e.target&&e.target.closest&&e.target.closest('button,input[type=submit],input[type=button],input[type=image]');" +
        "if(!b||!b.form)return;var ty=(b.getAttribute('type')||'submit').toLowerCase();if(ty!=='submit')return;e.preventDefault();},true);" +
        // whatever way a form is sent (Enter, an image button, a script), it is stopped before Google's own handler can see it and open its box
        "var nop=function(e){e.preventDefault();e.stopImmediatePropagation()};window.addEventListener('submit',nop,true);document.addEventListener('submit',nop,true);" +
        "var nil=function(){};['submit','requestSubmit'].forEach(function(n){try{Object.defineProperty(HTMLFormElement.prototype,n,{get:function(){return nil},set:nil,configurable:false})}catch(x){}});" +
        "if(document.documentElement)dom();else{var w=new MutationObserver(function(){if(document.documentElement){w.disconnect();dom()}});w.observe(document,{childList:true})}})();"
}
