package app.flump.klickdock

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private const val FIND_PROFILE = "findpriv"

/** A search engine's picture results, shown inside the Find a picture window. A tap picks a picture instead of opening it. */
class PicSearch(private val act: MainActivity, private val root: FrameLayout, private val page: () -> WebView, private val browser: BrowserView) {
    private var view: WebView? = null
    private var priv = false
    private var engineHost = ""
    @Volatile private var pageHost = ""
    private var accent = "#4f8cff"
    @Volatile private var wide = false   // picking a card picture, so tiles take the card's shape, square for an icon
    private var fresh = false   // a new search starts its own history
    private var started = false
    private val main = Handler(Looper.getMainLooper())
    // the results stay unseen until the clutter is gone, so it never flashes. A page with no pictures, such as a consent box, shows after a while anyway
    private val reveal = Runnable { view?.alpha = 1f }

    private val library: WebView get() = page()   // it is made again after a crash

    fun privateSupported(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Exception) { false }

    fun open(url: String, privately: Boolean, colour: String, forCard: Boolean) {
        wide = forCard
        if (!url.startsWith("https://")) return
        if (view != null && priv != privately) close()
        priv = privately
        engineHost = (Uri.parse(url).host ?: "").removePrefix("www.").removePrefix("search.")
        if (Regex("^#[0-9A-Fa-f]{6}$").matches(colour)) accent = colour
        pageHost = Uri.parse(url).host ?: ""
        browser.pickerStart()
        val w = view ?: make()
        fresh = true
        started = false
        w.alpha = 0.01f   // not zero, so the page still draws and loads its pictures
        main.removeCallbacks(reveal)
        main.postDelayed(reveal, 6000)
        w.loadUrl(url)
    }

    /** The box in the library page, in that page's own units. */
    fun place(x: Double, y: Double, width: Double, height: Double, viewport: Double) {
        val w = view ?: return
        if (viewport <= 0) return
        val k = library.width / viewport
        val p = FrameLayout.LayoutParams((width * k).toInt(), (height * k).toInt())
        p.leftMargin = library.left + (x * k).toInt()
        p.topMargin = library.top + (y * k).toInt()
        w.layoutParams = p
        w.visibility = View.VISIBLE
    }

    fun hide() { view?.visibility = View.GONE }

    fun goBack(): Boolean {
        val w = view ?: return false
        if (w.visibility != View.VISIBLE || !w.canGoBack()) return false
        w.goBack()
        return true
    }

    fun close() {
        val w = view ?: return
        main.removeCallbacks(reveal)
        view = null
        root.removeView(w)
        w.destroy()
        if (priv) try { ProfileStore.getInstance().getProfile(FIND_PROFILE)?.let { it.cookieManager.removeAllCookies(null); it.webStorage.deleteAllData() } } catch (e: Exception) { }
    }

    /** A still picture of the results, so the page can draw its engine list over them. */
    fun shot() {
        fun send(data: String) { act.js("try{KD.findShot(" + JSONObject.quote(data) + ")}catch(e){}") }
        val w = view
        if (Build.VERSION.SDK_INT < 26 || w == null || w.visibility != View.VISIBLE || w.width < 1 || w.height < 1) { send(""); return }
        val at = IntArray(2)
        w.getLocationInWindow(at)
        val b = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(act.window, Rect(at[0], at[1], at[0] + w.width, at[1] + w.height), b, { r ->
                if (r != PixelCopy.SUCCESS) send("") else {
                    val out = ByteArrayOutputStream()
                    b.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    send("data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP))
                }
            }, main)
        } catch (e: Exception) { send("") }
    }

