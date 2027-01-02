package app.flump.klickdock

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.concurrent.Executors

/**
 * The library (the web interface in the web/ folder) runs in a WebView. This class is the bridge it talks to: opening links in the
 * built-in browser or another browser, reading page titles and icons, checking links, saving backups, and updating the app.
 */
@SuppressLint("SetJavaScriptEnabled")
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private lateinit var browser: BrowserView
    private lateinit var picSearch: PicSearch
    private lateinit var updater: Updater
    private val drive by lazy { DriveAuth(this) { id, json -> reply(id, json) } }
    private val pool = Executors.newFixedThreadPool(6)
    private val checkPool = Executors.newFixedThreadPool(24)   // link checks wait on slow sites, so they have their own
    private val probe by lazy { LinkProbe(this) }   // the link checker's second look
    private var dark = true
    private var pageReady = false
    private var pendingShare: String? = null
    private var pendingNote: String? = null
    /** The address bar's search page, with %s where the words go. The library sends it. */
    @Volatile var searchUrl = "https://duckduckgo.com/?q=%s"

    /** The browser's engine button: uses it now and tells the library so the Settings choice follows. */
    fun chooseEngine(key: String, url: String) {
        searchUrl = url
        js("try{KD.setEngine('" + key + "')}catch(e){}")
    }

    private val bgDark: Int get() = Skin.now?.takeIf { !it.light }?.bg ?: 0xFF0F1115.toInt()
    private val bgLight: Int get() = Skin.now?.takeIf { it.light }?.bg ?: 0xFFE8E4DA.toInt()
    private val appUrl = "https://appassets.androidplatform.net/app/index.html"

    // ---------- start-up ----------

    private val assetLoader: WebViewAssetLoader by lazy {
        WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/app/", WebViewAssetLoader.PathHandler { path -> appPage(path) })
            .build()
    }

    // Serves the interface files (index.html, style.css and the js/ and fonts/ folders) from the app's assets.
    private fun appPage(path: String): WebResourceResponse? {
        if (!Regex("^[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*\\.(html|css|js|mp3|woff2)$").matches(path)) return null
        val mime = when (path.substringAfterLast('.')) { "html" -> "text/html"; "css" -> "text/css"; "mp3" -> "audio/mpeg"; "woff2" -> "font/woff2"; else -> "text/javascript" }
        val stream = try { assets.open(path) } catch (e: java.io.IOException) { return null }
        val r = WebResourceResponse(mime, if (mime == "audio/mpeg" || mime == "font/woff2") null else "utf-8", stream)
        r.responseHeaders = mapOf("Cache-Control" to "no-cache")
        return r
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(DevTools.wrap(base))
    }

    private var quickCover: View? = null

    private fun dropCover() {
        val c = quickCover ?: return
        quickCover = null
        c.animate().alpha(0f).setDuration(200).withEndAction { (c.parent as? ViewGroup)?.removeView(c) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Reset.finishIfPending(this)   // after "Reset everything" the fresh start wipes the old data before anything is read
        super.onCreate(savedInstanceState)
        DevTools.applyLayout(this)
        // files handed to other apps last time don't stay behind
        if (savedInstanceState == null) pool.execute { try { ShareProvider.dir(this).listFiles()?.forEach { it.delete() } } catch (e: Exception) { } }
        // start in the look the app was last in, so a light start doesn't show black before the library draws
        dark = getSharedPreferences("kd_native", 0).getBoolean("dark", true)
        Skin.load(this)
        val startC = if (dark) bgDark else bgLight
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(startC))
        window.statusBarColor = startC
        window.navigationBarColor = startC
        if (!dark) {
            @Suppress("DEPRECATION") run {
                var f = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26) f = f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                window.decorView.systemUiVisibility = f
            }
        }
        updater = Updater(this)

        web = makeLibrary(startC)
        DevTools.applyLayout(this)   // the web view has just reset the screen's measurements

        root = FrameLayout(this)
        root.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        browser = BrowserView(this)
        picSearch = PicSearch(this, root, { web }, browser)
        root.addView(browser, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) root.viewTreeObserver.addOnPreDrawListener { if (clearTop()) false else { slideTop(); keyboardRoom(); true } }   // a frame that is still to be laid out again is never shown
        if (Build.VERSION.SDK_INT >= 33) splashScreen.setSplashScreenTheme(android.content.res.Resources.ID_NULL)
        // after a change of screen the cover stays on until the page has drawn
        DevTools.quickWords(this)?.let { words ->
            val colour = if (dark) 0xFF262E3F.toInt() else 0xFFCFC9BB.toInt()
            val c = RelaunchActivity.coverView(this, colour, words)
            c.setBackgroundColor(colour)
            c.isClickable = true
            (window.decorView as ViewGroup).addView(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            quickCover = c
            c.postDelayed({ dropCover() }, 4000)   // should the page never ask
        }
        (root.parent as? View)?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> DevTools.box(this, root) }
        // a screen being tried takes the app's own full screen at once, so changing screens doesn't flash the tablet's bars
        if (browser.devMode && DevTools.fakeScreen(this)) setFullscreen(false)
        DevTools.watchCrashes(this) { browser.devMode }
        if (browser.devMode && DevTools.slow(this)) DevTools.applySlow(this, true)
        window.decorView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> claimSides() }
        browser.restore()
        window.decorView.post { underNav() }
        web.postDelayed({ try { browser.prewarm() } catch (e: Exception) { } }, 1500)
        if (intent?.action == Intent.ACTION_SEND) leaveBrowser()   // started by a share: show the library so the add box is seen
        handleIntent(intent)
        web.loadUrl(appUrl)
    }

    /** The library's web view, set up and ready to load. */
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun makeLibrary(back: Int): WebView {
        val web = WebView(this)
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        // a phone being tried must not stretch at the ends the way the tablet's own screen does
        if (DevTools.layout(this) == "phone") web.overScrollMode = View.OVER_SCROLL_NEVER
        web.setBackgroundColor(back)
        // In full screen Android passes the keyboard on to the page, which then shoves itself up before room is made for it.
        // keyboardRoom() makes that room, so the page is never told about the keyboard
        if (Build.VERSION.SDK_INT >= 30) web.setOnApplyWindowInsetsListener { v, ins ->
            v.onApplyWindowInsets(android.view.WindowInsets.Builder(ins).setInsets(android.view.WindowInsets.Type.ime(), android.graphics.Insets.NONE).build())
        }
        val s = web.settings
        s.setSupportZoom(false)   // pinching resizes the cards, the page handles that itself
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false   // the launch jingle plays without a tap
        s.allowFileAccess = false
        s.allowContentAccess = false
        // link previews and icons come from all over the web, some of them over plain http
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (browser.devMode && m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR)
                    DevTools.note(this@MainActivity, "error", "Library page: " + m.message() + "\n" + m.sourceId().substringAfterLast('/') + " line " + m.lineNumber())
                return false
            }
            override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
                chooseFile(callback, params, own = true)
            // the authenticator scans QR codes. Only the app's own page, and only the camera
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                val cam = android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE
                if (request.origin?.host != "appassets.androidplatform.net" || request.resources.any { it != cam }) { request.deny(); return }
                runOnUiThread {
                    askAndroidPerms(arrayOf(android.Manifest.permission.CAMERA)) { ok ->
                        try { if (ok) request.grant(arrayOf(cam)) else request.deny() } catch (e: Exception) { }
                    }
                }
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoader.shouldInterceptRequest(request.url)

            // The library never navigates away. Any web link that gets here goes to the other browser.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == "appassets.androidplatform.net") return false
                val scheme = request.url.scheme
                if (scheme == "http" || scheme == "https") openExternal(request.url.toString(), false)
                return true
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                libraryDied(view)
                return true
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        return web
    }

    private var libraryDiedAt = 0L
    /** The page process died. A WebView can't be used again after that, so the library gets a new one in the same place and the browser with its tabs stays as it is. If that isn't enough the whole screen is built afresh. */
    private fun libraryDied(dead: WebView?) {
        if (dead != null && dead !== web) return
        if (browser.devMode) DevTools.note(this, "crash", "The library page's process died")
        pageReady = false
        Vault.clear()
        hideRecents(false)
        val now = System.currentTimeMillis()
        val again = now - libraryDiedAt < 20000
        libraryDiedAt = now
        if (again) { recreate(); return }
        try {
            picSearch.close()
            endOver()
            val at = root.indexOfChild(web)
            root.removeView(web)
            web.destroy()
            web = makeLibrary(barColour())
            root.addView(web, maxOf(at, 0), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            web.loadUrl(appUrl)
        } catch (e: Exception) { recreate() }
    }

    /** Leaves the app out of the recent apps picture while private links or passwords are open. Screenshots still work (Android 13 and later). */
    private fun hideRecents(on: Boolean) { runOnUiThread { if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on) } }

    // ---------- shared links ----------

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) { openFromOutside(i); return }
        if (i?.action == NoteAlarms.OPEN) {
            // coming back from the recent apps list hands over the old reminder again
            if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) pendingNote = i.getStringExtra("note")
            i.action = null
            if (pageReady) js("window.__note&&window.__note()")
            return
        }
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val url = Regex("https?://[^\\s]+").find(text)?.value ?: ""
        val title = i.getStringExtra(Intent.EXTRA_SUBJECT) ?: i.getStringExtra(Intent.EXTRA_TITLE) ?: ""
        // words without a link become a note
        pendingShare = (if (url.isEmpty()) JSONObject().put("text", text.take(200_000)) else JSONObject().put("url", url)).put("title", title).toString()
        i.action = null   // handled
        if (pageReady) js("window.__shared&&window.__shared()")
    }

    /** A link tapped in another app, when KlickDock is picked to open it. Web addresses only. */
    private fun openFromOutside(i: Intent) {
        val uri = i.data ?: return
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return
        i.action = null   // handled
        // coming back from the recent apps list hands over the old link again, which is not a new tap
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        root.post { picSearch.close(); browser.open(uri.normalizeScheme().toString()) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.action == Intent.ACTION_SEND || intent?.action == NoteAlarms.OPEN) leaveBrowser()   // only something shared, or a reminder, takes you back to the library
        handleIntent(intent)
    }

    // ---------- helpers other classes call ----------

    fun js(code: String) { runOnUiThread { web.evaluateJavascript(code, null) } }

    /** Runs a script in the library page and gives back what it returned, without the quotes. */
    fun evalJs(code: String, cb: (String) -> Unit) { runOnUiThread { web.evaluateJavascript(code) { r -> cb(r?.trim('"') ?: "") } } }

    fun toast(msg: String) { runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() } }

    fun tabsChanged(n: Int) { js("window.__tabs&&window.__tabs($n)") }

    // ---------- a window of the library over the web page ----------

    /** The library is in front of the browser, see-through but for its window. */
    private var over = false
    private var overTurn = 0

    /** From the browser's star and its save message: the link's edit window comes up over the page, and the page is still there after it. */
    fun editLinkFromBrowser(id: String) {
        val edit = "(function(){try{return KD.editLink(" + JSONObject.quote(id) + ")}catch(e){return false}})()"
        if (!browser.isOpen) { if (!over) web.evaluateJavascript(edit, null); return }
        over = true
        val turn = ++overTurn
        browser.goUnder()
        // All of it is made ready behind the browser, and only then does the library come to the front.
        // See-through first: done on the way to the front, the plain colour was still there for one frame, a flash over the whole screen
        web.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        web.evaluateJavascript("(function(){try{return KD.overOn()}catch(e){return false}})()") { r ->
            if (!over || turn != overTurn) return@evaluateJavascript
            if (r != "true") { leaveBrowser(); web.evaluateJavascript(edit, null); return@evaluateJavascript }   // the library has something open of its own
            var up = false
            fun rise() {
                if (up || !over || turn != overTurn) return
                up = true
                web.bringToFront()
                web.requestFocus()
                js("try{KD.overStep(2)}catch(e){}")   // now it slides
            }
            web.evaluateJavascript(edit) { ok ->
                if (!over || turn != overTurn) return@evaluateJavascript
                if (ok != "true") { endOver(); return@evaluateJavascript }
                // drawn once in its place, then once below the screen, so the slide has nothing left to draw
                drawn {
                    if (up || !over || turn != overTurn) return@drawn
                    web.evaluateJavascript("try{KD.overStep(1)}catch(e){}") { drawn { rise() } }
                }
                web.postDelayed({ rise() }, 600L)   // should it never say that it has drawn
            }
        }
    }

    /** Once the library has drawn what it was last told to show. */
    private fun drawn(then: () -> Unit) {
        web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() { override fun onComplete(requestId: Long) { web.postOnAnimation { then() } } })
    }

    /** The window has gone: the browser is in front again. */
    fun endOver() {
        if (!over) return
        over = false
        browser.bringToFront()
        web.setBackgroundColor(barColour())
        setKeyboardRoom(0)
        js("try{KD.overOff()}catch(e){}")
        browser.comeUp()
    }

    /** Back to the library for something that is shown there. */
    private fun leaveBrowser() {
        endOver()
        if (browser.isOpen) browser.hide()
    }

    fun browserHidden() { web.requestFocus() }

    /** Asks the library whether an address is already saved, on the main thread. */
    /** "none", "saved" or "later" (saved and on the reading list). */
    fun saveState(url: String, cb: (String) -> Unit) {
        web.evaluateJavascript("(function(){try{return KD.saveState(" + JSONObject.quote(url) + ")}catch(e){return 'none'}})()") { r -> cb(r?.trim('"') ?: "none") }
    }

    /** Whether an address is saved, and the id of its link when it is. */
    fun saveInfo(url: String, cb: (String, String) -> Unit) {
        web.evaluateJavascript("(function(){try{return KD.saveInfo(" + JSONObject.quote(url) + ")}catch(e){return 'err:'}})()") { r ->
            val v = r?.trim('"')?.takeIf { it != "null" && it.isNotEmpty() } ?: "err:"
            cb(v.substringBefore(":"), v.substringAfter(":", ""))
        }
    }

    /** The saved links by folder, as JSON, for the browser's Bookmarks list. */
    fun bookmarks(cb: (String) -> Unit) {
        web.evaluateJavascript("(function(){try{return KD.bookmarks()}catch(e){return '[]'}})()") { r ->
            val v = try { org.json.JSONTokener(r ?: "").nextValue() as? String } catch (e: Exception) { null }
            cb(v ?: "[]")
        }
    }

    fun removeLater(url: String) {
        web.evaluateJavascript("(function(){try{return KD.removeLater(" + JSONObject.quote(url) + ")}catch(e){return 'bad'}})()") { r ->
            toast(if (r?.trim('"') == "ok") "Removed from your reading list" else "Couldn’t change that link")
        }
    }

    fun saveToDock(url: String, title: String, later: Boolean = false) {
        web.evaluateJavascript("(function(){try{return KD.saveFromBrowser(" + JSONObject.quote(url) + "," + JSONObject.quote(title) + "," + later + ")}catch(e){return 'bad'}})()") { r ->
            val v = r?.trim('"') ?: "bad"
            val kind = v.substringBefore(":")
            val id = v.substringAfter(":", "")
            when (kind) {
                "added" -> runOnUiThread { browser.editToast("Saved to KlickDock", id) }
                "later" -> runOnUiThread { browser.editToast("Added to your reading list", id) }
                "listed" -> toast("Already on your reading list")
                "exists" -> toast("Already in KlickDock")
                else -> toast("Couldn’t save that link")
            }
        }
    }

    /** Set by the library's "Pick the external browser each time" switch. */
    @Volatile var chooserOn = false
    /** The library's own "full screen" switch (the system bars hide). Video full screen goes through setFullscreen as before. */
    @Volatile var libFull = false
    private var fullTold = false

    fun openExternal(url: String, chooser: Boolean, usePref: Boolean = true) {
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") return
        runOnUiThread {
            try {
                // when KlickDock is the phone's browser a plain open would come straight back here, so the others are listed
                if (chooser || (usePref && chooserOn) || wouldComeBack(uri)) pickBrowser(uri)
                else startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                toast("No browser found")
            }
        }
    }

    private fun wouldComeBack(uri: Uri): Boolean {
        val to = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return to == packageName || to == "android"
    }

    /** Lists the browsers on the device ourselves. Android 12 and later only show the default browser in its own "Open with" list. */
    private fun pickBrowser(uri: Uri) {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.w3.org/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val found = packageManager.queryIntentActivities(probe, PackageManager.MATCH_ALL)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        if (found.isEmpty()) { toast("No browser found"); return }
        val ctx = android.view.ContextThemeWrapper(this, if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
        var win: android.app.AlertDialog? = null
        val rows = found.map { r ->
            browser.winRow(ctx, r.loadLabel(packageManager), r.loadIcon(packageManager)) {
                win?.dismiss()
                val ai = r.activityInfo
                try { startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).setClassName(ai.packageName, ai.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { toast("Couldn’t open that browser") }
            }
        }
        val dlg = android.app.AlertDialog.Builder(ctx).setTitle("Open with")
            .setView(browser.winCard(ctx, rows))
            .setNegativeButton("Cancel", null).create()
        win = dlg
        dlg.show()
        browser.themeDialog(dlg)
    }

    fun copyText(text: String) {
        runOnUiThread {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("link", text))
            if (Build.VERSION.SDK_INT < 33) toast("Link copied")
        }
    }

    /** A password or code. Android is told to keep it out of the preview it shows after a copy. */
    private fun copySecret(text: String) {
        runOnUiThread {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("KlickDock", text)
            if (Build.VERSION.SDK_INT >= 24) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            cm.setPrimaryClip(clip)
        }
    }

    /** Clears a copied password, but not something copied since. Away from the app Android doesn't say what is there, so then it is always cleared. */
    private fun clearSecret(text: String) {
        runOnUiThread {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val there = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                if (there != null && there != text) return@runOnUiThread
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            } catch (e: Exception) { }
        }
    }

    fun shareText(url: String, title: String) {
        runOnUiThread {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
            if (title.isNotEmpty()) send.putExtra(Intent.EXTRA_SUBJECT, title)
            try { startActivity(Intent.createChooser(send, "Share link")) } catch (e: Exception) { toast("Nothing to share with") }
        }
    }

    /** The full screen switch from the browser menu. It is the same switch as in the library, so the library setting follows it. */
    fun toggleLibFull() {
        keepFull(!libFull)
        browser.updateTopGap()
        setFullscreen(false)
        js("try{__setFull(" + libFull + ")}catch(e){}")
    }

    /** A screen being tried on a tablet has a full screen switch of its own, and the tablet's window stays as the app itself was set. */
    private fun keepFull(on: Boolean) {
        libFull = on
        if (!(browser.devMode && DevTools.fakeScreen(this))) getSharedPreferences("kd_native", 0).edit().putBoolean("full", on).apply()
    }

    /** True when the device is set to swipe gestures rather than navigation buttons. */
    private fun gestureNav(): Boolean {
        val id = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        return id != 0 && resources.getInteger(id) == 2
    }

    // A swipe that brings back a hidden system bar is also handed to the app, so the page scrolled with it. In full screen a swipe
    // that starts at such an edge and heads inwards is kept from the page. Taps and movement along the edge go through as usual.
    private var topHidden = false
    private var navHidden = false
    private var edgeFrom = 0   // 0 none, 1 top, 2 bottom, 3 left, 4 right, 5 and 6 the sides of a tried phone
    private var edgeTaken = false
    private var edgeX = 0f
    private var edgeY = 0f

    /** The side a phone's navigation buttons are on when it is turned, 3 left or 4 right, 0 when they are at the bottom. */
    @Suppress("DEPRECATION")
    private fun buttonSide(): Int {
        if (resources.configuration.smallestScreenWidthDp >= 600) return 0
        return when (windowManager.defaultDisplay.rotation) {
            android.view.Surface.ROTATION_90 -> 4
            android.view.Surface.ROTATION_270 -> 3
            else -> 0
        }
    }

    /** Some phones with buttons add their own swipe from the side while the buttons are hidden, and take the swipe for it without
     *  going back. With the buttons hidden Android lets an app keep the whole of an edge, so the sides are claimed here. */
    private fun claimSides() {
        if (Build.VERSION.SDK_INT < 29) return
        val v = window.decorView
        val w = v.width
        val h = v.height
        val want = ArrayList<android.graphics.Rect>()
        if (navHidden && !gestureNav() && w > 0 && h > 0) {
            val edge = (32 * resources.displayMetrics.density).toInt()
            if (buttonSide() != 3) want.add(android.graphics.Rect(0, 0, edge, h))
            if (buttonSide() != 4) want.add(android.graphics.Rect(w - edge, 0, w, h))
        }
        if (v.systemGestureExclusionRects != want) v.systemGestureExclusionRects = want
    }

    private var touchView: TouchView? = null

    // drawn over the library and the browser alike, so a screen recording shows what the fingers did
    private fun showTouch(ev: android.view.MotionEvent) {
        val want = browser.devMode && getSharedPreferences("kd_native", 0).getBoolean("showtouch", false)
        if (!want) {
            touchView?.let { (it.parent as? ViewGroup)?.removeView(it); touchView = null }
            return
        }
        val v = touchView ?: TouchView(this).also { touchView = it; (window.decorView as ViewGroup).addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) v.bringToFront()
        v.touch(ev)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && browser.devMode) DevTools.keepLayout(this)
        showTouch(ev)
        if (browser.devMode && DevTools.gestureOn(this)) DevTools.gesture(this, ev)
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                edgeTaken = false
                edgeX = ev.x
                edgeY = ev.y
                val edge = 24 * resources.displayMetrics.density
                val w = window.decorView.width
                val h = window.decorView.height
                edgeFrom = when {
                    topHidden && ev.y <= edge -> 1
                    navHidden && ev.y >= h - edge -> 2
                    navHidden && ev.x <= edge -> 3   // the buttons sit at the side when a phone is turned
                    navHidden && ev.x >= w - edge -> 4
                    else -> 0
                }
                // a screen tried on a tablet has its own two sides, well in from the tablet's where Android listens
                val box = if (edgeFrom == 0 && browser.devMode && DevTools.fakeScreen(this)) DevTools.boxOnScreen(this) else null
                if (box != null && ev.rawY >= box.top && ev.rawY <= box.bottom) {
                    // a thumb starts out on the frame or past it, as it would on a real phone, so the outside reach is the longer one
                    val d = resources.displayMetrics.density
                    // anywhere beside it counts, clear of the rail
                    if (ev.rawX <= box.left + 32 * d && ev.rawX > 64 * android.content.res.Resources.getSystem().displayMetrics.density) edgeFrom = 5
                    else if (ev.rawX >= box.right - 32 * d) edgeFrom = 6
                }
                // full screen on a tried screen: its own top and bottom edges bring its bars out, the frame beside them included
                if (edgeFrom == 0 && box != null && DevTools.full && ev.rawX >= box.left && ev.rawX <= box.right) {
                    // in the tablet's own sizes, so every model is as easy to catch. A swipe may start on the body round the screen or past it
                    val d = android.content.res.Resources.getSystem().displayMetrics.density
                    if (ev.rawY >= box.bottom - 56 * d && ev.rawY <= box.bottom + 96 * d) edgeFrom = 7
                    else if (ev.rawY <= box.top + 56 * d && ev.rawY >= box.top - 96 * d) edgeFrom = 8
                }
            }
            android.view.MotionEvent.ACTION_MOVE -> if (!edgeTaken && edgeFrom != 0) {
                val dx = ev.x - edgeX
                val dy = ev.y - edgeY
                val inward = when (edgeFrom) { 1, 8 -> dy; 2, 7 -> -dy; 3, 5 -> dx; else -> -dx }
                val along = kotlin.math.abs(if (edgeFrom <= 2 || edgeFrom >= 7) dx else dy)
                if (inward > android.view.ViewConfiguration.get(this).scaledTouchSlop / 2f && inward > along) {
                    edgeTaken = true
                    val cancel = android.view.MotionEvent.obtain(ev)
                    cancel.action = android.view.MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    // shown as soon as the swipe is clear, not on lifting, which the tablet's own gestures can take away
                    if (edgeFrom >= 7) DevTools.peek(this)
                }
            }
        }
        if (edgeTaken && ev.actionMasked == android.view.MotionEvent.ACTION_UP && (edgeFrom == 3 || edgeFrom == 4) && !gestureNav()) {
            // a swipe in from the side is Back, for devices with buttons only. With gestures Android already does it, videos included,
            // and doing it here too would go back twice. Not from the side a turned phone has its buttons on.
            val inward = if (edgeFrom == 3) ev.x - edgeX else edgeX - ev.x
            if (inward >= 60 * resources.displayMetrics.density && edgeFrom != buttonSide()) onBackPressed()
        }
        if (edgeTaken && ev.actionMasked == android.view.MotionEvent.ACTION_UP && (edgeFrom == 5 || edgeFrom == 6)) {
            val inward = if (edgeFrom == 5) ev.x - edgeX else edgeX - ev.x
            if (inward >= 40 * resources.displayMetrics.density) onBackPressed()
        }
        return if (edgeTaken) true else super.dispatchTouchEvent(ev)
    }

    @Suppress("DEPRECATION")
    fun setFullscreen(on: Boolean) {
        runOnUiThread {
            // on a screen being tried on a tablet the pretend one loses its own bars, the tablet's follow the app's own setting
            val fake = browser.devMode && DevTools.fakeScreen(this)
            DevTools.full = fake && (on || libFull)
            if (!DevTools.full) DevTools.unpeek()
            var f = window.decorView.systemUiVisibility
            val top = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            val all = top or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            val under = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            f = f and (all or under).inv()
            // With gesture navigation, hiding the bottom too makes Android ask for a second swipe before Back works, so the app's own
            // full screen leaves it alone there. Videos still take the whole screen.
            val video = on && !fake
            val hide = if (fake) getSharedPreferences("kd_native", 0).getBoolean("full", false) else on || libFull
            if (hide) f = f or (if (!video && gestureNav()) top else all)
            topHidden = hide
            navHidden = topHidden && (video || !gestureNav())
            claimSides()
            // the share sheet and other system boxes bring hidden bars back for a moment. Laid out underneath them, the app stays
            // where it is instead of jumping down and back. Older Android would stop making room for the keyboard, so not there.
            if (Build.VERSION.SDK_INT >= 30) {
                if (topHidden) f = f or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                if (navHidden) f = f or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            }
            window.decorView.systemUiVisibility = f
            underNav()
            if (Build.VERSION.SDK_INT >= 28) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = if (hide) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                window.attributes = lp
            }
            requestedOrientation = if (on && !fake) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (fake && ::root.isInitialized) { DevTools.applyLayout(this); DevTools.box(this, root) }
        }
    }

    /** Makes the chosen theme the app's own light or dark, which is what web pages are told. Android 12 and up, older ones follow the device. */
    private fun followThemeMode(mode: String) {
        if (Build.VERSION.SDK_INT < 31) return
        val night = when (mode) {
            "dark" -> android.app.UiModeManager.MODE_NIGHT_YES
            "light" -> android.app.UiModeManager.MODE_NIGHT_NO
            else -> android.app.UiModeManager.MODE_NIGHT_AUTO   // back to whatever the device says
        }
        try { (getSystemService(UI_MODE_SERVICE) as android.app.UiModeManager).setApplicationNightMode(night) } catch (e: Exception) { }
    }

    @Suppress("DEPRECATION")
    private fun applyTheme(isDark: Boolean) {
        dark = isDark
        getSharedPreferences("kd_native", 0).edit().putBoolean("dark", isDark).apply()
        val c = barColour()
        window.statusBarColor = statusOverride ?: c
        paintNav()
        var flags = window.decorView.systemUiVisibility
        flags = if (!dark) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        if (Build.VERSION.SDK_INT >= 26) {
            flags = if (!dark) flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        }
        window.decorView.systemUiVisibility = flags
        paintBehind(c)
        if (!over) web.setBackgroundColor(c)
        browser.setLight(!dark)
        if (::root.isInitialized) DevTools.box(this, root)
    }

    private var topCleared = false
    /** Outside full screen nothing belongs under the status bar. A tablet using gestures can still draw the app under it, once the
     *  app is let run under the gesture line, so whatever is really covered is left clear. Otherwise this does nothing. */
    private fun clearTop(): Boolean {
        val ins = window.decorView.rootWindowInsets ?: return false
        // a screen being tried lays itself out
        if (browser.devMode && DevTools.fakeScreen(this)) { topCleared = false; return false }
        val rest = restingTop()
        val want = if (topHidden) 0 else maxOf(0, ins.getInsets(android.view.WindowInsets.Type.statusBars()).top - rest)
        if (want == 0 && !topCleared) return false
        val moved = root.paddingTop != want
        if (moved) root.setPadding(root.paddingLeft, want, root.paddingRight, root.paddingBottom)
        topCleared = want > 0
        return moved
    }

    /** Where the app sits in the window, leaving out any slide it is in the middle of. */
    private fun restingTop(): Int {
        val at = IntArray(2)
        (root.parent as? View)?.getLocationInWindow(at)
        return at[1] + root.top
    }

    private var seenTop = -1
    private var slideUntil = 0L
    /** When full screen is switched the top of the app moves by the height of the status bar. It glides there instead of jumping. */
    private fun slideTop() {
        // where the page has really been laid out. Room asked for just now only moves it at the next layout, and sliding before then
        // shows one frame out of place
        val top = restingTop() + web.top
        if (top != seenTop && seenTop >= 0 && android.os.SystemClock.uptimeMillis() < slideUntil) {
            root.animate().cancel()
            root.translationY = root.translationY + (seenTop - top)
            root.animate().translationY(0f).setDuration(340).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        seenTop = top
    }

    /** How much of the app the keyboard covers once it is up. */
    private fun keyboardOverlap(): Int {
        if (Build.VERSION.SDK_INT < 30) return 0
        val keys = window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
        val below = window.decorView.height - restingTop() - root.height
        return maxOf(0, keys - below)
    }

    private fun setKeyboardRoom(px: Int) {
        val lp = web.layoutParams as ViewGroup.MarginLayoutParams
        if (lp.bottomMargin == px) return
        lp.bottomMargin = px
        web.layoutParams = lp
    }

    /** How much further down the library would reach than the web page does now. Behind the browser it keeps the size it has in front,
     *  or it would be drawn again at each switch and its bottom would be seen moving. */
    private fun libSpare(): Int = if (browser.isOpen && !pageUnder && !navHidden && !(browser.devMode && DevTools.fakeScreen(this))) gestureGap() else 0

    private var keysWanted = 0
    private val keysArrived = Runnable { if (!browser.isOpen) setKeyboardRoom(keysWanted) }

    /** The library makes its own room for the keyboard. While it is rising the page stays full size behind it, so no gap shows, and
     *  is told how far it will come so it can glide the box being typed in out of the way. A web page is left to Android. */
    @Suppress("DEPRECATION")
    private fun keyboardRoom() {
        if (Build.VERSION.SDK_INT < 30) return
        val mode = if (browser.isOpen) android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE else android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        if (window.attributes.softInputMode and android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST != mode) window.setSoftInputMode(mode)
        if (browser.isOpen) { web.removeCallbacks(keysArrived); keysWanted = 0; setKeyboardRoom(-libSpare()); return }
        if ((web.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin < 0) setKeyboardRoom(0)
        val want = keyboardOverlap()
        if (want == keysWanted) return
        keysWanted = want
        web.removeCallbacks(keysArrived)
        val now = (web.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        // gone again before room was made for it, so the page is told nothing is coming after all
        if (want == 0 && now == 0) web.evaluateJavascript("window.kbComing&&kbComing(0)", null)
        // going down, the page is full size straight away and the keyboard uncovers it
        else if (want <= now) setKeyboardRoom(want)
        // only a window that can glide its box clear waits for the keyboard, anything else makes room at once
        else web.evaluateJavascript("window.kbComing&&kbComing(${((want - now) / resources.displayMetrics.density).toInt()})") { r ->
            if (keysWanted != want || browser.isOpen) return@evaluateJavascript
            if (r == "true") web.postDelayed(keysArrived, 400) else setKeyboardRoom(want)
        }
    }

    private var privBars = false
    /** The phone's own top and bottom bars: the app's normal colour, or violet while private mode is on, in light and dark. */
    private fun barColour(): Int = if (privBars) (if (dark) 0xFF1D1630.toInt() else 0xFFE4DCF3.toInt()) else if (dark) bgDark else bgLight

    fun setPrivateBars(on: Boolean) {
        if (privBars == on) return
        privBars = on
        val c = barColour()
        window.statusBarColor = statusOverride ?: c
        paintNav()
        paintBehind(c)
        if (!over) web.setBackgroundColor(c)
    }

    /** What shows behind the app while Android slides or shrinks it. Left alone it keeps the colour the app started in. */
    private fun paintBehind(c: Int) = window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(c))

    private var statusOverride: Int? = null
    /** While the browser is open the phone's top bar takes the colour of the bar under it, so there is no pale or white band above it. */
    fun setStatusBar(c: Int?) {
        if (statusOverride == c) return
        statusOverride = c
        window.statusBarColor = c ?: barColour()
    }

    private var pageUnder = false
    private var libUnder = 0
    /** With gesture navigation the bottom bar stays, so Back keeps working with one swipe, and what is on screen runs underneath
     *  it to the edge with only the thin gesture line over it. The library always does, a web page only in full screen. */
    @Suppress("DEPRECATION")
    fun underNav() {
        if (Build.VERSION.SDK_INT < 30 || !::browser.isInitialized) return
        val gap = gestureGap()
        val free = !navHidden && gap > 0 && !(browser.devMode && DevTools.fakeScreen(this))
        val library = free && browser.visibility != View.VISIBLE
        libUnder = if (library || (free && browser.isOpen)) gap else 0   // the library is told the same while it waits behind the browser
        tellGap()
        val on = library || (free && topHidden)
        if (on == pageUnder && !on) { fitLibrary(); return }
        // Android takes the room for the status bar away or gives it back together with the bottom, so the app's own changes in the same go
        if (on != pageUnder && !topHidden && ::root.isInitialized) {
            val top = if (on) window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0 else 0
            root.setPadding(root.paddingLeft, top, root.paddingRight, root.paddingBottom)
            topCleared = top > 0
        }
        pageUnder = on
        val f = window.decorView.systemUiVisibility
        if (on) window.decorView.systemUiVisibility = f or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        else if (!navHidden) window.decorView.systemUiVisibility = f and View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION.inv()
        window.isNavigationBarContrastEnforced = !on
        paintNav()
        fitLibrary()
    }

    private fun fitLibrary() {
        if (browser.isOpen) setKeyboardRoom(-libSpare())
        else if ((web.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin < 0) setKeyboardRoom(0)
    }

    /** The height of the gesture line's strip, or 0 with buttons or a taskbar, which nothing should go under. */
    private fun gestureGap(): Int {
        if (Build.VERSION.SDK_INT < 30 || !gestureNav()) return 0
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val px = window.decorView.rootWindowInsets?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars())?.bottom
            ?: if (id != 0) resources.getDimensionPixelSize(id) else 0
        return if (px <= 40 * resources.displayMetrics.density) px else 0
    }

    /** Tells the library how much of its bottom edge the gesture line lies over, so buttons stay clear of it, and whether this is a
     *  phone, also on its side, where its top bar lines up with the browser's one bar. */
    private fun tellGap() {
        js("document.documentElement.style.setProperty('--nb','" + Math.round(libUnder / resources.displayMetrics.density) + "px');document.documentElement.classList.toggle('kph'," + browser.oneBar() + ")")
    }

    private fun paintNav() {
        window.navigationBarColor = if (pageUnder) android.graphics.Color.TRANSPARENT else previewNav ?: barColour()
    }

    private var previewNav: Int? = null
    /** Round a previewed screen the phone's bottom bar takes the backdrop's colour, whatever is open inside. */
    fun setPreviewNav(c: Int?) {
        if (previewNav == c) return
        previewNav = c
        paintNav()
    }

    // ---------- back, pause, resume ----------

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (browser.devMode && DevTools.comeBack(this)) return
        if (browser.isOpen) { browser.handleBack(); return }
        if (picSearch.goBack()) return
        // The library gets the first go: it closes a dialog, the selection or a search. Otherwise the app goes to the background.
        web.evaluateJavascript("(function(){try{return window.__onBack?window.__onBack():false}catch(e){return false}})()") { r ->
            if (r == "true") return@evaluateJavascript
            if (over) endOver() else leaveOnSecondBack()
        }
    }

    private var leaveAskedAt = 0L

    /** The last Back would leave the app, so it takes two within a couple of seconds. */
    private fun leaveOnSecondBack() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (leaveAskedAt != 0L && now - leaveAskedAt < 2500) {
            leaveAskedAt = 0L
            if (!(browser.devMode && DevTools.goHome(this))) moveTaskToBack(true)
            return
        }
        leaveAskedAt = now
        toast("Go back again to exit")
    }

    /** The app is on screen, not behind another one. */
    var inFront = false
        private set

    // a start that Android makes itself, as after an update, can leave the top bar drawn over the full screen app
    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || !topHidden) return
        var f = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (navHidden) f = f or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        window.decorView.systemUiVisibility = f
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(android.view.WindowInsets.Type.statusBars())
    }

    override fun onPause() {
        inFront = false
        leftAt = System.currentTimeMillis()
        web.onPause()
        browser.onPause()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (DevTools.layout(this).isEmpty()) return
        DevTools.applyLayout(this)
        root.post { browser.dispatchConfigurationChanged(resources.configuration); devPage() }
    }

    /** Puts the developer tools that work inside the library page onto it. */
    private fun devPage() {
        if (!browser.devMode) return
        val wide = DevTools.webWidth(this)
        if (wide > 0) {
            web.settings.useWideViewPort = true
            web.settings.loadWithOverviewMode = true
            js("(function(){var m=document.querySelector('meta[name=viewport]');if(m)m.content='width=" + wide + ",viewport-fit=cover'})()")
        }
        if (DevTools.slow(this)) js(DevTools.slowJs(true))
    }

    /**
     * Some devices keep an app that doesn't ask at 60 frames a second on a screen that can do far more, which makes scrolling look rougher
     * than in Chrome. So the fastest rate the screen has at its present size is asked for. Battery saver still has the last word.
     */
    private fun fullSpeed() {
        try {
            @Suppress("DEPRECATION") val d = (if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
            val now = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            if (lp.preferredDisplayModeId == best.modeId) return
            lp.preferredDisplayModeId = best.modeId
            lp.preferredRefreshRate = best.refreshRate
            window.attributes = lp
        } catch (e: Exception) { }   // the device's own choice stands
    }

    override fun onResume() {
        super.onResume()
        fullSpeed()
        if (browser.devMode && DevTools.slow(this)) DevTools.applySlow(this, true)
        inFront = true
        web.onResume()
        browser.onResume()
        // the private areas lock again when the app was away for a while
        val limit = when (lockPolicy) { "always" -> 5_000L; "custom" -> lockCustomMs; else -> 180_000L }.let { if (picked) maxOf(it, 180_000L) else it }
        picked = false
        val away = leftAt != 0L && System.currentTimeMillis() - leftAt > limit
        if (!unlocking && lockPolicy != "restart" && away) {
            unlockedAt = 0L
            if (pageReady) js("window.__lock&&window.__lock()")
            browser.lockPrivate()
        }
        // clear the app's waiting notifications, so the launcher icon's dot goes away
        // A reminder stays until it has been dealt with
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).let { nm -> nm.activeNotifications.forEach { if (it.tag != NoteAlarms.TAG) nm.cancel(it.tag, it.id) } } } catch (e: Exception) { }
        if (pageReady) web.postDelayed({ js("window.__resumed&&window.__resumed()") }, 300)
    }

    private var voice: NoteVoice? = null
    private var voiceAsked = ""   // the recording the page is waiting for, empty once it has given up on it

    private fun stopVoice(keep: Boolean) {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        voice?.stop(keep); voice = null
    }

    override fun onStop() {
        stopVoice(true)   // Android takes the microphone away from an app that is out of sight, so what there is gets saved
        Away.left()
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        Away.back()
    }

    override fun onDestroy() {
        updater.destroy()
        probe.destroy()
        browser.destroy()
        picSearch.close()
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }

    private val sitePermReq = 4350
    private var sitePermDone: ((Boolean) -> Unit)? = null
    private var sitePermAny = false

    /** Asks Android for the permissions a site needs (camera, microphone, location). done(true) when every one is granted. */
    fun askAndroidPerms(perms: Array<String>, any: Boolean = false, done: (Boolean) -> Unit) {
        val need = perms.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty() || (any && need.size < perms.size)) { done(true); return }
        sitePermDone?.invoke(false)
        sitePermAny = any
        sitePermDone = done
        requestPermissions(need.toTypedArray(), sitePermReq)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == sitePermReq) {
            val cb = sitePermDone; sitePermDone = null
            val yes = android.content.pm.PackageManager.PERMISSION_GRANTED
            // Approximate is a yes too when one of them is enough
            cb?.invoke(grantResults.isNotEmpty() && (if (sitePermAny) grantResults.any { it == yes } else grantResults.all { it == yes }))
        }
    }

    // ---------- file choosers, saving files and downloads ----------

    private var fileCb: ValueCallback<Array<Uri>>? = null
    // ---------- lock for the private areas ----------
    private var lockPolicy = "away"
    private var lockCustomMs = 600_000L
    private var unlockedAt = 0L
    private var leftAt = 0L
    private var picked = false   // coming back from a photo, file or folder picked for KlickDock itself, or what was picked for a private note would be lost to the lock
    private var unlocking = false
    private val reqLock = 4303
    private var lockOk: (() -> Unit)? = null
    private var lockNo: (() -> Unit)? = null

    private fun needsUnlock(): Boolean = lockPolicy == "always" || unlockedAt == 0L

    /** Set by the page: whether face, fingerprint or PIN may stand in for the KlickDock password. Kept here for before the page is up. */
    private var phoneUnlock: Boolean
        get() = getPreferences(Context.MODE_PRIVATE).getBoolean("phoneunlock", true)
        set(on) { getPreferences(Context.MODE_PRIVATE).edit().putBoolean("phoneunlock", on).apply() }

    /**
     * Runs ok() at once when the lock isn't due. Otherwise asks for the fingerprint, face or PIN, or for the KlickDock password
     * when there is one and the device lock is switched off, missing or cancelled.
     */
    fun requireUnlock(ok: () -> Unit, no: () -> Unit = {}) {
        if (!needsUnlock()) { ok(); return }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val secure = km != null && km.isDeviceSecure
        val hasPw = Vault.exists(this)
        if (hasPw && (!phoneUnlock || !secure)) { askPassword(ok, no); return }
        if (km == null || !secure) {
            toast("Set a screen lock on your device to lock the private areas")
            unlockedAt = System.currentTimeMillis(); ok(); return
        }
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("KlickDock", "Unlock the private areas")
        if (i == null) { unlockedAt = System.currentTimeMillis(); ok(); return }
        lockOk = ok; lockNo = if (hasPw) ({ askPassword(ok, no) }) else no; unlocking = true
        try { startActivityForResult(i, reqLock) } catch (e: Exception) { unlocking = false; lockOk = null; lockNo = null; no() }
    }

    /** The KlickDock password, typed into the browser's own window when the browser is up, otherwise into the page's. */
    private fun askPassword(ok: () -> Unit, no: () -> Unit) {
        val id = "w" + System.nanoTime()
        Vault.wait(id) { right -> if (right) { unlockedAt = System.currentTimeMillis(); ok() } else no() }
        if (browser.isOpen) browser.askPrivatePassword(id) else js("window.KD&&KD.askPw(" + JSONObject.quote(id) + ")")
    }

    /** Always asks for the phone's lock, even when it was confirmed a minute ago. The vault's Keystore key needs a fresh confirmation. */
    fun forceAuth(ok: () -> Unit, no: () -> Unit = {}) {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (km == null || !km.isDeviceSecure) { toast("Set a screen lock on your device first"); no(); return }
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("KlickDock", "Unlock your passwords")
        if (i == null) { no(); return }
        lockOk = ok; lockNo = no; unlocking = true
        try { startActivityForResult(i, reqLock) } catch (e: Exception) { unlocking = false; lockOk = null; lockNo = null; no() }
    }

    /** Hides the app's content from screenshots and the recent apps list while a private area is open. */
    private var secureOn = false
    private var capOff = false
    fun setSecure(on: Boolean) { secureOn = on; applySecure() }
    /** The vault setting "Allow screen capture". */
    fun setCapture(allow: Boolean) { capOff = !allow; applySecure() }
    private fun applySecure() {
        val on = secureOn || capOff
        runOnUiThread {
            if (on) window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    /** A link saved from a private tab: the private folder or the normal library. */
    fun savePrivateLink(url: String, title: String) {
        runOnUiThread {
            val ctx = android.view.ContextThemeWrapper(this, browser.dialogThemeRes)
            var win: AlertDialog? = null
            val toLibrary = browser.winRow(ctx, "Library", getDrawable(R.drawable.ic_menu_save), true) { win?.dismiss(); saveToDock(url, title) }
            val toPrivate = browser.winRow(ctx, "Private folder", getDrawable(R.drawable.ic_lock), true) {
                win?.dismiss()
                web.evaluateJavascript("(function(){try{return KD.savePrivate(" + JSONObject.quote(url) + "," + JSONObject.quote(title) + ")}catch(e){return 'bad'}})()") { r ->
                    when (r?.trim('"')) {
                        "added" -> toast("Saved to your private folder")
                        "exists" -> toast("Already in your private folder")
                        "stuck" -> toast("Your private folder can’t be read. Open it in KlickDock to put that right.")
                        else -> toast("Couldn’t save that link")
                    }
                }
            }
            val d = AlertDialog.Builder(ctx).setTitle("Save this link to").setMessage(Uri.parse(url).host ?: url)
                .setView(browser.winCard(ctx, listOf(toLibrary, toPrivate)))
                .setNegativeButton("Cancel", null).create()
            win = d
            d.show(); browser.themeDialog(d)
        }
    }

    private val reqVoice = 4304
    private val reqFile = 4301
    private val reqSave = 4302
    private val reqPhoto = 4305

    private var photo: java.io.File? = null   // where the camera app is asked to put a photo for a note

    /** The camera app, for a photo in a note. It writes into one file of ours that only it is given access to. */
    private fun takePhoto(): Boolean {
        askAndroidPerms(arrayOf(android.Manifest.permission.CAMERA)) { ok ->
            val none = { msg: String -> photo = null; val cb = fileCb; fileCb = null; cb?.onReceiveValue(null); toast(msg) }
            if (!ok) { none("Allow the camera to take a photo"); return@askAndroidPerms }
            try {
                val dir = ShareProvider.dir(this)
                dir.listFiles()?.forEach { if (it.name.startsWith(ShareProvider.PHOTO)) it.delete() }
                val f = java.io.File(dir, ShareProvider.PHOTO + System.currentTimeMillis() + ".jpg")
                f.createNewFile()
                val uri = ShareProvider.uriFor(f.name)
                val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                i.clipData = android.content.ClipData.newRawUri("photo", uri)
                photo = f
                @Suppress("DEPRECATION") startActivityForResult(i, reqPhoto)
            } catch (e: Exception) { none("No camera app was found") }
        }
        return true
    }

    /** own: asked by the library page, not by a website. */
    fun chooseFile(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams?, own: Boolean = false): Boolean {
        fileCb?.onReceiveValue(null)
        fileCb = cb
        if (own && params?.isCaptureEnabled == true) return takePhoto()
        val i = try { params?.createIntent() } catch (e: Exception) { null }
            ?: Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        // Android's own version of this leaves it out on some devices, and then only one file could be picked
        if (params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        return try {
            startActivityForResult(i, reqFile)
            // the photo picker rises from the bottom like KlickDock's own windows, where Android allows it
            if (params?.acceptTypes?.any { it.startsWith("image/") } == true) {
                @Suppress("DEPRECATION") overridePendingTransition(R.anim.pick_up, R.anim.pick_stay)
            }
            true
        } catch (e: Exception) {
            fileCb = null
            cb.onReceiveValue(null)
            false
        }
    }

    private class SaveJob(var name: String, val mime: String, val write: (OutputStream) -> Unit, val start: () -> Unit, val done: (String?, Boolean) -> Unit) {
        var keep = false   // a download from an ordinary tab, shown in the Downloads list once it is saved
        var how = ""   // "downloads" or "folder" when the page has already asked, so no box is shown here
    }

    private val saveQueue = java.util.ArrayDeque<SaveJob>()
    private var saving: SaveJob? = null

    /** Asks where to save (Android's own picker, with an editable name), then writes the file there. Nothing is saved anywhere unasked. */
    /** Saves a plain text file through the same Save box as backups. Used for the error log. */
    fun saveTextFile(name: String, text: String) {
        runOnUiThread {
            askSave(SaveJob(name, "text/plain",
                write = { out -> out.write(text.toByteArray(Charsets.UTF_8)) },
                start = { },
                done = { saved, cancelled -> if (saved != null) toast("Saved " + saved) else if (!cancelled) toast("Couldn\u2019t save the log") }))
        }
    }

    private fun askSave(job: SaveJob) {
        saveQueue.add(job)
        nextSave()
    }

    private fun nextSave() {
        if (saving != null) return
        val j = saveQueue.poll() ?: return
        saving = j
        askName(j)
    }

    /** A box like the app's other windows: edit the name, save straight to Downloads/KlickDock, or open Android's picker to choose another folder. */
    private fun askName(j: SaveJob) {
        val save: ((String) -> Unit)? = if (Build.VERSION.SDK_INT >= 29) ({ n: String -> j.name = n; saveToDownloads(j) }) else null
        if (j.how == "folder") { pickFolder(j); return }
        if (j.how == "downloads" && save != null) { save(j.name); return }
        browser.saveBox(j.name, save,
            onFolder = { n -> j.name = n; pickFolder(j) },
            onCancel = { saving = null; j.done(null, true); nextSave() })
    }

    private fun pickFolder(j: SaveJob) {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(j.mime).putExtra(Intent.EXTRA_TITLE, j.name)
        try {
            startActivityForResult(i, reqSave)
        } catch (e: Exception) {
            saving = null
            j.done(null, false)
            nextSave()
        }
    }

    @android.annotation.TargetApi(29)
    private fun saveToDownloads(j: SaveJob) {
        val uri = try {
            val v = android.content.ContentValues()
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, j.name)
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, j.mime)
            v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/KlickDock")
            contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
        } catch (e: Exception) { null }
        if (uri == null) { saving = null; j.done(null, false); nextSave(); return }
        saving = null
        writeJob(j, uri)
        nextSave()
    }

    private fun writeJob(j: SaveJob, uri: Uri) {
        j.start()
        pool.execute {
            var ok = true
            try {
                contentResolver.openOutputStream(uri, "wt")?.use { j.write(it) } ?: throw java.io.IOException("No file")
            } catch (e: Exception) {
                ok = false
                try { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) } catch (x: Exception) { try { contentResolver.delete(uri, null, null) } catch (y: Exception) { } }
            }
            val name = displayName(uri, j.name)
            // a folder chosen in Android's picker is only readable after a restart if that is asked for
            if (ok && j.keep) try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            runOnUiThread {
                if (ok && j.keep) browser.noteDownload(uri.toString(), name, j.mime)
                j.done(if (ok) name else null, false)
            }
        }
    }

    /** Voice search from the browser's address bar, through the phone's speech recogniser. */
    fun listen() {
        askAndroidPerms(arrayOf(android.Manifest.permission.RECORD_AUDIO)) { ok ->
            if (!ok) { toast("Allow the microphone to use voice search"); return@askAndroidPerms }
            val shown = try { VoiceBox(this, browser.isLight, browser.accent) { browser.voiceResult(it) }.show() } catch (e: Exception) { false }
            if (!shown) listenSystem()
        }
    }

    /** The phone's own voice window, used only if KlickDock's box can't start. */
    private fun listenSystem() {
        try {
            val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Search or type an address")
            @Suppress("DEPRECATION") startActivityForResult(i, reqVoice)
        } catch (e: Exception) { toast("Voice search isn’t available on this device") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqLock) {
            unlocking = false
            leftAt = 0L   // the unlock screen itself is not time spent away
            val ok = lockOk; val no = lockNo
            lockOk = null; lockNo = null
            if (resultCode == RESULT_OK) { unlockedAt = System.currentTimeMillis(); ok?.invoke() } else no?.invoke()
            return
        }
        picked = requestCode == reqPhoto || requestCode == reqFile || requestCode == reqSave
        if (requestCode == DriveAuth.REQUEST) {
            drive.result(resultCode, data)
            return
        }
        if (requestCode == reqVoice) {
            if (resultCode == RESULT_OK) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { browser.voiceResult(it) }
            return
        }
        if (requestCode == reqPhoto) {
            val cb = fileCb; val f = photo
            fileCb = null; photo = null
            cb?.onReceiveValue(if (resultCode == RESULT_OK && f != null && f.length() > 0) arrayOf(ShareProvider.uriFor(f.name)) else null)
            return
        }
        if (requestCode == reqFile) {
            val cb = fileCb
            fileCb = null
            val clip = data?.clipData
            // a picker that allows several hands over even a single one in this list only, and parseResult doesn't look there
            val many = if (resultCode == RESULT_OK && clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.toTypedArray() else null
            cb?.onReceiveValue(many?.takeIf { it.isNotEmpty() } ?: WebChromeClient.FileChooserParams.parseResult(resultCode, data))
        } else if (requestCode == reqSave) {
            val j = saving
            saving = null
            val uri = data?.data
            if (j == null) { nextSave(); return }
            if (resultCode != RESULT_OK || uri == null) {
                j.done(null, true)
                nextSave()
                return
            }
            writeJob(j, uri)
            nextSave()
        }
    }

    private fun displayName(uri: Uri, fallback: String): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: fallback
            }
        } catch (e: Exception) { }
        return fallback
    }

    /** A download from the built-in browser: asks where to save it first. */
    fun handleDownload(url: String, ua: String?, cd: String?, mime: String?, jar: android.webkit.CookieManager? = null, page: String? = null, keep: Boolean = false) {
        val scheme = Uri.parse(url).scheme
        if (scheme == "data") { saveData("", url, keep); return }
        if (scheme != "http" && scheme != "https") {
            toast("This kind of download can’t be saved here")
            return
        }
        val name = URLUtil.guessFileName(url, cd, mime)
        // a private tab hands in its own cookie jar, so a download never uses the normal tabs' sign-ins
        val cookies = jar ?: android.webkit.CookieManager.getInstance()
        askSave(SaveJob(name, if (mime.isNullOrEmpty()) "application/octet-stream" else mime,
            write = { out ->
                var got = 0L
                var tries = 0
                while (true) {
                    val mark = Away.mark()
                    try {
                        val r = Net.open(url, "GET", 30000, ua ?: Net.UA, from = got, page = page) { u -> try { cookies.getCookie(u) } catch (e: Exception) { null } }
                        // once part of the file is written, only the rest of it will do
                        if (r.code != (if (got > 0) 206 else 200)) throw java.io.IOException("Answered ${r.code}")
                        val whole = r.conn.contentLengthLong
                        var now = 0L
                        r.conn.inputStream.use { input ->
                            val buf = ByteArray(65536)
                            while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); got += n; now += n }
                        }
                        r.conn.disconnect()
                        if (whole > 0 && now < whole) throw java.io.IOException("Cut off")
                        break
                    } catch (e: java.io.IOException) {
                        if (!Away.cutSince(mark) || ++tries > 5) throw e
                        Away.waitBack()
                    }
                }
            },
            start = { toast("Downloading…") },
            done = { saved, cancelled -> if (saved != null) toast("Saved $saved") else if (!cancelled) toast("The download failed") }).also { it.keep = keep })
    }

    /** Saves a file that came as a data: address, such as one a page made itself. */
    fun saveData(name: String, data: String, keep: Boolean = false) {
        val cut = data.indexOf(',')
        val head = if (data.startsWith("data:") && cut > 0) data.substring(5, cut) else ""
        val bytes = try {
            if (cut <= 0) null
            else if (head.endsWith(";base64")) android.util.Base64.decode(data.substring(cut + 1), android.util.Base64.DEFAULT)
            else Uri.decode(data.substring(cut + 1)).toByteArray(Charsets.UTF_8)
        } catch (e: Exception) { null }
        if (bytes == null) { toast("The download failed"); return }
        val mime = head.substringBefore(';').ifEmpty { "application/octet-stream" }
        var file = name.substringAfterLast('/').substringAfterLast('\\').trim().ifEmpty { "download" }
        if (!file.contains('.')) android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { file = "$file.$it" }
        askSave(SaveJob(file, mime,
            write = { out -> out.write(bytes) },
            start = { },
            done = { saved, cancelled -> if (saved != null) toast("Saved $saved") else if (!cancelled) toast("The download failed") }).also { it.keep = keep })
    }

    private fun reply(id: String, json: String) {
        js("window.__kdReply(" + JSONObject.quote(id) + "," + JSONObject.quote(json) + ")")
    }

    // ---------- what the page can ask for ----------

    private val mirrorWriter = java.util.concurrent.Executors.newSingleThreadExecutor()   // one at a time, in the order asked

    inner class Bridge {
        @JavascriptInterface
        fun pageReady() {
            pageReady = true
            runOnUiThread { tabsChanged(browser.tabCount); devPage(); underNav() }
        }

        /** A second copy of the library as a plain file in the app's own folder, outside the WebView storage, so a storage reset can't take everything. Written safely: temp file first, the old copy kept as lib.prev.json. */
        @JavascriptInterface
        fun saveMirror(json: String, allowEmpty: Boolean): Boolean {
            // never replace a copy with an empty library unless it was asked for. One with notes but no links is fine, as long as no links go with it
            if (!allowEmpty && !json.contains("\"links\":[{") && (!json.contains("\"notes\":[{") || loadMirror().contains("\"links\":[{"))) return false
            // written in the background: the page waits for this call, and making sure a big library is on disk takes a while
            mirrorWriter.execute { writeMirror(json, allowEmpty) }
            return true
        }

        /** The same, but waits until it is on disk and says whether it worked. Used when the library has grown too big for the page's own storage. */
        @JavascriptInterface
        fun saveMirrorNow(json: String): Boolean = try { mirrorWriter.submit(java.util.concurrent.Callable { writeMirror(json, false) }).get() } catch (e: Exception) { false }

        private fun writeMirror(json: String, allowEmpty: Boolean): Boolean {
            return try {
                val dir = java.io.File(filesDir, "library"); dir.mkdirs()
                val cur = java.io.File(dir, "lib.json"); val prev = java.io.File(dir, "lib.prev.json"); val tmp = java.io.File(dir, "lib.tmp")
                tmp.outputStream().use { it.write(json.toByteArray(Charsets.UTF_8)); it.fd.sync() }
                if (cur.exists() && cur.length() > 0) { prev.delete(); cur.renameTo(prev) }
                val ok = tmp.renameTo(cur)
                if (!ok) tmp.delete() else if (allowEmpty) prev.delete()
                ok
            } catch (e: Exception) { false }
        }

        /** The saved file copy, or an empty string. Falls back to the previous copy if the latest can't be read. */
        @JavascriptInterface
        fun loadMirror(): String {
            val dir = java.io.File(filesDir, "library")
            for (n in arrayOf("lib.json", "lib.prev.json")) {
                try { val f = java.io.File(dir, n); if (f.exists() && f.length() > 0) { val t = f.readText(Charsets.UTF_8); org.json.JSONObject(t); return t } } catch (e: Exception) { }
            }
            return ""
        }

        /** A copy of the library set aside after it came up empty. Normal saving never writes it. An empty string removes it. */
        @JavascriptInterface
        fun keepCopy(json: String) {
            mirrorWriter.execute {
                try {
                    val dir = java.io.File(filesDir, "library"); dir.mkdirs()
                    val cur = java.io.File(dir, "lib.kept.json"); val tmp = java.io.File(dir, "kept.tmp")
                    if (json.isEmpty()) cur.delete()
                    else {
                        tmp.outputStream().use { it.write(json.toByteArray(Charsets.UTF_8)); it.fd.sync() }
                        if (!tmp.renameTo(cur)) tmp.delete()
                    }
                } catch (e: Exception) { }
            }
        }

        /** The set aside copy, or an empty string. Waits for any write still on its way. */
        @JavascriptInterface
        fun keptCopy(): String = try {
            mirrorWriter.submit(java.util.concurrent.Callable { java.io.File(filesDir, "library/lib.kept.json").let { if (it.exists()) it.readText(Charsets.UTF_8) else "" } }).get()
        } catch (e: Exception) { "" }

        // ---- own pictures and icons, one file each ----
        // The library only holds their names. Every step goes through the same single worker as the library, so a tidy-up can't
        // overtake a picture that was saved after it was asked for.
        private val picOk = Regex("^[a-z0-9]{6,60}$")
        private fun picDir() = java.io.File(filesDir, "library/pics")

        /** Writes one picture, and only says true once it is safely in place. */
        @JavascriptInterface
        fun picSave(name: String, text: String): Boolean {
            if (!picOk.matches(name) || text.isEmpty()) return false
            return try {
                mirrorWriter.submit(java.util.concurrent.Callable {
                    val dir = picDir(); dir.mkdirs()
                    val tmp = java.io.File(dir, "$name.tmp")
                    tmp.outputStream().use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
                    val ok = tmp.renameTo(java.io.File(dir, name))
                    if (!ok) tmp.delete()
                    ok
                }).get()
            } catch (e: Exception) { false }
        }

        /** The pictures with these names (one on each line), each as its name, a tab and the text. Missing ones are left out. "!" when one is there but can't be read. */
        @JavascriptInterface
        fun picLoad(names: String): String = try {
            mirrorWriter.submit(java.util.concurrent.Callable {
                val dir = picDir(); val out = StringBuilder()
                for (n in names.split("\n")) {
                    if (!picOk.matches(n)) continue
                    val f = java.io.File(dir, n)
                    if (f.exists()) out.append(n).append('\t').append(f.readText(Charsets.UTF_8)).append('\n')
                }
                out.toString()
            }).get()
        } catch (e: Throwable) { "!" }

        /** Which of these names are saved here, one on each line. Recordings and files of notes are kept beside the pictures. */
        @JavascriptInterface
        fun picHas(names: String): String = try {
            mirrorWriter.submit(java.util.concurrent.Callable { val dir = picDir(); names.split("\n").filter { picOk.matches(it) && java.io.File(dir, it).exists() }.joinToString("\n") }).get()
        } catch (e: Exception) { "" }

        // ---- recordings and files of notes ----

        /** Starts a recording. Answers {"ok":true,"words":..} or {"err":"perm"|"mic"}, then the page's __rec is told how loud it is and what is said. */
        @JavascriptInterface
        fun recStart(id: String, secret: Boolean) {
            runOnUiThread {
                voiceAsked = id
                askAndroidPerms(arrayOf(android.Manifest.permission.RECORD_AUDIO)) { ok ->
                    if (!ok) { reply(id, "{\"err\":\"perm\"}"); return@askAndroidPerms }
                    if (voiceAsked != id) { reply(id, "{\"err\":\"mic\"}"); return@askAndroidPerms }   // its window was closed while Android asked
                    voice?.stop(false)
                    val v = NoteVoice(this@MainActivity, secret) { j -> js("window.__rec&&window.__rec($j)") }
                    if (!v.start()) { reply(id, "{\"err\":\"mic\"}"); return@askAndroidPerms }
                    voice = v
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    reply(id, JSONObject().put("ok", true).put("words", v.hears).toString())
                }
            }
        }

        @JavascriptInterface
        fun recStop(keep: Boolean) { runOnUiThread { voiceAsked = ""; stopVoice(keep) } }

        /** Opens a note's file in another app, or hands it to Android's share list. Answers {"ok":true} or {"err":..}. */
        @JavascriptInterface
        fun noteFile(id: String, how: String, name: String, mime: String, b64: String) {
            pool.execute {
                val uri = try {
                    val dir = ShareProvider.dir(this@MainActivity)
                    dir.listFiles()?.forEach { it.delete() }
                    val safe = name.replace(Regex("[\\/:*?\"<>|]"), "_")
                    java.io.File(dir, safe).writeBytes(android.util.Base64.decode(b64, android.util.Base64.DEFAULT))
                    ShareProvider.uriFor(safe)
                } catch (e: Throwable) { reply(id, "{\"err\":\"file\"}"); return@execute }
                runOnUiThread {
                    try {
                        val kind = ShareProvider.kind(name) ?: mime
                        val i = if (how == "share") Intent.createChooser(Intent(Intent.ACTION_SEND).setType(kind).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                .also { it.clipData = android.content.ClipData.newRawUri(name, uri) }, "Share file")
                            else Intent(Intent.ACTION_VIEW).setDataAndType(uri, kind).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(i)
                        reply(id, "{\"ok\":true}")
                    } catch (e: android.content.ActivityNotFoundException) { reply(id, "{\"err\":\"none\"}") }
                    catch (e: Exception) { reply(id, "{\"err\":\"open\"}") }
                }
            }
        }

        /** Deletes the pictures that aren't in this list and that no copy of the library still uses. A "*" in it keeps all of the Private folder's. */
        @JavascriptInterface
        fun picTidy(keep: String) {
            mirrorWriter.execute {
                try {
                    val names = keep.split("\n").toHashSet(); val used = Regex("kp:([a-z0-9]+)")
                    for (n in arrayOf("lib.json", "lib.prev.json", "lib.kept.json")) {
                        val f = java.io.File(filesDir, "library/$n")
                        if (f.exists()) used.findAll(f.readText(Charsets.UTF_8)).forEach { names.add(it.groupValues[1]) }
                    }
                    picDir().listFiles()?.forEach { if (it.name !in names && !(it.name.startsWith("p") && "*" in names)) it.delete() }
                } catch (e: Exception) { }
            }
        }

        /** A second copy of the private folder, already locked by the page with this phone's key. An empty string removes it. */
        @JavascriptInterface
        fun privMirror(sealed: String) {
            mirrorWriter.execute {
                try {
                    val dir = java.io.File(filesDir, "library"); dir.mkdirs()
                    val cur = java.io.File(dir, "priv.txt"); val tmp = java.io.File(dir, "priv.tmp")
                    if (sealed.isEmpty()) cur.delete()
                    else { tmp.outputStream().use { it.write(sealed.toByteArray(Charsets.UTF_8)); it.fd.sync() }; if (!tmp.renameTo(cur)) tmp.delete() }
                } catch (e: Exception) { }
            }
        }

        @JavascriptInterface
        fun privLoad(): String = try { mirrorWriter.submit(java.util.concurrent.Callable { java.io.File(filesDir, "library/priv.txt").let { if (it.exists()) it.readText(Charsets.UTF_8) else "" } }).get() } catch (e: Exception) { "" }

        @JavascriptInterface
        fun openInternal(url: String, title: String) {
            val u = Uri.parse(url)
            if (u.scheme != "http" && u.scheme != "https") return
            runOnUiThread { browser.open(url) }
        }

        @JavascriptInterface
        fun openInternalMany(json: String) {
            val list = ArrayList<String>()
            try {
                val arr = JSONArray(json)
                for (i in 0 until minOf(arr.length(), 40)) {
                    val u = arr.getJSONObject(i).optString("url")
                    if (u.startsWith("http://") || u.startsWith("https://")) list.add(u)
                }
            } catch (e: Exception) { }
            if (list.isNotEmpty()) runOnUiThread { browser.openMany(list) }
        }

        /** Links from the Private folder. It is open, so the lock has been passed and isn't asked for again. */
        @JavascriptInterface
        fun openPrivateMany(json: String) {
            val list = ArrayList<String>()
            try {
                val arr = JSONArray(json)
                for (i in 0 until minOf(arr.length(), 40)) {
                    val u = arr.getString(i)
                    if (u.startsWith("http://") || u.startsWith("https://")) list.add(u)
                }
            } catch (e: Exception) { }
            if (list.isNotEmpty()) runOnUiThread { browser.openMany(list, true) }
        }

        @JavascriptInterface
        fun openExternalMany(json: String) {
            val list = ArrayList<String>()
            try {
                val arr = JSONArray(json)
                for (i in 0 until minOf(arr.length(), 10)) {
                    val u = arr.getJSONObject(i).optString("url")
                    if (u.startsWith("http://") || u.startsWith("https://")) list.add(u)
                }
            } catch (e: Exception) { }
            // a short gap between each, so the other browser takes them one by one
            runOnUiThread { list.forEachIndexed { i, u -> Handler(Looper.getMainLooper()).postDelayed({ this@MainActivity.openExternal(u, false, false) }, i * 600L) } }
        }

        /** "Delete everything": a full factory reset. Android wipes all of the app's data (library, private folder, tabs, Shield rules, settings, cookies) and closes the app. The next start is like a fresh install. */
        @JavascriptInterface
        fun factoryReset(): Boolean {
            return try {
                runOnUiThread { try { browser.wipeTabs() } catch (e: Exception) { } }
                Reset.begin(this@MainActivity)
            } catch (e: Exception) { false }
        }

        @JavascriptInterface
        fun showBrowser() { runOnUiThread { browser.showTapped() } }

        /** The hold menu on the library's tabs button. The list goes back through the page's __tabList. */
        @JavascriptInterface
        fun tabMenu() { runOnUiThread { this@MainActivity.js("window.__tabList&&window.__tabList(" + browser.tabListJson() + ")") } }

        @JavascriptInterface
        fun showTab(id: Int) { runOnUiThread { browser.showTab(id) } }

        @JavascriptInterface
        fun closeTab(id: Int) { runOnUiThread { browser.closeTabById(id) } }

        @JavascriptInterface
        fun closeAllTabs() { runOnUiThread { browser.closeNormalTabs() } }

        @JavascriptInterface
        fun calmTabs(on: Boolean) { runOnUiThread { browser.calmTabs(on) } }

        @JavascriptInterface
        fun newTab(privately: Boolean) { runOnUiThread { browser.newFromLibrary(privately) } }

        /** The library asks the browser to step aside (its tabs stay) so a box it wants to show, like the update prompt, is seen. */
        @JavascriptInterface
        fun hideBrowser() { runOnUiThread { leaveBrowser() } }

        /** The last window over the web page has gone. A message it left behind is shown by the browser. */
        @JavascriptInterface
        fun overDone(msg: String, action: String) {
            runOnUiThread {
                if (!over) return@runOnUiThread
                endOver()
                if (msg.isEmpty()) return@runOnUiThread
                if (action.isEmpty()) toast(msg)
                else browser.ringToast(msg, action, false) { web.evaluateJavascript("try{KD.overTap()}catch(e){}") { browser.starAgain() } }
            }
        }

        @JavascriptInterface
        fun openExternal(url: String, chooser: Boolean) { this@MainActivity.openExternal(url, chooser) }

        @JavascriptInterface
        fun copyText(text: String) { this@MainActivity.copyText(text) }

        @JavascriptInterface
        fun copySecret(text: String) { this@MainActivity.copySecret(text) }

        @JavascriptInterface
        fun clearSecret(text: String) { this@MainActivity.clearSecret(text) }

        @JavascriptInterface
        fun hideRecents(on: Boolean) { this@MainActivity.hideRecents(on) }

        @JavascriptInterface
        fun shareText(url: String, title: String) { this@MainActivity.shareText(url, title) }

        @JavascriptInterface
        fun clipboard(): String {
            return try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()?.take(2000) ?: ""
            } catch (e: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun pendingShare(): String {
            val p = pendingShare ?: return ""
            pendingShare = null
            return p
        }

        /** The note whose reminder was tapped. */
        @JavascriptInterface
        fun pendingNote(): String { val n = pendingNote ?: return ""; pendingNote = null; return n }

        /** The reminders on notes, [kind] "pub" or "priv". Android rings by itself from here on. */
        @JavascriptInterface
        fun noteAlarms(kind: String, json: String) { mirrorWriter.execute { NoteAlarms.set(applicationContext, kind, json) } }

        /** Asks once whether notifications may be shown, when a reminder is set. Answers {"ok":true} when they can be. */
        @JavascriptInterface
        fun noteAsk(id: String) {
            runOnUiThread {
                val done = { reply(id, JSONObject().put("ok", (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()).toString()) }
                if (Build.VERSION.SDK_INT >= 33) askAndroidPerms(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)) { done() } else done()
            }
        }

        @JavascriptInterface
        fun fetchMeta(id: String, url: String) {
            pool.execute { reply(id, Net.meta(url)) }
        }

        /** The exposed password check: the list of leaked password hashes that start with these 5 characters. Answers {"t":"..."} or {"err":"..."}. */
        @JavascriptInterface
        fun pwnedRange(id: String, prefix: String) {
            if (!Regex("^[0-9A-Fa-f]{5}$").matches(prefix)) { reply(id, "{\"err\":\"bad\"}"); return }
            pool.execute { reply(id, Net.pwned(prefix.uppercase())) }
        }

        @JavascriptInterface
        fun fetchImage(id: String, url: String) {
            pool.execute { reply(id, Net.image(url)) }
        }

        @JavascriptInterface
        fun fetchPictures(id: String, url: String) {
            pool.execute { reply(id, Net.pictures(url)) }
        }

        // the picture results shown inside the Find a picture window
        @JavascriptInterface
        fun findOpen(url: String, privately: Boolean, accent: String, forCard: Boolean): Boolean {
            if (privately && !picSearch.privateSupported()) return false
            runOnUiThread { picSearch.open(url, privately, accent, forCard) }
            return true
        }

        @JavascriptInterface
        fun findPlace(x: Double, y: Double, w: Double, h: Double, viewport: Double) { runOnUiThread { picSearch.place(x, y, w, h, viewport) } }

        @JavascriptInterface
        fun findHide() { runOnUiThread { picSearch.hide() } }

        @JavascriptInterface
        fun findClose() { runOnUiThread { picSearch.close() } }

        @JavascriptInterface
        fun findShot() { runOnUiThread { picSearch.shot() } }

        @JavascriptInterface
        fun setLock(policy: String) {
            // a custom time arrives as "custom:minutes"
            val mins = policy.removePrefix("custom:").toLongOrNull()
            if (mins != null && mins > 0) { lockCustomMs = mins * 60_000L; lockPolicy = "custom" }
            else lockPolicy = if (policy == "always" || policy == "restart") policy else "away"
        }

        /** The padlock was tapped, so the next way in asks for the phone's lock again. */
        @JavascriptInterface
        fun privForget() { runOnUiThread { unlockedAt = 0L } }

        @JavascriptInterface
        fun setPhoneUnlock(on: Boolean) { phoneUnlock = on }

        /** Asks for the fingerprint, face or PIN. Answers {"ok":true} or {"cancelled":true}. */
        @JavascriptInterface
        fun unlock(id: String) {
            runOnUiThread {
                requireUnlock({ reply(id, "{\"ok\":true}") }, { reply(id, "{\"cancelled\":true}") })
            }
        }

        // ---- password vault (the vault itself lives in the page, see web/js/06-vault.js) ----
        @JavascriptInterface
        fun vaultMirror(json: String) { Vault.mirror(this@MainActivity, json) }

        @JavascriptInterface
        fun vaultLoad(): String = Vault.load(this@MainActivity)

        /** The open vault's logins, kept in memory only so the browser can fill them. */
        @JavascriptInterface
        fun vaultPush(json: String) {
            if (!SiteNames.ready) try { SiteNames.read(assets.open("js/00-sites.js").use { it.readBytes().toString(Charsets.UTF_8) }) } catch (e: Exception) { }
            Vault.set(json)
        }

        @JavascriptInterface
        fun vaultClear() { Vault.clear(); runOnUiThread { browser.vaultLocked() } }

        @JavascriptInterface
        fun vaultResult(id: String, ok: Boolean) { runOnUiThread { Vault.result(id, ok) } }

        @JavascriptInterface
        fun vaultOpts(json: String) { browser.setAfOpts(json); runOnUiThread { setCapture(try { org.json.JSONObject(json).optBoolean("cap", true) } catch (e: Exception) { true }) } }

        @JavascriptInterface
        fun setAutofill(on: Boolean) { browser.setAutofill(on) }

        @JavascriptInterface
        fun autofillOn(): Boolean = browser.autofillOn()

        /** Turns on unlocking with the phone's lock. Asks for it, then answers {"blob":...}. */
        @JavascriptInterface
        fun vaultQuickSet(id: String, rawB64: String) {
            runOnUiThread {
                forceAuth({
                    pool.execute {
                        val r = try {
                            val blob = Vault.wrap(android.util.Base64.decode(rawB64, android.util.Base64.NO_WRAP))
                            if (blob != null) JSONObject().put("blob", blob) else JSONObject().put("err", "nokey")
                        } catch (e: Exception) { JSONObject().put("err", e.javaClass.simpleName) }
                        reply(id, r.toString())
                    }
                }, { reply(id, "{\"cancelled\":true}") })
            }
        }

        /** Unlocks the vault key with the phone's lock. Answers {"raw":...} or {"cancelled":true}. */
        @JavascriptInterface
        fun vaultQuickGet(id: String, blob: String) {
            runOnUiThread {
                forceAuth({
                    pool.execute {
                        val r = try {
                            val raw = Vault.unwrap(blob)
                            if (raw != null) JSONObject().put("raw", android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)) else JSONObject().put("err", "nokey")
                        } catch (e: Exception) { JSONObject().put("err", e.javaClass.simpleName) }
                        reply(id, r.toString())
                    }
                }, { reply(id, "{\"cancelled\":true}") })
            }
        }

        @JavascriptInterface
        fun vaultQuickClear() { Vault.dropKey() }

        /** The Private folder's saved links, locked with a key the phone keeps. An empty answer means "couldn't", and the page keeps working with plain text. */
        /** Google Drive sync: a token for the app's own hidden Drive folder. Answers {"t":"..."} or {"err":"..."}. */
        @JavascriptInterface
        fun driveToken(id: String, interactive: Boolean) { runOnUiThread { drive.token(id, interactive) } }

        @JavascriptInterface
        fun driveClearToken(token: String) { pool.execute { drive.clear(token) } }

        @JavascriptInterface
        fun privSeal(plain: String): String = PrivBox.seal(plain)

        @JavascriptInterface
        fun privOpen(blob: String): String = PrivBox.open(blob)

        @JavascriptInterface
        fun checkLink(id: String, url: String) {
            checkPool.execute { reply(id, Net.check(url)) }
        }

        /** -1 while the app is out of sight, otherwise how many times it has been left, so a link check can tell it was interrupted. */
        @JavascriptInterface
        fun awayMark(): Int = Away.mark()

        @JavascriptInterface
        fun lookLimit(): Int = probe.atOnce

        @JavascriptInterface
        fun openCheck(id: String, url: String) {
            probe.add(url) { reply(id, it) }
        }

        /** Shuts every page still being looked at, for Stop. */
        @JavascriptInterface
        fun stopLooks() = probe.stop()

        // Backups and exports: asks where to save (editable name), then answers {"ok":true,"name":...} or {"cancelled":true}.
        @JavascriptInterface
        fun canSaveDirect(): Boolean = Build.VERSION.SDK_INT >= 29

        /** [how] is "downloads" or "folder", already chosen in the page's own Save file window. */
        @JavascriptInterface
        fun saveFile(id: String, name: String, mime: String, text: String, how: String) {
            runOnUiThread {
                askSave(SaveJob(name, mime,
                    write = { out -> out.write(if (text.startsWith("b64,")) android.util.Base64.decode(text.substring(4), android.util.Base64.DEFAULT) else if (mime == "application/zip") android.util.Base64.decode(text, android.util.Base64.DEFAULT) else text.toByteArray(Charsets.UTF_8)) },
                    start = { },
                    done = { saved, cancelled ->
                        reply(id, if (saved != null) JSONObject().put("ok", true).put("name", saved).toString()
                                  else JSONObject().put(if (cancelled) "cancelled" else "err", true).toString())
                    }).also { it.how = how })
            }
        }

        // Sends a file through Android's share list (Google Drive, Dropbox, OneDrive and so on). Answers {"ok":true} once the list opens.
        @JavascriptInterface
        fun shareFile(id: String, name: String, mime: String, text: String) {
            runOnUiThread {
                try {
                    val dir = ShareProvider.dir(this@MainActivity)
                    dir.listFiles()?.forEach { it.delete() }
                    val safe = name.replace(Regex("[\\/:*?\"<>|]"), "_")
                    java.io.File(dir, safe).writeText(text, Charsets.UTF_8)
                    val uri = ShareProvider.uriFor(safe)
                    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, safe)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = android.content.ClipData.newRawUri(safe, uri)
                    startActivity(Intent.createChooser(send, "Send backup to"))
                    reply(id, JSONObject().put("ok", true).toString())
                } catch (e: Exception) {
                    reply(id, JSONObject().put("err", true).toString())
                }
            }
        }

        @JavascriptInterface
        fun setThemeMode(mode: String) { runOnUiThread { browser.themeMode = mode; followThemeMode(mode) } }

        /** The colours of the chosen theme, empty for the standard look. Sent just before setTheme, which paints them. */
        @JavascriptInterface
        fun setSkin(json: String) { runOnUiThread { Skin.set(this@MainActivity, json) } }

        @JavascriptInterface
        fun setTheme(theme: String) { runOnUiThread { applyTheme(theme != "light") } }

        @JavascriptInterface
        fun setHues(json: String) { runOnUiThread { browser.setHues(json) } }
        @JavascriptInterface
        fun setSuggest(json: String) { runOnUiThread { browser.setSuggest(json) } }

        @JavascriptInterface
        fun setStart(json: String) { runOnUiThread { browser.setStart(json) } }

        @JavascriptInterface
        fun setDesktop(on: Boolean) { runOnUiThread { browser.setDesktopDefault(on) } }

        @JavascriptInterface
        fun adblockOn(): Boolean = browser.adblockOn()

        @JavascriptInterface
        fun setAdblock(on: Boolean) { runOnUiThread { browser.setAdblock(on) } }

        @JavascriptInterface
        fun shieldExport(): String = browser.shieldExport()

        @JavascriptInterface
        fun shieldImport(json: String, replace: Boolean) { runOnUiThread { browser.shieldImport(json, replace) } }

        @JavascriptInterface
        fun setChooser(on: Boolean) { chooserOn = on }

        @JavascriptInterface
        fun setLibFull(on: Boolean) {
            // the page says it at every start, the first time, which shouldn't move anything
            val switched = fullTold && on != libFull
            fullTold = true
            keepFull(on); runOnUiThread { browser.updateTopGap(); if (switched) slideUntil = android.os.SystemClock.uptimeMillis() + 900 }; setFullscreen(false)
        }

        @JavascriptInterface
        fun setStartPriv(json: String) { runOnUiThread { browser.setStartPriv(json) } }

        // the browser's own choices that Settings can change too
        @JavascriptInterface
        fun webText(): Int = browser.webText

        @JavascriptInterface
        fun setWebText(n: Int) { runOnUiThread { browser.webText = n } }

        @JavascriptInterface
        fun tabsSide(): Boolean = browser.tabsSide

        @JavascriptInterface
        fun setTabsSide(on: Boolean) { runOnUiThread { browser.chooseTabsSide(on) } }

        @JavascriptInterface
        fun devMode(): Boolean = browser.devMode

        @JavascriptInterface
        fun quickStart(): Boolean {
            val quick = DevTools.takeQuick(this@MainActivity)
            if (quick) runOnUiThread { quickCover?.postDelayed({ dropCover() }, 1000) }
            return quick
        }

        @JavascriptInterface
        fun setDevMode(on: Boolean) {
            val forced = !on && DevTools.layout(this@MainActivity).isNotEmpty()
            if (!on) {
                setShowTouches(false)
                setGestureLog(false)
                setSlowAnimations(false)
                DevTools.setLayout(this@MainActivity, "")
                DevTools.clearLog(this@MainActivity)
            }
            runOnUiThread { browser.chooseDevMode(on); if (forced) DevTools.restart(this@MainActivity) }
        }

        @JavascriptInterface
        fun slowAnimations(): Boolean = DevTools.slow(this@MainActivity)

        @JavascriptInterface
        fun setSlowAnimations(on: Boolean) {
            DevTools.setSlow(this@MainActivity, on)
            runOnUiThread { DevTools.applySlow(this@MainActivity, on); js(DevTools.slowJs(on)); browser.refreshStart() }
        }

        @JavascriptInterface
        fun gestureLog(): Boolean = DevTools.gestureOn(this@MainActivity)

        @JavascriptInterface
        fun setGestureLog(on: Boolean) {
            DevTools.setGesture(this@MainActivity, on)
            if (!on) runOnUiThread { DevTools.gestureOff() }
        }

        @JavascriptInterface
        fun forceLayout(): String = DevTools.layout(this@MainActivity)

        @JavascriptInterface
        fun canPreview(): Boolean = DevTools.canPreview()

        @JavascriptInterface
        fun setForceLayout(v: String) {
            val want = if (v == "preview") DevTools.previewKind(this@MainActivity) else v
            if (!browser.devMode || !DevTools.canPreview() || want == DevTools.layout(this@MainActivity)) return
            DevTools.setLayout(this@MainActivity, want)
            runOnUiThread { DevTools.restart(this@MainActivity) }
        }

        @JavascriptInterface
        fun devLog(): String = DevTools.log(this@MainActivity)

        @JavascriptInterface
        fun clearDevLog() { DevTools.clearLog(this@MainActivity) }

        @JavascriptInterface
        fun deviceDetails(): String = DevTools.device(this@MainActivity)

        @JavascriptInterface
        fun previewError(kind: String) { runOnUiThread { if (browser.devMode) browser.previewError(kind) } }

        @JavascriptInterface
        fun pageReportOn(): Boolean = getSharedPreferences("kd_native", 0).getBoolean("pagereport", true)

        @JavascriptInterface
        fun setPageReport(on: Boolean) { getSharedPreferences("kd_native", 0).edit().putBoolean("pagereport", on).apply() }

        @JavascriptInterface
        fun showTouches(): Boolean = getSharedPreferences("kd_native", 0).getBoolean("showtouch", false)

        @JavascriptInterface
        fun setShowTouches(on: Boolean) { getSharedPreferences("kd_native", 0).edit().putBoolean("showtouch", on).apply() }

        @JavascriptInterface
        fun clearData(what: String) { runOnUiThread { browser.clearData(BooleanArray(5) { what.getOrNull(it) == '1' }, if (what.startsWith("000")) 2 else 1) } }

        @JavascriptInterface
        fun setEngine(template: String) {
            if (template.startsWith("https://") && template.contains("%s")) searchUrl = template
        }

        // The version the build put in the app (the release tag), for the settings screen and the update check.
        @JavascriptInterface
        fun appVersion(): String {
            return try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        }

        // ---- updates (see Updater) ----
        @JavascriptInterface
        fun updateStart(url: String, sumsUrl: String, fileName: String) { updater.start(url, sumsUrl, fileName) }

        @JavascriptInterface
        fun updateStatus(): String = updater.status()

        @JavascriptInterface
        fun updateCancel() { updater.cancel() }

        @JavascriptInterface
        fun updateInstall(): String = updater.install()

        /** Whether Android already lets KlickDock install, so the page can wait for it and carry on by itself. */
        @JavascriptInterface
        fun updateAllowed(): Boolean = Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()

        /** True once, for a start that comes right after an update. */
        @JavascriptInterface
        fun justUpdated(): Boolean {
            val p = getSharedPreferences("kd_native", 0)
            val at = p.getLong("updatedAt", 0L)
            if (at == 0L) return false
            p.edit().remove("updatedAt").apply()
            return System.currentTimeMillis() - at < 600_000L
        }
    }
}
