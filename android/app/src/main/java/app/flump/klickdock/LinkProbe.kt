package app.flump.klickdock

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/**
 * The link checker's second look. A plain request only gets a number back, and plenty of working sites answer a robot with an error.
 * So a link that fails it is opened in a real page that is never shown, and judged the same way as a page you open yourself.
 */
class LinkProbe(private val act: MainActivity) {
    companion object {
        // wording of "not found", removed, parked and for sale pages. Written so both Kotlin and the page's script read it the same way.
        const val JUNK_TITLE = """^(404\s*($|[-–—|:])|404 not found|page not found|not found|error 404)|\b(error 404|404 (not found|error|page))\b|page not found|not found\s*\(#?404\)"""
        const val JUNK_TEXT = """(domain (name )?(is|may be) for sale|buy this domain|this domain (has expired|is parked)|parked (free|domain)|account (has been )?suspended|page (can(no|’|')t|could not) be found|page not found|site not found|there isn't a github pages site here|this page (isn(’|')t|is not) (available|found)|lost your way|this paste has been (deemed|removed)|not found \(#?404\))"""

        /** True when the page on screen is one of those, whatever number it answered with. */
        const val JUNK_JS = """(function(){
  var t = (document.title || '').trim(), b = document.body ? (document.body.innerText || '') : '';
  if (/$JUNK_TITLE/i.test(t)) return true;
  if (b.length > 2000) return false;
  return /$JUNK_TEXT/i.test(t + ' ' + b);
})()"""

        /** The page's main headings, or its title when it has none. Ones that only say "not found" are left out. */
        const val HEADS_JS = """(function(){
  var h = [].map.call(document.querySelectorAll('h1'), function(e){ return (e.innerText || e.textContent || '').trim(); }).filter(Boolean);
  if (!h.length) h = [(document.title || '').trim()];
  return h.filter(function(s){ return !/$JUNK_TITLE/i.test(s); }).slice(0, 5).map(function(s){ return s.slice(0, 300); });
})()"""

        private const val LIMIT_MS = 7000L
        private const val SETTLE_MS = 1500L
    }

    private class Job(val url: String, val done: (String) -> Unit)

    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayDeque<Job>()
    private val open = HashMap<WebView, () -> Unit>()   // each page with the way to give up on it
    private var closed = false

    /** How many pages are opened at once: ten with 8 GB of memory or more, four on anything smaller. */
    val atOnce: Int by lazy {
        val am = act.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        if (!am.isLowRamDevice && mem.totalMem >= 7_000_000_000L) 10 else 4   // an 8 GB device reports a bit under 8
    }

    /** done gets {"ok":true,"final":"https://..."} or {"ok":false}, with "gone":true when the page itself says it isn't there. */
    fun add(url: String, done: (String) -> Unit) {
        main.post {
            if (closed) return@post
            waiting.addLast(Job(url, done))
            next()
        }
    }

    /** For Stop: everything waiting or still loading is answered with a no and shut. */
    fun stop() {
        main.post {
            val left = waiting.toList()
            waiting.clear()
            left.forEach { it.done(JSONObject().put("ok", false).toString()) }
            open.values.toList().forEach { it() }
        }
    }

    fun destroy() {
        closed = true
        waiting.clear()
        main.removeCallbacksAndMessages(null)
        open.keys.forEach { it.destroy() }
        open.clear()
    }

    private fun next() {
        while (!closed && open.size < atOnce) {
            val job = waiting.removeFirstOrNull() ?: return
            look(job)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun look(job: Job) {
        val no = JSONObject().put("ok", false).toString()
        if (!job.url.startsWith("http://") && !job.url.startsWith("https://")) { job.done(no); return }
        val w = try { WebView(act) } catch (e: Exception) { job.done(no); return }
        var over = false
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)   // set from the loading thread too
        val code = java.util.concurrent.atomic.AtomicInteger(0)
        lateinit var limit: Runnable
        lateinit var judge: Runnable
        fun finish(answer: String) {
            if (over) return
            over = true
            main.removeCallbacks(limit); main.removeCallbacks(judge)
            open.remove(w)
            w.stopLoading()
            main.post { w.destroy() }
            job.done(answer)
            next()
        }
        // some pages answer "not found" and still show everything, so the headings go back for the saved name to be looked for
        fun finishWithHeads(answer: JSONObject) {
            w.evaluateJavascript(HEADS_JS) { h ->
                try { answer.put("heads", org.json.JSONArray(h)) } catch (e: Exception) { }
                finish(answer.toString())
            }
        }
        fun notThere() = code.get() == 404 || code.get() == 410
        open[w] = { finish(no) }
        fun yes(url: String) = JSONObject().put("ok", true).put("final", url).toString()
        // Out of time. A page that has put real words on screen works even if it is still loading, anything else gets no more waiting.
        limit = Runnable {
            val url = w.url ?: ""
            if (url.startsWith("http") && notThere()) {
                main.postDelayed({ finish(no) }, 1000)
                finishWithHeads(JSONObject().put("ok", false))
            } else if (failed.get() || !url.startsWith("http")) finish(no)
            else {
                main.postDelayed({ finish(no) }, 1000)   // in case the page is too stuck to be read
                w.evaluateJavascript(JUNK_JS) { junk ->
                    w.evaluateJavascript("(document.body?document.body.innerText.trim().length:0)") { n ->
                        finish(if (junk != "true" && (n.toIntOrNull() ?: 0) > 200) yes(url) else no)
                    }
                }
            }
        }
        val gone = JSONObject().put("ok", false).put("gone", true).toString()
        judge = Runnable {
            val url = w.url ?: ""
            if (notThere()) finishWithHeads(JSONObject().put("ok", false).put("gone", true))
            else if (!url.startsWith("http")) finish(no)
            else w.evaluateJavascript(JUNK_JS) { junk -> finish(if (junk == "true") gone else if (failed.get()) no else yes(url)) }
        }
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.loadsImagesAutomatically = false
        w.settings.cacheMode = WebSettings.LOAD_DEFAULT
        w.settings.userAgentString = w.settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme != "http" && request.url.scheme != "https"

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // a new page is being asked for, so the last one's error no longer counts
                if (request.isForMainFrame && !request.isRedirect) { failed.set(false); code.set(0) }
                return null
            }

            override fun onPageFinished(view: WebView, url: String) {
                // wait a moment, pages that move on or fill themselves in start this again
                main.removeCallbacks(judge)
                if (!over) main.postDelayed(judge, SETTLE_MS)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failed.set(true)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) { failed.set(true); code.set(errorResponse.statusCode) }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) { handler.cancel() }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { finish(no); return true }
        }
        // a link that hands over a file works, nothing is saved
        w.setDownloadListener { u, _, _, _, _ -> finish(yes(u)) }
        // never shown, but given a screen's size so pages lay themselves out as usual
        w.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, 1080, 1920)
        main.postDelayed(limit, LIMIT_MS)
        w.loadUrl(job.url)
    }
}