    private fun ours(u: Uri): Boolean {
        val h = u.host ?: return false
        if (u.scheme != "https") return false
        // Google answers on each country's own address, and asks for consent on another
        if (engineHost.startsWith("google.")) return Regex("(^|\\.)google(\\.[a-z]{2,3}){1,2}$").containsMatchIn(h)
        return h == engineHost || h.endsWith(".$engineHost")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(): WebView {
        val w = WebView(act)
        if (priv) try { WebViewCompat.setProfile(w, FIND_PROFILE) } catch (e: Exception) { }
        val s = w.settings
        // the phone page of the engine suits the small window, on a tablet too
        val major = Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(act))?.groupValues?.get(1) ?: "124"
        s.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        if (browser.devMode) DevTools.pageScale(act).let { if (it > 0) w.setInitialScale(it) }
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet()) } catch (e: Exception) { }
        val cookies = if (priv) try { ProfileStore.getInstance().getOrCreateProfile(FIND_PROFILE).cookieManager } catch (e: Exception) { null } else CookieManager.getInstance()
        cookies?.setAcceptThirdPartyCookies(w, false)
        w.setBackgroundColor(Color.WHITE)
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun css(): String = browser.pickerCss(pageHost)

            @JavascriptInterface
            fun shape(): String = if (wide) "16/9" else "1"

            @JavascriptInterface
            fun ready() { main.post { if (started) reveal.run() } }

            @JavascriptInterface
            fun pick(src: String, small: String) {
                fun ok(u: String) = u.startsWith("https://") || u.startsWith("http://") || u.startsWith("data:image/")
                if (!ok(src)) return
                act.js("try{KD.findSel(" + JSONObject.quote(src) + "," + JSONObject.quote(if (ok(small)) small else "") + ")}catch(e){}")
            }
        }, "kdfp")
        w.webViewClient = object : WebViewClient() {
            // a tap on anything that isn't a picture must not wander off to some other site in this little window
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame && !ours(request.url)
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? = browser.pickerBlock(request, pageHost)
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                url?.let { pageHost = Uri.parse(it).host ?: pageHost }
                started = true
                v.evaluateJavascript(script(), null)
            }
            override fun onPageFinished(v: WebView, url: String?) {
                v.evaluateJavascript(script(), null)
                if (fresh) { fresh = false; v.clearHistory() }
            }
            override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                close()
                return true
            }
        }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, script(), setOf("*")) } catch (e: Exception) { }
        w.visibility = View.GONE
        root.addView(w, minOf(root.childCount, root.indexOfChild(library) + 1), FrameLayout.LayoutParams(1, 1))
        view = w
        return w
    }

    /** Runs in the results page. A tap on a picture marks it and hands over its address. */
    private fun script(): String = """(function(){
if(window.__kdFp||window!==top)return;window.__kdFp=1;var mark=null;
function find(e){var t=e.target,l=document.elementsFromPoint(e.clientX,e.clientY),i=null;
for(var n=0;n<l.length;n++){var x=l[n];if(x.tagName==='IMG'){var r=x.getBoundingClientRect();if(r.width>=60&&r.height>=60&&x.naturalWidth>=40){i=x;break}}}
if(!i||!t||!t.closest)return null;
var d=t.closest('dialog,[role=dialog],[aria-modal=true]');if(d&&!d.contains(i))return null;
var b=t.closest('button,input,select,textarea,[role=button],[role=tab]');if(b&&!b.contains(i)&&!b.querySelector('img')){var br=b.getBoundingClientRect(),ir=i.getBoundingClientRect();if(br.width<ir.width/2)return null}
return i}
window.addEventListener('click',function(e){if(going)return;var i=find(e);if(!i)return;e.preventDefault();e.stopImmediatePropagation();
var full=i.currentSrc||i.src||'',big=i.getAttribute('data-full');
if(mark){mark.style.outline=mark.__o||'';mark.style.outlineOffset=mark.__f||''}
mark=i;i.__o=i.style.outline;i.__f=i.style.outlineOffset;i.style.outline='4px solid $accent';i.style.outlineOffset='-4px';
if(window.kdfp)kdfp.pick(big||full,big?full:'')},true);
// the filter lists' hiding rules, then what they tend to miss here: a row of adverts and "get our app" boxes
var styled=null,hid=[],off=false,told=false,going=false;
function ready(){if(!told&&window.kdfp){told=true;kdfp.ready()}}
function gone(x){x.style.setProperty('display','none','important')}
// only the pictures are shown, as a plain dark grid over the top of the engine's own page, which carries on working underneath
var box=null,seen={};
function tile(src,full){
if(seen[full||src])return null;seen[full||src]=1;
if(!box){box=document.createElement('div');box.id='kd-grid';
box.style.cssText='position:fixed;left:0;top:0;right:0;bottom:0;z-index:2147483647;overflow-y:auto;background:#121212;display:grid;grid-template-columns:1fr 1fr;grid-auto-rows:max-content;gap:1.5vw;padding:1.5vw;box-sizing:border-box';
document.documentElement.appendChild(box)}
var i=document.createElement('img');i.src=src;if(full)i.setAttribute('data-full',full);i.alt='';
i.style.cssText='display:block;width:100%;aspect-ratio:'+kdfp.shape()+';object-fit:cover;border-radius:2vw;background:#222';
i.onerror=function(){this.remove()};box.appendChild(i);return i}
function low(){return !box||box.scrollTop+box.clientHeight>box.scrollHeight-box.clientHeight}
// Bing lists the full size address of each picture, and hands out further ones itself
function bing(){
var q=new URLSearchParams(location.search).get('q')||'',next=0,busy=false,dry=0,waited=0;
function add(doc){
var l=doc.querySelectorAll('a[m]'),got=0;
for(var n=0;n<l.length;n++){var m=null;try{m=JSON.parse(l[n].getAttribute('m'))}catch(_){}
if(m&&m.murl&&m.turl&&tile(m.turl,m.murl))got++}
if(got)ready();
return got}
function more(){
if(busy||dry>1||!low())return;busy=true;
fetch('/images/async?q='+encodeURIComponent(q)+'&first='+next+'&count=35&mmasync=1').then(function(r){return r.text()}).then(function(t){
var got=add(new DOMParser().parseFromString(t,'text/html'));next+=35;dry=got?0:dry+1;busy=false}).catch(function(){busy=false;dry++})}
var wait=setInterval(function(){
if(!window.kdfp){clearInterval(wait);return}
if(!document.body)return;
if(add(document)||++waited>8){clearInterval(wait);next=Object.keys(seen).length;more();setInterval(more,400)}},200)}
if(/(^|\.)bing\.com$/.test(location.hostname)){bing();return}
function tidy(){
if(!window.kdfp||!document.body||off)return;
if(!styled){var c=kdfp.css();if(c){styled=document.createElement('style');styled.textContent=c;document.documentElement.appendChild(styled)}}
var l=document.body.querySelectorAll('h1,h2,h3,h4,span,div');
for(var n=0;n<l.length;n++){var h=l[n];if(h.childElementCount||!/^\s*(ads|sponsored( ads)?)\s*$/i.test(h.textContent))continue;
var p=h,m=0;for(var k=0;k<6&&m<2&&p.parentElement&&p.parentElement!==document.body;k++){p=p.parentElement;m=p.querySelectorAll('img').length}
if(m>=2&&m<=12&&p.offsetHeight<innerHeight*1.2&&!p.querySelector('input,form')&&(p.textContent.match(/[£€$] ?[0-9]/g)||[]).length>=2){gone(p);hid.push(p)}}
var a=document.body.querySelectorAll('a,button');
for(var j=0;j<a.length;j++){var t=a[j].textContent;if(t.length>60||!/(try|get|install|download|open|switch to|use)\b.{0,30}\b(app|browser)\b/i.test(t))continue;
for(var q=a[j];q&&q!==document.body;q=q.parentElement){var cs=getComputedStyle(q).position;if(cs==='fixed'||cs==='sticky'){gone(q);break}}}}
// the other engines: their result pictures are copied into the grid, and their page is scrolled to fetch more
var lost=0,still=0;
function collect(){
if(!window.kdfp||!document.body)return;
var l=Array.prototype.filter.call(document.images,function(x){
if(x.parentElement===box||x.naturalWidth<100||x.naturalHeight<80)return false;
var r=x.getBoundingClientRect();return r.width>=90&&r.height>=80&&!x.closest('dialog,[role=dialog],[aria-modal=true],header')});
// should the pictures vanish along with the clutter, everything is put back and left alone
if(!box&&!l.length&&!off&&Array.prototype.filter.call(document.images,function(x){return x.naturalWidth>=90}).length>=4){
if(++lost>=6){off=true;if(styled)styled.remove();hid.forEach(function(x){x.style.removeProperty('display')})}return}
if(!box&&l.length<4)return;   // a consent or "are you human" page is left to be seen
var got=0;l.forEach(function(x){var u=x.currentSrc||x.src;if(u&&tile(u))got++});
if(box)ready();
if(!low()){still=0;return}
still=got?0:still+1;
var end=window.scrollY+innerHeight>=document.documentElement.scrollHeight-4;
if(end&&still%8===4){window.scrollBy(0,-innerHeight/2);
var b=Array.prototype.filter.call(document.querySelectorAll('button,a,[role=button]'),function(x){return /^\s*(more (results|images)|load more( images| results)?|show more( images| results)?)\s*$/i.test(x.textContent)})[0];
if(b){going=true;b.click();going=false}}
else window.scrollBy(0,innerHeight*0.7)}
setInterval(function(){tidy();collect()},300)})();"""
}
