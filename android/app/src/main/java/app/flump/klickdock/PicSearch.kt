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
class PicSearch(private val act: MainActivity, private val root: FrameLayout, private val library: WebView, private val browser: BrowserView) {
    private var view: WebView? = null
    private var priv = false
    private var engineHost = ""
    @Volatile private var pageHost = ""
    private var accent = "#4f8cff"
    private var fresh = false   // a new search starts its own history

    fun privateSupported(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Exception) { false }

    fun open(url: String, privately: Boolean, colour: String) {
        if (!url.startsWith("https://")) return
        if (view != null && priv != privately) close()
        priv = privately
        engineHost = (Uri.parse(url).host ?: "").removePrefix("www.").removePrefix("search.")
        if (Regex("^#[0-9A-Fa-f]{6}$").matches(colour)) accent = colour
        pageHost = Uri.parse(url).host ?: ""
        val w = view ?: make()
        fresh = true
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
            }, Handler(Looper.getMainLooper()))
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
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet()) } catch (e: Exception) { }
        val cookies = if (priv) try { ProfileStore.getInstance().getOrCreateProfile(FIND_PROFILE).cookieManager } catch (e: Exception) { null } else CookieManager.getInstance()
        cookies?.setAcceptThirdPartyCookies(w, false)
        w.setBackgroundColor(Color.WHITE)
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun shield(): Boolean = browser.pickerShield(pageHost, priv)

            @JavascriptInterface
            fun css(): String = browser.pickerCss(pageHost, priv)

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
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? = browser.pickerBlock(request, pageHost, priv)
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) {
                url?.let { pageHost = Uri.parse(it).host ?: pageHost }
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
window.addEventListener('click',function(e){var i=find(e);if(!i)return;e.preventDefault();e.stopImmediatePropagation();
var small=i.currentSrc||i.src||'',full=small;
var a=i.closest('a[m]');if(a){try{full=JSON.parse(a.getAttribute('m')).murl||small}catch(_){}}
if(mark){mark.style.outline=mark.__o||'';mark.style.outlineOffset=mark.__f||''}
mark=i;i.__o=i.style.outline;i.__f=i.style.outlineOffset;i.style.outline='4px solid $accent';i.style.outlineOffset='-4px';
if(window.kdfp)kdfp.pick(full,full===small?'':small)},true);
// the Shield's hiding rules, then what they tend to miss here: a row of adverts and "get our app" boxes
var styled=false;
function gone(x){x.style.setProperty('display','none','important')}
function tidy(){
if(!window.kdfp||!kdfp.shield()||!document.body)return;
if(!styled){var c=kdfp.css();if(c){var s=document.createElement('style');s.textContent=c;document.documentElement.appendChild(s);styled=true}}
var l=document.body.querySelectorAll('h1,h2,h3,h4,span,div');
for(var n=0;n<l.length;n++){var h=l[n];if(h.childElementCount||!/^\s*(ads|sponsored( ads)?)\s*$/i.test(h.textContent))continue;
var p=h,m=0;for(var k=0;k<6&&m<2&&p.parentElement&&p.parentElement!==document.body;k++){p=p.parentElement;m=p.querySelectorAll('img').length}
if(m>=2&&m<=12&&p.offsetHeight<innerHeight*1.2)gone(p)}
var a=document.body.querySelectorAll('a,button');
for(var j=0;j<a.length;j++){var t=a[j].textContent;if(t.length>60||!/(try|get|install|download|open|switch to|use)\b.{0,30}\b(app|browser)\b/i.test(t))continue;
for(var q=a[j];q&&q!==document.body;q=q.parentElement){var cs=getComputedStyle(q).position;if(cs==='fixed'||cs==='sticky'){gone(q);break}}}}
// takes away everything above the first result picture, so the pictures start at the top
function big(x){var r=x.getBoundingClientRect();return r.width>=90&&r.height>=80}
function lift(){
if(!document.body||window.scrollY>60)return;var l=document.images,i=null;
for(var n=0;n<l.length;n++){if(big(l[n])&&l[n].naturalWidth>=40){i=l[n];break}}
if(!i)return;
for(var p=i;p&&p!==document.body;p=p.parentElement){
for(var x=p.previousElementSibling;x;x=x.previousElementSibling){
if(/^(SCRIPT|STYLE|LINK|DIALOG)$/.test(x.tagName)||x.matches('[role=dialog],[aria-modal=true]'))continue;
if(Array.prototype.some.call(x.querySelectorAll('img'),big))continue;
var cs=getComputedStyle(x),r=x.getBoundingClientRect();if(cs.position==='fixed'&&(r.top>100||r.height>250))continue;
if(cs.display!=='none')gone(x)}
if(p!==i){p.style.setProperty('padding-top','0','important');p.style.setProperty('margin-top','0','important')}}
document.body.style.setProperty('padding-top','0','important')}
setInterval(function(){tidy();lift()},400)})();"""
}
