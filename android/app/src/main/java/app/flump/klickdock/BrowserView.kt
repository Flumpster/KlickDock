package app.flump.klickdock

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.text.InputType
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.webkit.ProfileStore
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

private const val PRIVATE_PROFILE = "private"

private data class Eng(val key: String, val name: String, val url: String, val pic: Int)
private val engines = listOf(
    Eng("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s", R.drawable.eng_ddg),
    Eng("brave", "Brave Search", "https://search.brave.com/search?q=%s", R.drawable.eng_brave),
    Eng("google", "Google", "https://www.google.com/search?q=%s", R.drawable.eng_google),
    Eng("bing", "Bing", "https://www.bing.com/search?q=%s", R.drawable.eng_bing),
    Eng("startpage", "Startpage", "https://www.startpage.com/do/search?q=%s", R.drawable.eng_startpage)
)

/**
 * KlickDock's own tab browser. It sits over the library and keeps its tabs while hidden.
 * Pages here get no bridge to the app. They are ordinary web pages in a WebView.
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserView(private val act: MainActivity) : FrameLayout(act) {

    private class Tab(var web: WebView) {
        var stuck = JSONArray()   // where the things the page keeps on its bottom edge were when all was last still
        var stuckAt = -1f         // and how far the bars had gone
        var opener: Tab? = null   // the tab whose link opened this one, Back returns there
        val failed = HashSet<String>()   // addresses that ended on an error page here, so Back steps over them
        @Volatile var asking = ""   // the site being opened right now, before its page shows
        var probe = ""   // the failed address the error page's details can look into
        var crashedAt = 0L
        val waiting = ArrayList<() -> Unit>()   // camera and location questions asked while out of sight, for when the tab is opened
        val signIns = ArrayList<() -> Unit>()   // the same for a site's own sign-in box. The page is held until it is answered, so a new page doesn't drop it
        var boxes = 0; var boxAt = 0L; var hush = false   // the page's own message boxes: how many in a row, and whether they were stopped
        var trLang: String? = null; var trHost = ""; var trFrom = ""; var trRun = 0; var trFails = 0   // in-page translation: the language asked for, on which site, and which run of it is current
        var parted = false   // a fine line stands between this tab and the next on top
        var chipLook = ""   // how the chip was last painted, so a page loading doesn't repaint every tab
        var markKey = ""   // the same for the small icon on a top tab
        var pageLang: String? = null; var langUrl = ""   // the page's own language (from the page itself) and the address it was read for
        var url: String = ""
        var title: String = ""
        var loaded = false
        var shot: Bitmap? = null   // a small picture of the page, taken once it has loaded or stopped scrolling, used by the drag card
        var snapJob: Runnable? = null
        var kept = ""   // the address the tab came back with after a restart, which its saved picture is filed under
        var painted = false   // the page has drawn something: until then the view shows the app colour, not a stark white
        var shownW = 0          // how wide the page was when it was last on screen
        var desktop = false
        var chip: LinearLayout? = null
        var label: TextView? = null
        var priv = false
        var closing = false
        @Volatile var blocked = 0
        // a tab a page opened is kept out of sight until its first address has been checked against the pop-up filters
        @Volatile var popupFrom: String? = null
        var popupLink = false
        @Volatile var popupShown = false
        @Volatile var popupHref: String? = null
        var popupOrigin: Tab? = null
        var popupAt = 0L
        @Volatile var lastGood = 0L
        // set when http was moved to https, so a site that can't do https can be offered over http
        var httpOriginal: String? = null
        var upgraded: String? = null
        var bareHttps: String? = null   // the https address made from a name typed without a scheme, and its http twin: a site with no working https gets the same Continue over http page
        var bareHttp: String? = null
        var icon: Bitmap? = null   // the page's own small icon, shown at the start of the address bar
        var iconHost = ""
        var iconPile: ArrayList<Bitmap>? = null   // icons that came in one go, see pileIcon
        var pileHost = ""
        var iconWait = false   // a page is loading and may still bring an icon, so the tab spins and doesn't show a letter yet
        var iconRun = 0
        var spinner: android.graphics.drawable.Drawable? = null
        var pageBg = 0   // the colour at the bottom left of the page, painted behind the side rail so the gap under its curve matches the page
        // the error page is a built-in page, so reload must load the real address again
        var errorShown = false
        var trace = ""   // the addresses a page load went through, shown in the error details
        var httpTried = ""   // the site the person chose to continue to over http, so a redirect straight back to a broken https isn't offered again in a loop
        var errGen: (() -> String)? = null   // draws the error page again, so a theme change shows at once
        var retries = 0
        @Volatile var errLog = ""
        var ident = "?"   // which browser the tab is telling sites it is
        // the last few page loads for Page report: what was sent with each, and whether the page came back as tablet or desktop
        val loads = ArrayList<PageLoad>()
        var loadCount = 0
        var resetZoom = false   // Desktop site was just switched, so the old zoom is thrown away once the page is back
        // addresses the page's own scripts asked for, which look like script loads from here
        val fetched: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
        val stopped = ArrayList<String>()   // the last addresses blocked or swapped on this page, for Page report
        val errors = ArrayList<String>()   // the page's own last script errors, for Page report
        var pendingTitle: String? = null
        // the address a page load started from, before any redirect. A retry starts again from here, like typing it in again does
        @Volatile var firstUrl = ""
        @Volatile var ownPage = false   // the page is the app's own, in place of one Shield blocked, so Desktop site leaves its width alone
        @Volatile var httpFail = false   // the page itself answered with an error, such as 404
        @Volatile var httpGone = false   // that error was "not found" or "gone"
        var failedUrl = ""   // the address the site answered with an error, so it isn't counted as a page that works
    }

    // the normal tabs and the private ones are two separate lists. "tabs" is whichever is showing.
    private val normalTabs = mutableListOf<Tab>()
    private val privateTabs = mutableListOf<Tab>()
    private var tabs: MutableList<Tab> = normalTabs
    private var current: Tab? = null
    private var otherCurrent: Tab? = null
    private var priv = false
    private val prefs = act.getSharedPreferences("browser", Context.MODE_PRIVATE)
    // where you have been is kept in a file of its own
    private val past = act.getSharedPreferences("history", Context.MODE_PRIVATE).also { to ->
        val old = listOf("history", "visited").filter { prefs.contains(it) }
        if (old.isNotEmpty()) {
            val e = to.edit(); old.forEach { e.putString(it, prefs.getString(it, "")) }
            if (e.commit()) prefs.edit().apply { old.forEach { remove(it) } }.apply()
        }
    }
    init { Shield.init(act) }
    private var light = false
    val isLight: Boolean get() = light
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private val maxTabs = 40
    private val TOP_H = 54   // height of the tab row
    private val ONE_H = 56   // height of the one bar on phones, the same as the library's top bar there
    private val PLUS_ROOM = 62   // the new tab button and its margins at the end of the tab row
    private val TAB_FOOT = 10   // the open tab's feet, which curve out into the address row at both sides. Every tab on top has this much clear at each end
    private val PARK_AT = 28   // where the open tab stops, from the middle of the button at that end. At rest the first and last tabs stand there too
    private val UNDER_END = 25   // how far the top tab strip runs under the home and new tab buttons, to the middle of each

    private val column = LinearLayout(act)
    // The space under the side rail and round its corner is the page itself, drawn once more with its left edge stretched across. Being
    // the same page in the same frame, it can't fall behind the one beside it the way a copy of the screen did.
    // The page has to be on a layer of its own: that is painted once and used twice. Without it the engine is asked to
    // paint the stretched one too, takes the left edge for all there is to see, and leaves out pictures further right
    private val shell = object : LinearLayout(act) {
        private val pinPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun dispatchDraw(canvas: Canvas) {
            val gap = column.left
            if (gap > 0 && canvas.isHardwareAccelerated && column.layerType == View.LAYER_TYPE_HARDWARE && current?.painted == true) {
                canvas.save()
                canvas.clipRect(0, height - dp(34), gap, height)
                canvas.save()
                val wide = gap / 2f
                canvas.scale(wide, 1f)
                canvas.translate(-(gap + 1f), 0f)
                drawChild(canvas, column, drawingTime)
                canvas.restore()
                // while the bars move, what is stuck to the bottom of the page is a picture, so that is carried across too
                pinned?.let { v ->
                    val p = v.pic
                    if (p != null) for ((r, _) in v.shapes) if (r.left <= gap + 2f) {
                        canvas.drawBitmap(p, android.graphics.Rect(gap + 2, (r.top - v.top).toInt(), gap + 4, p.height), RectF(0f, r.top, gap.toFloat(), v.top + p.height), pinPaint)
                    }
                }
                canvas.restore()
            }
            super.dispatchDraw(canvas)
        }
    }
    private val bar = LinearLayout(act)
    // the top tab strip is only as wide as its tabs, and never so wide that the new tab button after it is pushed off
    private val strip = object : HorizontalScrollView(act) {
        override fun onMeasure(w: Int, h: Int) {
            val room = (View.MeasureSpec.getSize(w) - dp(PLUS_ROOM)).coerceAtLeast(0)
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.getMode(w)), h)
        }

        // the open tab stops beside the button at either end (parkTab), and while flinging that has to follow in the very same frame
        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) { super.onScrollChanged(l, t, oldl, oldt); parkTab() }

        // the other tabs slide under the home and new tab buttons at both ends and fade along their curve
        private val fade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val partLine = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val plain = android.graphics.Paint()
        private var fadeFor = 0
        override fun dispatchDraw(c: android.graphics.Canvas) {
            super.dispatchDraw(c)
            // a fine line in the middle of the space between two tabs, which overlap by 12dp (chipParams), level with the words. None right beside the buttons
            partLine.color = edgeC
            val full = partLine.alpha
            // they end where the tabs go out of sight, which is the edge of the open tab when it has stopped at that end
            val stop = parked
            val from = if (stop != null && parkedBy > 0) stop.right + parkedBy - dp(TAB_FOOT) else (scrollX + dp(38)).toFloat()
            val to = if (stop != null && parkedBy < 0) stop.left + parkedBy + dp(TAB_FOOT) else (scrollX + width - dp(38)).toFloat()
            for (t in tabs) {
                val v = t.chip ?: continue
                if (!t.parted || v.parent !== row || v.visibility != View.VISIBLE) continue
                val x = v.right - dp(6).toFloat()
                partLine.alpha = (full * v.alpha * (minOf(x - from, to - x) / dp(14)).coerceIn(0f, 1f)).toInt()
                if (partLine.alpha == 0) continue
                val y = v.top + (v.height - dp(6)) / 2f
                c.drawRect(x - dp(1) / 2f, y - dp(9), x + dp(1) / 2f, y + dp(9), partLine)
            }
            val r = dp(31).toFloat()   // the buttons are 21 round, solid to 24 and faded out by 31
            if (fade.shader == null || fadeFor != tabRowC) {
                fadeFor = tabRowC
                fade.shader = android.graphics.RadialGradient(0f, 0f, r, intArrayOf(fadeFor, fadeFor, fadeFor and 0x00FFFFFF), floatArrayOf(0f, dp(24) / r, 1f), android.graphics.Shader.TileMode.CLAMP)
                plain.color = fadeFor
            }
            // the strip's two ends are the middles of the buttons
            for (x in floatArrayOf(scrollX.toFloat(), (scrollX + width).toFloat())) {
                c.save()
                c.translate(x, height / 2f)
                c.drawCircle(0f, 0f, r, fade)
                c.restore()
            }
            // nothing may come out again between the button and an open tab that has stopped beside it
            val gap = dp(PARK_AT).toFloat()
            if (stop != null && parkedBy > 0) c.drawRect(scrollX.toFloat(), 0f, scrollX + gap, height.toFloat(), plain)
            else if (stop != null && parkedBy < 0) c.drawRect(scrollX + width - gap, 0f, (scrollX + width).toFloat(), height.toFloat(), plain)
        }
    }
    private val topRow = LinearLayout(act)
    private val row = LinearLayout(act)
    private val progress = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal)
    private val content = FrameLayout(act)
    private val pullSpin = PullSpinner(act)   // shown while a page is pulled down to load it again
    private val body = LinearLayout(act)
    // the side list is only as tall as its tabs, and never so tall that the new tab button after it is pushed off. It is always a
    // whole number of tabs and comes to rest on one, so none is left half behind a button
    private inner class Rail : android.widget.ScrollView(act) {
        private val pitch get() = dp(48) + dp(10)   // a tab and the space after it (chipParams)
        private val ends get() = dp(34) + dp(21)    // the room before the first and after the last (applyTabLayout)
        override fun onMeasure(w: Int, h: Int) {
            val room = (View.MeasureSpec.getSize(h) - dp(46)).coerceAtLeast(0)
            val whole = if (room >= ends + pitch) ends + (room - ends) / pitch * pitch else room
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(whole, View.MeasureSpec.getMode(h)))
        }

        /** The nearest place to rest, with whole tabs from top to bottom. */
        fun rest(y: Int): Int = Math.round(y / pitch.toFloat()) * pitch

        private var touched = false
        private var caught = false   // stopped by a finger while it was still moving
        private var glide: Glide? = null
        private var movedAt = 0L   // when the finger last moved the list
        private fun end() = ((getChildAt(0)?.height ?: 0) - height).coerceAtLeast(0)

        /**
         * One movement to a place of rest. It leaves at the speed the finger had (pixels a second), slows down evenly and stops, without creeping
         * the last few pixels. It counts from the moment the finger last moved, so the list doesn't stand still for a frame or two as it is let go.
         */
        private inner class Glide(private val to: Int, speed: Float, since: Long) : android.view.Choreographer.FrameCallback {
            private val from = scrollY
            private val way = (to - from).toFloat()
            private val far = Math.abs(way)
            private val fast = if (speed * way > 0) Math.abs(speed) else 0f
            private val most = (0.24f + 0.09f * far / pitch).coerceAtMost(1.1f)
            private val time = if (fast > 0f) (2f * far / fast).coerceIn(0.14f, most) else 0.22f
            private val push = (fast * time / far).coerceAtMost(3f)   // over 3 it would run past the end and come back
            private val start = since
            fun go() { android.view.Choreographer.getInstance().postFrameCallback(this) }
            fun stop() { android.view.Choreographer.getInstance().removeFrameCallback(this) }
            override fun doFrame(now: Long) {
                if (glide !== this) return
                val t = ((now - start) / 1e9f / time).coerceIn(0f, 1f)
                val part = push * t * (1f - t) * (1f - t) + t * t * (3f - 2f * t)
                if (t >= 1f) glide = null else go()
                scrollTo(0, if (t >= 1f) to else from + Math.round(way * part))
            }
        }
        private fun halt() { glide?.stop(); glide = null }
        private fun glideTo(to: Int, speed: Float) {
            removeCallbacks(settle)
            halt()
            if (to == scrollY) return
            val now = System.nanoTime()
            val since = if (speed != 0f) Math.max(movedAt * 1000000L, now - 25000000L).coerceAtMost(now) else now
            glide = Glide(to, speed, since).also { it.go() }
        }

        // where a flick would have run out is known straight away, so it heads for the tab nearest to that
        override fun fling(velocityY: Int) {
            val s = android.widget.OverScroller(context)
            s.fling(0, scrollY, 0, velocityY, 0, 0, -1000000, 1000000)
            val most = Math.abs(velocityY) * 0.55f   // the longest way that can be covered in 1.1 seconds while only ever slowing down
            var to = rest(scrollY + (s.finalY - scrollY).toFloat().coerceIn(-most, most).toInt())
            if (velocityY > 0 && to <= scrollY) to += pitch else if (velocityY < 0 && to >= scrollY) to -= pitch
            glideTo(to.coerceIn(0, end()), velocityY.toFloat())
        }

        // let go without a flick, or moved some other way
        private val settle: Runnable = Runnable { if (!touched && isShown && glide == null) glideTo(rest(scrollY).coerceIn(0, end()), 0f) }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { touched = true; removeCallbacks(settle); caught = glide != null; halt() }
            if (e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_DOWN) movedAt = e.eventTime
            val used = super.dispatchTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { touched = false; caught = false; removeCallbacks(settle); if (glide == null) settle.run() }
            return used
        }
        // a finger that stops the list doesn't also open the tab under it
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean { val own = super.onInterceptTouchEvent(e); return own || (caught && e.actionMasked == MotionEvent.ACTION_DOWN) }
        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            removeCallbacks(settle)   // once it has stopped moving
            if (!touched && glide == null) postDelayed(settle, 70L)
        }

        // tabs on their way under the house or the new tab button fade out just before it, so the button always stands clear
        private val fade = Paint()
        private var fadeFor = 0
        override fun dispatchDraw(c: Canvas) {
            super.dispatchDraw(c)
            val clear = dp(31).toFloat()   // from the middle of the button, which is the end of the list
            if (fade.shader == null || fadeFor != barC) {
                fadeFor = barC
                fade.shader = android.graphics.LinearGradient(0f, 0f, 0f, clear, intArrayOf(barC, barC, barC and 0x00FFFFFF), floatArrayOf(0f, dp(24) / clear, 1f), android.graphics.Shader.TileMode.CLAMP)
            }
            c.save()
            c.translate(0f, scrollY.toFloat())
            c.drawRect(0f, 0f, width.toFloat(), clear, fade)
            c.translate(0f, height.toFloat())
            c.scale(1f, -1f)
            c.drawRect(0f, 0f, width.toFloat(), clear, fade)
            c.restore()
        }
    }
    private val rail = Rail()
    private val railMid = LinearLayout(act)   // the side list with its new tab button
    private val railBox = LinearLayout(act)
    private val railDiv = View(act)
    private val railLine = View(act)
    private lateinit var closeBtn: ImageButton
    private lateinit var micBtn: ImageButton
    private lateinit var starBtn: ImageButton
    private lateinit var translateBtn: ImageButton
    private var starSaved = false
    private var starId = ""
    private var starFor = ""
    private lateinit var closeTabBtn: ImageButton
    private var sideTabs = false
    val tabsSide: Boolean get() = sideTabs
    fun chooseTabsSide(on: Boolean) {
        if (on == sideTabs) return
        sideTabs = on
        prefs.edit().putBoolean("side", on).apply()
        applyTabLayout()
    }
    private var railTall = 0
    private val findBar = LinearLayout(act)
    private val findBox = EditText(act)
    private val findCount = TextView(act)
    private val findBtns = ArrayList<ImageButton>()
    private var findWeb: WebView? = null
    /** A selection handle shaped like a drop, in the accent colour. [hot] is where along its width the point sits, which is where Android puts it under the text. */
    private inner class DropHandle(private val hot: Float) : android.graphics.drawable.Drawable() {
        private val r = dp(9).toFloat()
        private val tip = r * 0.7f
        private val w = (if (hot == 0.5f) 2f * r + dp(2) else 4f * r).toInt()
        private val h = (tip + 2f * r + dp(2)).toInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = android.graphics.Path()
        override fun getIntrinsicWidth() = w
        override fun getIntrinsicHeight() = h
        override fun draw(c: Canvas) {
            val b = bounds
            val cx = b.left + b.width() * hot; val cy = b.top + tip + r
            paint.color = accent
            path.reset()
            path.addCircle(cx, cy, r, android.graphics.Path.Direction.CW)
            path.moveTo(cx, b.top.toFloat()); path.lineTo(cx - r * 0.78f, cy - r * 0.62f); path.lineTo(cx + r * 0.78f, cy - r * 0.62f); path.close()
            c.drawPath(path, paint)
        }
        override fun setAlpha(a: Int) { paint.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
    private val address = object : EditText(act) {
        private val selPath = android.graphics.Path()
        private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        init { highlightColor = Color.TRANSPARENT }
        private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT) }
        /** Draws the selection highlight with rounded corners in the theme colour (the system one is a plain square block). */
        override fun onDraw(canvas: Canvas) {
            // the address fades along a curve round the first button on the right, instead of being chopped off
            val mic = ::micBtn.isInitialized && micBtn.visibility == View.VISIBLE
            val from = if (mic) 18 else if (::translateBtn.isInitialized && translateBtn.visibility == View.VISIBLE) 60 else if (::starBtn.isInitialized && starBtn.visibility == View.VISIBLE) 20 else 0
            if (from == 0) { drawText(canvas); return }
            val save = canvas.saveLayer(scrollX.toFloat(), 0f, (scrollX + width).toFloat(), height.toFloat(), null)
            drawText(canvas)
            // the mic sits further past the end of the text than the star does, so its curve is a little wider
            val r0 = dp(if (mic) 22 else 18).toFloat(); val r1 = r0 + dp(14)
            val x = (scrollX + width - dp(from)).toFloat(); val y = height / 2f
            fadePaint.shader = android.graphics.RadialGradient(x, y, r1, intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT), floatArrayOf(0f, r0 / r1, 1f), android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r1, fadePaint)
            canvas.restoreToCount(save)
        }
        private fun drawText(canvas: Canvas) {
            val lay = layout
            val a = selectionStart; val b = selectionEnd
            if (lay != null && a >= 0 && b > a) {
                selPaint.color = (accent and 0x00FFFFFF) or (if (light) 0x55000000 else 0x4D000000)
                selPaint.pathEffect = android.graphics.CornerPathEffect(resources.displayMetrics.density * 5f)
                selPath.reset()
                lay.getSelectionPath(a, b, selPath)
                val box = height - extendedPaddingTop - extendedPaddingBottom
                val voff = if ((gravity and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.CENTER_VERTICAL) maxOf(0, (box - lay.height) / 2) else 0
                canvas.save()
                canvas.translate(compoundPaddingLeft.toFloat(), (extendedPaddingTop + voff).toFloat())
                canvas.drawPath(selPath, selPaint)
                canvas.restore()
            }
            super.onDraw(canvas)
        }
        override fun onSelectionChanged(selStart: Int, selEnd: Int) { super.onSelectionChanged(selStart, selEnd); try { syncAddrBtns() } catch (e: Exception) { }; try { removeCallbacks(editRefresh); if (editPw?.isShowing == true) { hideEditMenuForDrag(); postDelayed(editRefresh, 260) } } catch (e: Exception) { } }
    }
    /** The mic shows while the box is empty or all of it is highlighted, the cross once there is text to clear. */
    private fun syncAddrBtns() {
        if (!::micBtn.isInitialized || !::closeBtn.isInitialized) return
        val t = address.text
        val typing = address.hasFocus()
        val micOn = typing && (t.isNullOrEmpty() || (address.selectionStart == 0 && address.selectionEnd == t.length))
        micBtn.visibility = if (micOn) View.VISIBLE else View.GONE
        address.invalidate()   // the fade at the end follows the button beside it
        closeBtn.visibility = if (typing && !micOn) View.VISIBLE else View.GONE
    }
    private lateinit var addBtn: ImageButton
    private lateinit var downBtn: ImageButton
    private lateinit var layoutBtn: ImageButton
    private lateinit var maskBtn: ImageButton
    private lateinit var backBtn: ImageButton
    private lateinit var fwdBtn: ImageButton
    private lateinit var reloadBtn: ImageButton
    private val engBtn = android.widget.TextView(act)
    private val shieldBtn = ImageView(act)   // left of the site's icon: solid while ads are blocked on the page, struck through and grey while not
    private val shieldLine = View(act)
    private val siteIcon = ImageView(act)   // the page's icon (or a padlock) at the start of the address bar, like Chrome
    // with one bar a finger drawn along the address goes to the tab beside this one, as in Chrome
    private val addrBox = object : FrameLayout(act) {
        private var x0 = 0f; private var y0 = 0f
        private var mine = false; private var never = false
        private var speed: android.view.VelocityTracker? = null
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                mine = false; x0 = e.rawX; y0 = e.rawY
                never = !oneBar() || address.hasFocus()
                speed?.recycle(); speed = if (never) null else android.view.VelocityTracker.obtain()
            }
            speed?.addMovement(e)
            if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && !mine) never = true
            if (e.actionMasked == MotionEvent.ACTION_MOVE && !mine && !never) {
                val dx = Math.abs(e.rawX - x0); val dy = Math.abs(e.rawY - y0)
                val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                if (dy > slop && dy > dx) never = true
                else if (dx > slop * 1.5f && dx > dy * 2f) {
                    if (flickStart()) {
                        mine = true; x0 = e.rawX
                        val off = MotionEvent.obtain(e); off.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(off)   // no tap or hold on what the finger came down on
                        off.recycle()
                    } else never = true
                }
            }
            if (!mine) return super.dispatchTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> flickMove(e.rawX - x0)
                MotionEvent.ACTION_UP -> { speed?.computeCurrentVelocity(1000); flickEnd(e.rawX - x0, speed?.xVelocity ?: 0f); mine = false; never = true }
                MotionEvent.ACTION_CANCEL -> { flickEnd(0f, 0f); mine = false; never = true }
            }
            return true
        }
    }
    private val tabsBtn = FrameLayout(act)   // one bar: how many tabs are open, a tap shows them as cards
    private val tabsNum = TextView(act)
    // the new tab page has one view for normal tabs and one for private, so switching never shows the other one while it redraws
    private val startViews = arrayOfNulls<WebView>(2)
    private val startView: WebView? get() = startViews[if (priv) 1 else 0]
    private var startData = ""
    private lateinit var moreBtn: ImageButton
    private lateinit var shareBtn: ImageButton
    // The tab keeps the page engine's own user agent text. Chrome's custom text made nxbrew drop connections on a VPN.
    private val defaultUa: String by lazy { WebSettings.getDefaultUserAgent(act) }
    /** Google's sign-in pages refuse a web view, so only on those pages the tab takes on the Chrome look. */
    private val GOOGLE_ID = setOf("accounts.google.com", "accounts.youtube.com", "myaccount.google.com")

    /** Picks what the tab tells a site it is. Desktop site says it is a Linux PC, as other browsers on a tablet do, except on sites where Cloudflare has checked us, which get the plain tablet identity. Google sign-in pages get the Chrome look. */
    private fun identityFor(t: Tab, url: String) {
        val host = try { Uri.parse(url).host ?: "" } catch (e: Exception) { "" }
        val id = if (host in GOOGLE_ID) "google" else if (!t.desktop) "phone" else if (noPc(host)) "tablet" else "pc"
        if (t.ident == id) return
        t.ident = id
        val st = t.web.settings
        st.userAgentString = when (id) { "google" -> cleanUa(WebSettings.getDefaultUserAgent(act)); "pc" -> pcUa(); "tablet" -> tabletUa(); else -> defaultUa }
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val md = when (id) {
                    "google" -> chromeMeta(t.desktop)
                    "pc" -> UserAgentMetadata.Builder(chromeMeta(true)).setPlatform("Linux").setPlatformVersion("").setModel("").setMobile(false).setArchitecture("x86").setBitness(64).build()   // a PC says what processor it has when a site asks
                    else -> UserAgentMetadata.Builder().build()
                }
                WebSettingsCompat.setUserAgentMetadata(st, md)
            }
        } catch (e: Exception) { }
    }

    private fun pcSites(): Set<String> = prefs.getStringSet("nopc", null) ?: emptySet()
    private fun noPc(host: String): Boolean {
        val h = host.removePrefix("www.")
        return h.isNotEmpty() && pcSites().any { h == it || h.endsWith(".$it") }
    }
    /** Cloudflare doesn't accept the PC identity, so when a site turns out to use its check, that site is remembered and loaded again as the tablet. */
    private fun dropPc(t: Tab, url: String) {
        if (t.ident != "pc") return
        val h = (try { Uri.parse(url).host ?: "" } catch (e: Exception) { "" }).removePrefix("www.")
        if (h.isEmpty()) return
        prefs.edit().putStringSet("nopc", HashSet(pcSites()).apply { add(h) }).apply()
        identityFor(t, url)
        t.web.reload()
    }
    // blocked pages the person chose to open anyway, for as long as the app runs
    private val docOk: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val docKey = java.util.UUID.randomUUID().toString()
    private val menuKey = java.util.UUID.randomUUID().toString()
    class PageLoad(val n: Int, val at: String, val where: String, val sent: List<String>) { @Volatile var said = "not said" }
    /** A value short enough to be harmless is shown. A longer or private one becomes its length and a mark that changes when the value does. */
    private fun hidden(name: String, v: String): String {
        val secret = Regex("sess|token|auth|sid|uid|guid|secret|csrf|xsrf|mail|user|login|pass", RegexOption.IGNORE_CASE).containsMatchIn(name)
        return if (secret || v.length > 24) "(" + v.length + " characters, mark " + Integer.toHexString(v.hashCode()).takeLast(4) + ")" else v
    }
    private fun noteLoad(t: Tab, r: WebResourceRequest) {
        try {
            val sent = ArrayList<String>()
            sent.add("tab: " + (if (t.desktop) "desktop site" else "mobile site") + ", identity " + t.ident + ", ads " + (if (adsOn && !siteOff(r.url.host ?: "", t.priv)) "blocked" else "allowed"))
            sent.add("method: " + r.method + (if (r.isRedirect) ", after a redirect" else "") + (if (r.hasGesture()) ", from a tap" else ""))
            r.requestHeaders.entries.sortedBy { it.key.lowercase() }.forEach { val k = it.key; sent.add(k + ": " + (if (k.equals("cookie", true) || k.equals("authorization", true)) "(see cookies)" else if (k.equals("referer", true)) it.value.substringBefore('?').take(80) else it.value)) }
            if (t.priv) sent.add("cookies: not read in private tabs")
            else (CookieManager.getInstance().getCookie(r.url.toString()) ?: "").split(';').map { it.trim() }.filter { it.isNotEmpty() }.sorted().forEach { val k = it.substringBefore('='); sent.add("cookie " + k + " = " + hidden(k, it.substringAfter('=', ""))) }
            synchronized(t.loads) {
                t.loadCount++
                t.loads.add(PageLoad(t.loadCount, java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.UK).format(java.util.Date()), (r.url.host ?: "") + (r.url.path ?: "").take(60), sent))
                if (t.loads.size > 6) t.loads.removeAt(0)
            }
        } catch (e: Exception) { }
    }
    /** The first load in full, then only what each later one changed. */
    private fun loadHistory(t: Tab): String = synchronized(t.loads) {
        val sb = StringBuilder("\n\nLast page loads in this tab, oldest first")
        var before: PageLoad? = null
        t.loads.forEach { l ->
            sb.append("\n\nLoad ").append(l.n).append(" at ").append(l.at).append("  page said: ").append(l.said).append('\n').append(l.where)
            val b = before
            if (b == null) l.sent.forEach { sb.append('\n').append(it) }
            else {
                val gone = b.sent - l.sent.toSet(); val new = l.sent - b.sent.toSet()
                if (gone.isEmpty() && new.isEmpty()) sb.append("\nsent the same as the load before")
                gone.forEach { sb.append("\n- ").append(it) }; new.forEach { sb.append("\n+ ").append(it) }
            }
            before = l
        }
        if (t.loads.isEmpty()) sb.append("\nnone")
        sb.toString()
    }
    private fun keep(l: ArrayList<String>, v: String) { synchronized(l) { l.add(v.take(160)); if (l.size > 25) l.removeAt(0) } }

    // colours follow the library's light and dark switch
    // private mode has its own violet look, in light and dark
    /** The chosen theme, or none for the standard look and in private mode. */
    private val skin: Skin? get() = if (priv) null else Skin.now?.takeIf { it.light == light }
    private val bgC: Int get() = skin?.bg ?: (if (priv) (if (light) 0xFFE4DCF3.toInt() else 0xFF1D1630.toInt()) else if (light) 0xFFE8E4DA.toInt() else 0xFF0F1115.toInt())
    private val barC: Int get() = skin?.bar ?: (if (priv) (if (light) 0xFFDDD3F2.toInt() else 0xFF2A2140.toInt()) else if (light) 0xFFDCD6C8.toInt() else 0xFF171A21.toInt())
    private val chipC: Int get() = skin?.chip ?: (if (priv) (if (light) 0xFFEAE4F7.toInt() else 0xFF3A2F57.toInt()) else if (light) 0xFFF7F5F0.toInt() else 0xFF1E222B.toInt())
    /** Cards and chips in the windows: the chosen theme's own, like the cards in the app's pages. */
    private val cardC: Int get() = chipC
    /** The Shield windows themselves: the same beige as the dialogs in the app's pages. */
    private val sheetC: Int get() = skin?.sheet ?: (if (priv) (if (light) 0xFFF0ECFA.toInt() else barC) else if (light) 0xFFF2EFE8.toInt() else barC)
    private val chipOnC: Int get() = skin?.chipOn ?: (if (priv) (if (light) 0xFFDDD3F2.toInt() else 0xFF4A3D6E.toInt()) else if (light) 0xFFEDE8DC.toInt() else 0xFF2B303C.toInt())
    private val inkC: Int get() = skin?.ink ?: (if (priv) (if (light) 0xFF1E1633.toInt() else 0xFFEAE6F7.toInt()) else if (light) 0xFF14161C.toInt() else 0xFFEEF1F6.toInt())
    private val mutedC: Int get() = skin?.muted ?: (if (priv) (if (light) 0xFF6A5F8C.toInt() else 0xFFB9AEDB.toInt()) else if (light) 0xFF3A4050.toInt() else 0xFF98A1B3.toInt())
    private val lineC: Int get() = skin?.line ?: (if (priv) (if (light) 0xFFD9D0EE.toInt() else 0xFF3F3460.toInt()) else if (light) 0xFFA89F8A.toInt() else 0xFF2A2F3A.toInt())
    private val pillC: Int get() = skin?.pill ?: (if (!priv && !light) 0xFF272C37.toInt() else chipOnC)   // inside the address bar and the home button, a touch darker than the selected tab in dark
    private val edgeC: Int get() = skin?.edge ?: (if (priv) (if (light) 0xFFB9ABE0.toInt() else 0xFF5E4D8C.toInt()) else if (light) 0xFF857D69.toInt() else 0xFF495061.toInt())   // the brighter outline of the address bar
    // With the tabs on top the address row and the open tab are one piece, clearly lighter than the row behind them, and the address box is darker to stand out on it
    private val onTop: Boolean get() = !sideMode() && !oneBar()
    private val tabRowC: Int get() = if (onTop && !light) bgC else barC
    private val addrRowC: Int get() = if (!onTop) barC else if (!light) chipOnC else if (priv) 0xFFF4F0FC.toInt() else chipC
    private val addrBoxC: Int get() = if (!onTop) pillC else if (light) bgC else barC
    private val splitC: Int get() = skin?.split ?: (if (priv) (if (light) 0xFFB9ABE0.toInt() else 0xFF7565A8.toInt()) else if (light) lineC else 0xFF59617A.toInt())   // the line between the Shield button and the site's icon
    val accent: Int get() = skin?.accent ?: (if (priv) (if (light) 0xFF7C4DFF.toInt() else 0xFFB79CFF.toInt()) else if (light) 0xFFD17F00.toInt() else 0xFFFFB224.toInt())

    // the little app logo follows the light and dark switch too
    private val brandIcons = mutableListOf<android.widget.ImageView>()
    private val brandRes: Int get() = R.drawable.ic_brand

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Phones have one bar: a row of tabs shows barely two there, so they are behind a button with their number. */
    fun oneBar(): Boolean = !isTablet()

    // The side list needs a wide screen
    private fun sideMode(): Boolean = sideTabs && !oneBar() && resources.configuration.screenWidthDp >= 720

    init {
        sideTabs = prefs.getBoolean("side", false)
        visibility = View.GONE
        isClickable = true
        buildUi()
        applyTabLayout()
        applyColors()
        keepRailWhenKeyboardOpens()
        wipePrivateProfile(0)   // anything a private session left behind when the app was closed
    }

    /** The side rail has a fixed height, so the on-screen keyboard shrinking the window can't move its buttons, not even for one frame. */
    private fun keepRailWhenKeyboardOpens() {
        var lastW = 0
        shell.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w != lastW) { lastW = w; railTall = 0 }   // turned the screen or changed the layout: start again
            // it grows with the window and follows small changes (system bars). A big drop is the keyboard and is ignored
            if (h > railTall || railTall - h <= dp(120)) railTall = h
            val lp = railBox.layoutParams as? LinearLayout.LayoutParams ?: return@addOnLayoutChangeListener
            val want = railTall - lp.bottomMargin
            if (want > 0 && lp.height != want) { lp.height = want; railBox.post { railBox.layoutParams = lp } }
        }
    }

    // ---------- layout ----------

    private fun icon(res: Int, desc: String, onClick: () -> Unit): ImageButton {
        val b = ImageButton(act)
        b.setImageResource(res)
        b.contentDescription = desc
        b.scaleType = android.widget.ImageView.ScaleType.CENTER
        b.setPadding(dp(10), dp(10), dp(10), dp(10))
        b.setOnClickListener { onClick() }
        return b
    }

    /** A close button still works when the finger slides a little. The tab strip would otherwise take the touch over and drop the tap. A real swipe away hands it back. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun forgivingTap(b: View) {
        var away = false
        b.setOnTouchListener { v, e ->
            val room = dp(28).toFloat()
            val inside = e.x > -room && e.y > -room && e.x < v.width + room && e.y < v.height + room
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { away = false; v.parent?.requestDisallowInterceptTouchEvent(true); v.drawableHotspotChanged(e.x, e.y); v.isPressed = true }
                MotionEvent.ACTION_MOVE -> if (!away && !inside) { away = true; v.isPressed = false; v.parent?.requestDisallowInterceptTouchEvent(false) }
                MotionEvent.ACTION_UP -> { val hit = !away && inside; v.isPressed = false; if (hit) v.performClick() }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            true
        }
    }

    private fun buildUi() {
        column.orientation = LinearLayout.VERTICAL
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(4), dp(4), dp(4), dp(4))
        downBtn = icon(R.drawable.ic_home, "Home") { if (android.os.SystemClock.uptimeMillis() - cameAt > DOUBLE_TAP) { leftAt = android.os.SystemClock.uptimeMillis(); hide() } }
        downBtn.translationZ = 1f   // over the tabs that slide under it, and first to get the touch
        downBtn.outlineProvider = null   // no shadow from being raised
        tabsNum.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12.5f)
        tabsNum.setTypeface(null, Typeface.BOLD)
        tabsNum.gravity = Gravity.CENTER
        tabsNum.includeFontPadding = false
        tabsBtn.addView(tabsNum, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        tabsBtn.setOnClickListener { openCards() }
        tabsBtn.setOnLongClickListener { tabsHeld(); true }
        backBtn = icon(R.drawable.ic_back, "Back") { current?.let { stepBack(it) } }
        fwdBtn = icon(R.drawable.ic_forward, "Forward") { current?.web?.let { if (it.canGoForward()) it.goForward() } }
        reloadBtn = icon(R.drawable.ic_reload, "Reload") { reloadOrStop() }
        moreBtn = icon(R.drawable.ic_more, "Menu") { showMenu() }
        engBtn.gravity = Gravity.CENTER
        engBtn.textSize = 15f
        engBtn.setTypeface(null, android.graphics.Typeface.BOLD)
        engBtn.contentDescription = "Search engine"
        engBtn.setPadding(dp(8), 0, dp(8), 0)
        engBtn.visibility = View.GONE
        engBtn.setOnClickListener { showEngineMenu() }
        fx(engBtn, 100)
        addrBox.addView(engBtn, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START).also { it.setMargins(dp(6), dp(6), 0, dp(6)) })
        siteIcon.scaleType = ImageView.ScaleType.FIT_CENTER
        siteIcon.setPadding(dp(11), dp(11), dp(11), dp(11))
        siteIcon.contentDescription = "Site"
        siteIcon.visibility = View.GONE
        siteIcon.setOnClickListener { address.requestFocus(); showKeyboard() }
        addrBox.addView(siteIcon, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        shieldBtn.scaleType = ImageView.ScaleType.CENTER
        shieldBtn.visibility = View.GONE
        shieldBtn.setOnClickListener { current?.let { showShield(it) } }
        fx(shieldBtn, 18)
        addrBox.addView(shieldBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START).also { it.leftMargin = dp(2) })
        shieldLine.visibility = View.GONE
        addrBox.addView(shieldLine, FrameLayout.LayoutParams(dp(1), dp(20), Gravity.START or Gravity.CENTER_VERTICAL).also { it.leftMargin = dp(37) })
        shareBtn = icon(R.drawable.ic_share, "Share") {
            // the press is finished now, or the rest of it plays when the share sheet closes and looks like a flash
            shareBtn.isPressed = false; shareBtn.background?.jumpToCurrentState()
            current?.let { t -> val u = t.web.url ?: t.url; if (u.startsWith("http")) act.shareText(u, t.title) }
        }
        // in the side layout this sits inside the address box and, like Firefox, only shows while typing, to clear the box
        closeBtn = icon(R.drawable.ic_close, "Clear") { address.setText(""); address.requestFocus(); showKeyboard() }
        closeBtn.visibility = View.GONE
        // side layout: closes the current tab, sits at the bottom of the rail above the app icon
        closeTabBtn = icon(R.drawable.ic_close, "Close this tab") { current?.let { closeTab(it) } }
        forgivingTap(closeTabBtn)
        // voice search, shown while the address bar is active, like Firefox
        micBtn = icon(R.drawable.ic_mic, "Search by voice") { act.listen() }
        micBtn.visibility = View.GONE
        // the star at the end of the address bar: outline saves the page, solid opens its edit window. It gives way to Clear and the mic while typing.
        starBtn = icon(R.drawable.ic_star, "Save to KlickDock") { starTap() }
        starBtn.visibility = View.GONE
        // Translate sits beside the star. The page stays where it is and its text is swapped (PageTranslate.kt).
        translateBtn = icon(R.drawable.ic_translate, "Translate this page") { translateTap() }
        translateBtn.visibility = View.GONE
        closeBtn.setPadding(dp(7), dp(7), dp(7), dp(7))
        layoutBtn = icon(R.drawable.ic_layout_top, "Tabs on top") {
            switchLayout()
        }

        maskBtn = icon(R.drawable.ic_mask, "Private mode") { togglePrivate() }

        address.setSingleLine(true)
        address.gravity = Gravity.CENTER_VERTICAL   // the text sits in the middle of the bar, in line with the icon and buttons
        address.includeFontPadding = false
        address.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        address.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        address.textSize = 15f
        address.setPadding(dp(14), 0, dp(14), 0)
        addrBox.addView(address, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addrBox.bringChildToFront(siteIcon)
        addrBox.bringChildToFront(shieldBtn)
        addrBox.bringChildToFront(shieldLine)
        addrBox.bringChildToFront(engBtn)   // it sits on top of the field, so taps reach it
        val editCb = object : android.view.ActionMode.Callback2() {
            // The phone's own floating bar (Search, Translate and so on) is placed from this rectangle, so it is put far off screen where it can't show
            override fun onGetContentRect(mode: android.view.ActionMode, view: View, outRect: android.graphics.Rect) { outRect.set(0, -100000, 1, -99999) }
            // Returning false here makes Android collapse the selection to the end of the text, so the mode is kept alive with an empty menu
            // (a blank custom view keeps it from being cancelled) and the app's own themed menu is shown instead.
            override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                menu.clear()
                try { mode.customView = View(context) } catch (e: Exception) { }
                if (android.os.SystemClock.uptimeMillis() > noMenuUntil) address.post { showEditMenu() }
                return true
            }
            // Android adds its own items (Search and the like) after the menu was cleared, so they are cleared again here
            override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean { menu.clear(); return true }
            override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem) = false
            override fun onDestroyActionMode(mode: android.view.ActionMode) { }
        }
        // the app's own drag handles in the theme colour (Android 10 and up): a drop with its point at the text, the left one hangs under the start, the right one under the end
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            address.setTextSelectHandleLeft(DropHandle(0.75f)); address.setTextSelectHandleRight(DropHandle(0.25f)); address.setTextSelectHandle(DropHandle(0.5f))
        }
        address.customSelectionActionModeCallback = editCb
        address.customInsertionActionModeCallback = editCb
        // Android waits for its smart text selection (a background check of what the word is) before it shows the menu, which is the pause after a double tap
        if (android.os.Build.VERSION.SDK_INT >= 26) address.setTextClassifier(android.view.textclassifier.TextClassifier.NO_OP)
        address.ellipsize = TextUtils.TruncateAt.END
        address.hint = "Search or type an address"
        address.setSelectAllOnFocus(true)
        address.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                go(address.text.toString())
                true
            } else false
        }
        address.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) { }
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                syncAddrBtns()
                if (!filling && s != null) {
                    val grew = s.length > prevLen   // prevLen is what the person has typed so far, without the selected filled-in part
                    prevLen = s.length
                    onAddrChanged(s, grew)
                }
            }
        })
        address.setOnFocusChangeListener { _, focused ->
            // the page shrinks and grows as the keyboard comes and goes, and the new strip it uncovers shows the white page background for a frame,
            // so while the address is being typed in the page's own bottom colour is used there instead
            current?.let { t ->
                val w = t.web
                if (focused) {
                    if (t.pageBg != 0 && t.painted) { w.tag = t.pageBg; w.setBackgroundColor(t.pageBg) }
                    // a pop-up may have shaded the page since it loaded
                    if (t.painted) readPageColour(t) { if (address.hasFocus() && t.pageBg != 0) { w.tag = t.pageBg; w.setBackgroundColor(t.pageBg) } }
                } else {
                    w.postDelayed({ if (t.painted && !address.hasFocus() && w.tag != Color.WHITE) { w.tag = Color.WHITE; w.setBackgroundColor(Color.WHITE) } }, 600)
                }
                Unit
            }
            if (focused) {
                noMenuUntil = android.os.SystemClock.uptimeMillis() + 150   // no copy/paste menu over the keyboard on the first tap (short, so a double tap shows its menu at once)
                address.setText(current?.url ?: "")
                address.selectAll()   // at once, or the cross shows for a frame where the mic belongs
                address.post { address.selectAll(); showKeyboard(); address.postDelayed({ if (address.hasFocus()) showKeyboard() }, 150) }
            } else { hideSuggest(); showAddress(); postDelayed({ dropIdleKeys() }, 350L) }
            updateNav()   // while typing, back, forward and reload give way to the search engine button, like on a new tab
        }
        column.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        strip.isHorizontalScrollBarEnabled = false
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(9 + UNDER_END), 0, dp(9 + UNDER_END), 0)   // the last tab stops clear of the new tab button
        strip.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        strip.viewTreeObserver.addOnPreDrawListener { holdTabs(); parkTab(); true }
        addBtn = icon(R.drawable.ic_plus, "New tab") { newTab() }
        addBtn.translationZ = 1f
        addBtn.outlineProvider = null
        topRow.orientation = LinearLayout.HORIZONTAL
        topRow.gravity = Gravity.CENTER_VERTICAL
        topRow.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).also { it.leftMargin = -dp(UNDER_END); it.rightMargin = -dp(UNDER_END) })
        column.addView(topRow, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(TOP_H)))   // tabs on top, the address bar under them

        buildFindBar()
        progress.max = 100
        progress.visibility = View.INVISIBLE
        progress.isIndeterminate = false
        column.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))
        body.orientation = LinearLayout.HORIZONTAL
        rail.isVerticalScrollBarEnabled = false
        railLine.visibility = View.GONE
        railBox.orientation = LinearLayout.VERTICAL
        railBox.gravity = Gravity.CENTER_HORIZONTAL
        railBox.visibility = View.GONE
        body.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // the side rail runs the full height on the left, the address bar and page sit to its right
        shell.orientation = LinearLayout.HORIZONTAL
        shell.addView(railBox, LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.MATCH_PARENT).also { it.bottomMargin = dp(8) })   // lifted a little so the rounded bottom corner and its edge line show fully
        shell.addView(railLine, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))
        shell.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(shell, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // the keyboard or a rotation changed the room there is
        shell.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom -> if (bottom - top != oldBottom - oldTop) barsFitSoon(60L) }
    }

    /** Press and hover feedback laid over a view (a soft wash, clipped to a rounded shape), whatever its background is. */
    private fun fx(v: View, radius: Int = 22): View {
        val mask = GradientDrawable()
        mask.cornerRadius = dp(radius).toFloat()
        mask.setColor(Color.BLACK)
        v.foreground = RippleDrawable(android.content.res.ColorStateList.valueOf(if (light) 0x33000000 else 0x40FFFFFF), null, mask)
        return v
    }

    /** A faint press highlight for the dropdown rows, square so it fills the row. */
    private fun softRipple(): RippleDrawable = RippleDrawable(android.content.res.ColorStateList.valueOf(if (light) 0x14000000 else 0x1FFFFFFF), null, ColorDrawable(Color.BLACK))

    private fun ripple(fill: Int): RippleDrawable {
        val shape = GradientDrawable()
        shape.cornerRadius = dp(12).toFloat()
        shape.setColor(fill)
        val mask = GradientDrawable()
        mask.cornerRadius = dp(12).toFloat()
        mask.setColor(Color.BLACK)
        return RippleDrawable(android.content.res.ColorStateList.valueOf(if (light) 0x22000000 else 0x33FFFFFF), shape, mask)
    }

    private fun syncNavBar() { act.setStatusBar(if (visibility != View.VISIBLE) null else tabRowC); act.underNav() }

    private fun applyColors() {
        act.setPrivateBars(priv)
        brandIcons.removeAll { it.parent == null }
        brandIcons.forEach { it.setImageResource(brandRes) }
        setBackgroundColor(bgC)
        column.setBackgroundColor(bgC)
        bar.setBackgroundColor(addrRowC)
        strip.setBackgroundColor(tabRowC)
        topRow.setBackgroundColor(tabRowC)
        // the rail's bottom corner is rounded, with a fine edge line that follows the curve (the line is drawn off view on the other sides)
        run {
            val r = dp(22).toFloat()
            val g = GradientDrawable()
            g.setColor(barC); g.setStroke(dp(1), lineC)
            g.cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, 0f, 0f)
            val ld = android.graphics.drawable.LayerDrawable(arrayOf(g))
            ld.setLayerInset(0, -dp(3), -dp(3), 0, 0)
            railBox.background = ld
            railLine.visibility = View.GONE
        }
        syncNavBar()
        railDiv.setBackgroundColor(lineC)
        railLine.setBackgroundColor(lineC)
        content.setBackgroundColor(bgC)
        listOf(downBtn, layoutBtn, maskBtn, backBtn, fwdBtn, reloadBtn, moreBtn, shareBtn, addBtn, closeBtn, micBtn, closeTabBtn, starBtn, translateBtn).forEach {
            it.setColorFilter(if (it === starBtn && starSaved) starC else inkC)
            it.background = ripple(0)
        }
        // painting the bar again must not put out the light on an open menu (menuAgain is only set for that button's own menu)
        if (menuAgain != null && menuPw?.isShowing == true) markMore()
        // the house is a circle, filled and outlined like the address bar (pillC, edgeC). So is the new tab button on the side, on top it is a bare plus
        listOf(downBtn, addBtn).forEach { b ->
            val ring = GradientDrawable()
            ring.shape = GradientDrawable.OVAL
            if (b !== addBtn || sideMode()) { ring.setColor(pillC); ring.setStroke(dp(3) / 2, edgeC) } else ring.setColor(0)
            val press = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(Color.BLACK) }
            b.background = android.graphics.drawable.InsetDrawable(RippleDrawable(android.content.res.ColorStateList.valueOf(if (light) 0x22000000 else 0x33FFFFFF), ring, press), dp(2))
            b.setPadding(0, 0, 0, 0)
        }
        fx(engBtn, 100); fx(shieldBtn, 18)   // their press wash is dark in the light look and light in the dark one
        if (android.os.Build.VERSION.SDK_INT >= 29) address.textCursorDrawable = cursorPic()
        tabsBtn.background = ripple(0)
        tabsNum.setTextColor(inkC)
        tabsNum.background = GradientDrawable().also { it.cornerRadius = dp(7).toFloat(); it.setColor(0); it.setStroke(dp(2), inkC) }
        cardsAgain()
        // on phones Share and the private button live in the menu (the mask stays while private mode is on, as the way out and the reminder)
        val narrow = resources.configuration.screenWidthDp < 600
        shareBtn.visibility = if (narrow) View.GONE else View.VISIBLE
        maskBtn.visibility = if (narrow && !priv) View.GONE else View.VISIBLE
        // the mask lights up while private mode is on
        maskBtn.contentDescription = if (priv) "Exit private mode" else "Private mode"
        if (priv) {
            val lit = GradientDrawable()
            lit.cornerRadius = dp(12).toFloat()
            lit.setColor(accent)
            maskBtn.background = lit
            maskBtn.setColorFilter(if (light) 0xFFFFFFFF.toInt() else 0xFF1D1630.toInt())
        }
        styleFind()
        address.setTextColor(inkC)
        address.setHintTextColor(mutedC)
        val box = GradientDrawable()
        box.cornerRadius = dp(20).toFloat()
        box.setColor(addrBoxC)
        box.setStroke(dp(3) / 2, edgeC)
        addrBox.background = box
        address.background = null
        progress.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        progress.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0)
        (normalTabs + privateTabs).forEach { val c = if (it.painted) Color.WHITE else bgC; if (it.web.tag != c) { it.web.tag = c; it.web.setBackgroundColor(c) } }   // only when it really changes, setting it again makes a page blink   // pages are drawn on white like in Chrome, a page with no background of its own isn't turned dark
        redrawChips()
        buildStart()
        updateNav()
    }

    private fun showError(view: WebView, t: Tab, gen: () -> String) {
        t.errGen = gen
        listOf(t.url, t.firstUrl, t.upgraded ?: "").forEach { if (it.startsWith("http")) t.failed.add(it) }
        view.loadDataWithBaseURL(null, gen(), "text/html", "utf-8", null)
    }

    /** The height of the bars. It is the same in full screen and out of it, and puts the house level with the library's first button
     *  (#top in style.css), so nothing moves up or down when going from one to the other. */
    fun updateTopGap() {
        val g = dp(3)
        if (sideMode() && railBox.paddingTop != g) railBox.setPadding(0, g, dp(2), dp(12))
        val high = dp(if (oneBar()) ONE_H else 52)
        val barMoved = bar.layoutParams.height != high
        if (barMoved) {
            bar.layoutParams.height = high
            val air = dp(if (oneBar()) 6 else 4)
            bar.setPadding(bar.paddingLeft, air, bar.paddingRight, air)
            bar.requestLayout()
        }
        if (topRow.paddingTop == g) { if (barMoved) post { barsFitSoon(60L) }; return }
        topRow.setPadding(0, g, 0, 0)
        (topRow.layoutParams as? LinearLayout.LayoutParams)?.let { it.height = dp(TOP_H) + g; topRow.layoutParams = it }
        startFit()
        post { barsFitSoon(60L) }
    }

    private var skinSeen: Skin? = null
    fun setLight(on: Boolean) {
        val changed = light != on || skinSeen !== Skin.now
        light = on; skinSeen = Skin.now
        applyColors()
        if (changed) {
            // a page can change colour with the theme without loading again, so the colour read from it before is out of date
            (normalTabs + privateTabs).forEach { it.pageBg = 0 }
            shell.setBackgroundColor(0)
            listOf(400L, 1500L).forEach { wait -> postDelayed({ current?.let { if (it.painted) readPageColour(it) } }, wait) }
            // popups that can't be redrawn in place are closed, so none is left in the old colours
            try { transPw?.dismiss() } catch (e: Exception) { }
            if (menuAgain == null) try { menuPw?.dismiss() } catch (e: Exception) { }
            saveToast?.let { removeView(it); saveToast = null }
        }
        if (changed && sugPw?.isShowing == true) lastSug?.let { showSuggest(it.first, it.second) }   // an open address dropdown is drawn again in the new colours
        if (changed) tabs.forEach { t -> val g = t.errGen; if (g != null) t.web.evaluateJavascript(errThemeJs(), null) }
        // a menu that is open when the look changes is drawn again in the new colours
        if (changed) swapMenu()
    }

    /** Draws the open main menu again where it is. */
    private fun swapMenu() {
        val again = menuAgain
        if (again != null && menuPw?.isShowing == true) {
            // swapped in place: no fade out and in, so the change doesn't flicker
            menuQuick = true
            val old = menuPw
            again()   // the new menu goes up first and the old one is taken away after, so the page never shows through in between
            // the old menu stays until the new one has really been drawn (two frames), otherwise the page shows through for a moment and its text flashes
            try { old?.animationStyle = 0; old?.update() } catch (e: Exception) { }
            val ch = android.view.Choreographer.getInstance()
            ch.postFrameCallback { ch.postFrameCallback { ch.postFrameCallback { try { old?.dismiss() } catch (e: Exception) { } } } }
        }
    }
    /** The menu button stays lit while its menu is open. */
    private fun markMore() {
        moreBtn.background = GradientDrawable().also { g -> g.cornerRadius = dp(10).toFloat(); g.setColor((accent and 0x00FFFFFF) or 0x24000000); g.setStroke(dp(2), accent) }
        moreBtn.setColorFilter(accent)
    }

    private var menuPw: android.widget.PopupWindow? = null
    private var menuAgain: (() -> Unit)? = null
    private var menuQuick = false

    // ---------- tabs ----------

    /** On screen and in use. Not while a window of the library is up over the page. */
    val isOpen: Boolean get() = visibility == View.VISIBLE && !under
    /** A window of the library is up, with the page still to be seen behind it (MainActivity.editLinkFromBrowser). */
    var under = false
        private set
    fun goUnder() {
        dropCards(); flickDone(); closeFind(); hideAf(); hideSuggest()
        address.clearFocus()
        hideKeyboard()
        under = true
        act.underNav()
    }
    fun comeUp() {
        if (!under) return
        under = false
        act.underNav()
        current?.let { it.web.onResume(); if (!keysUp()) it.web.requestFocus() }
        refreshStar()
        buildStart()   // a pinned link may have a new name or picture
        post { askWaiting() }
    }
    val tabCount: Int get() = normalTabs.size

    // ---- the library's hold menu on its tabs button. It only ever sees the normal tabs ----
    fun tabListJson(): String {
        val arr = JSONArray()
        val cur = if (priv) otherCurrent else current
        normalTabs.forEach { t ->
            val o = org.json.JSONObject().put("id", System.identityHashCode(t)).put("url", t.url).put("title", t.title).put("cur", t === cur)
            iconOf(t, hostOf(t.url))?.let { b ->
                val out = java.io.ByteArrayOutputStream()
                Bitmap.createScaledBitmap(b, 48, 48, true).compress(Bitmap.CompressFormat.PNG, 100, out)
                o.put("icon", "data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP))
            }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun tabById(id: Int): Tab? = normalTabs.firstOrNull { System.identityHashCode(it) == id }

    fun showTab(id: Int) {
        val t = tabById(id) ?: return
        if (priv) switchMode(false)
        select(t)
        show()
    }

    fun closeTabById(id: Int) {
        if (priv) switchMode(false)
        tabById(id)?.let { closeTabNow(it, true) }
    }

    fun closeNormalTabs() {
        if (priv) switchMode(false)
        closeAll()
    }

    fun newFromLibrary(privately: Boolean) {
        if (!privately) {
            if (priv) switchMode(false)
            show()
            newTab()
            return
        }
        if (!privateSupported()) { act.toast("Private mode needs a newer Android System WebView"); return }
        act.requireUnlock({
            if (!priv) enterPrivate()
            newTab()
            show()
        })
    }

    // ---- blocking for the picture results in the Find a picture window, which are always kept clean, Shield on or off ----
    fun pickerStart() = AdBlock.start(act)

    fun pickerCss(host: String): String = AdBlock.css(host)

    fun pickerBlock(r: WebResourceRequest, page: String): WebResourceResponse? {
        if (r.isForMainFrame) return null
        AdBlock.awaitReady()
        val u = r.url.toString()
        if (!u.startsWith("http") || humanCheckUrl(r.url) || !AdBlock.shouldBlock(u, page, reqType(r))) return null
        val swap = AdBlock.redirect(u, page, reqType(r))?.let { Standins.get(it) }
        return if (swap != null) swapResponse(r, swap) else blockedResponse(r)
    }

    // on wide screens the library's tabs button and the house are in the same place, so the second half of a double tap must not go straight back
    private val DOUBLE_TAP = 350L
    private var cameAt = 0L   // when the tabs button opened the browser
    private var leftAt = 0L   // when the house closed it
    /** The library's tabs button. */
    fun showTapped() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - leftAt < DOUBLE_TAP) return
        cameAt = now
        show()
    }

    fun show() {
        act.endOver()
        dropCards()
        if (tabs.isEmpty()) newTab()
        visibility = View.VISIBLE
        syncNavBar()
        current?.let { loadIfNeeded(it); it.web.onResume() }
        // the first time the browser is opened, the saved tabs load behind the one on screen
        if (loadRest && !priv) { loadRest = false; current?.let { loadBehind(it, normalTabs.toList()) } }
        redrawChips()
        prefs.edit().putBoolean("open", true).apply()
        AdBlock.hurry()
        post { askWaiting() }
        checkEngine()
    }

    private var engineChecked = false
    /** Once per run: says so when Android System WebView is well behind, with a button to its Play Store page. */
    private fun checkEngine() {
        if (engineChecked) return
        engineChecked = true
        Thread {
            val old = EngineCheck.check(act, prefs) ?: return@Thread
            act.runOnUiThread {
                if (act.isFinishing || visibility != View.VISIBLE) return@runOnUiThread
                val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
                val d = AlertDialog.Builder(ctx).setTitle("Web engine is out of date")
                    .setMessage((if (old.pkg == "com.android.chrome") "Chrome" else "Android System WebView") + " draws the pages in KlickDock and gets the security fixes. Update it in the Play Store before banking or signing in.")
                    .setPositiveButton("Update") { _, _ ->
                        try { act.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("market://details?id=" + old.pkg))) }
                        catch (e: Exception) { open("https://play.google.com/store/apps/details?id=" + old.pkg) }
                    }
                    .setNegativeButton("Not now", null).create()
                d.show(); themeDialog(d)
            }
        }.start()
    }

    fun hide() {
        dropCards()
        flickDone()
        switchDone()
        closeFind()
        hideAf()
        hideSuggest()
        address.clearFocus()
        hideKeyboard()
        if (customView != null) leaveFullscreen()
        if (priv) switchMode(false)   // the library always sees the normal tabs. The private ones wait, hidden.
        visibility = View.GONE
        syncNavBar()
        prefs.edit().putBoolean("open", false).apply()
        act.browserHidden()
    }

    /** Opens the address in a tab: the tab that already has it, or a new one. */
    fun open(url: String) {
        if (priv) switchMode(false)
        val ex = tabs.firstOrNull { it.url == url }
        if (ex != null) { select(ex); show(); return }
        if (tabs.size >= maxTabs) { act.toast("Too many tabs open. Close a few first."); return }
        val t = addTab(url, true)
        show()
        select(t)
    }

    /** privately: links from the Private folder, which open in private tabs. */
    fun openMany(urls: List<String>, privately: Boolean = false) {
        if (privately) {
            if (!privateSupported()) { act.toast("Private tabs need a newer Android System WebView. Hold the link to open it in a normal tab."); return }
            if (!priv) enterPrivate(false)
        } else if (priv) switchMode(false)
        var firstNew: Tab? = null
        var firstOpen: Tab? = null
        for (u in urls) {
            val ex = tabs.firstOrNull { it.url == u }
            if (ex != null) { if (firstOpen == null) firstOpen = ex; continue }
            if (tabs.size >= maxTabs) break
            val t = addTab(u, false)
            if (firstNew == null) firstNew = t
        }
        if (firstNew == null && firstOpen == null) { act.toast("Too many tabs open. Close a few first."); if (tabs.isEmpty()) return }
        show()
        // the first of the new tabs is picked, so the ones after it fill out to its right without pushing it along
        (firstNew ?: firstOpen)?.let { sel ->
            select(sel)
            loadBehind(sel, urls.mapNotNull { u -> tabs.firstOrNull { it.url == u } })
        }
    }

    /** The tab on screen loads first, the others follow behind it one at a time. These go ahead of any still waiting. */
    private fun loadBehind(sel: Tab, list: List<Tab>) {
        val next = list.filter { it !== sel && !it.loaded && it.url.isNotEmpty() }.distinct()
        bgQueue.removeAll(next.toSet())
        bgQueue.addAll(0, next)
        bgWait = sel
        removeCallbacks(bgTimeout); postDelayed(bgTimeout, 20000)
    }

    private val bgQueue = ArrayList<Tab>()
    private var bgWait: Tab? = null
    private val bgTimeout = Runnable { bgNext() }
    private var loadRest = false   // saved tabs that are waiting for the browser to be opened

    private var calm = false   // nothing loads while the app asks about closing all tabs
    private val stopped = ArrayList<Tab>()   // the ones it stopped, which carry on if the answer is no
    /** Pages that are still loading keep the device so busy that the question can't slide away smoothly, and they are most likely about to be closed. */
    fun calmTabs(on: Boolean) {
        if (on == calm) return
        calm = on
        if (on) {
            removeCallbacks(bgTimeout)
            stopped.clear()
            normalTabs.forEach { if (it.loaded && it.web.progress < 100) stopped.add(it) }
            stopped.forEach { it.web.stopLoading() }
        } else {
            val again = stopped.filter { normalTabs.contains(it) }
            stopped.clear()
            again.forEach { it.loaded = false }
            bgQueue.removeAll(again.toSet())
            bgQueue.addAll(0, again)
            bgNext()
        }
    }

    private fun bgNext() {
        removeCallbacks(bgTimeout)
        if (calm) return
        if (switchPic != null) { postDelayed(bgTimeout, 300); return }   // the page on screen is being laid out again, so the next one waits
        bgWait = null
        while (bgQueue.isNotEmpty()) {
            val t = bgQueue.removeAt(0)
            if (t.loaded || !(normalTabs.contains(t) || privateTabs.contains(t))) continue
            bgWait = t
            // invisible rather than gone, so the page is laid out at its real size while it loads
            if (t !== current && tabs.contains(t)) t.web.visibility = View.INVISIBLE
            loadIfNeeded(t)
            postDelayed(bgTimeout, 20000)
            return
        }
    }

    private fun bgDone(t: Tab) {
        if (t !== bgWait) return
        bgWait = null
        removeCallbacks(bgTimeout)
        postDelayed(bgTimeout, 300)
    }

    private fun openOnTop(u: String) {
        if (tabs.size >= maxTabs) { act.toast("Too many tabs open. Close a few first."); return }
        val from = current
        addTab(u, true).opener = from
    }

    /** A new tab that loads without leaving the page on screen. */
    private fun openBehind(u: String) {
        if (tabs.size >= maxTabs) { act.toast("Too many tabs open. Close a few first."); return }
        val from = current
        val t = addTab(u, false)
        t.opener = from
        bgQueue.add(t)
        if (bgWait == null) bgNext()
        act.toast("Opened in the background")
    }

    private fun openPrivately(u: String) {
        if (!privateSupported()) { act.toast("Private mode needs a newer Android System WebView"); return }
        act.requireUnlock({
            if (!priv) enterPrivate()
            // entering private mode can leave an empty new tab on screen, which is used rather than left behind
            val blank = current?.takeIf { it.url.isEmpty() && it.web.url == null }
            if (blank != null) go(u)
            else if (tabs.size < maxTabs) addTab(u, true)
            else act.toast("Too many tabs open. Close a few first.")
        })
    }

    // ---------- one bar, for phones: the tabs as cards, and a swipe along the address to the next one ----------

    private var cards: TabCards? = null
    private var cardsAsked = false   // the page is being copied for them
    /** The tabs there are to see. One a page has just opened is left out until it has been checked. */
    private fun shownTabs(): List<Tab> = tabs.filter { it.popupFrom == null || it.popupShown }

    private var counted = 0
    private fun countTabs() {
        val n = shownTabs().size
        if (n == counted) return
        val more = n > counted && counted > 0
        counted = n
        tabsNum.text = n.toString()
        tabsBtn.contentDescription = if (n == 1) "1 tab open" else "$n tabs open"
        if (more && tabsNum.isShown) {   // a tab opened out of sight is noticed
            tabsNum.animate().cancel()
            tabsNum.animate().scaleX(1.2f).scaleY(1.2f).setDuration(110).withEndAction { tabsNum.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
        }
    }

    /** The part of the page that is on screen, seen from this view. */
    private fun pageSpot(): android.graphics.Rect {
        val own = IntArray(2); getLocationInWindow(own)
        val at = IntArray(2); body.getLocationInWindow(at)
        val x = at[0] - own[0]; val y = (at[1] - own[1]).coerceIn(0, height)
        return android.graphics.Rect(x, y, x + body.width, height)
    }

    private fun openCards() {
        if (cards?.landed == true) dropCards()
        if (cards != null || cardsAsked || !isOpen) return
        closeFind(); hideAf(); hideSuggest(); flickDone()
        val t = current
        val spot = pageSpot()
        if (t == null || Build.VERSION.SDK_INT < 26 || spot.width() <= 0 || spot.height() <= 0) { showCards(null, spot); return }
        // the page is copied off the screen first, and that picture shrinks into its card
        cardsAsked = true
        val turn = ++cardsTurn
        fun go(b: Bitmap?) { if (!cardsAsked || turn != cardsTurn) return; cardsAsked = false; if (isOpen && oneBar()) showCards(b, spot) }
        val own = IntArray(2); getLocationInWindow(own)
        try {
            val big = Bitmap.createBitmap(spot.width(), spot.height(), Bitmap.Config.ARGB_8888)
            val from = android.graphics.Rect(spot); from.offset(own[0], own[1])
            android.view.PixelCopy.request(act.window, from, big, { res ->
                if (res != android.view.PixelCopy.SUCCESS || t !== current) { go(null); return@request }
                if (t.painted || t.url.isEmpty()) {
                    val small = Bitmap.createScaledBitmap(big, dp(200), (big.height * (dp(200).toFloat() / big.width)).toInt().coerceAtLeast(1), true)
                    t.shot = small
                    if (t.painted) keepShot(t, small)
                }
                big.setHasMipMap(true)   // stays sharp as it gets smaller
                go(big)
            }, android.os.Handler(android.os.Looper.getMainLooper()))
            postDelayed({ go(null) }, 200L)
        } catch (e: Throwable) { go(null) }
    }
    private var cardsTurn = 0

    private fun cardItems(): List<TabCards.Item> = shownTabs().map { t ->
        val host = hostOf(t.url)
        val blank = t.url.isEmpty() && t.web.url == null
        val pic = if (blank) null else markFor(t.url) ?: iconOf(t, host)
        val letter = (host.firstOrNull { it.isLetterOrDigit() } ?: 'K').uppercase()
        TabCards.Item(t, t.title.ifEmpty { if (t.url.isEmpty()) "New tab" else host }, t === current, if (blank) "new" else if (pic != null) "p" + pic.generationId else letter + tabColor(t)) {
            if (blank) logoMark(dp(26)) else if (pic != null) roundMark(backed(pic)) else letterMark(letter, tabColor(t))
        }
    }

    private fun letterMark(letter: String, colour: Int) = object : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        override fun draw(c: Canvas) {
            paint.textSize = bounds.height() * 0.8f
            c.drawText(letter, bounds.exactCenterX(), bounds.exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint)
        }
        override fun setAlpha(a: Int) { paint.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun cardCount(): String = shownTabs().size.let { n -> "$n " + (if (priv) "private " else "") + (if (n == 1) "tab" else "tabs") }

    private fun makeCards(): TabCards {
        val c = TabCards(act, TabCards.Look(bgC, chipC, inkC, mutedC, accent, onAccent, light, act.libFull, priv, privateSupported()), cardHost)
        cards = c
        c.update(cardItems(), cardCount())
        addView(c, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        attachHandle(act, c.box, c.scroll, 1) { dp(20) }   // clear of a round corner
        shell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        return c
    }

    private fun showCards(pic: Bitmap?, spot: android.graphics.Rect) { makeCards().enter(pic, spot, current) }

    /** Back to the page that is open, which grows out of its card. */
    private fun closeCards(fresh: TabCards.Fresh? = null) {
        val c = cards ?: return
        if (c.busy) return
        // the bars come back when a tab is picked, so the page is measured as it is now
        c.leave(pageSpot(), current, fresh) { if (cards === c) dropCards() }
    }

    /** A tab that was just made grows out of the button that was tapped, and its page shows once it has drawn. */
    private fun growNew(masked: Boolean) {
        val c = cards ?: return
        if (c.busy) return
        var ready = false
        var late: (() -> Unit)? = null
        startDrawn { ready = true; late?.invoke() }
        c.leaveNew(pageSpot(), masked, TabCards.Fresh(bgC) { if (ready) { it() } else { late = it } }) { if (cards === c) dropCards() }
    }

    /** Calls back once, when the new tab page has drawn, or after a moment. */
    private fun startDrawn(then: () -> Unit) {
        var over = false
        fun go() { if (!over) { over = true; then() } }
        val sv = startView
        if (sv == null) { go(); return }
        sv.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) { postDelayed({ go() }, 32L) }
        })
        postDelayed({ go() }, 300L)
    }

    /** New tab from a menu on a phone: the new page comes up over the one that was open. */
    private fun newTabUp() {
        val old = current?.takeIf { oneBar() && it.url.isNotEmpty() && it.web.visibility == View.VISIBLE }
        newTab()
        val t = current ?: return
        val sv = startView ?: return
        if (old == null || t === old || t.url.isNotEmpty() || old !in tabs) return
        // over the new tab's own empty page, under the start page
        dropCover()
        covering = old
        old.web.visibility = View.VISIBLE
        old.web.translationZ = 1f
        sv.animate().cancel()
        sv.translationZ = 2f
        sv.alpha = 0.01f   // at nothing at all it wouldn't be drawn
        sv.translationY = dp(48).toFloat()
        fun rest() { sv.alpha = 1f; sv.translationY = 0f; sv.translationZ = 0f }
        startDrawn {
            if (t !== current || t.url.isNotEmpty()) { rest(); if (covering === old) dropCover() }
            else sv.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f))
                .withEndAction { rest(); if (covering === old) dropCover() }.start()
        }
    }

    /** Calls back once the page is really on screen and the one before it is gone, or after a moment when it is slow to load. */
    private fun whenDrawn(t: Tab, most: Long, then: () -> Unit) {
        var over = false
        fun go() { if (!over) { over = true; then() } }
        fun look() {
            if (over) return
            if (t !== current) { go(); return }
            if (!t.painted || covering != null) { postDelayed({ look() }, 16L); return }
            t.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { postDelayed({ go() }, 48L) }
            })
        }
        look()
        postDelayed({ go() }, most)
    }

    private fun dropCards() {
        cardsAsked = false
        val c = cards ?: return
        cards = null
        removeCallbacks(cardsNew); removeCallbacks(cardsNow)
        removeView(c)
        shell.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        current?.let { snapSoon(it, 600L) }
    }

    // the colours or the set of tabs changed: the cards are made again where they were
    private val cardsNew = Runnable {
        val c = cards
        if (c?.landed == true) dropCards()
        else if (c != null && !c.growing) { removeView(c); makeCards().appear(current) }
    }
    private fun cardsAgain() { if (cards != null) { removeCallbacks(cardsNew); post(cardsNew) } }
    private val cardsNow = Runnable { cards?.update(cardItems(), cardCount()) }
    private fun cardsFresh() { if (cards != null) { removeCallbacks(cardsNow); post(cardsNow) } }

    private val cardHost = object : TabCards.Host {
        override fun pick(key: Any) {
            val t = key as? Tab ?: return
            if (t !in tabs) return
            if (t === current) { closeCards(); return }
            select(t)
            // a page not seen before still has to draw, and the one before it can be up until then
            val fresh = t.url.isNotEmpty() && (!t.painted || t.shownW == 0 || covering != null)
            closeCards(if (fresh) TabCards.Fresh(if (t.pageBg != 0) t.pageBg else bgC) { whenDrawn(t, 800L, it) } else null)
        }
        override fun close(key: Any) { (key as? Tab)?.let { closeTabNow(it, true) } }
        override fun move(from: Int, to: Int) {
            val seen = shownTabs()
            val t = seen.getOrNull(from) ?: return
            val at = seen.getOrNull(to) ?: return
            val place = tabs.indexOf(at)
            tabs.remove(t)
            tabs.add(place.coerceIn(0, tabs.size), t)
            tabs.forEach { x -> x.chip?.let { row.removeView(it); row.addView(it, chipParams(sideMode())) } }
            saveTabs()
            redrawChips()
        }
        override fun newTab() {
            this@BrowserView.newTab()
            if (current?.url?.isEmpty() == true) growNew(false)   // not when there are too many
        }
        override fun mode(priv: Boolean) {
            if (!priv) { switchMode(false); if (normalTabs.isEmpty()) this@BrowserView.newTab(); return }
            if (!privateSupported()) { act.toast("Private mode needs a newer Android System WebView"); return }
            act.requireUnlock({
                val none = privateTabs.isEmpty()
                enterPrivate()
                if (none) growNew(true)   // straight to the new private tab
            })
        }
        override fun menu(from: View) {
            val items = ArrayList<MItem>()
            if (shownTabs().size > 1) items.add(MItem("Search tabs", icon = R.drawable.ic_menu_find) { showTabSearch() })
            items.add(MItem("Close all tabs", icon = R.drawable.ic_menu_closeall) { if (tabs.size < 2) closeAll() else askCloseAll() })
            if (priv) items.add(MItem("Exit private mode", icon = R.drawable.ic_menu_private) { leavePrivate(false); act.toast("Private tabs closed and cleared") })
            showThemedMenu(from, true, items, tiles = true)
        }
        override fun picture(key: Any, done: (Bitmap) -> Unit) {
            val t = key as? Tab ?: return
            t.shot?.let { done(it); return }
            if (t.priv) return
            shotWork.execute { savedShot(t)?.let { b -> act.runOnUiThread { done(b) } } }
        }
    }

    /** Holding the number. */
    private fun tabsHeld() {
        val t = current ?: return
        val items = ArrayList<MItem>()
        items.add(MItem("New tab", icon = R.drawable.ic_menu_newtab) { newTabUp() })
        if (!priv) items.add(MItem("New incognito tab", icon = R.drawable.ic_menu_private) { newPrivateTab() })
        items.add(MItem("# Close") { })
        items.add(MItem("Close this tab", icon = R.drawable.ic_menu_close) { closeTab(t) })
        items.add(MItem("Close all tabs", icon = R.drawable.ic_menu_closeall) { if (tabs.size < 2) closeAll() else askCloseAll() })
        showThemedMenu(tabsBtn, true, items, tiles = true)
    }

    // The page follows a finger drawn along the address, with a picture of the tab beside it coming in from that side.
    private var flickPic: TopPic? = null      // the picture, which also stays up until the page under it has drawn
    private var flickTo: Tab? = null
    private var flickSide = 0
    private var flickRun: android.animation.ValueAnimator? = null
    private var flickTurn = 0
    private fun flickStep(): Float = (body.width + dp(12)).toFloat()

    private fun flickStart(): Boolean {
        if (cards != null || cardsAsked || flickRun != null || current == null || shownTabs().size < 2) return false
        flickDone()
        current?.let { snap(it) }   // before anything has moved
        return true
    }

    private fun flickMove(dx: Float) {
        val side = if (dx < 0f) 1 else if (dx > 0f) -1 else flickSide
        if (side != flickSide) {
            flickSide = side
            flickPic?.let { removeView(it) }; flickPic = null
            val l = shownTabs()
            val t = l.getOrNull(l.indexOf(current) + side)
            flickTo = t
            if (t != null) {
                val spot = pageSpot()
                val v = TopPic(act, if (t.pageBg != 0) t.pageBg else bgC)
                v.pic = t.shot ?: savedShot(t)
                if (v.pic == null) cardItems().firstOrNull { it.key === t }?.let { v.empty = it.icon() }
                flickPic = v
                addView(v, FrameLayout.LayoutParams(spot.width(), spot.height()).also { it.leftMargin = spot.left; it.topMargin = spot.top })
            }
        }
        val x = if (flickTo == null) dx * 0.2f else dx   // nothing on that side, so it only gives a little
        content.translationX = x
        flickPic?.translationX = x + side * flickStep()
    }

    private fun flickEnd(dx: Float, speed: Float) {
        val to = flickTo
        val side = flickSide
        val go = to != null && to in tabs && (Math.abs(dx) > body.width * 0.35f || (Math.abs(speed) > dp(500) && speed * dx > 0f))
        val turn = ++flickTurn
        val from = content.translationX
        val end = if (go) -side * flickStep() else 0f
        flickRun = android.animation.ValueAnimator.ofFloat(from, end).apply {
            duration = (220 * Math.abs(end - from) / flickStep()).toLong().coerceIn(90L, 220L)
            interpolator = android.view.animation.DecelerateInterpolator(1.4f)
            addUpdateListener { if (turn == flickTurn) { val x = it.animatedValue as Float; content.translationX = x; flickPic?.translationX = x + side * flickStep() } }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (turn != flickTurn) return
                    flickRun = null
                    content.translationX = 0f
                    val t = to
                    if (!go || t == null || t !in tabs) { flickDone(); return }
                    val v = flickPic
                    flickPic?.translationX = 0f
                    flickTo = null; flickSide = 0
                    select(t)
                    // the real page takes a moment to draw, and the picture is over it until then
                    fun off() { if (turn == flickTurn && v != null && flickPic === v) v.animate().alpha(0f).setDuration(90).withEndAction { if (flickPic === v) { flickPic = null; removeView(v); snapSoon(t, 400L) } }.start() }
                    t.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) { postDelayed({ off() }, 48L) }
                    })
                    postDelayed({ off() }, 500L)
                }
            })
            start()
        }
    }

    private fun flickDone() {
        flickTurn++
        flickRun?.cancel(); flickRun = null
        flickPic?.let { it.animate().cancel(); removeView(it) }; flickPic = null
        flickTo = null; flickSide = 0
        content.translationX = 0f
    }

    private fun newTab() {
        // an empty tab that hasn't been used yet is the new tab. Another one isn't made until it has a page.
        tabs.firstOrNull { it.url.isEmpty() && it.web.url == null }?.let { select(it); return }
        if (tabs.size >= maxTabs) { act.toast("Too many tabs open. Close a few first."); return }
        val t = addTab("", false)
        select(t)
    }

    fun setDesktopDefault(on: Boolean) { prefs.edit().putBoolean("deskdef", on).apply() }

    // ---------- ad blocker ----------
    @Volatile private var adsOn = prefs.getBoolean("adblock", true)
    @Volatile private var adsOff: Set<String> = prefs.getStringSet("adoff", emptySet()) ?: emptySet()
    init { QueryLog.init(act); if (adsOn) { AdBlock.start(act); AdProxy.start(act) } }
    // pages and scripts already saved are shown without asking the blocker again, so the cache is emptied when the rules change
    init { AdBlock.onChanged = { android.os.Handler(android.os.Looper.getMainLooper()).post { try { tabs.firstOrNull()?.web?.clearCache(true) } catch (e: Exception) { } } } }
    fun adblockOn(): Boolean = adsOn

    // Shield's part of a backup: the rules and filter lists, the sites it is off for and the protection switches.
    fun shieldExport(): String = try {
        AdBlock.export(act)
            .put("sites", org.json.JSONArray(adsOff.toList()))
            .put("switches", org.json.JSONObject().put("https", Shield.httpsOn).put("strip", Shield.stripOn).put("dnt", Shield.dntOn)
                .put("third", Shield.thirdOff).put("fp", Shield.fpOn).put("safe", Shield.safeOn).put("cam", Shield.camMode).put("loc", Shield.locMode))
            .toString()
    } catch (e: Exception) { "" }

    fun shieldImport(json: String, replace: Boolean) {
        try {
            val o = org.json.JSONObject(json)
            val a = o.optJSONArray("sites")
            val sites = HashSet<String>(if (replace) emptySet() else adsOff)
            if (a != null) for (i in 0 until a.length()) sites.add(a.optString(i))
            adsOff = sites; prefs.edit().putStringSet("adoff", sites).apply()
            val s = o.optJSONObject("switches")
            if (replace && s != null) {
                Shield.httpsOn = s.optBoolean("https", true); Shield.stripOn = s.optBoolean("strip", true); Shield.dntOn = s.optBoolean("dnt", true)
                Shield.thirdOff = s.optBoolean("third", false); Shield.fpOn = s.optBoolean("fp", false); Shield.safeOn = s.optBoolean("safe", true)
                val modes = setOf("ask", "always", "off")
                s.optString("cam").let { if (it in modes) Shield.camMode = it }
                s.optString("loc").let { if (it in modes) Shield.locMode = it }
                applyShield()
            }
            AdBlock.restore(act, o, replace)
        } catch (e: Exception) { }
    }
    fun setAdblock(on: Boolean) { adsOn = on; prefs.edit().putBoolean("adblock", on).apply(); if (on) { AdBlock.start(act); AdProxy.start(act) } else AdProxy.stop(); post { updateNav() } }
    // sites the person turned blocking off for in private tabs. Kept in memory only and gone when private mode ends.
    @Volatile private var privAdsOff: Set<String> = emptySet()
    // Banking mode: sites the person switched it on for, and well-known banks they switched it off for. Private tabs keep theirs in memory only.
    @Volatile private var bankOn: Set<String> = prefs.getStringSet("bankon", emptySet()) ?: emptySet()
    @Volatile private var bankOff: Set<String> = prefs.getStringSet("bankoff", emptySet()) ?: emptySet()
    @Volatile private var privBankOn: Set<String> = emptySet()
    @Volatile private var privBankOff: Set<String> = emptySet()
    /** A bank is remembered by its whole domain, so its sign-in and account pages count too. A bare IP address is kept as it is. */
    private fun bankKey(host: String): String { val h = host.lowercase().removePrefix("www."); return if (h.all { it.isDigit() || it == '.' }) h else AdEngine.registrable(h) }
    private fun isBank(host: String, isPriv: Boolean = false): Boolean {
        if (host.isEmpty()) return false
        val h = bankKey(host)
        if (h in bankOff || (isPriv && h in privBankOff)) return isPriv && h in privBankOn
        return h in bankOn || (isPriv && h in privBankOn) || Banking.known(h)
    }
    private fun setBank(t: Tab, host: String, on: Boolean) {
        val h = bankKey(host)
        if (t.priv) {
            privBankOn = if (on) privBankOn + h else privBankOn - h
            privBankOff = if (on) privBankOff - h else privBankOff + h
        } else {
            bankOn = if (on && !Banking.known(h)) bankOn + h else bankOn - h
            bankOff = if (!on && Banking.known(h)) bankOff + h else bankOff - h
            prefs.edit().putStringSet("bankon", bankOn).putStringSet("bankoff", bankOff).apply()
        }
        // nothing left over from before: blocked-host marks, cached copies, certificate warnings that were waved through, a translation
        AdProxy.clearMarks()
        t.web.clearCache(true)
        if (on) { t.web.clearSslPreferences(); (if (t.priv) privSslOk else sslOk).remove(hostOf(t.url)); stopTranslate(t) }
        t.web.reload()
        updateNav()
    }
    /** Page changes are off when either the frame asking or the page in the tab is a banking one. */
    private fun off(t: Tab, host: String): Boolean = siteOff(host, t.priv) || isBank(hostOf(t.url), t.priv)
    private fun banking(t: Tab, host: String): Boolean = isBank(host, t.priv) || isBank(hostOf(t.url), t.priv)
    private fun siteOff(host: String, isPriv: Boolean = false): Boolean {
        if (isBank(host, isPriv)) return true
        val set = if (isPriv) privAdsOff else adsOff
        var h = host.removePrefix("www.")
        while (true) {
            if (h in set) return true
            val d = h.indexOf('.'); if (d < 0) return false
            h = h.substring(d + 1)
        }
    }
    private fun toggleSite(host: String, isPriv: Boolean) {
        val h = host.removePrefix("www.")
        val n = HashSet(if (isPriv) privAdsOff else adsOff)
        if (siteOff(h, isPriv)) {
            // off for this site, maybe through a parent domain: take out every entry that covers it
            var x = h
            while (true) { n.remove(x); val d = x.indexOf('.'); if (d < 0) break; x = x.substring(d + 1) }
        } else n.add(h)
        if (isPriv) privAdsOff = n else { adsOff = n; prefs.edit().putStringSet("adoff", n).apply() }
        AdProxy.clearMarks()   // hosts the proxy was already dropping would stay dropped for minutes, so the page would still look blocked
        // ads that loaded while blocking was off are in the page cache, and a cached copy is served without ever reaching the proxy, so turning blocking back on would still show them
        tabs.firstOrNull()?.web?.clearCache(true)
    }
    private fun reqType(r: WebResourceRequest): Int {
        val ext = (r.url.path ?: "").lowercase().substringAfterLast('.', "")
        val accept = r.requestHeaders["Accept"] ?: ""
        return when {
            ext == "js" || ext == "mjs" -> AdEngine.T_SCRIPT
            ext in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp") -> AdEngine.T_IMAGE
            ext == "css" -> AdEngine.T_CSS
            ext in setOf("woff", "woff2", "ttf", "otf") -> AdEngine.T_FONT
            ext in setOf("mp4", "webm", "mp3", "m3u8", "ogg", "m4a", "m4s") -> AdEngine.T_MEDIA
            accept.contains("text/html") -> AdEngine.T_FRAME
            accept.contains("image/") -> AdEngine.T_IMAGE
            accept.contains("text/css") -> AdEngine.T_CSS
            r.requestHeaders["X-Requested-With"] == "XMLHttpRequest" -> AdEngine.T_XHR
            else -> AdEngine.T_XHR or AdEngine.T_SCRIPT or AdEngine.T_OTHER
        }
    }
    /** "Are you human" checks (Cloudflare, hCaptcha, reCAPTCHA, Arkose, GeeTest) never get blocked or hidden. Blocking part of one makes it spin and ask again. */
    private fun humanCheckHost(h: String): Boolean {
        val x = h.lowercase()
        return x == "challenges.cloudflare.com" || x.endsWith(".hcaptcha.com") || x == "hcaptcha.com" || x.endsWith(".arkoselabs.com") ||
            x.endsWith(".funcaptcha.com") || x.endsWith(".geetest.com") || x == "recaptcha.net" || x.endsWith(".recaptcha.net")
    }
    private fun humanCheckUrl(u: Uri): Boolean {
        val h = u.host ?: return false
        if (humanCheckHost(h)) return true
        val path = u.path ?: ""
        if (path.startsWith("/cdn-cgi/")) return true
        val x = h.lowercase()
        return (x == "www.google.com" || x == "www.gstatic.com") && path.startsWith("/recaptcha/")
    }
    /** What a blocked request gets back. It fails like a real network error (as uBlock Origin does), except Google ad scripts, which get a harmless stand-in so pages calling them keep working. */
    /** The Google ad scripts get a harmless stand-in instead of being dropped, because pages call adsbygoogle and googletag straight away. */
    private fun standIn(r: WebResourceRequest): Boolean {
        val path = (r.url.path ?: "").lowercase()
        val host = (r.url.host ?: "").lowercase()
        val accept = r.requestHeaders["Accept"] ?: ""
        val ext = path.substringAfterLast('.', "")
        val adHost = host.contains("googlesyndication") || host.contains("doubleclick") || host.contains("googletagservices") || host.contains("adservice") || path.contains("adsbygoogle") || path.contains("/pagead/")
        return adHost && (ext == "js" || ext == "mjs" || accept.contains("javascript"))
    }
    private fun swapResponse(r: WebResourceRequest, f: Standins.File): WebResourceResponse {
        val origin = r.requestHeaders["Origin"]
        val headers = HashMap<String, String>()
        headers["Access-Control-Allow-Origin"] = origin ?: "*"
        if (origin != null) headers["Access-Control-Allow-Credentials"] = "true"
        headers["Cache-Control"] = "no-store"
        val body = if (f.binary) android.util.Base64.decode(f.text, android.util.Base64.DEFAULT) else f.text.toByteArray()
        return WebResourceResponse(f.mime, "utf-8", 200, "OK", headers, body.inputStream())
    }
    private fun blockedResponse(r: WebResourceRequest, soft: Boolean = false): WebResourceResponse {
        val u = r.url
        val path = (u.path ?: "").lowercase()
        val host = (u.host ?: "").lowercase()
        val accept = r.requestHeaders["Accept"] ?: ""
        val origin = r.requestHeaders["Origin"]
        val headers = HashMap<String, String>()
        headers["Access-Control-Allow-Origin"] = origin ?: "*"
        if (origin != null) headers["Access-Control-Allow-Credentials"] = "true"
        headers["Cache-Control"] = "no-store"
        val ext = path.substringAfterLast('.', "")
        val adHost = host.contains("googlesyndication") || host.contains("doubleclick") || host.contains("googletagservices") || host.contains("adservice") || path.contains("adsbygoogle") || path.contains("/pagead/")
        // Like uBlock Origin, a blocked request really fails (the page gets a network error, so "blocked" checks and onerror handlers see it).
        // Only the Google ad scripts get a harmless stand-in, because pages call adsbygoogle and googletag straight away. Pop-up pages (soft) keep the empty reply.
        val isScript = ext == "js" || ext == "mjs" || accept.contains("javascript")
        if (!soft && !(adHost && isScript)) return WebResourceResponse("text/plain", "utf-8", null)
        val mime: String
        val body: ByteArray
        when {
            ext == "js" || ext == "mjs" || accept.contains("javascript") -> {
                mime = "application/javascript"
                body = (if (adHost) "(function(){try{window.adsbygoogle=window.adsbygoogle||{push:function(){}};window.googletag=window.googletag||{cmd:[],apiReady:true,pubads:function(){return{}}};}catch(e){}})();" else "/* blocked */").toByteArray()
            }
            ext in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp") || (accept.contains("image/") && !accept.contains("text/html")) -> {
                mime = "image/gif"
                body = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7", android.util.Base64.DEFAULT)
            }
            ext == "css" || accept.contains("text/css") -> { mime = "text/css"; body = ByteArray(0) }
            accept.contains("text/html") -> { mime = "text/html"; body = ByteArray(0) }
            ext == "json" -> { mime = "application/json"; body = "{}".toByteArray() }
            else -> { mime = "text/plain"; body = ByteArray(0) }
        }
        return WebResourceResponse(mime, "utf-8", 200, "OK", headers, java.io.ByteArrayInputStream(body))
    }
    /** Do Not Track and Global Privacy Control for pages that look at them, and a lighter fingerprint when that switch is on. */
    private val PRIVACY_JS = "(function(){try{if(!window.kdab)return;var d=function(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v},configurable:true})}catch(e){}};" +
        "if(kdab.dnt(location.hostname)){var dp=function(k,v){try{Object.defineProperty(Navigator.prototype,k,{get:function(){return v},configurable:true})}catch(e){}};dp('doNotTrack','1');dp('globalPrivacyControl',true);}" +
        "if(kdab.fp(location.hostname)){d(navigator,'hardwareConcurrency',4);d(navigator,'deviceMemory',8);" +
        "var n=Math.floor(Math.random()*3)+1;var tdu=HTMLCanvasElement.prototype.toDataURL;HTMLCanvasElement.prototype.toDataURL=function(){try{var c=this.getContext('2d');if(c&&this.width>16&&this.height>16){var p=c.getImageData(0,0,1,1);p.data[0]=(p.data[0]+n)&255;c.putImageData(p,0,0);}}catch(e){}return tdu.apply(this,arguments)};" +
        "var gid=CanvasRenderingContext2D.prototype.getImageData;CanvasRenderingContext2D.prototype.getImageData=function(){var r=gid.apply(this,arguments);try{if(r.data.length>64)r.data[0]=(r.data[0]+n)&255}catch(e){}return r};}" +
        "}catch(e){}})();"
    /** Desktop mode: the page is laid out 1280 wide, the way a desktop browser would. Only the top page of a tab in desktop mode, never the frames inside it. */
    // a page that is briefly too wide while loading would shrink to fit and spring back, so the zoom is held until it has loaded. The hold is for one width of
    // screen, so it is worked out again when the tabs move or the screen turns, or the page would be cut off on the right
    private val DESK_JS = "(function(){try{if(window.top!==window||!window.kdab||!kdab.desk())return;var f=kdab.fit?kdab.fit():0,hold=f>0?',minimum-scale='+f:'';var fix=function(){var h=document.head||document.documentElement;if(!h)return;var want='width=1280'+hold,l=document.querySelectorAll('meta[name=viewport]');if(!l.length){var m=document.createElement('meta');m.name='viewport';m.content=want;h.appendChild(m)}for(var i=0;i<l.length;i++)if(l[i].content!==want)l[i].content=want};fix();var o=new MutationObserver(fix);o.observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});var free=function(){if(hold){hold='';fix()}};var again=function(){if(!hold)return;var n=kdab.fit();if(n>0&&Math.abs(n-f)>.002){f=n;hold=',initial-scale='+n+',minimum-scale='+n;fix()}};window.__kdFit=again;addEventListener('resize',again);if(window.visualViewport)visualViewport.addEventListener('resize',again);addEventListener('load',function(){setTimeout(free,1500)});setTimeout(function(){free();o.disconnect()},8000)}catch(e){}})();"
    // the PC identity says x86_64, so the page must not be told this is an Android processor, or it can take us for a tablet
    private val PC_JS = "(function(){try{if(!window.kdab||!kdab.pc||!kdab.pc())return;Object.defineProperty(Navigator.prototype,'platform',{get:function(){return 'Linux x86_64'},configurable:true,enumerable:true})}catch(e){}})();"
    // notes for Page report: how wide the page looked as it started, and when it said tablet or desktop
    @Volatile var devMode = prefs.getBoolean("devmode", false)
        private set
    fun chooseDevMode(on: Boolean) {
        devMode = on
        prefs.edit().putBoolean("devmode", on).apply()
        if (!on) (normalTabs + privateTabs).forEach { synchronized(it.loads) { it.loads.clear() } }
    }
    private val WIDTH_JS = """(function(){try{if(window.top!==window)return;var l=[],t0=Date.now(),said='',script=false;window.__kdW=l;
function note(w){if(l.length<12)l.push(w+': '+innerWidth+' wide'+(window.matchMedia&&matchMedia('(max-width: 1279px)').matches?', counts as narrow':'')+', '+(Date.now()-t0)+'ms')}
note('start');
try{if(navigator.userAgentData&&navigator.userAgentData.getHighEntropyValues)navigator.userAgentData.getHighEntropyValues(['architecture','bitness','model','platformVersion','uaFullVersion','fullVersionList','formFactors','wow64']).then(function(v){window.__kdHints=JSON.stringify(v)})}catch(e){}
var o=new MutationObserver(function(){var d=document.documentElement;if(!d)return;if(!script&&document.getElementsByTagName('script').length){script=true;note('first script')}
var m=String(d.className).match(/(^| )(tablet|desktop|mobile)( |$)/);if(m&&m[2]!==said){said=m[2];note('page said '+said);try{if(window.kdab&&kdab.said)kdab.said(said)}catch(e){}}});
o.observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['class']});
document.addEventListener('DOMContentLoaded',function(){note('page read')});
addEventListener('load',function(){note('loaded');setTimeout(function(){o.disconnect()},3000)})}catch(e){}})();"""
    private val CHROME_JS = "try{if(!window.chrome)window.chrome={app:{isInstalled:false},runtime:{}}}catch(e){}"
    // A blocked address on a site that is otherwise allowed can't go through the proxy, and the empty reply counts as loaded to a fetch, so the fetch itself is failed here
    private val PATH_JS = "(function(){try{var k=window.kdab;if(!k||!k.stop||(k.bank&&k.bank(location.hostname)))return;function note(u){try{var x=new URL(u,location.href);x.hash='';if(k.fetched)k.fetched(x.href)}catch(e){}}if(window.XMLHttpRequest)XMLHttpRequest.prototype.open=new Proxy(XMLHttpRequest.prototype.open,{apply:function(f,me,a){note(String(a[1]));return Reflect.apply(f,me,a)}});function bad(u){note(u);try{var x=new URL(u,location.href);return /^https?:\$/.test(x.protocol)&&k.stop(location.hostname,x.hostname,x.pathname)}catch(e){return false}}if(window.fetch)window.fetch=new Proxy(window.fetch,{apply:function(f,me,a){var i=a[0];if(bad(i&&i.url?i.url:String(i)))return Promise.reject(new TypeError('Failed to fetch'));return Reflect.apply(f,me,a)}});if(navigator.sendBeacon)navigator.sendBeacon=new Proxy(navigator.sendBeacon,{apply:function(f,me,a){return bad(String(a[0]))?false:Reflect.apply(f,me,a)}})}catch(e){}})();"
    private val REPORT_JS = """(function(){try{var o=[],h=location.hostname,c=window.kdab?String(kdab.css(h)||''):null,a=window.__kdAb,m=function(q){return window.matchMedia&&matchMedia(q).matches};
o.push('Site: '+h);o.push('Page width: '+innerWidth+'  touch points: '+navigator.maxTouchPoints+'  touch pointer: '+!!m('(pointer: coarse)'));
o.push('Rules handed to the page: '+(c===null?'no bridge':c.length+' characters'));
o.push('Rule sheet on the page: '+(a?(document.adoptedStyleSheets.indexOf(a)>=0?'yes, ':'made but removed, ')+a.cssRules.length+' rules':document.getElementById('kd-ab')?'as a style tag':'no'));
var n=0,l=document.querySelectorAll('img,iframe,video,[style*="background"]');o.push('');o.push('Large boxes showing');
for(var i=0;i<l.length&&n<20;i++){var e=l[i],r=e.getBoundingClientRect();if(r.width<140||r.height<90||getComputedStyle(e).visibility==='hidden')continue;
var p=[],x=e;for(var k=0;k<6&&x&&x!==document.body&&x.nodeType===1;k++,x=x.parentElement){var d=x.tagName.toLowerCase();if(x.id)d+='#'+x.id;var cl=(x.getAttribute('class')||'').trim();if(cl)d+='.'+cl.split(/ +/).slice(0,3).join('.');var at=x.attributes;for(var q=0;q<at.length;q++)if(at[q].name.indexOf('data-')===0&&p.length<6){var v=at[q].value;if(v&&v.length<40)d+='['+at[q].name+'='+v+']'}p.push(d)}
var src='';try{if(e.src){var u=new URL(e.src,location.href);src=u.host+u.pathname.slice(0,60)}}catch(_){}
n++;o.push('');o.push(n+'. '+Math.round(r.width)+'x'+Math.round(r.height)+' at '+Math.round(r.top)+' '+src);o.push(p.join(' < '))}
var nm=function(x){var d=x.tagName.toLowerCase();if(x.id)d+='#'+x.id;var cl=(x.getAttribute('class')||'').trim();if(cl)d+='.'+cl.split(/ +/).slice(0,6).join('.');var at=x.attributes;for(var q=0;q<at.length;q++)if(at[q].name.indexOf('data-')===0){var v=at[q].value;if(v&&v.length<40)d+='['+at[q].name+'='+v+']'}var r=x.getBoundingClientRect();return d+' '+Math.round(r.width)+'x'+Math.round(r.height)};
var host=function(s){try{var u=new URL(s,location.href);return u.protocol==='blob:'?'blob':u.host+u.pathname.slice(0,60)}catch(_){return 'none'}};
var ud=navigator.userAgentData;o.push('');o.push('What the page sees');o.push(navigator.userAgent);o.push('platform: '+navigator.platform+'  hints: '+(ud?ud.platform+', mobile '+ud.mobile:'none'));
o.push('screen: '+screen.width+'x'+screen.height+' at '+devicePixelRatio+'  hover: '+!!m('(hover: hover)')+'  fine pointer: '+!!m('(any-pointer: fine)')+'  ontouchstart: '+('ontouchstart' in window));
o.push('html: '+(document.documentElement.className||'').toString().slice(0,200));o.push('body: '+((document.body&&document.body.className)||'').toString().slice(0,200));
o.push('');o.push('Videos');var vs=document.querySelectorAll('video');if(!vs.length)o.push('none');
for(var vi=0;vi<vs.length&&vi<4;vi++){var v=vs[vi];o.push('');o.push(nm(v)+'  paused '+v.paused+'  ready '+v.readyState+'  network '+v.networkState+'  error '+(v.error?v.error.code:'none')+'  controls '+v.controls+'  autoplay '+v.autoplay);o.push('source: '+(v.currentSrc?host(v.currentSrc):'none')+'  poster: '+(v.poster?host(v.poster):'none'));
var w=v;for(var k=0;k<5&&w.parentElement&&w.parentElement!==document.body;k++){w=w.parentElement;o.push('in '+nm(w))}
var vr=v.getBoundingClientRect(),got=[];[0.15,0.5,0.85].forEach(function(fx){[0.5,0.92].forEach(function(fy){var x=document.elementFromPoint(vr.left+vr.width*fx,vr.top+vr.height*fy);if(x&&x!==v){var t=nm(x)+(x.parentElement?' < '+nm(x.parentElement):'');if(got.indexOf(t)<0){got.push(t);o.push('over it: '+t)}}})})}
o.push('');o.push('Right side of the screen');var seen=[];[0.3,0.5,0.7,0.9].forEach(function(fy){var x=document.elementFromPoint(innerWidth*0.84,innerHeight*fy),p=[],first=x;for(var k=0;k<8&&x&&x!==document.body&&x.nodeType===1;k++,x=x.parentElement)p.push(nm(x));var t=p.join(' < ');if(t&&seen.indexOf(t)<0){seen.push(t);o.push('');o.push(t);if(first&&first.children.length)o.push('holds: '+Array.prototype.slice.call(first.children,0,8).map(nm).join(' | '))}});
o.push('');o.push('As the page started'+(performance.getEntriesByType('navigation')[0]?' ('+performance.getEntriesByType('navigation')[0].type+')':''));o.push(window.__kdW&&window.__kdW.length?window.__kdW.join(String.fromCharCode(10)):'not recorded');
o.push('');o.push('More of what the page sees');
o.push('hints in full: '+(window.__kdHints||'none'));
var vv=window.visualViewport,vm=document.querySelector('meta[name=viewport]'),cn=navigator.connection;
o.push('window: '+innerWidth+'x'+innerHeight+'  outer: '+outerWidth+'x'+outerHeight+'  available: '+screen.availWidth+'x'+screen.availHeight+'  zoom: '+(vv?vv.scale.toFixed(2):'?'));
o.push('turned: '+(screen.orientation?screen.orientation.type:'?')+'  viewport tag: '+(vm?vm.content:'none'));
o.push(['(hover: none)','(pointer: coarse)','(pointer: fine)','(any-hover: hover)','(orientation: landscape)','(prefers-color-scheme: dark)','(display-mode: standalone)'].map(function(q){return q+' '+!!m(q)}).join('  '));
o.push('languages: '+(navigator.languages||[]).join(',')+'  vendor: '+navigator.vendor+'  cores: '+navigator.hardwareConcurrency+'  memory: '+navigator.deviceMemory);
o.push('connection: '+(cn?cn.effectiveType:'?')+'  history: '+history.length+'  service worker: '+!!(navigator.serviceWorker&&navigator.serviceWorker.controller)+'  webdriver: '+!!navigator.webdriver+'  window.chrome: '+!!window.chrome);
o.push('came from: '+(document.referrer?document.referrer.split('?')[0].slice(0,80):'nowhere'));
o.push('');o.push('Saved by the site');
var hide=/sess|token|auth|sid|uid|guid|secret|csrf|xsrf|mail|user|login|pass/i,show=function(k,v){v=String(v);return String(k).slice(0,60)+' = '+(hide.test(k)||v.length>24?'('+v.length+' characters)':v)};
var ck=[];try{document.cookie.split(';').forEach(function(c){c=c.trim();if(!c)return;var i=c.indexOf('=');ck.push(i<0?show(c,''):show(c.slice(0,i),c.slice(i+1)))})}catch(_){}
o.push('cookies the page can read:');o.push(ck.length?ck.slice(0,60).join(String.fromCharCode(10)):'none');
['localStorage','sessionStorage'].forEach(function(n){var l=[];try{var s=window[n];for(var i=0;i<s.length&&i<60;i++){var k=s.key(i);l.push(show(k,s.getItem(k)))}}catch(_){}o.push(n+':');o.push(l.length?l.sort().join(String.fromCharCode(10)):'none')});
return o.join(String.fromCharCode(10))}catch(err){return 'The page could not be read: '+err}})()"""
    // The hiding rules go in as an adopted style sheet, which a page's security policy can't refuse and which isn't an element the page can clear away. Older engines get a plain style tag.
    private val AD_JS = "(function(){try{if(!location.hostname)return;function go(){var had=window.__kdAb;if(had){if(document.adoptedStyleSheets.indexOf(had)<0)document.adoptedStyleSheets=[].concat(Array.from(document.adoptedStyleSheets),had);return}if(document.getElementById('kd-ab'))return;var c=window.kdab?kdab.css(location.hostname):'';if(!c)return;try{var h=new CSSStyleSheet();h.replaceSync(c);document.adoptedStyleSheets=[].concat(Array.from(document.adoptedStyleSheets),h);Object.defineProperty(window,'__kdAb',{value:h})}catch(e){var s=document.createElement('style');s.id='kd-ab';s.textContent=c;document.documentElement.appendChild(s)}}if(document.documentElement)go();else{var o=new MutationObserver(function(){if(document.documentElement){o.disconnect();go()}});o.observe(document,{childList:true})}}catch(e){}})();"

    /** The page sees the same user agent Chrome sends: no "wv", no Version/4.0, the frozen device part and a Chrome/NNN.0.0.0 version. */
    private fun cleanUa(ua: String): String {
        val v = Regex("Chrome/(\\d+)").find(ua)?.groupValues?.get(1) ?: "124"
        // Chrome on a tablet leaves "Mobile" out of the user agent
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$v.0.0.0 " + (if (isTablet()) "" else "Mobile ") + "Safari/537.36"
    }

    private fun isTablet(): Boolean = resources.configuration.smallestScreenWidthDp >= 600

    /** The real version of the installed Chrome engine, like 131.0.6778.135, the way Chrome itself reports it in the client hints. */
    private fun engineFullVersion(): String = try { WebViewCompat.getCurrentWebViewPackage(act)?.versionName?.takeIf { Regex("\\d+\\.\\d+\\.\\d+\\.\\d+").matches(it) } } catch (e: Exception) { null } ?: (chromeMajor() + ".0.0.0")

    private fun chromeMajor(): String = Regex("Chrome/(\\d+)").find(defaultUa)?.groupValues?.get(1) ?: "124"

    private fun pcUa(): String =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeMajor()}.0.0.0 Safari/537.36"

    /** The real identity (Android, this device) in Chrome's tablet form. The desktop layout comes from a wide viewport. */
    private fun tabletUa(): String =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeMajor()}.0.0.0 Safari/537.36"

    /** Makes the tab look like Chrome to sites. Google's sign-in refuses a web view, and tells by the X-Requested-With header (our package name), the client hint brands (Android WebView) and a missing window.chrome. */
    private fun chromeLike(w: WebView) {
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) WebSettingsCompat.setRequestedWithHeaderOriginAllowList(w.settings, emptySet()) } catch (e: Exception) { }
    }

    /** The client hints of a Chrome of this engine's version, used on Google sign-in pages. */
    private fun chromeMeta(desktop: Boolean): UserAgentMetadata {
        val m = chromeMajor()
        val full = engineFullVersion()
        fun b(n: String, v: String, f: String) = UserAgentMetadata.BrandVersion.Builder().setBrand(n).setMajorVersion(v).setFullVersion(f).build()
        // Chrome makes up the odd brand and the order of the three from the version number, so the list is built the same way
        val seed = m.toIntOrNull() ?: 124
        val gc = listOf(" ", "(", ":", "-", ".", "/", ")", ";", "=", "?", "_")
        val gv = listOf("8", "99", "24")[seed % 3]
        val ord = listOf(intArrayOf(0, 1, 2), intArrayOf(0, 2, 1), intArrayOf(1, 0, 2), intArrayOf(1, 2, 0), intArrayOf(2, 0, 1), intArrayOf(2, 1, 0))[seed % 6]
        val brands = arrayOfNulls<UserAgentMetadata.BrandVersion>(3)
        brands[ord[0]] = b("Not" + gc[seed % 11] + "A" + gc[(seed + 1) % 11] + "Brand", gv, "$gv.0.0.0")
        brands[ord[1]] = b("Chromium", m, full)
        brands[ord[2]] = b("Google Chrome", m, full)
        return UserAgentMetadata.Builder()
            .setBrandVersionList(brands.filterNotNull())
            .setFullVersion(full)
            .setPlatform("Android")
            .setPlatformVersion(Build.VERSION.RELEASE + ".0.0")
            .setMobile(!desktop && !isTablet())
            .setArchitecture("")
            .setBitness(UserAgentMetadata.BITNESS_DEFAULT)
            .setModel(Build.MODEL)
            .build()
    }

    /** One unused page engine is made a moment after the app starts, so the first link doesn't wait for it. */
    private var spare: WebView? = null
    fun prewarm() {
        if (spare != null) return
        spare = PullWeb(act).also { w ->
            // without this, a page crash while a spare one is waiting would close the whole app
            w.webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { if (spare === view) spare = null; view.destroy(); return true }
            }
        }
    }

    private fun addTab(url: String, activate: Boolean, existing: WebView? = null): Tab {
        val w = existing ?: spare?.also { spare = null } ?: PullWeb(act)
        val t = Tab(w)
        t.priv = priv
        t.url = url
        // new tabs start as desktop sites when the setting says so, except on a phone held upright, which always starts
        // with the phone view. The tab menu can still flip one tab, and turning the phone leaves open tabs as they are.
        // The width tells, not the direction: half a split screen on an upright phone counts as lying down.
        if (devMode) DevTools.keepLayout(act)   // making the page may have put the real screen back
        val phoneUpright = !isTablet() && resources.configuration.screenWidthDp < 600
        t.desktop = !phoneUpright && prefs.getBoolean("deskdef", true)
        wire(t)
        tabs.add(t)
        makeChip(t)
        if (activate) select(t)
        saveTabs()
        notifyTabs()
        return t
    }

    /** Sets a tab's web view up and puts it in place, both for a new tab and for one whose page crashed. */
    private fun wire(t: Tab) {
        val w = t.web
        if (t.priv) {
            // a separate profile keeps this tab's cookies, logins and cache apart. It is deleted when private mode ends.
            try { WebViewCompat.setProfile(w, PRIVATE_PROFILE) } catch (e: Exception) { }
        }
        val s = w.settings
        s.javaScriptEnabled = true
        prefs.getInt("textzoom", 100).let { if (it != 100) s.textZoom = it }   // the size picked in the menu
        s.domStorageEnabled = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        // a forced layout works out a page's width one way and the web view draws it another, so the two are matched
        if (devMode) DevTools.pageScale(act).let { if (it > 0) w.setInitialScale(it) }
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.allowFileAccess = false
        s.allowContentAccess = false
        identityFor(t, "")
        chromeLike(w)
        s.mediaPlaybackRequiresUserGesture = true
        if (!t.priv) {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, !Shield.thirdOff)
        } else {
            try {
                val cm = ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE).cookieManager
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(w, !Shield.thirdOff)
            } catch (e: Exception) { }
        }
        applySafe(w)
        w.tag = bgC; w.setBackgroundColor(bgC)
        // sites are shown as they are: no forced dark mode on top of them
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(w.settings, false) } catch (e: Exception) { }
        w.visibility = View.GONE
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun css(host: String): String = if (adsOn && !humanCheckHost(host) && !off(t, host)) AdBlock.css(host) else ""
            @JavascriptInterface
            fun js(host: String): String = if (adsOn && !humanCheckHost(host) && !off(t, host)) AdBlock.js(host) else "[]"
            @JavascriptInterface
            fun desk(): Boolean = t.desktop && !t.ownPage
            @JavascriptInterface
            fun fit(): Double {
                // a tab that is not on screen yet has no width of its own
                val px = if (w.width > 0) w.width else w.resources.displayMetrics.widthPixels
                return Math.floor(px / w.resources.displayMetrics.density / 1280.0 * 100000) / 100000
            }
            @JavascriptInterface
            fun pc(): Boolean = t.ident == "pc"
            @JavascriptInterface
            fun said(s: String) { synchronized(t.loads) { t.loads.lastOrNull()?.said = s.take(20) } }
            @JavascriptInterface
            fun dnt(host: String): Boolean = Shield.dntOn && !humanCheckHost(host) && !banking(t, host)
            @JavascriptInterface
            fun fp(host: String): Boolean = Shield.fpOn && !humanCheckHost(host) && !banking(t, host)
            @JavascriptInterface
            fun bank(host: String): Boolean = banking(t, host)
            @JavascriptInterface
            fun stop(page: String, host: String, path: String): Boolean = adsOn && !humanCheckHost(page) && !off(t, page) && AdBlock.pagePathBlocked(act, host, path)
            @JavascriptInterface
            fun proc(host: String): String = if (adsOn && !humanCheckHost(host) && !off(t, host)) AdBlock.proc(host) else "[]"
            @JavascriptInterface
            fun csp(url: String): String { val h = AdEngine.hostOf(url); return if (adsOn && !humanCheckHost(h) && !off(t, h)) AdBlock.csp(url) else "[]" }
            @JavascriptInterface
            fun repl(host: String): String = if (adsOn && !humanCheckHost(host) && !off(t, host)) AdBlock.replacers(host) else "[]"
            @JavascriptInterface
            fun fetched(url: String) { if (t.fetched.size > 600) t.fetched.clear(); t.fetched.add(url) }
            @JavascriptInterface
            fun wall(host: String): Boolean = adsOn && !humanCheckHost(host) && !off(t, host)
            // something has opened over what the page keeps on its bottom edge
            @JavascriptInterface
            fun loose() { act.runOnUiThread { pinLoose(t) } }
        }, "kdab")
        // the page can only say that a login field was tapped or a login form was sent. It never gets a password back.
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun focus(key: String, kind: String) { if (key == afKey) act.runOnUiThread { onFormFocus(t, kind) } }
            @JavascriptInterface
            fun submit(key: String, user: String, pass: String, old: String) { if (key == afKey) act.runOnUiThread { onFormSubmit(t, user.take(300), pass.take(300), old.take(300)) } }
            // whether login boxes get the key icon
            @JavascriptInterface
            fun can(key: String): Boolean { if (key != afKey || !afOn || t.priv) return false; val u = Uri.parse(t.url); return u.scheme == "https" && !afBlocked(u.host ?: return false) && Vault.exists(act) }
            // the list under a login box. The numbers only say where the box is on the screen
            @JavascriptInterface
            fun list(key: String, kind: String, x: Double, y: Double, w: Double, h: Double, vw: Double, asked: Boolean) { if (key == afKey) act.runOnUiThread { showList(t, kind, doubleArrayOf(x, y, w, h, vw), asked) } }
            @JavascriptInterface
            fun move(key: String, x: Double, y: Double, w: Double, h: Double, vw: Double) { if (key == afKey) act.runOnUiThread { if (t === current) placeList(t, doubleArrayOf(x, y, w, h, vw)) } }
            @JavascriptInterface
            fun close(key: String) { if (key == afKey) act.runOnUiThread { if (t === current && listShown) hideAf() } }
        }, "kdpw")
        // the check frames of Cloudflare and hCaptcha get no app bridge, so nothing in them looks different from Chrome
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, "try{delete window.kdab;delete window.kdpw;delete window.kdctx}catch(e){}", setOf("https://challenges.cloudflare.com", "https://*.hcaptcha.com")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, AF_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, AD_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, PageExtras.VIDEO_AD_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, PATH_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, NetJs.JS, setOf("*")) } catch (e: Exception) { }
        // uBlock Origin style scriptlets run before the page's own scripts
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, ScriptletJs.JS, setOf("*")) } catch (e: Exception) { }
        // walls that say "ads blocker detected" are taken off the page by what they say, whatever their class names are
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, WallJs.JS, setOf("*")) } catch (e: Exception) { }
        // a real Chrome has window.chrome, Google's sign-in page looks for it
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, CHROME_JS, setOf("https://accounts.google.com", "https://accounts.youtube.com", "https://myaccount.google.com")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, PRIVACY_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, DESK_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, PC_JS, setOf("*")) } catch (e: Exception) { }
        try { if (devMode && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, WIDTH_JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, ProcJs.JS, setOf("*")) } catch (e: Exception) { }
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(w, PageExtras.JS.replace("__MENUKEY__", menuKey), setOf("*")) } catch (e: Exception) { }
        var wanted = ""   // the token of the one file that was asked for
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun menu(key: String, href: String, src: String) { if (key == menuKey) act.runOnUiThread { if (t === current) pageMenu(w, href, src) } }
            @JavascriptInterface
            fun file(token: String, name: String, data: String) { act.runOnUiThread { if (token.isNotEmpty() && token == wanted) { wanted = ""; act.saveData(name, data, keep = !t.priv) } } }
        }, "kdctx")
        w.webViewClient = client(t)
        w.webChromeClient = chrome(t)
        w.setDownloadListener { u, ua, cd, mime, _ ->
            pageWorks(t, u)   // a link that hands over a file works too
            settleIcon(t)     // no page is coming, so there is no icon to wait for
            if (u.startsWith("blob:")) { wanted = java.util.UUID.randomUUID().toString(); w.evaluateJavascript(PageExtras.blobJs(u, wanted), null) }
            else {
                act.handleDownload(u, ua, cd, mime, jarFor(t), pageOf(t), keep = !t.priv)
                post { closeEmpty(t) }   // after a pop-up that was just let through has been shown
            }
        }
        w.setOnLongClickListener { view -> longPress(view as WebView) }
        (w as? PullWeb)?.let { p ->
            p.onScrolled = { y, _, _ -> if (t === current) { barsFollow(y); snapSoon(t, 350L) } }
            p.onDragStart = { x, y -> barsFresh(x, y) }
            p.canDrag = { up -> t === current && barsCan(up) && !barsQuick(p, up) }
            p.onDrag = { d -> if (t !== current || barsQuick(p, d > 0)) d else barsDrag(d) }
            p.onDragEnd = { speed, had -> if (t === current) barsRelease(speed, had) }
            p.onPull = { a -> if (t === current) showPull(a) }
            p.onPullEnd = { go -> if (go && t === current) { pullSpin.spin(); refresh(t) } else pullSpin.hide() }
        }
        content.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The cookie jar a tab's downloads use. Private tabs have their own. */
    private fun jarFor(t: Tab): CookieManager? =
        if (!t.priv) null else try { ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE).cookieManager } catch (e: Exception) { null }

    /** A tab a link opened only to hand over a file has nothing to show, so it goes again and the page with the link comes back. */
    private fun closeEmpty(t: Tab) {
        val from = openerOf(t) ?: return
        if (t !in tabs || t.closing || t.errGen != null) return
        val had = try { val l = t.web.copyBackForwardList(); (0 until l.size).any { i -> l.getItemAtIndex(i)?.url.orEmpty().let { it.isNotEmpty() && !it.startsWith("about:") } } } catch (e: Exception) { true }
        if (had) return
        if (t === current) select(from)
        closeTabNow(t, true)
    }

    /** The page a download was started from. A tab opened only for the download has none, so the one it came from counts. */
    private fun pageOf(t: Tab): String? = listOf(t.web.url, t.opener?.web?.url).firstOrNull { it != null && it.startsWith("http") }

    private fun readPageColour(t: Tab, then: () -> Unit = {}) {
        t.web.evaluateJavascript(PageExtras.BOTTOM_COLOUR_JS) { res ->
            val m = Regex("(\\d+)[ ,]+(\\d+)[ ,]+(\\d+)").find(res ?: "")
            if (m != null) {
                val c = Color.rgb(m.groupValues[1].toInt().coerceIn(0, 255), m.groupValues[2].toInt().coerceIn(0, 255), m.groupValues[3].toInt().coerceIn(0, 255))
                t.pageBg = c
                if (t === current) shell.setBackgroundColor(c)
                then()
            }
        }
    }

    /** Tells the library a saved address opened, so a Dead mark on it comes off. The address first asked for counts as well as where it led. */
    private fun pageWorks(t: Tab, url: String, heads: String? = null) {
        if (t.priv) return
        act.js("try{KD.pageOk([" + JSONObject.quote(t.firstUrl) + "," + JSONObject.quote(url) + "]" + (if (heads != null) ",$heads" else "") + ")}catch(e){}")
    }

    private fun loadIfNeeded(t: Tab) {
        if (t.loaded) return
        t.loaded = true
        if (t.url.isNotEmpty()) { awaitIcon(t, t.url); t.web.loadUrl(cleanUrl(t, t.url)) }
    }

    private fun privacyHeaders(): Map<String, String> = if (Shield.dntOn) mapOf("DNT" to "1", "Sec-GPC" to "1") else emptyMap()

    private fun applySafe(w: WebView) {
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) WebSettingsCompat.setSafeBrowsingEnabled(w.settings, Shield.safeOn) } catch (e: Exception) { }
    }

    /** Applies the Shield switches that need a change on tabs that are already open. */
    private fun applyShield() {
        (normalTabs + privateTabs).forEach { applySafe(it.web); try { CookieManager.getInstance().setAcceptThirdPartyCookies(it.web, !Shield.thirdOff) } catch (e: Exception) { } }
        try { val cm = ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE).cookieManager; privateTabs.forEach { cm.setAcceptThirdPartyCookies(it.web, !Shield.thirdOff) } } catch (e: Exception) { }
    }

    /** The address a page load should really use: tracking parameters taken out and plain http moved to https. */
    private fun cleanUrl(t: Tab, u: String): String {
        var x = u
        identityFor(t, u)
        t.httpOriginal = null; t.upgraded = null
        val h = AdEngine.hostOf(u)
        if (adsOn && h.isNotEmpty() && !humanCheckHost(h) && !siteOff(h, t.priv)) {
            // a link that only passes you on goes straight to where it was heading
            AdBlock.skip(x)?.let { x = it; Shield.count(Shield.ADS) }
            if (Shield.stripOn) AdBlock.removeParams(x, "", AdEngine.T_DOC)?.let { x = it; Shield.count(Shield.PARAMS) }
        }
        if (Shield.stripOn && !isBank(h, t.priv)) Shield.stripTracking(x)?.let { x = it; Shield.count(Shield.PARAMS) }
        if (Shield.httpsOn) Shield.upgrade(x, t.priv)?.let { t.httpOriginal = x; t.upgraded = it; x = it; Shield.count(Shield.HTTPS) }
        return x
    }

    /** A small picture of the page as it looks now, kept for the tab drag card (a hidden tab can't be drawn later). */
    private fun snap(t: Tab, done: () -> Unit = {}) {
        val w = t.web
        if (android.os.Build.VERSION.SDK_INT < 26 || !isOpen || t !== current || !t.painted || !w.isShown || w.width <= 0 || w.height <= 0) return
        if (cards != null || cardsAsked || flickPic != null || content.translationX != 0f) return   // something else is over the page
        // the picture is copied off the screen. Asking the page to draw itself again made it blink
        val at = IntArray(2); w.getLocationInWindow(at)
        val own = IntArray(2); shell.getLocationInWindow(own)
        val high = minOf(w.height, own[1] + shell.height - at[1])   // the end of the page is off the screen while the bars show
        if (high <= 0) return
        val bmp = Bitmap.createBitmap(dp(200), (high * (dp(200).toFloat() / w.width)).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            android.view.PixelCopy.request(act.window, android.graphics.Rect(at[0], at[1], at[0] + w.width, at[1] + high), bmp, { res ->
                if (res == android.view.PixelCopy.SUCCESS) { t.shot = bmp; keepShot(t, bmp); done() }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) { }
    }

    // Tab pictures are kept over a restart, as a tab that hasn't been on screen since can't be pictured. Never a private tab's
    private val shotDir = java.io.File(act.filesDir, "tabshots")
    private val shotWork = java.util.concurrent.Executors.newSingleThreadExecutor()
    private fun shotFile(url: String) = java.io.File(shotDir, java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")

    private fun keepShot(t: Tab, bmp: Bitmap) {
        if (t.priv || !t.url.startsWith("http")) return
        val file = shotFile(t.url)
        shotWork.execute {
            try {
                shotDir.mkdirs()
                val part = java.io.File(shotDir, file.name + ".part")
                part.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                part.renameTo(file)
            } catch (e: Exception) { }
        }
    }

    private fun savedShot(t: Tab): Bitmap? = if (t.priv) null else try {
        sequenceOf(t.url, t.kept).filter { it.isNotEmpty() }.map { shotFile(it) }.firstOrNull { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }
    } catch (e: Exception) { null }

    /** Deletes the pictures no open tab is using. */
    private fun tidyShots() {
        val used = normalTabs.flatMap { listOf(it.url, it.kept) }.filter { it.isNotEmpty() }.map { shotFile(it).name }.toHashSet()
        shotWork.execute { try { shotDir.listFiles()?.forEach { if (it.name !in used) it.delete() } } catch (e: Exception) { } }
    }

    private fun forgetShots() {
        (normalTabs + privateTabs).forEach { it.shot = null; it.kept = "" }
        shotWork.execute { try { shotDir.listFiles()?.forEach { it.delete() } } catch (e: Exception) { } }
    }

    /** Takes the tab's picture once things settle, so switching tabs doesn't have to wait for it. */
    private fun snapSoon(t: Tab, wait: Long) {
        t.snapJob?.let { t.web.removeCallbacks(it) }
        val job = Runnable { if (t === current) snap(t) }
        t.snapJob = job
        t.web.postDelayed(job, wait)
    }

    private var covering: Tab? = null
    private fun dropCover() {
        val c = covering ?: return
        covering = null
        c.web.translationZ = 0f
        if (c !== current) c.web.visibility = View.INVISIBLE
    }
    private fun holdCover(old: Tab, next: Tab) {
        covering = old
        old.web.translationZ = 1f
        val done = Runnable { if (covering === old && current === next) dropCover() }
        next.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) { next.web.postDelayed(done, 48) }
        })
        next.web.postDelayed(done, 400)   // never held for long, even if the page doesn't answer
    }

    private fun select(t: Tab) {
        if (t !== current) switchDone()
        (t.web as? PullWeb)?.hold = false
        pullSpin.hide()
        barsAway(false)
        if (t !== current) closeFind()
        hideAf()
        saveChip?.visibility = if (t.priv) View.GONE else View.VISIBLE   // never shown over a private tab
        current?.let { if (it !== t && it.shot == null) snap(it) }
        dropCover()
        // a page last seen at another width draws the old one for a moment, so the tab being left stays over it until it has caught up
        val prev = current?.takeIf { it !== t && tabs.contains(it) && it.web.visibility == View.VISIBLE && it.web.width > 0 }
        prev?.let { it.shownW = it.web.width }
        val cover = prev?.takeIf { t.painted && t.shownW != it.web.width }
        current = t
        barsFinger = false
        pinned?.let { removeView(it) }; pinned = null; shell.invalidate(); pinTurn++; pinAsked = 0L
        (t.web as? PullWeb)?.below = barsExtra() + barsOdd
        if (barsExtra() > 0) barsPut(barsAt(), true)
        pinDone()   // bars on their way back were waiting for a picture of the page that was left
        barsFitSoon(120L)
        chipShown = null
        tabs.forEach { it.web.visibility = if (it === t || it === cover) View.VISIBLE else View.INVISIBLE }   // invisible rather than gone, so a hidden page is already the right width when it is picked
        cover?.let { holdCover(it, t) }
        if (isOpen) loadIfNeeded(t)
        t.web.onResume()
        if (!keepKeys) t.web.requestFocus()
        shell.setBackgroundColor(t.pageBg)
        if (t.painted) t.web.postDelayed({ if (t === current) readPageColour(t) }, 300)   // it may have changed colour while it was out of sight
        refreshStar()
        // a page still loading goes on showing how far it is, and its button goes on being Stop
        val far = t.web.progress
        progress.progress = far
        progress.visibility = if (t.loaded && t.url.isNotEmpty() && far in 1..99) View.VISIBLE else View.INVISIBLE
        showAddress()
        updateNav()
        redrawChips()
        if (t.waiting.isNotEmpty()) post { askWaiting() }
    }

    /** The tab shrinks and fades away first, so closing it can be seen. Then the page behind it changes. */
    private fun closeTab(t: Tab) {
        if (t.closing) return
        val chip = t.chip
        if (chip == null || !chip.isShown) { closeTabNow(t); return }
        t.closing = true
        chip.animate().cancel()
        val lp = chip.layoutParams as? LinearLayout.LayoutParams ?: run { closeTabNow(t); return }
        val side = sideMode()
        val from = if (side) chip.height else chip.width
        val m1 = if (side) lp.topMargin else lp.leftMargin
        val m2 = if (side) lp.bottomMargin else lp.rightMargin
        // the title keeps its width while the tab narrows, so it is wiped away instead of being re-cut on every frame
        if (!side) t.label?.let { l -> l.layoutParams = l.layoutParams.also { it.width = l.width } }
        // the tab's own space closes up as it fades, so the tabs beside it glide into place with no jump
        val a = android.animation.ValueAnimator.ofFloat(1f, 0f)
        a.duration = 220
        a.interpolator = android.view.animation.DecelerateInterpolator(1.5f)
        a.addUpdateListener {
            val f = it.animatedValue as Float
            val size = (from * f).toInt().coerceAtLeast(1)
            if (side) { lp.height = size; lp.topMargin = (m1 * f).toInt(); lp.bottomMargin = (m2 * f).toInt() }
            else { lp.width = size; lp.leftMargin = (m1 * f).toInt(); lp.rightMargin = (m2 * f).toInt() }
            chip.layoutParams = lp
            chip.alpha = (f * 1.6f - 0.6f).coerceIn(0f, 1f)
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(x: android.animation.Animator) { closeTabNow(t) }
        })
        a.start()
    }

    // ---------- pop-up tabs ----------

    /** True when the address is one the pop-up filters block. A page's script opening a tab for another site is also blocked when that site is a known ad address. */
    private fun popupAllowed(t: Tab, url: String): Boolean {
        val from = t.popupFrom ?: return true
        val host = AdEngine.hostOf(url)
        if (host.isEmpty()) return true
        if (AdEngine.registrable(host) == AdEngine.registrable(from)) return true
        if (AdBlock.shouldBlock(url, from, AdEngine.T_POPUP)) return false
        // a tab a real link opened starts at that link's address. When a click opens some other site, a script on the page did it.
        if (t.popupLink && !t.popupShown) {
            val hh = t.popupHref?.takeIf { it.startsWith("http") }?.let { AdEngine.hostOf(it) } ?: ""
            if (hh.isEmpty() || AdEngine.registrable(hh) != AdEngine.registrable(host)) return false
        }
        if (!t.popupLink && AdBlock.shouldBlock(url, from, AdEngine.T_SCRIPT)) return false
        return true
    }

    /** Called for every main page address of a tab a page opened. Returns true when it was blocked and the tab is being closed. */
    private fun popupCheck(t: Tab, url: String): Boolean {
        if (t.popupFrom == null || !url.startsWith("http")) return false
        if (popupAllowed(t, url)) {
            if (!t.popupShown) { t.popupShown = true; t.popupOrigin?.lastGood = System.currentTimeMillis(); post { showPopup(t) } }
            return false
        }
        post { killPopup(t) }
        return true
    }

    private fun showPopup(t: Tab) {
        if (!tabs.contains(t)) return
        t.popupShown = true
        t.chip?.visibility = View.VISIBLE
        select(t)
    }

    private fun killPopup(t: Tab) {
        if (!tabs.contains(t)) return
        t.popupFrom = null
        val origin = t.popupOrigin
        val href = t.popupHref?.takeIf { it.startsWith("http") }
        val at = t.popupAt
        closeTabNow(t, true)
        // some sites use the first tap on a link for an ad and drop the link itself. If nothing opened or loaded because of the tap, the link is opened for you.
        if (origin != null && href != null && t.popupLink) postDelayed({
            if (tabs.contains(origin) && origin.lastGood < at && tabs.size < maxTabs) {
                origin.lastGood = System.currentTimeMillis()
                addTab(cleanUrl(origin, href), true).also { it.loaded = true; it.opener = origin }
            }
        }, 900)
        Shield.count(Shield.POPUPS)
        act.toast("Blocked a pop-up")
    }

    private fun popupTimeout(t: Tab) {
        if (t.popupFrom == null || t.popupShown || !tabs.contains(t)) return
        if (t.popupLink) showPopup(t) else killPopup(t)
    }

    private fun closeTabNow(t: Tab, quiet: Boolean = false) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        val wasCurrent = current === t
        tabs.removeAt(i)
        tabs.forEach { if (it.opener === t) it.opener = t.opener }
        if (t === bgWait) post(bgTimeout)
        content.removeView(t.web)
        t.web.stopLoading()
        if (t.priv && tabs.isEmpty()) try { t.web.clearCache(true) } catch (e: Exception) { }   // the last private tab, and leavePrivate has none left to do it with
        t.web.destroy()
        t.chip?.let { row.removeView(it) }
        if (tabs.isEmpty()) {
            current = null
            if (priv) { leavePrivate(true); return }
            saveTabs()
            tidyShots()
            notifyTabs()
            hide()
            return
        }
        if (wasCurrent) {
            val seen = shownTabs()   // not a pop-up that is still being checked
            select(((i until tabs.size) + (i - 1 downTo 0)).map { tabs[it] }.firstOrNull { it in seen } ?: tabs[minOf(i, tabs.size - 1)])
            // the page behind dips and comes back, so the change is seen
            content.animate().cancel()
            content.alpha = 0.6f
            content.animate().alpha(1f).setDuration(180).start()
        } else redrawChips()
        saveTabs()
        tidyShots()
        notifyTabs()
        if (!quiet) act.toast(if (tabs.size == 1) "Tab closed. 1 tab open" else "Tab closed. " + tabs.size + " tabs open")
    }

    private fun askCloseAll() {
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        if (!priv) calmTabs(true)
        AlertDialog.Builder(ctx).setTitle("Close all " + tabs.size + " tabs?")
            .setMessage(if (priv) "Your private tabs are closed and what they left is cleared." else "They can’t be brought back.")
            .setPositiveButton("Close all") { _, _ -> closeAll() }
            .setOnDismissListener { calmTabs(false) }
            .setNegativeButton("Cancel", null).create().also { it.show(); themeDialog(it) }
    }

    private val leaving = ArrayList<WebView>()   // pages of closed tabs that are still to be shut down
    /** Shutting a page down takes a moment, and forty at once would hold the screen up. They go one by one, a frame or two apart. */
    private fun shutNext() {
        if (leaving.isEmpty()) return
        val w = leaving.removeAt(0)
        content.removeView(w); w.stopLoading(); w.destroy()
        if (leaving.isNotEmpty()) postDelayed({ shutNext() }, 25L)
    }

    private fun closeAll(atOnce: Boolean = false) {
        if (priv) { leavePrivate(true); return }
        val busy = leaving.isNotEmpty()
        calm = false; stopped.clear(); bgQueue.clear(); bgWait = null
        tabs.toList().forEach { it.closing = true; it.web.visibility = View.GONE; leaving.add(it.web) }
        if (atOnce) { leaving.toList().forEach { content.removeView(it); it.stopLoading(); it.destroy() }; leaving.clear() }
        else if (!busy) postDelayed({ shutNext() }, 25L)
        tabs.clear()
        current = null
        row.removeAllViews()
        saveTabs()
        tidyShots()
        notifyTabs()
        hide()
    }

    /** Closes every tab, normal and private, for "Delete everything". */
    fun wipeTabs() {
        leavePrivate()
        closeAll(true)   // nothing may still be running when the data is deleted
    }

    // ---------- private mode ----------

    /** The library's tab count only ever counts the normal tabs. */
    private fun notifyTabs() { act.tabsChanged(normalTabs.size) }

    private fun privateSupported(): Boolean = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Exception) { false }

    /** Deletes the private profile's cookies, logins and cache. It can only go once no private page is alive, so it tries again a little later. */
    private fun wipePrivateProfile(attempt: Int) {
        if (!privateSupported() || privateTabs.isNotEmpty()) return
        try {
            ProfileStore.getInstance().deleteProfile(PRIVATE_PROFILE)
        } catch (e: Exception) {
            if (attempt < 3) postDelayed({ wipePrivateProfile(attempt + 1) }, 800L)
        }
    }

    private fun togglePrivate() {
        maskBtn.isPressed = false   // still held down at this point, and a background set now would flash
        if (priv) { leavePrivate(false); act.toast("Private tabs closed and cleared"); return }
        if (!privateSupported()) { act.toast("Private mode needs a newer Android System WebView"); return }
        act.requireUnlock({ enterPrivate() })
    }

    /** Opens a fresh private tab, after the lock, even when there are private tabs already. */
    private fun newPrivateTab() {
        if (!privateSupported()) { act.toast("Private mode needs a newer Android System WebView"); return }
        act.requireUnlock({ enterPrivate(); newTab() })
    }

    private fun enterPrivate(blank: Boolean = true) {
        if (priv) return
        if (privateTabs.isEmpty()) wipePrivateProfile(0)
        switchMode(true)
        if (blank && tabs.isEmpty()) newTab()
        // the lock was just passed, so the private folder's pins can go to the new tab page, if the setting is on
        act.js("try{__privStart()}catch(e){}")
    }

    /** Closes every private tab and wipes what they left. */
    fun leavePrivate(hideIfNoTabs: Boolean = false) {
        if (!priv && privateTabs.isEmpty()) return
        address.clearFocus()
        hideKeyboard()
        if (priv) switchMode(false)
        try { ProfileStore.getInstance().getProfile(PRIVATE_PROFILE)?.let { it.cookieManager.removeAllCookies(null); it.webStorage.deleteAllData() } } catch (e: Exception) { }
        // Android only deletes a private profile that hasn't been used since the app started, so its stored pages and pictures are cleared here. It has a cache of its own
        try { if (privateSupported()) privateTabs.firstOrNull()?.web?.clearCache(true) } catch (e: Exception) { }
        privateTabs.toList().forEach { content.removeView(it.web); it.web.stopLoading(); it.web.destroy() }
        startViews[1]?.let { content.removeView(it); it.destroy() }; startViews[1] = null
        privateTabs.clear(); privAdsOff = emptySet(); privBankOn = emptySet(); privBankOff = emptySet(); privStartData = ""
        otherCurrent = null
        privSslOk.clear(); privPermOk.clear(); Shield.forgetPrivateHttp()
        postDelayed({ wipePrivateProfile(0) }, 400L)
        if (hideIfNoTabs && normalTabs.isEmpty()) { saveTabs(); notifyTabs(); hide() }
        else if (normalTabs.isEmpty() && isOpen) newTab()
    }

    /** Called when the lock comes due: private tabs don't survive it. */
    fun lockPrivate() { leavePrivate(true) }

    /** Swaps between the normal and the private tabs without closing either set. */
    private fun switchMode(on: Boolean) {
        if (on == priv) return
        address.clearFocus()
        hideKeyboard()
        val old = tabs
        dropCover()
        current?.let { if (it.web.width > 0) it.shownW = it.web.width }
        old.forEach { it.web.visibility = View.INVISIBLE }
        val keep = current
        current = otherCurrent
        otherCurrent = keep
        priv = on
        tabs = if (on) privateTabs else normalTabs
        row.removeAllViews()
        flickDone()
        tabs.forEach { t -> t.chip?.let { row.addView(it, chipParams(sideMode())); sizeChip(t, sideMode()) } }
        if (current == null || !tabs.contains(current)) current = tabs.lastOrNull()
        act.setSecure(on)
        applyColors()
        current?.let { select(it) }
    }

    private fun makeChip(t: Tab) {
        val chip = LinearLayout(act)
        chip.orientation = LinearLayout.HORIZONTAL
        chip.gravity = Gravity.CENTER_VERTICAL
        chip.setPadding(dp(8), 0, dp(4), 0)
        val label = TextView(act)
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        label.textSize = 13.5f
        label.maxWidth = dp(180)
        chip.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val x = ImageButton(act)
        x.setImageResource(R.drawable.ic_close)
        x.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        x.setPadding(dp(9), dp(9), dp(9), dp(9))
        x.contentDescription = "Close tab"
        fx(x, 15)
        x.setOnClickListener { closeTab(t) }
        forgivingTap(x)
        x.background = null
        chip.addView(x, LinearLayout.LayoutParams(dp(30), dp(30)))
        chip.setOnClickListener { pickTab(t) }
        attachTabDrag(chip, t)
        t.chip = chip
        t.label = label
        row.addView(chip, chipParams(sideMode()))
        sizeChip(t, sideMode())
        redrawChips()
    }

    /** Hold a tab for a moment and drag it along the strip (top layout) or down the rail (side layout) to reorder. The others slide out of the way, and the row scrolls by itself when the tab is held near an end. */
    private fun attachTabDrag(chip: View, t: Tab) {
        val slop = android.view.ViewConfiguration.get(act).scaledTouchSlop
        var downRaw = 0f; var downRawOther = 0f; var curRaw = 0f
        var dragging = false
        var scrollAtLift = 0
        var startAtLift = 0   // its own place in the row then, which moves when a tab before it gets wider or closes
        var from = 0; var to = 0
        var still = false; var stood = 0f   // an open tab held where it had stopped at an end keeps its place in the order until the finger moves
        // pulling a tab out of the strip towards the page turns it into a preview card, dropped on the page it opens that site here
        var card: View? = null
        var cardHeight = dp(190)
        fun cardW() = dp(170)
        fun cardH() = cardHeight
        fun showCard() {
            val decor = act.window.decorView as ViewGroup
            val box = LinearLayout(act); box.orientation = LinearLayout.VERTICAL
            box.background = roundBg(sheetC, 16, accent)
            box.elevation = dp(14).toFloat()
            box.setPadding(dp(6), dp(6), dp(6), dp(8))
            // the picture has the same shape as the page area, so it looks like the page shrunk down
            val ref = current?.web?.takeIf { it.width > 0 && it.height > 0 }
            val ratio = if (ref != null) ref.height.toFloat() / ref.width else if (width > 0 && height > 0) height.toFloat() / width else 1.4f
            val imgW = cardW() - dp(12)
            val imgH = (imgW * ratio).toInt().coerceIn(dp(60), dp(320))
            cardHeight = imgH + dp(6) + dp(8) + dp(30)
            val img = ImageView(act); img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.background = roundBg(bgC, 12)
            img.clipToOutline = true
            try {
                val bmp = t.shot ?: savedShot(t)
                if (bmp != null) img.setImageBitmap(bmp)
                else img.foreground = spinRing(dp(28), false)   // no picture yet, the same ring a tab not opened shows
                // the page in front is copied afresh, before the card is on the screen to be caught in it
                if (t === current) snap(t) { t.shot?.let { img.setImageBitmap(it); img.foreground = null } }
            } catch (e: Throwable) { }
            box.addView(img, LinearLayout.LayoutParams(imgW, imgH))
            val ttl = t.title.ifEmpty { hostOf(t.url).ifEmpty { "New tab" } }
            val tv = txt(act, ttl, 12.5f, inkC, true); tv.maxLines = 1; tv.ellipsize = TextUtils.TruncateAt.END
            tv.setPadding(dp(4), dp(6), dp(4), 0)
            box.addView(tv)
            box.scaleX = 0.6f; box.scaleY = 0.6f; box.alpha = 0f
            box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
            decor.addView(box, FrameLayout.LayoutParams(cardW(), cardH()))
            card = box
        }
        fun moveCard(rx: Float, ry: Float) {
            val c = card ?: return
            val loc = IntArray(2); (act.window.decorView).getLocationOnScreen(loc)
            c.x = rx - loc[0] - cardW() / 2f
            c.y = ry - loc[1] - cardH() / 2f
        }
        fun dropCard() { val c = card ?: return; card = null; c.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(120).withEndAction { (c.parent as? ViewGroup)?.removeView(c) }.start() }
        val wanted = HashMap<View, Float>()   // where each neighbour was last sent, so a slide is only started when its target really changes
        fun axisProp() = if (sideMode()) View.TRANSLATION_Y else View.TRANSLATION_X
        fun start(x: View) = if (sideMode()) x.top else x.left
        fun size(x: View) = if (sideMode()) x.height else x.width
        fun scrollNow() = if (sideMode()) rail.scrollY else strip.scrollX
        fun chips(): List<View?> = tabs.map { x -> x.chip?.takeIf { it.visibility == View.VISIBLE } }   // a pop-up still being checked has no place in the row
        // how far the dragged tab is from its place: the finger's travel plus what the row scrolled under it and how far that place has moved
        fun travel() = (curRaw - downRaw) + (scrollNow() - scrollAtLift) + (startAtLift - start(chip))
        // the space between neighbouring tabs
        fun gap(): Int {
            val c = chips().filterNotNull()
            val x = c.getOrNull(0); val y = c.getOrNull(1)
            return if (x != null && y != null) start(y) - (start(x) + size(x)) else 0
        }
        // the others move out of the way, nothing is added to or taken out of the row while the finger is down, so the touch is never lost
        fun update(animate: Boolean) {
            from = tabs.indexOf(t).also { if (it < 0) return }   // a tab before it may have closed
            val c = chips()
            val g = gap()
            // like Chrome: a neighbour slides across once the dragged tab's front edge reaches the middle of it
            // the dragged tab can't leave the row: it stops at the first and last places
            val all = chips()
            val firstV = all.firstOrNull { it != null }; val lastV = all.lastOrNull { it != null }
            val tr = if (firstV != null && lastV != null) travel().coerceIn((start(firstV) - start(chip)).toFloat(), (start(lastV) + size(lastV) - start(chip) - size(chip)).toFloat()) else travel()
            val lead = start(chip) + tr
            val trail = lead + size(chip)
            var target = from
            var j = from + 1
            while (j < c.size) { val v = c[j]; if (v == null) j++ else if (trail > start(v) + size(v) / 2f) { target = j; j++ } else break }
            if (target == from) {
                j = from - 1
                while (j >= 0) { val v = c[j]; if (v == null) j-- else if (lead < start(v) + size(v) / 2f) { target = j; j-- } else break }
            }
            to = target
            axisProp().set(chip, tr)
            val shift = (size(chip) + g).toFloat()
            c.forEachIndexed { j, v ->
                if (v == null || j == from) return@forEachIndexed
                val want = if (j > from && j <= to) -shift else if (j < from && j >= to) shift else 0f
                if ((wanted[v] ?: 0f) != want) {
                    wanted[v] = want
                    if (animate) v.animate().setDuration(120).let { an -> if (sideMode()) an.translationY(want) else an.translationX(want) }.start()
                    else axisProp().set(v, want)
                }
            }
        }
        // scrolls the strip or rail while the finger sits near its start or end, faster the closer to the edge
        val scroller = object : Runnable {
            private var seen = 0
            override fun run() {
                if (!dragging) return
                if (still || card != null) { chip.postOnAnimation(this); return }
                val sd = sideMode()
                val vp: View = if (sd) rail else strip
                val loc = IntArray(2); vp.getLocationOnScreen(loc)
                val vpStart = (if (sd) loc[1] else loc[0]).toFloat()
                val hidden = dp(UNDER_END)   // both ends of the tabs are under the round buttons, on top and down the side
                val vpSize = ((if (sd) vp.height else vp.width) - 2 * hidden).toFloat()
                val rel = curRaw - vpStart - hidden
                val zone = dp(64).toFloat()
                var dx = 0
                if (rel < zone) dx = -(dp(14) * ((zone - rel) / zone).coerceIn(0.1f, 1f)).toInt()
                else if (rel > vpSize - zone) dx = (dp(14) * ((rel - (vpSize - zone)) / zone).coerceIn(0.1f, 1f)).toInt()
                if (dx != 0) { if (sd) rail.scrollBy(0, dx) else strip.scrollBy(dx, 0) }
                // also when a name arriving moved the tabs, or the one in the hand would slip from under the finger
                val now = scrollNow() * 31 + start(chip)
                if (now != seen) { seen = now; update(true) }
                chip.postOnAnimation(this)
            }
        }
        val lift = Runnable {
            from = tabs.indexOf(t)
            if (from < 0) return@Runnable
            to = from
            wanted.clear()
            dragging = true
            scrollAtLift = scrollNow(); startAtLift = start(chip)
            chip.isPressed = false
            var p: android.view.ViewParent? = chip.parent
            while (p != null) { p.requestDisallowInterceptTouchEvent(true); p = p.parent }
            row.clipChildren = false; row.clipToPadding = false
            chip.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            still = false; stood = 0f
            val stop = parked
            if (stop != null) {
                val by = parkedBy
                unpark()
                // picked up from where it stands, or else back to its own place, as the tabs move about by their places now
                if (stop === chip) { still = true; stood = by; downRaw -= by } else stop.animate().translationX(0f).setDuration(120).start()
            }
            chip.translationZ = dp(10).toFloat()
            if (!sideMode()) { lifted = chip; redrawChips() }
            chip.animate().scaleX(1.07f).scaleY(1.07f).setDuration(110).start()
            chip.postOnAnimation(scroller)
        }
        chip.setOnTouchListener { v, e ->
            val sd = sideMode()
            val raw = if (sd) e.rawY else e.rawX
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRaw = raw; curRaw = raw; downRawOther = if (sd) e.rawX else e.rawY
                    dragging = false
                    v.postDelayed(lift, 380)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) {
                        if (Math.abs(raw - downRaw) > slop || Math.abs((if (sd) e.rawX else e.rawY) - downRawOther) > slop) v.removeCallbacks(lift)
                        false
                    } else {
                        curRaw = raw
                        if (still) {
                            if (Math.abs(raw - downRaw - stood) <= slop && Math.abs((if (sd) e.rawX else e.rawY) - downRawOther) <= slop) return@setOnTouchListener true
                            still = false
                        }
                        val away = (if (sd) e.rawX else e.rawY) - downRawOther
                        val thr = dp(if (sd) 90 else 64).toFloat()
                        if (card == null && away > thr) {
                            // out of the strip: the others settle back, the tab becomes a card
                            to = from
                            wanted.clear()
                            tabs.forEachIndexed { j, x -> if (j != from) x.chip?.animate()?.setDuration(120)?.let { an -> if (sd) an.translationY(0f) else an.translationX(0f) }?.start() }
                            chip.animate().alpha(0f).setDuration(100).start()
                            showCard()
                        } else if (card != null && away < thr * 0.55f) {
                            dropCard()
                            chip.animate().alpha(1f).setDuration(100).start()
                        }
                        if (card != null) moveCard(e.rawX, e.rawY) else update(true)
                        true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(lift)
                    if (dragging && card != null) {
                        // dropped on the page: that tab becomes the one shown, the tab you were on is left alone, and the card flings back into the tab's place
                        dragging = false
                        v.removeCallbacks(scroller)
                        val drop = e.actionMasked == MotionEvent.ACTION_UP
                        tabs.forEach { x -> if (x.chip !== chip) x.chip?.let { cv -> cv.animate().cancel(); cv.translationX = 0f; cv.translationY = 0f } }
                        chip.animate().cancel(); chip.translationX = 0f; chip.translationY = 0f; chip.scaleX = 1f; chip.scaleY = 1f; chip.translationZ = 0f
                        if (lifted != null) { lifted = null; redrawChips(); parkTab() }
                        val c = card
                        card = null
                        if (c != null) {
                            val dl = IntArray(2); (act.window.decorView).getLocationOnScreen(dl)
                            val cl = IntArray(2); chip.getLocationOnScreen(cl)
                            val tx = cl[0] - dl[0] + chip.width / 2f - cardW() / 2f
                            val ty = cl[1] - dl[1] + chip.height / 2f - cardH() / 2f
                            c.animate().x(tx).y(ty).scaleX(chip.width.toFloat() / cardW()).scaleY(chip.height.toFloat() / cardH())
                                .setDuration(230).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                                .alpha(0.35f).withEndAction { chip.alpha = 1f; (c.parent as? ViewGroup)?.removeView(c) }.start()
                        } else chip.alpha = 1f
                        if (drop && t !== current) { select(t); loadIfNeeded(t) }
                        true
                    } else if (dragging) {
                        dragging = false
                        v.removeCallbacks(scroller)
                        // the tab settles into its new slot, then the order is changed for real and the row is drawn again
                        val c = chips()
                        val g = gap()
                        var land = if (still) stood else 0f
                        if (to > from) for (j in from + 1..to) c.getOrNull(j)?.let { land += size(it) + g }
                        else if (to < from) for (j in to until from) c.getOrNull(j)?.let { land -= size(it) + g }
                        val moveTo = to; val moveFrom = from
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).let { an -> if (sd) an.translationY(land) else an.translationX(land) }.withEndAction {
                            c.forEach { x -> x?.animate()?.cancel(); x?.translationX = 0f; x?.translationY = 0f; x?.scaleX = 1f; x?.scaleY = 1f; x?.translationZ = 0f }
                            val was = lifted; lifted = null
                            val now = tabs.indexOf(t)   // another tab may have closed since
                            if (moveTo != moveFrom && now >= 0) {
                                tabs.removeAt(now)
                                tabs.add((moveTo + now - moveFrom).coerceIn(0, tabs.size), t)
                                saveTabs()
                                holdChip = null   // the order changed on purpose
                                tabs.forEach { x -> x.chip?.let { cv -> row.removeView(cv); row.addView(cv, chipParams(sideMode())) } }
                                redrawChips()
                            } else if (was != null) redrawChips()
                        }.start()
                        true
                    } else false
                }
                else -> false
            }
        }
    }

    private var chipShown: View? = null   // the tab the bar was last scrolled to
    private var holdChip: View? = null   // the first tab in view on the top strip, and where it was
    private var holdLeft = 0
    private var linesAt = 0   // where the lines between the tabs were last drawn

    /**
     * A tab off to the left gets wider when its page title arrives, which pushed every tab on screen along and then
     * scrolled them back. The strip is moved by the same amount before it is drawn, so the tabs in view stay still.
     */
    private fun holdTabs() {
        if (sideMode()) { holdChip = null; return }
        // the strip draws the lines between the tabs, so it is drawn again when a tab beside one gets wider or closes
        var at = 0
        tabs.forEach { t -> if (t.parted) t.chip?.let { at = at * 31 + it.right * 256 + (it.alpha * 255).toInt() } }
        if (at != linesAt) { linesAt = at; strip.invalidate() }
        val h = holdChip
        // a closing tab is meant to be seen sliding shut, so nothing is held while one is
        if (h != null && h.parent === row && h.left != holdLeft && tabs.none { it.closing }) {
            strip.scrollBy(h.left - holdLeft, 0)
        }
        val first = tabs.firstOrNull { t -> t.chip?.let { it.parent === row && it.left >= strip.scrollX + dp(UNDER_END) } == true }?.chip
        holdChip = first
        holdLeft = first?.left ?: 0
    }

    private var parked: View? = null   // the open tab on top, while it is held beside a button
    private var parkedBy = 0f   // how far it is from its own place, to the right at the start of the row and to the left at the end

    /** The open tab on top never goes under the buttons. It stops beside them, in front of the others, until its own place is in sight again. */
    private fun parkTab() {
        if (lifted != null) return   // dragging moves the tabs itself
        val c = if (onTop) current?.chip?.takeIf { it.parent === row && it.width > 0 && it.visibility == View.VISIBLE } else null
        val first = strip.scrollX + dp(PARK_AT)
        val last = maxOf(first, strip.scrollX + strip.width - dp(PARK_AT) - (c?.width ?: 0))
        val off = if (c == null || strip.width <= 0) 0 else c.left.coerceIn(first, last) - c.left
        val by = if (off in -1..1) 0f else off.toFloat()   // a pixel is only rounding
        parked?.let { if (it !== c || by == 0f) { it.translationX = 0f; unpark() } }
        if (c == null || by == 0f) return
        parked = c; parkedBy = by
        if (c.translationX != by) c.translationX = by
        if (c.translationZ != 1f) c.translationZ = 1f   // over the others, and first to get the touch
        (c.background as? TopTab)?.cover(if (by > 0) -1 else 1)
    }

    /** The open tab is an ordinary one again. Where it stands is left alone. */
    private fun unpark() {
        val c = parked ?: return
        parked = null; parkedBy = 0f
        c.translationZ = 0f
        (c.background as? TopTab)?.cover(0)
        strip.invalidate()
    }

    private var lifted: View? = null   // the top tab being dragged, which is a box of its own until it is let go

    /**
     * What is behind a tab on top. The open tab has round shoulders and feet that curve out into the address row below it, the others have
     * nothing. A tab being dragged is a plain rounded box with an [edge], as the others slide past under it.
     */
    private inner class TopTab(private val fill: Int, private val edge: Int) : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shape = android.graphics.Path()
        private var side = 0
        /** While the open tab has stopped at an end ([at] is -1 at the start, 1 at the end), what slid under it must not show past its shoulder and foot on that side. */
        fun cover(at: Int) { if (side != at) { side = at; invalidateSelf() } }
        override fun onBoundsChange(b: android.graphics.Rect) {
            shape.reset()
            val f = dp(TAB_FOOT).toFloat()
            val l = b.left + f; val r = b.right - f; val top = b.top.toFloat(); val end = b.bottom.toFloat()
            if (fill == 0 || r <= l) return   // a closing tab gets narrower than its feet
            val c = minOf(dp(13).toFloat(), (r - l) / 2)
            if (edge != 0) { shape.addRoundRect(l, top, r, end - dp(6), c, c, android.graphics.Path.Direction.CW); return }
            shape.moveTo(l - f, end)
            shape.arcTo(l - 2 * f, end - 2 * f, l, end, 90f, -90f, false)
            shape.arcTo(l, top, l + 2 * c, top + 2 * c, 180f, 90f, false)
            shape.arcTo(r - 2 * c, top, r, top + 2 * c, 270f, 90f, false)
            shape.arcTo(r, end - 2 * f, r + 2 * f, end, 180f, -90f, false)
            shape.close()
        }
        override fun draw(c: Canvas) {
            if (fill == 0) return
            paint.style = Paint.Style.FILL
            if (side != 0) {
                paint.color = tabRowC
                val w = minOf(dp(TAB_FOOT + 13), bounds.width() / 2)
                if (side < 0) c.drawRect(bounds.left.toFloat(), bounds.top.toFloat(), (bounds.left + w).toFloat(), bounds.bottom.toFloat(), paint)
                else c.drawRect((bounds.right - w).toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), paint)
            }
            paint.color = fill
            c.drawPath(shape, paint)
            if (edge != 0) { paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(3) / 2f; paint.color = edge; c.drawPath(shape, paint) }
        }
        override fun setAlpha(a: Int) { }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun redrawChips() {
        val side = sideMode()
        countTabs()
        tabs.forEachIndexed { n, t ->
            val on = t === current
            // a fine line stands between two tabs when neither is the open one
            val parted = !side && lifted == null && !on && n < tabs.size - 1 && tabs[n + 1] !== current
            if (t.parted != parted) { t.parted = parted; strip.invalidate() }
            val up = t.chip === lifted
            val look = "$on $side $chipOnC $chipC $accent $lineC $addrRowC $edgeC $up"
            if (t.chipLook != look || t.chip?.background == null) {
                t.chipLook = look
                if (side) {
                    val d = GradientDrawable()
                    d.cornerRadius = dp(16).toFloat()
                    // side tabs in dark get a lighter box, so each one stands out from the rail
                    val lift = !light && !priv
                    d.setColor(if (on) chipOnC else if (lift) (if (skin != null) chipOnC else 0xFF2B303C.toInt()) else chipC)
                    if (on) d.setStroke(dp(2), accent) else if (lift) d.setStroke(dp(3) / 2, splitC) else d.setStroke(dp(1), ctlC)
                    t.chip?.background = d
                } else t.chip?.background = TopTab(if (on || up) addrRowC else 0, if (up) edgeC else 0)
            }
            val title = t.title.ifEmpty { if (t.url.isEmpty()) "New tab" else hostOf(t.url) }
            if (side) {
                t.label?.setTextColor(tabColor(t))   // tabMark gives it a picture, or the letter
            } else {
                if (t.label?.text?.toString() != title) t.label?.text = title
                t.label?.setTextColor(if (on) inkC else mutedC)
            }
            tabMark(t, side)
            t.chip?.contentDescription = title
            (t.chip?.getChildAt(1) as? ImageButton)?.setColorFilter(if (on) inkC else mutedC)
        }
        // the bar only scrolls when a different tab is picked. A title arriving moves tabs about, and following that
        // dragged you back while you were looking at other tabs
        (if (side) rail else strip).post { if (!chipWaits) bringChip(true) }
        cardsFresh()
    }

    private var chipWaits = false   // the tabs have moved and are not laid out in their new place yet
    private fun bringChip(slide: Boolean) {
        val side = sideMode()
        val c = current?.chip ?: return
        val holder: View = if (side) rail else strip
        // not laid out yet means there is nowhere to scroll to, so it is left for the next redraw
        if (c === chipShown || !holder.isShown || c.width <= 0) return
        chipShown = c
        if (side) rail.rest(inView(c.top, c.bottom, rail.scrollY, rail.height, dp(34), 0)).let { if (slide) rail.smoothScrollTo(0, it) else rail.scrollTo(0, it) }
        else inView(c.left, c.right, strip.scrollX, strip.width - strip.paddingLeft - strip.paddingRight, dp(3 + UNDER_END), 0).let { if (slide) strip.smoothScrollTo(it, 0) else strip.scrollTo(it, 0) }
    }

    /**
     * Where the tab bar should sit for the picked tab. A tab already fully on screen stays where it is, a cut off one is moved in just far enough.
     * [covered] is what the round buttons hide at each end, [gap] is the room left beside the tab for the faded edge.
     */
    private fun inView(start: Int, end: Int, at: Int, room: Int, covered: Int, gap: Int): Int {
        val first = maxOf(0, start - covered - gap)
        return when {
            start < at + covered -> first
            end > at + room - covered -> minOf(end + covered + gap - room, first)
            else -> at
        }
    }

    /** Each site's own icon, remembered so a tab has it from the start of a load and not only once the page hands it over. */
    private val siteIcons = HashMap<String, Bitmap?>()
    /** With the app's own files. They used to be in its cache, which the device may empty whenever it likes, and then every tab had to wait for its page again. */
    private val iconDir: java.io.File by lazy {
        val dir = java.io.File(act.filesDir, "siteicons")
        try {
            val old = java.io.File(act.cacheDir, "siteicons")
            if (old.isDirectory && !dir.exists() && !old.renameTo(dir)) { old.copyRecursively(dir, true); old.deleteRecursively() }
        } catch (e: Exception) { }
        // nothing else tidies this folder, so the ones not renewed for longest go once there are a lot
        Thread {
            try { dir.listFiles()?.takeIf { it.size > 900 }?.sortedBy { it.lastModified() }?.let { all -> all.take(all.size - 600).forEach { it.delete() } } } catch (e: Exception) { }
        }.start()
        dir
    }
    private fun siteIconFile(host: String) = java.io.File(iconDir, Uri.encode(host) + ".png")
    private fun iconOf(t: Tab?, host: String): Bitmap? = ownIcon(t, host)?.let { b ->
        // on the dark colours a site's white icon stands in for its dark one, so its tabs all match
        if ((light && !priv) || toneOf(b) != DARK_ICON) b else paleOf(host) ?: b
    }
    private fun ownIcon(t: Tab?, host: String): Bitmap? {
        t?.icon?.takeIf { t.iconHost == host }?.let { return it }
        if (host.isEmpty()) return null
        // a miss is remembered too, so the disk is only asked once
        if (!siteIcons.containsKey(host)) siteIcons[host] = try { android.graphics.BitmapFactory.decodeFile(siteIconFile(host).path) } catch (e: Exception) { null }
        return siteIcons[host]
    }
    // sites that were asked and have no icon. They are remembered like the icons are, so their tabs show the letter at once instead of a ring
    private val bareSites = HashMap<String, Boolean>()
    private fun bareFile(host: String) = java.io.File(iconDir, Uri.encode(host) + ".none")
    private fun isBare(host: String): Boolean = host.isNotEmpty() && bareSites.getOrPut(host) { try { bareFile(host).exists() } catch (e: Exception) { false } }
    private fun setBare(host: String, on: Boolean) {
        if (host.isEmpty() || isBare(host) == on) return
        bareSites[host] = on
        try { val f = bareFile(host); if (on) { f.parentFile?.mkdirs(); f.createNewFile() } else f.delete() } catch (e: Exception) { }
    }
    /** Nothing seen in a private tab is kept. */
    private fun keepIcon(host: String, icon: Bitmap, priv: Boolean) {
        if (!priv) setBare(host, false)
        if (priv || host.isEmpty() || siteIcons[host]?.sameAs(icon) == true) return
        siteIcons[host] = icon
        try {
            val f = siteIconFile(host)
            f.parentFile?.mkdirs()
            f.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) { }
    }
    /**
     * A site can name several icons, and the engine hands them all over one after the other, again each time the page wakes up. Shown as
     * they came, the tab flickered through them. So they are gathered for a moment: the one already shown stays if it is among them.
     */
    private fun pileIcon(t: Tab, view: WebView, icon: Bitmap) {
        val host = hostOf(view.url ?: t.url)
        t.iconPile?.let { if (t.pileHost == host) { it.add(icon); return } }
        val pile = arrayListOf(icon)
        t.iconPile = pile; t.pileHost = host
        postDelayed({
            if (t.iconPile !== pile) return@postDelayed
            t.iconPile = null
            if (t.closing || t.web !== view || (t !in normalTabs && t !in privateTabs) || hostOf(view.url ?: t.url) != host) return@postDelayed
            var news = false
            pile.forEach { if (keepPale(host, it, t.priv)) news = true }
            // a white one is no use on light colours, and on dark ones it stands in by itself
            val fit = pile.filter { toneOf(it) != PALE_ICON }.ifEmpty { pile }
            val had = ownIcon(t, host)
            val pick = had?.takeIf { h -> fit.any { alike(it, h) } } ?: fit.asReversed().maxByOrNull { it.width * it.height } ?: icon
            t.icon = pick; t.iconHost = host
            keepIcon(host, pick, t.priv)
            if (t === current) updateNav()
            if (news) redrawChips() else tabMark(t, sideMode())
        }, 300L)
    }
    /** The same picture, give or take what saving it does to its see-through edges. */
    private fun alike(a: Bitmap, b: Bitmap): Boolean {
        if (a === b || a.sameAs(b)) return true
        if (a.width != b.width || a.height != b.height) return false
        val n = a.width * a.height
        val p = IntArray(n); val q = IntArray(n)
        a.getPixels(p, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(q, 0, b.width, 0, 0, b.width, b.height)
        for (i in 0 until n) {
            val x = p[i]; val y = q[i]
            val ax = x ushr 24; val ay = y ushr 24
            if (kotlin.math.abs(ax - ay) > 8) return false
            for (s in 0..16 step 8) if (kotlin.math.abs((x shr s and 255) * ax - (y shr s and 255) * ay) > 8 * 255) return false
        }
        return true
    }
    /** The white version of a site's icon, kept beside the other once the site has handed one over. */
    private val paleIcons = HashMap<String, Bitmap?>()
    private fun paleIconFile(host: String) = java.io.File(iconDir, Uri.encode(host) + ".pale.png")
    private fun paleOf(host: String): Bitmap? {
        if (host.isEmpty()) return null
        if (!paleIcons.containsKey(host)) paleIcons[host] = try { android.graphics.BitmapFactory.decodeFile(paleIconFile(host).path) } catch (e: Exception) { null }
        return paleIcons[host]
    }
    /** True when this is news, so the other tabs can be drawn again. */
    private fun keepPale(host: String, icon: Bitmap, priv: Boolean): Boolean {
        if (priv || host.isEmpty() || toneOf(icon) != PALE_ICON || paleOf(host)?.sameAs(icon) == true) return false
        paleIcons[host] = icon
        try {
            val f = paleIconFile(host)
            f.parentFile?.mkdirs()
            f.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) { }
        return true
    }
    private fun forgetIcons() {
        siteIcons.clear()
        paleIcons.clear()
        bareSites.clear()
        startDark.clear(); prefs.edit().remove("dkyes").remove("dkno").apply()
        try { iconDir.deleteRecursively() } catch (e: Exception) { }
    }

    private val DARK_ICON = 1
    private val ICON_JS = """(function(){
        window.__kdIcon='';
        var list=[].slice.call(document.querySelectorAll('link[rel~="icon" i],link[rel^="apple-touch-icon" i]')).map(function(l){return l.href});
        var saved=__SAVED__; if(saved)list.unshift(saved);
        list=list.concat(['/favicon.svg','/apple-touch-icon.png','/favicon.ico'].map(function(p){return location.origin+p})).slice(0,10);
        (function next(){
            var u=list.shift(); if(!u)return;
            var i=new Image(); i.crossOrigin='anonymous'; i.onerror=next;
            i.onload=function(){try{
                var w=i.naturalWidth||96,h=i.naturalHeight||96,k=96/Math.max(w,h),c=document.createElement('canvas');
                c.width=c.height=96; c.getContext('2d').drawImage(i,(96-w*k)/2,(96-h*k)/2,w*k,h*k);
                window.__kdIcon=c.toDataURL('image/png');
            }catch(e){next()}};
            i.src=u;
        })();
    })()"""
    private val PALE_ICON = 2
    private val iconTones = android.util.LruCache<Bitmap, Int>(128)
    /** Whether a see-through icon is drawn almost all in dark or almost all in white. */
    private fun toneOf(b: Bitmap): Int = iconTones.get(b) ?: run {
        val px = IntArray(1024)
        Bitmap.createScaledBitmap(b, 32, 32, true).getPixels(px, 0, 32, 0, 0, 32, 32)
        var seen = 0; var dark = 0; var pale = 0
        for (p in px) if (p ushr 24 > 128) {
            seen++
            val luma = (android.graphics.Color.red(p) * 299 + android.graphics.Color.green(p) * 587 + android.graphics.Color.blue(p) * 114) / 1000
            if (luma < 80) dark++ else if (luma > 175) pale++
        }
        val tone = if (seen == 0 || seen > 1024 * 85 / 100) 0 else if (dark >= seen * 85 / 100) DARK_ICON else if (pale >= seen * 85 / 100) PALE_ICON else 0
        tone.also { iconTones.put(b, it) }
    }

    private val backedIcons = android.util.LruCache<Bitmap, Bitmap>(64)
    /** A see-through icon with only dark drawing on it can't be seen on the dark colours, so it gets a light tile. */
    private fun backed(b: Bitmap): Bitmap {
        if (light && !priv) return b
        return backedIcons.get(b) ?: run {
            if (toneOf(b) != DARK_ICON) return@run b
            val s = maxOf(b.width, dp(48)); val pad = s * 0.1f
            val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = 0xFFE8EAEF.toInt() }
            val canvas = Canvas(out)
            canvas.drawRoundRect(android.graphics.RectF(0f, 0f, s.toFloat(), s.toFloat()), s * 0.28f, s * 0.28f, paint)
            canvas.drawBitmap(b, null, android.graphics.RectF(pad, pad, s - pad, s - pad), paint)
            out
        }.also { backedIcons.put(b, it) }
    }

    private val softIcons = android.util.LruCache<Bitmap, Bitmap>(64)
    /** A site icon that fills its square gets rounded corners. One with a see-through background or a round shape is left alone. */
    private fun softIcon(b: Bitmap): Bitmap = softIcons.get(b) ?: run {
        val w = b.width; val h = b.height
        // measured round the part that shows, as some icons have a faint or empty rim
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var bt = -1
        for (i in px.indices) if (px[i] ushr 24 > 128) {
            val cx = i % w; val cy = i / w
            if (cx < l) l = cx; if (cx > r) r = cx; if (cy < t) t = cy; if (cy > bt) bt = cy
        }
        val bw = r - l + 1; val bh = bt - t + 1
        if (bw < w * 3 / 4 || bh < h * 3 / 4) return@run b
        // just inside each side, and a little way in from each corner (a circle doesn't reach that far)
        val ex = bw * 4 / 100; val ey = bh * 4 / 100; val x = bw * 12 / 100; val y = bh * 12 / 100
        val boxy = listOf(l + bw / 2 to t + ey, l + bw / 2 to bt - ey, l + ex to t + bh / 2, r - ex to t + bh / 2,
            l + x to t + y, r - x to t + y, l + x to bt - y, r - x to bt - y)
            .all { (cx, cy) -> px[cy * w + cx] ushr 24 > 200 }
        if (!boxy) return@run b
        // a tiny icon is enlarged first so its corners come out smooth
        val tw = maxOf(w, dp(48)); val th = tw * h / w
        val sx = tw / w.toFloat(); val sy = th / h.toFloat()
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).also { sh ->
            sh.setLocalMatrix(android.graphics.Matrix().apply { setScale(sx, sy) })
        }
        val round = bw * sx * 0.28f
        Canvas(out).drawRoundRect(android.graphics.RectF(l * sx, t * sy, (r + 1) * sx, (bt + 1) * sy), round, round, paint)
        out
    }.also { softIcons.put(b, it) }

    /** The ring a tab shows for a site seen for the first time. It turns faintly while the tab waits and in colour while it loads. */
    private fun spinRing(size: Int, loading: Boolean = true) = object : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat(); strokeCap = Paint.Cap.ROUND }
        private val box = android.graphics.RectF()
        override fun draw(c: Canvas) {
            val r = size / 2f
            box.set(bounds.exactCenterX() - r, bounds.exactCenterY() - r, bounds.exactCenterX() + r, bounds.exactCenterY() + r)
            paint.color = (mutedC and 0x00FFFFFF) or 0x40000000
            c.drawOval(box, paint)
            paint.color = if (loading) accent else (mutedC and 0x00FFFFFF) or 0x90000000.toInt()
            c.drawArc(box, (android.os.SystemClock.uptimeMillis() % 800) * 0.45f, 100f, false, paint)
            invalidateSelf()   // keeps turning for as long as it is on screen
        }
        override fun setAlpha(a: Int) { }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
    private fun awaitIcon(t: Tab, url: String) {
        if (!url.startsWith("http")) return
        t.iconRun++
        t.iconWait = true
        tabMark(t, sideMode())
    }
    /** The load is over. An icon can arrive just after the page does, so the letter is held back a moment. */
    private fun settleIcon(t: Tab, wait: Long = 800L) {
        if (!t.iconWait) return
        val run = t.iconRun
        t.web.postDelayed({ if (run == t.iconRun && t.iconWait) { t.iconWait = false; tabMark(t, sideMode()) } }, wait)
    }

    /**
     * When the engine hands over no icon, the page is asked for one: the saved link's first, then the ones it names, then the usual
     * addresses. The page draws it as a small PNG, so an SVG icon works too. A saved icon the page isn't allowed to read back is
     * fetched by the app instead.
     */
    private fun findOwnIcon(t: Tab, url: String) {
        val host = hostOf(url)
        fun wanted() = !t.closing && t.web.url == url && markFor(url) == null && iconOf(t, host) == null
        if (host.isEmpty() || !wanted()) return
        val saved = savedByHost[host] ?: ""
        t.web.evaluateJavascript(ICON_JS.replace("__SAVED__", org.json.JSONObject.quote(saved)), null)
        fun show(icon: Bitmap) {
            t.icon = icon; t.iconHost = host
            keepIcon(host, icon, t.priv)
            if (t === current) updateNav()
            redrawChips()
        }
        fun none() { if (!t.priv && !t.errorShown && !t.httpFail && wanted()) { setBare(host, true); redrawChips() } }
        fun fetchSaved() {
            if (saved.isEmpty() || t.priv) { none(); return }
            Thread {
                val icon = try {
                    val bytes = android.util.Base64.decode(org.json.JSONObject(Net.image(saved)).optString("data").substringAfter(','), android.util.Base64.DEFAULT)
                    val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                    size.inSampleSize = maxOf(1, maxOf(size.outWidth, size.outHeight) / 96)
                    size.inJustDecodeBounds = false
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                } catch (e: Throwable) { null }
                post { if (icon == null) none() else if (wanted()) show(icon) }
            }.start()
        }
        fun take(left: Int) {
            if (!wanted()) return
            t.web.evaluateJavascript("window.__kdIcon||''") { r ->
                val data = try { org.json.JSONTokener(r ?: "").nextValue() as? String } catch (e: Exception) { null } ?: ""
                if (data.isEmpty()) { if (left > 0) t.web.postDelayed({ take(left - 1) }, 1500) else fetchSaved(); return@evaluateJavascript }
                // the answer comes from the page, so only a small PNG is taken
                if (!wanted() || data.length > 200_000 || !data.startsWith("data:image/png;base64,")) return@evaluateJavascript
                val icon = try {
                    val bytes = android.util.Base64.decode(data.substringAfter(','), android.util.Base64.DEFAULT)
                    val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                    if (size.outWidth in 1..256 && size.outHeight in 1..256) android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
                } catch (e: Exception) { null } ?: return@evaluateJavascript
                show(icon)
            }
        }
        t.web.postDelayed({ take(3) }, 600)
    }

    /** The site's icon at the start of a top tab, or its first letter while there is none. Always the same size, so a tab doesn't change width when the icon arrives. */
    private fun tabMark(t: Tab, side: Boolean) {
        val label = t.label ?: return
        val chosen = markFor(t.url)
        if (side) {
            t.markKey = ""; label.setCompoundDrawables(null, null, null, null)
            // the chosen picture, or else the site's own icon at the same size. A letter only while there is neither
            val own = iconOf(t, hostOf(t.url))
            val pic = chosen ?: own
            val spin = pic == null && t.iconWait && !isBare(hostOf(t.url))
            val idle = pic == null && !t.loaded && t.url.startsWith("http") && !isBare(hostOf(t.url))   // not opened yet, so no letter unless that is all it ever has
            val text = if (pic != null || spin || idle) "" else hostOf(t.url).take(1).uppercase()   // a new tab has the logo
            if (label.text?.toString() != text) label.text = text
            label.background = if (spin) t.spinner ?: spinRing(dp(22)).also { t.spinner = it } else if (idle) spinRing(dp(22), false) else if (pic != null) sideMark(backed(pic)) else if (text.isEmpty()) logoMark(dp(48)) else null
            return
        }
        label.background = null
        val host = hostOf(t.url)
        val icon = chosen ?: iconOf(t, host)
        val letter = host.take(1).uppercase()
        val tint = tabColor(t)
        val spin = icon == null && t.iconWait && !isBare(host)
        val idle = icon == null && !t.loaded && t.url.startsWith("http") && !isBare(host)
        val key = "${icon?.generationId} $letter $tint $spin $idle ${light && !priv}"
        if (t.markKey == key && label.compoundDrawables[0] != null) return
        t.markKey = key
        val d: android.graphics.drawable.Drawable = if (spin || idle) spinRing(dp(18), spin) else if (chosen != null) roundMark(backed(chosen)) else if (icon != null) android.graphics.drawable.BitmapDrawable(resources, softIcon(backed(icon))) else if (letter.isEmpty()) logoMark(dp(36)) else object : android.graphics.drawable.Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = tint; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; textSize = dp(17).toFloat() }
            override fun draw(c: Canvas) { c.drawText(letter, bounds.exactCenterX(), bounds.exactCenterY() - (paint.ascent() + paint.descent()) / 2, paint) }
            override fun setAlpha(a: Int) { paint.alpha = a }
            override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
            @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        // drawn 2dp to the right of its space, so the title stays where it is
        d.setBounds(dp(2), 0, dp(26), dp(24))
        label.compoundDrawablePadding = dp(10)
        label.setCompoundDrawables(d, null, null, null)
    }

    /** The app's own logo, for a new tab. The picture has a wide margin, so it is drawn larger than it looks and can run past its space. */
    private fun logoMark(size: Int): android.graphics.drawable.Drawable = object : android.graphics.drawable.Drawable() {
        private val logo = act.getDrawable(brandRes)!!.mutate()
        override fun draw(c: Canvas) {
            val x = bounds.centerX() - size / 2; val y = bounds.centerY() - size / 2
            logo.setBounds(x, y, x + size, y + size)
            logo.draw(c)
        }
        override fun setAlpha(a: Int) { logo.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { logo.colorFilter = f }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private val SEEN_WIDE_JS = "window.__kdFit&&__kdFit(),window.visualViewport?visualViewport.width*visualViewport.scale:0"

    /**
     * The start page is the same size with the tabs on top or down the side, so it has nothing to lay out again when they move.
     * Beside the rail it runs out of sight by the same amount left and right, which leaves it in the middle of what is seen. Only
     * where there is room to spare, as its links would be cut off otherwise.
     */
    private fun startRoomy() = resources.configuration.screenWidthDp - 76 >= 830
    private fun startFit() {
        val over = if (sideMode() && startRoomy()) dp(76) else 0
        val top = if (over > 0) topRow.layoutParams.height else 0
        startViews.filterNotNull().forEach { v ->
            val lp = v.layoutParams as? FrameLayout.LayoutParams ?: return@forEach
            if (lp.leftMargin == -(over / 2) && lp.rightMargin == over / 2 - over && lp.topMargin == top) return@forEach
            lp.leftMargin = -(over / 2); lp.rightMargin = over / 2 - over; lp.topMargin = top
            v.layoutParams = lp
        }
    }

    /** The page as it looked before the tabs moved, drawn as wide as its new place. */
    private class OldPage(context: Context, val pic: Bitmap) : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val plain = Paint()
        var shrunk = false   // the page behind is drawn smaller too, and falls a little short of the bottom edge
        var behind = 0       // how tall that page is
        var whole: Bitmap? = null   // the picture with the rest of the page below it, as it is in the new place
        override fun onDraw(c: Canvas) {
            whole?.let { c.drawBitmap(it, 0f, 0f, null); return }
            val k = width / pic.width.toFloat()
            if (shrunk && k < 1f) {
                plain.color = pic.getPixel(pic.width * 3 / 4, pic.height - 1)
                c.drawRect(0f, behind * k - 1f, width.toFloat(), height.toFloat(), plain)
            }
            c.scale(k, k)
            c.drawBitmap(pic, 0f, 0f, paint)
        }
    }
    /** Nothing but one colour, as when the page had not drawn yet. */
    private fun blankPic(p: Bitmap): Boolean {
        val first = p.getPixel(p.width / 2, p.height / 2)
        for (y in 1..24) for (x in 1..24) if (p.getPixel(p.width * x / 25, p.height * y / 25) != first) return false
        return true
    }
    private var switchPic: OldPage? = null
    private var switchTurn = 0
    private var switchWeb: WebView? = null   // the page behind it, still drawn for the old width
    private fun switchFits() { switchWeb?.let { it.scaleX = 1f; it.scaleY = 1f; (it as? PullWeb)?.still = false }; switchWeb = null; switchPic?.let { if (it.shrunk) { it.shrunk = false; it.invalidate() } } }
    private var switchReady = false     // the page has its new width
    private var switchTouched = false   // and was touched before it had
    private fun switchDone() { switchTurn++; switchReady = false; switchTouched = false; switchFits(); switchPic?.let { it.animate().cancel(); (it.parent as? ViewGroup)?.removeView(it) }; switchPic = null }

    /**
     * Tabs on top or down the side. The bars move at once. A page takes a while to be laid out for its new width, longer still while it
     * loads, so a picture of it at that width stands in until the page has drawn itself. Taps go through the picture.
     */
    private fun switchLayout() {
        val turn = ++switchTurn
        val t = current
        fun swap() {
            // the pages out of sight get their new width afterwards, or they all hold up the one that is being looked at
            (normalTabs + privateTabs).forEach { if (it !== current) (it.web as? PullWeb)?.hold = true }
            sideTabs = !sideTabs
            prefs.edit().putBoolean("side", sideTabs).apply()
            applyTabLayout()
            // a page the bars slide away on is as tall in both layouts, so it is only given its new width, once, and is ready sooner
            if (barsExtra() > 0 && barsAt() == 0f && barsGoing == null) {
                val extra = barsHigh().toInt() + barsOdd
                (column.layoutParams as LinearLayout.LayoutParams).let { it.bottomMargin = -extra; column.layoutParams = it }
                startViews.filterNotNull().forEach { v -> (v.layoutParams as? FrameLayout.LayoutParams)?.let { it.bottomMargin = extra; v.layoutParams = it } }
                tabs.forEach { (it.web as? PullWeb)?.below = extra }
                barsPut(0f)
            }
            post { barsFit() }
            removeCallbacks(freeHeld); postDelayed(freeHeld, 500L)
        }
        // a start page that keeps its size has nothing to wait for
        val w = if (t != null && t.url.isNotEmpty()) t.web else if (startRoomy()) null else startView?.takeIf { it.visibility == View.VISIBLE }
        val at = IntArray(2); content.getLocationInWindow(at)
        val own = IntArray(2); getLocationInWindow(own)
        val high = minOf(content.height, own[1] + height - at[1])
        if (w == null || android.os.Build.VERSION.SDK_INT < 26 || content.width <= 0 || high <= 0) { switchDone(); swap(); return }
        fun go(pic: Bitmap) {
            switchDone()
            if (blankPic(pic)) { swap(); return }
            val v = OldPage(context, pic)
            v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            switchPic = v
            content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // beside the tabs more of the page is seen than the picture holds. The page is only drawn smaller at first, and gets its new
            // width when the picture has been completed with what is seen of it
            val more = !sideTabs && resources.configuration.screenWidthDp >= 720 && w is PullWeb
            if (more) { switchWeb = w; (w as PullWeb).still = true }
            swap()
            var going = false
            fun melt() {
                if (going || switchPic !== v) return
                going = true
                switchFits()
                v.animate().alpha(0f).setDuration(100).withEndAction { if (switchPic === v) switchDone() }.start()
            }
            // the old width goes on being drawn until the page has been laid out again, so the page is asked when it has the new one
            fun ready() {
                if (going || switchPic !== v) return
                // not laid out in its new place yet, so the page would be compared with its old width
                if (isLayoutRequested || w.isLayoutRequested || (w is PullWeb && w.width != content.width)) { v.postDelayed({ ready() }, 16); return }
                w.evaluateJavascript(SEEN_WIDE_JS) { r ->
                    val wide = r?.toFloatOrNull() ?: 0f
                    if (going || switchPic !== v) return@evaluateJavascript
                    if (kotlin.math.abs(wide - w.width / resources.displayMetrics.density) > 2f) { v.postDelayed({ ready() }, 16); return@evaluateJavascript }
                    switchReady = true
                    if (switchTouched) v.postDelayed({ if (switchPic === v) switchDone() }, 48)
                    w.postVisualStateCallback(0L, object : WebView.VisualStateCallback() { override fun onComplete(requestId: Long) { v.postDelayed({ melt() }, 32) } })
                }
            }
            var begun = false
            fun begin() {
                if (begun || switchPic !== v) return
                begun = true
                switchFits()
                v.postDelayed({ ready() }, 32)
            }
            if (more) {
                beforeDraw {
                    val k = content.width / pic.width.toFloat()
                    if (switchWeb === w && k < 1f) {
                        v.shrunk = true; v.behind = w.height; v.invalidate(); w.pivotX = 0f; w.pivotY = 0f; w.scaleX = k; w.scaleY = k
                        v.postDelayed({ keepWhole(v) { begin() } }, 34)
                    } else begin()
                }
                v.postDelayed({ begin() }, 1500)
            } else begin()
            v.postDelayed({ melt() }, if (t?.painted == true) 3000 else 700)   // never left up, even if the page doesn't answer
        }
        // tapped again before the page was ready: the picture that is up is still the best there is
        switchPic?.let { go(it.pic); return }
        try {
            val pic = Bitmap.createBitmap(content.width, high, Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(act.window, android.graphics.Rect(at[0], at[1], at[0] + content.width, at[1] + high), pic, { res ->
                if (turn != switchTurn || t !== current) return@request
                if (res != android.view.PixelCopy.SUCCESS) { switchDone(); swap() } else go(pic)
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Throwable) { switchDone(); swap() }
    }

    /** The page redraws a few times on its way to the new width, so what is seen below the picture is made part of it straight away. */
    private fun keepWhole(v: OldPage, then: () -> Unit) {
        if (switchPic !== v || !v.shrunk || android.os.Build.VERSION.SDK_INT < 26) { then(); return }
        val at = IntArray(2); content.getLocationInWindow(at)
        val own = IntArray(2); getLocationInWindow(own)
        val high = minOf(content.height, own[1] + height - at[1])
        if (content.width <= 0 || high <= 0) { then(); return }
        try {
            val p = Bitmap.createBitmap(content.width, high, Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(act.window, android.graphics.Rect(at[0], at[1], at[0] + p.width, at[1] + high), p, { res ->
                if (res == android.view.PixelCopy.SUCCESS && switchPic === v && v.shrunk && p.width == v.width) { v.whole = p; v.invalidate() }
                then()
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Throwable) { then() }
    }

    /** Runs once, when the new layout is in place and before it is drawn. */
    private fun beforeDraw(run: () -> Unit) {
        viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (isLayoutRequested) return true
                viewTreeObserver.removeOnPreDrawListener(this)
                run()
                return true
            }
        })
        invalidate()
    }

    /** Gives the pages out of sight their new width, one after another, once the one on screen has had its turn. */
    private val freeHeld: Runnable = Runnable { freeOne() }
    private fun freeOne() {
        if (switchPic != null) { postDelayed(freeHeld, 200L); return }
        val left = (normalTabs + privateTabs).filter { (it.web as? PullWeb)?.hold == true }
        left.filter { !it.loaded }.forEach { (it.web as PullWeb).hold = false }
        val next = left.firstOrNull { it.loaded } ?: return
        (next.web as PullWeb).hold = false
        postDelayed(freeHeld, 80L)
    }

    /** Puts the tabs and the buttons where the chosen layout wants them: along the top, or in a slim list down the side. */
    private fun applyTabLayout() {
        val side = sideMode()
        val one = oneBar()
        if (!one) { dropCards(); flickDone() }
        downBtn.visibility = View.VISIBLE; tabsBtn.visibility = View.VISIBLE
        chipShown = null; chipWaits = true   // a new layout starts with the current tab in view
        syncNavBar()
        (row.parent as? ViewGroup)?.removeView(row)
        listOf(downBtn, layoutBtn, maskBtn, backBtn, fwdBtn, addrBox, reloadBtn, moreBtn, shareBtn, closeBtn, micBtn, starBtn, translateBtn, closeTabBtn, rail, railDiv, addBtn, tabsBtn).forEach { (it.parent as? ViewGroup)?.removeView(it) }
        bar.removeAllViews()
        railBox.removeAllViews()
        railMid.removeAllViews()
        // phones: Share and Private move into the menu (see applyColors and openMenu) and under 400dp the buttons are slimmer, so the address gets room
        val slim = resources.configuration.screenWidthDp < 400
        val bw = if (slim) 38 else 44
        val bp = if (slim) dp(7) else dp(10)
        listOf(layoutBtn, maskBtn, backBtn, fwdBtn, reloadBtn, moreBtn, shareBtn).forEach { it.setPadding(bp, bp, bp, bp) }
        val btn = { LinearLayout.LayoutParams(dp(bw), dp(44)) }
        val wide = resources.configuration.screenWidthDp >= 720
        layoutBtn.setImageResource(if (side) R.drawable.ic_layout_top else R.drawable.ic_layout_side)
        layoutBtn.contentDescription = if (side) "Tabs on top" else "Tabs on the side"
        val addr = LinearLayout.LayoutParams(0, dp(40), 1f).also { it.setMargins(dp(4), 0, dp(4), 0) }
        topRow.visibility = if (side || one) View.GONE else View.VISIBLE
        column.setLayerType(if (side) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE, null)
        railBox.visibility = if (side) View.VISIBLE else View.GONE
        railLine.visibility = View.GONE
        if (side) {
            bar.setPadding(dp(4), dp(4), dp(4), dp(4))
            bar.addView(backBtn, btn()); bar.addView(fwdBtn, btn()); bar.addView(maskBtn, btn())   // refresh and the menu live on the rail
            bar.addView(addrBox, addr); addrBox.addView(closeBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(micBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(starBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(translateBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).also { it.rightMargin = dp(40) })
            bar.addView(shareBtn, btn()); if (wide) bar.addView(layoutBtn, btn())
            val gap = dp(3)
            railBox.setPadding(0, gap, dp(2), dp(12))   // the house sits exactly where it does with the tabs on top, and the rail's buttons line up under it
            row.orientation = LinearLayout.VERTICAL
            row.gravity = Gravity.CENTER_HORIZONTAL
            row.setPadding(0, dp(34), 0, dp(21))   // at rest the first and last tabs stand clear of the two circles
            rail.isVerticalScrollBarEnabled = false
            rail.isVerticalFadingEdgeEnabled = false
            railBox.addView(downBtn, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.topMargin = dp(4); it.bottomMargin = dp(9) })
            rail.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // the plus follows the last tab until the list is full, then stays put while the tabs scroll past
            railMid.orientation = LinearLayout.VERTICAL
            railMid.gravity = Gravity.CENTER_HORIZONTAL
            railMid.addView(rail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = -dp(23) })   // runs under the plus to its middle
            addBtn.setPadding(dp(10), dp(10), dp(10), dp(10))
            railMid.addView(addBtn, LinearLayout.LayoutParams(dp(46), dp(46)))
            railBox.addView(railMid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = -dp(32) })   // and under the house
            // refresh, close and the menu at the bottom: close enough to leave room for one more tab, with a small gap so close isn't hit by mistake
            railBox.addView(reloadBtn, LinearLayout.LayoutParams(dp(48), dp(46)).also { it.topMargin = dp(8) })
            railBox.addView(closeTabBtn, LinearLayout.LayoutParams(dp(48), dp(46)).also { it.topMargin = dp(4); it.bottomMargin = dp(4) })
            railBox.clipToPadding = false
            railBox.addView(moreBtn, LinearLayout.LayoutParams(dp(48), dp(46)).also { it.bottomMargin = -dp(28) })   // the three sit low, 16dp off the end of the rail
        } else if (one) {
            railBox.setPadding(0, 0, 0, 0)
            bar.setPadding(dp(6), dp(6), dp(4), dp(6))
            val room = resources.configuration.screenWidthDp >= 600   // turned sideways there is space for the buttons that are in the menu otherwise
            bar.addView(downBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
            if (room) { bar.addView(backBtn, btn()); bar.addView(fwdBtn, btn()); bar.addView(reloadBtn, btn()) }
            bar.addView(maskBtn, btn())
            bar.addView(addrBox, addr)
            addrBox.addView(closeBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(micBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(starBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(translateBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).also { it.rightMargin = dp(40) })
            if (room) bar.addView(shareBtn, btn())
            bar.addView(tabsBtn, LinearLayout.LayoutParams(dp(42), dp(44)))
            bar.addView(moreBtn, LinearLayout.LayoutParams(dp(42), dp(42)))   // the library's menu button has the same size and place
        } else {
            railBox.setPadding(0, 0, 0, 0)
            bar.setPadding(dp(12), dp(4), dp(4), dp(4))   // the back arrow stands off the screen edge, in line with the house above
            bar.addView(backBtn, btn()); bar.addView(fwdBtn, btn()); bar.addView(maskBtn, btn()); bar.addView(reloadBtn, btn())
            bar.addView(addrBox, addr); addrBox.addView(closeBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(micBtn, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(starBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)); addrBox.addView(translateBtn, FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).also { it.rightMargin = dp(40) })
            bar.addView(shareBtn, btn()); if (wide) bar.addView(layoutBtn, btn())
            topRow.addView(downBtn, 0, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.setMargins(dp(14), 0, dp(2), 0) })
            bar.addView(moreBtn, btn())
            // the plus follows the last tab until the row is full, then stays at the end while the tabs scroll past
            topRow.addView(addBtn, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.setMargins(dp(2), 0, dp(14), 0) })   // the mirror of the house
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(9 + UNDER_END), 0, dp(9 + UNDER_END), 0)   // the last tab stops clear of the new tab button
            strip.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        // both sets of tabs, so the ones in the other mode (normal or private) are not left half in the old layout
        (normalTabs + privateTabs).forEach { t ->
            t.chip?.layoutParams = chipParams(side)
            sizeChip(t, side)
        }
        applyColors()
        beforeDraw { chipWaits = false; bringChip(false) }
        startFit()
        post { barsFitSoon(60L) }   // one bar on the side, two on top, so they have a different way to go
    }

    /** In the side list a tab is a small tile with the first letter of the site. On the top it shows the title and a close button. */
    private fun sizeChip(t: Tab, side: Boolean) {
        val label = t.label ?: return
        val x = t.chip?.getChildAt(1)
        if (side) {
            label.maxWidth = Int.MAX_VALUE
            label.gravity = Gravity.CENTER
            label.includeFontPadding = true
            label.textSize = 20f
            label.setTypeface(null, android.graphics.Typeface.BOLD)
            (label.layoutParams as? LinearLayout.LayoutParams)?.let { it.width = ViewGroup.LayoutParams.MATCH_PARENT; it.height = ViewGroup.LayoutParams.MATCH_PARENT; it.weight = 0f }
            t.chip?.setPadding(0, 0, 0, 0)
            x?.visibility = View.GONE
        } else {
            label.maxWidth = dp(180)   // the icon and title together
            // the icon is taller than the words, so they are centred against it
            label.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            label.includeFontPadding = false
            label.textSize = 14.5f
            label.setTypeface(null, android.graphics.Typeface.NORMAL)
            (label.layoutParams as? LinearLayout.LayoutParams)?.let { it.width = ViewGroup.LayoutParams.WRAP_CONTENT; it.height = ViewGroup.LayoutParams.WRAP_CONTENT; it.weight = 0f }
            t.chip?.setPadding(dp(TAB_FOOT + 9), 0, dp(TAB_FOOT + 3), dp(6))   // the words stay level with the house
            x?.visibility = View.VISIBLE
        }
    }

    // ---- address bar suggestions (library links and visited pages, library only in private tabs) ----
    private val suggest = AddrSuggest().also { it.loadVisited(past.getString("visited", "") ?: "") }
    private var sugPw: android.widget.PopupWindow? = null
    private var filling = false
    private var prevLen = 0
    private var visSavePending = false

    fun setSuggest(json: String) { suggest.setLibrary(json) }

    // Writing these lists out as text takes long enough to make a page stutter, so it is done off the screen's thread.
    // forgotten goes up whenever something is cleared, so a list already being written can't put it back.
    private val listWriter = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var forgotten = 0
    private fun saveVisitedSoon() {
        if (visSavePending) return
        visSavePending = true
        content.postDelayed({
            visSavePending = false
            val was = forgotten
            listWriter.execute { val json = suggest.visitedJson(); act.runOnUiThread { if (was == forgotten) past.edit().putString("visited", json).apply() } }
        }, 5000)
    }

    private val history = History().also { it.load(past.getString("history", "") ?: "") }
    private var histSavePending = false
    private fun saveHistoryNow() { forgotten++; past.edit().putString("history", history.json()).apply() }
    private fun saveHistorySoon() {
        if (histSavePending) return
        histSavePending = true
        content.postDelayed({
            histSavePending = false
            val was = forgotten
            val copy = History().also { h -> h.copyFrom(history) }
            listWriter.execute { val json = copy.json(); act.runOnUiThread { if (was == forgotten) past.edit().putString("history", json).apply() } }
        }, 5000)
    }

    private fun hideSuggest() { try { sugPw?.dismiss() } catch (e: Exception) { }; sugPw = null }

    private fun onAddrChanged(e: android.text.Editable, grew: Boolean) {
        if (!address.hasFocus()) { hideSuggest(); return }
        val q = e.toString()
        if (q.isBlank() || q.length > 200) { hideSuggest(); return }
        val withVis = current?.priv != true
        // like Firefox: finish the site name while typing, with the added part selected so the next key replaces it.
        // Done a moment later, once the keyboard has finished placing the cursor, so every key behaves the same.
        if (grew && !q.contains(' ')) {
            address.post {
                val t = address.text
                if (address.hasFocus() && t.toString() == q && address.selectionStart == q.length && address.selectionEnd == q.length) {
                    val suf = suggest.complete(q, withVis)
                    if (!suf.isNullOrEmpty()) {
                        filling = true
                        try { t.append(suf); android.text.Selection.setSelection(t, q.length, t.length) } finally { filling = false }
                    }
                }
            }
        }
        showSuggest(q, withVis)
    }

    private var lastSug: Pair<String, Boolean>? = null
    private var transPw: android.widget.PopupWindow? = null
    /** Where the address dropdown goes: the whole bar on a phone, exactly the width of the address box on bigger screens. */
    private fun sugGeom(): Triple<View, Int, Int> {
        val phoneW = resources.configuration.screenWidthDp < 600
        val anchor: View = if (phoneW && bar.width > 0) bar else addrBox
        val w = if (anchor === bar) bar.width else addrBox.width.coerceAtLeast(dp(240)) + dp(16)
        return Triple(anchor, w, if (anchor === bar) 0 else -dp(8))
    }
    private var sugWatch = false
    private var sugRoomWas = 0
    /** The height between the bar and the top of the keyboard, which is as far down as the dropdown may reach. */
    private fun sugRoom(anchor: View): Int {
        val seen = android.graphics.Rect()
        anchor.getWindowVisibleDisplayFrame(seen)
        var bottom = seen.bottom
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val keys = anchor.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
            if (keys > 0) {
                val top = IntArray(2)
                anchor.rootView.getLocationOnScreen(top)
                bottom = minOf(bottom, top[1] + anchor.rootView.height - keys)
            }
        }
        val at = IntArray(2)
        anchor.getLocationOnScreen(at)
        return (bottom - (at[1] + anchor.height + dp(8))).coerceAtLeast(dp(112))
    }
    /** The address box grows or shrinks while typing (the buttons beside it hide), so an open dropdown follows its width. */
    private fun watchSuggestWidth() {
        if (sugWatch) return
        sugWatch = true
        // the keyboard can arrive after the dropdown, so it is fitted again whenever the space changes
        addrBox.viewTreeObserver.addOnGlobalLayoutListener {
            val pw = sugPw
            if (pw != null && pw.isShowing) {
                val (a, w, ox) = sugGeom()
                val room = sugRoom(a)
                if (room != sugRoomWas) {
                    sugRoomWas = room
                    sugHolder?.getChildAt(0)?.let { f -> (f as ViewGroup).getChildAt(0)?.requestLayout() }
                    try { pw.update(a, ox, dp(8), w, ViewGroup.LayoutParams.WRAP_CONTENT) } catch (e: Exception) { }
                }
            }
        }
        addrBox.addOnLayoutChangeListener { _, l, _, r, _, ol, _, oldR, _ ->
            if (r - l != oldR - ol) {
                val pw = sugPw
                if (pw != null && pw.isShowing) { val (a, w, ox) = sugGeom(); try { pw.update(a, ox, dp(8), w, ViewGroup.LayoutParams.WRAP_CONTENT) } catch (e: Exception) { } }
            }
        }
    }
    private fun showSuggest(q: String, withVis: Boolean) {
        lastSug = q to withVis
        val hits = suggest.list(q, withVis, 5)
        if (hits.isEmpty()) { hideSuggest(); return }
        val col = LinearLayout(context)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, dp(4), 0, dp(4))
        hits.forEachIndexed { i, h ->
            if (i > 0) col.addView(View(context).also { it.setBackgroundColor(ctlC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.leftMargin = dp(60) })
            val host = hostOf(h.url)
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(12), dp(8), dp(4), dp(8))
            row.background = softRipple()
            // a tile with the site's letter, in the colour the library gives that link
            val tile = android.widget.TextView(context)
            val hue = hueByUrl[h.url] ?: hueByHost[host] ?: (((host.hashCode() % 360) + 360) % 360f)
            tile.text = (host.firstOrNull { it.isLetterOrDigit() } ?: 'K').uppercase()
            tile.gravity = Gravity.CENTER; tile.textSize = 16f; tile.setTypeface(null, android.graphics.Typeface.BOLD); tile.setTextColor(Color.WHITE)
            tile.background = GradientDrawable().also { it.cornerRadius = dp(10).toFloat(); it.setColor(Color.HSVToColor(floatArrayOf(hue, if (light) 0.71f else 0.60f, if (light) 0.59f else 0.75f))) }
            (markFor(h.url) ?: iconOf(null, host))?.let { tile.text = ""; tile.background = roundMark(backed(it)) }
            row.addView(tile, LinearLayout.LayoutParams(dp(36), dp(36)).also { it.rightMargin = dp(12) })
            val txt = LinearLayout(context)
            txt.orientation = LinearLayout.VERTICAL
            val t1 = android.widget.TextView(context)
            t1.text = if (h.title.isNotBlank() && !h.title.startsWith("data:")) h.title else host
            t1.textSize = 15f; t1.setTextColor(inkC); t1.maxLines = 1; t1.ellipsize = TextUtils.TruncateAt.END
            val t2 = android.widget.TextView(context)
            t2.text = h.url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
            t2.textSize = 12.5f; t2.setTextColor(accentInk); t2.maxLines = 1; t2.ellipsize = TextUtils.TruncateAt.END
            txt.addView(t1); txt.addView(t2)
            row.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // the arrow puts the address in the bar to carry on typing, without opening it
            val fill = ImageButton(context)
            fill.setImageResource(R.drawable.ic_fill); fill.setColorFilter(mutedC); fill.background = softRipple()
            fill.contentDescription = "Use this address"
            fill.setOnClickListener {
                val u = h.url.removePrefix("https://").removePrefix("www.")
                address.setText(u); address.setSelection(u.length)
            }
            // the copy icon sits to the left of the arrow and puts the full address on the clipboard
            val cp = ImageButton(context)
            cp.setImageResource(R.drawable.ic_copy); cp.setColorFilter(mutedC); cp.background = softRipple()
            cp.contentDescription = "Copy this address"
            cp.setOnClickListener {
                (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("", h.url))
                flash("Copied")
            }
            row.addView(cp, LinearLayout.LayoutParams(dp(44), dp(44)))
            row.addView(fill, LinearLayout.LayoutParams(dp(44), dp(44)))
            row.setOnClickListener { hideSuggest(); go(h.url) }
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // like Chrome, the last row searches for what is typed
        col.addView(View(context).also { it.setBackgroundColor(ctlC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).also { it.leftMargin = dp(60) })
        val sr = LinearLayout(context)
        sr.orientation = LinearLayout.HORIZONTAL; sr.gravity = Gravity.CENTER_VERTICAL
        sr.setPadding(dp(12), dp(8), dp(16), dp(8)); sr.background = softRipple()
        val si = ImageView(context); si.setImageResource(R.drawable.ic_search); si.setColorFilter(mutedC)
        sr.addView(si, LinearLayout.LayoutParams(dp(36), dp(36)).also { it.rightMargin = dp(12) }.also { si.setPadding(dp(7), dp(7), dp(7), dp(7)) })
        val st = android.widget.TextView(context)
        st.text = "Search for \u201c" + q.trim() + "\u201d"; st.textSize = 15f; st.setTextColor(inkC); st.maxLines = 1; st.ellipsize = TextUtils.TruncateAt.END
        sr.addView(st, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sr.setOnClickListener { hideSuggest(); go(act.searchUrl.replace("%s", Uri.encode(q.trim()))) }
        col.addView(sr, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val frame = FrameLayout(context)
        val bg = GradientDrawable()
        bg.cornerRadius = dp(14).toFloat(); bg.setColor(if (!priv) addrBoxC else sheetC); bg.setStroke(dp(1), ctlC)   // the address bar's own colour
        frame.background = bg
        frame.clipToOutline = true
        frame.elevation = dp(8).toFloat()
        // rows that don't fit above the keyboard are reached by scrolling
        val scroll = object : android.widget.ScrollView(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val most = sugRoom(sugGeom().first) - dp(12)   // less the gap round the dropdown
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(col)
        frame.addView(scroll)
        watchSuggestWidth()
        val (anchor, w, ox) = sugGeom()
        val open = sugPw
        val keep = sugHolder
        if (open != null && open.isShowing && keep != null) {
            // typing: the rows are swapped inside the same popup, so nothing closes and opens again (that flickered)
            keep.removeAllViews(); keep.addView(frame)
            try { open.update(anchor, ox, dp(8), w, ViewGroup.LayoutParams.WRAP_CONTENT) } catch (e: Exception) { }
            return
        }
        try { open?.dismiss() } catch (e: Exception) { }
        val holder = FrameLayout(context)
        holder.setPadding(dp(8), dp(2), dp(8), dp(10))
        holder.addView(frame)
        sugHolder = holder
        val np = android.widget.PopupWindow(holder, w, ViewGroup.LayoutParams.WRAP_CONTENT, false)   // not focusable, so the keyboard and typing stay put
        np.setBackgroundDrawable(null)
        np.animationStyle = 0
        np.isOutsideTouchable = false
        np.inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NEEDED   // the keyboard is always drawn over the dropdown, never under it
        sugPw = np
        try { np.showAsDropDown(anchor, ox, dp(8)) } catch (e: Exception) { sugPw = null }   // dp(8) is a small gap under the bar
    }
    private var sugHolder: FrameLayout? = null

    private val hueByUrl = HashMap<String, Float>()
    private val hueByHost = HashMap<String, Float>()

    /** The library sends each saved link's colour, so a tab's letter matches the link it came from. */
    /** Pin icons chosen for saved links, by address, so their tabs show them too. */
    private val iconByUrl = HashMap<String, Bitmap>()
    /** The address of the icon the library found for each saved site, used when the engine hands a tab none. */
    private val savedByHost = HashMap<String, String>()
    // http or https, www, capitals and a last slash don't make it a different page as far as its icon goes
    private fun iconKey(url: String) = url.substringAfter("://").lowercase().removePrefix("www.").removeSuffix("/")
    /** The chosen icon of the saved link this page is, or sits under. The nearest one wins, so a repo keeps its own over the profile's. */
    private fun markFor(url: String): Bitmap? {
        var k = iconKey(url)
        iconByUrl[k]?.let { return it }
        k = k.substringBefore('#').substringBefore('?').trimEnd('/')
        while (k.isNotEmpty()) {
            iconByUrl[k]?.let { return it }
            k = k.substringBeforeLast('/', "")
        }
        return null
    }
    // unpacked icons are kept, so saving the library doesn't unpack every one of them again
    private var iconCache = HashMap<String, Bitmap>()
    private fun chosenIcon(data: String): Bitmap? {
        if (!data.startsWith("data:image/")) return null
        iconCache[data]?.let { return it }
        return try {
            val bytes = android.util.Base64.decode(data.substringAfter(','), android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { Bitmap.createScaledBitmap(it, dp(37), dp(37), true) }
        } catch (e: Exception) { null }
    }

    /** A chosen icon at the start of a top tab, with rounded corners like the library cards. */
    private fun roundMark(b: Bitmap) = object : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun draw(c: Canvas) {
            val s = bounds.width().toFloat()
            paint.shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).also { sh ->
                sh.setLocalMatrix(android.graphics.Matrix().apply { setScale(s / b.width, s / b.height); postTranslate(bounds.left.toFloat(), bounds.top.toFloat()) })
            }
            c.drawRoundRect(android.graphics.RectF(bounds), s * 0.28f, s * 0.28f, paint)
        }
        override fun setAlpha(a: Int) { paint.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** An icon in the middle of a side tab, with rounded corners. */
    private fun sideMark(b: Bitmap) = object : android.graphics.drawable.Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun draw(c: Canvas) {
            val s = dp(37); val x = bounds.exactCenterX() - s / 2f; val y = bounds.exactCenterY() - s / 2f
            val r = android.graphics.RectF(x, y, x + s, y + s)
            paint.shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).also { sh ->
                sh.setLocalMatrix(android.graphics.Matrix().apply { setScale(s / b.width.toFloat(), s / b.height.toFloat()); postTranslate(x, y) })
            }
            c.drawRoundRect(r, dp(10).toFloat(), dp(10).toFloat(), paint)
        }
        override fun setAlpha(a: Int) { paint.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { paint.colorFilter = f }
        @Suppress("DEPRECATION") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    fun setHues(json: String) {
        try {
            val arr = JSONArray(json)
            hueByUrl.clear(); hueByHost.clear(); iconByUrl.clear(); savedByHost.clear()
            val kept = HashMap<String, Bitmap>()   // only the icons still in use stay
            for (i in 0 until arr.length()) {
                val e = arr.getJSONArray(i)
                val h = e.getDouble(2).toFloat()
                hueByUrl.putIfAbsent(e.getString(0), h)
                hueByHost.putIfAbsent(e.getString(1), h)
                e.optString(4).takeIf { it.isNotEmpty() }?.let { savedByHost.putIfAbsent(hostOf(e.getString(0)), it) }
                val data = e.optString(3)
                chosenIcon(data)?.let { iconByUrl[iconKey(e.getString(0))] = it; kept[data] = it; iconCache[data] = it }
            }
            iconCache = kept
            if (tabs.isNotEmpty()) redrawChips()
        } catch (ex: Exception) { }
    }

    /** The library sends its logo and the pinned links (oldest pinned first) for the new-tab page. */
    fun setStart(json: String) { startData = json; buildStart() }

    /** The private folder's pinned links, sent after the lock is passed on entering private mode, only when the setting is on. They are never kept. */
    private var privStartData = ""
    fun setStartPriv(json: String) { privStartData = json; if (priv) buildStart() }

    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)

    // ---- dark see-through icons on the new tab page get a light tile, as they do on tabs and in the library ----
    private val SEEN_DARK = "zdk"
    private val startDark: HashMap<String, Boolean> by lazy {
        HashMap<String, Boolean>().also { m ->
            prefs.getStringSet("dkno", null)?.forEach { m[it] = false }
            prefs.getStringSet("dkyes", null)?.forEach { m[it] = true }
        }
    }
    private val toneAsked = HashSet<String>()
    private val toneWork by lazy { java.util.concurrent.Executors.newFixedThreadPool(2) }
    /** The page tests what it may read itself and asks for the rest, which come straight from a site. */
    private val DARK_JS = """(function(){
        function test(im){try{var c=document.createElement('canvas');c.width=c.height=32;var x=c.getContext('2d');x.drawImage(im,0,0,32,32);
            var p=x.getImageData(0,0,32,32).data,n=0,d=0;for(var i=0;i<p.length;i+=4)if(p[i+3]>128){n++;if(p[i]*.299+p[i+1]*.587+p[i+2]*.114<80)d++}
            return n>0&&n<=870&&d>=n*.85}catch(e){return null}}
        window.kdTone=function(u,on){document.querySelectorAll('a i img').forEach(function(im){if(im.getAttribute('src')===u)im.classList.toggle('zdk',on)})};
        document.querySelectorAll('a i img').forEach(function(im){
            function go(){if(!im.naturalWidth)return;var t=test(im);if(t===null)KDStart.tone(im.getAttribute('src'));else im.classList.toggle('zdk',t)}
            if(im.complete)go();else im.addEventListener('load',go)})
    })();"""
    private fun startTone(u: String) {
        if (priv || !u.startsWith("http")) return   // nothing of a private link is fetched or kept
        fun tell(on: Boolean) { startViews[0]?.evaluateJavascript("window.kdTone&&kdTone(" + org.json.JSONObject.quote(u) + "," + on + ")", null) }
        startDark[u]?.let { tell(it); return }
        if (!toneAsked.add(u)) return
        toneWork.execute {
            val icon = try {
                val bytes = android.util.Base64.decode(org.json.JSONObject(Net.image(u)).optString("data").substringAfter(','), android.util.Base64.DEFAULT)
                val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
                size.inSampleSize = maxOf(1, maxOf(size.outWidth, size.outHeight) / 96)
                size.inJustDecodeBounds = false
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            } catch (e: Throwable) { null }
            act.runOnUiThread {
                toneAsked.remove(u)
                if (icon == null) return@runOnUiThread
                val on = toneOf(icon) == DARK_ICON
                if (startDark.size > 300) startDark.clear()
                startDark[u] = on
                prefs.edit().putStringSet("dkyes", startDark.filterValues { it }.keys.toSet()).putStringSet("dkno", startDark.filterValues { !it }.keys.toSet()).apply()
                tell(on)
            }
        }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun buildStart() {
        if (startData.isEmpty() && startView == null) return
        val sv = startView ?: WebView(act).also { v ->
            v.settings.javaScriptEnabled = true
            v.settings.allowFileAccess = false
            v.settings.allowContentAccess = false
            v.isVerticalScrollBarEnabled = false
            v.visibility = View.GONE
            v.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE   // icons from home devices are plain http
            v.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    content.removeView(view); view.destroy()
                    for (i in startViews.indices) if (startViews[i] === view) startViews[i] = null
                    post { buildStart() }
                    return true
                }
            }
            v.addJavascriptInterface(object {
                @android.webkit.JavascriptInterface fun open(u: String) { post { if (u.startsWith("http")) go(u) } }
                @android.webkit.JavascriptInterface fun hold(id: String, u: String, t: String, l: Double, tp: Double, r: Double, b: Double) {
                    post {
                        // the tile's box (page pixels are dp) in screen pixels, so the menu opens right beside it
                        val loc = IntArray(2); startView?.getLocationOnScreen(loc)
                        val d = resources.displayMetrics.density
                        pinMenu(id, u, t, android.graphics.Rect(loc[0] + (l * d).toInt(), loc[1] + (tp * d).toInt(), loc[0] + (r * d).toInt(), loc[1] + (b * d).toInt()))
                    }
                }
                @android.webkit.JavascriptInterface fun tone(u: String) { post { startTone(u) } }
                @android.webkit.JavascriptInterface fun shield() { post { current?.let { showShield(it) } } }
            }, "KDStart")
            content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).also { it.bottomMargin = barsExtra() + barsOdd })
            startViews[if (priv) 1 else 0] = v
            startFit()
        }
        var logo = ""; val tiles = StringBuilder()
        val dim = !light || priv
        try {
            val o = org.json.JSONObject(if (startData.isEmpty()) "{}" else startData)
            logo = o.optString("logo")
            // the white tile of the logo becomes a card colour in dark mode so it sits in the theme
            if (!light || priv) logo = logo.replace("fill=\"#fff\"", "fill=\"" + hex(chipC) + "\"").replace("stroke=\"#dfe3ea\"", "stroke=\"" + hex(lineC) + "\"")
            // private mode shows no saved links (and loads no site icons) unless the private folder's pins were switched on
            val arr = if (priv) ((try { org.json.JSONObject(if (privStartData.isEmpty()) "{}" else privStartData).optJSONArray("pins") } catch (e: Exception) { null }) ?: JSONArray()) else o.optJSONArray("pins") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val col = Color.HSVToColor(floatArrayOf(e.optDouble("h", 0.0).toFloat(), if (light) 0.71f else 0.60f, if (light) 0.59f else 0.89f))
                val ic = e.optString("i")
                val own = e.optInt("o", 0) == 1
                val inner = if (ic.isNotEmpty()) "<img class=\"" + (if (own) "own" else "") + (if (startDark[ic] == true) " $SEEN_DARK" else "") + "\" src=\"" + android.text.TextUtils.htmlEncode(ic) + "\" referrerpolicy=\"no-referrer\" onerror=\"this.remove()\">" else ""
                tiles.append("<a href=\"#\" draggable=\"false\" data-d=\"" + android.text.TextUtils.htmlEncode(e.optString("d")) + "\" data-t=\"" + android.text.TextUtils.htmlEncode(e.optString("t")) + "\" data-u=\"" + android.text.TextUtils.htmlEncode(e.optString("u")) + "\"><i style=\"color:" + hex(col) + "\"><b>" + android.text.TextUtils.htmlEncode(e.optString("c")) + "</b>" + inner + "</i><span>" + android.text.TextUtils.htmlEncode(e.optString("t")) + "</span></a>")
            }
        } catch (ex: Exception) { }
        val wide = if (devMode) DevTools.webWidth(act) else 0
        if (wide > 0) { sv.settings.useWideViewPort = true; sv.settings.loadWithOverviewMode = true }
        val count = startWords()
        val html = "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"" + (if (wide > 0) "width=$wide" else "width=device-width,initial-scale=1") + "\"><style>" +
            "html,body{margin:0;background:" + hex(bgC) + ";color:" + hex(inkC) + ";font-family:sans-serif;-webkit-tap-highlight-color:transparent}" +
            "body{padding:calc(var(--h,100vh)*.06) 16px 28px;text-align:center;display:flex;flex-direction:column;align-items:center;min-height:var(--h,100vh);box-sizing:border-box}" +
            ".br{display:flex;align-items:center;justify-content:center;gap:14px;font-weight:800;font-size:34px;letter-spacing:-.02em;margin:calc(var(--h,100vh)*.02) 0 calc(var(--h,100vh)*.05)}" +
            ".br svg{width:56px;height:56px}.br em{font-style:normal}.br em b{color:" + hex(accent) + "}" +
            ".g{display:flex;flex-wrap:wrap;justify-content:center;gap:22px 10px;width:100%;max-width:760px;margin:-3px auto;padding:3px 0;overflow:hidden}.g.all{max-height:none!important}" +
            ".sa[hidden]{display:none}.sa{display:inline-flex;align-items:center;gap:8px;margin:26px auto 0;padding:10px 18px;border:0;border-radius:20px;background:transparent;color:" + hex(inkC) + ";font-size:16px}.sa:active{background:" + hex(chipC) + "}.sa svg{width:16px;height:16px;transition:transform .2s}.g.all+.sa svg{transform:rotate(180deg)}" +
            "a{-webkit-touch-callout:none;-webkit-user-select:none;user-select:none;-webkit-user-drag:none}a img{-webkit-user-drag:none;pointer-events:none}" +
            "a{width:88px;color:" + hex(inkC) + ";text-decoration:none;font-size:13px}" +
            "a i{position:relative;display:grid;place-items:center;width:64px;height:64px;margin:0 auto 8px;border-radius:50%;background:" + hex(chipC) + ";font-style:normal;overflow:hidden}" +
            "a i b{font-size:26px}a i img{position:absolute;width:38px;height:38px;border-radius:9px;object-fit:contain;background:" + hex(chipC) + "}" +
            "a i img.own{width:100%;height:100%;border-radius:0;object-fit:cover}" +
            (if (dim) "a i img.$SEEN_DARK{background:#e8eaef}a i img.$SEEN_DARK:not(.own){box-sizing:border-box;padding:4px;border-radius:11px}" else "") +
            "a:active i{box-shadow:0 0 0 2px " + hex(accent) + "}" +
            ".sp{flex:1;min-height:28px}.sh{display:flex;align-items:center;gap:10px;padding:12px 20px;border:1px solid " + hex(lineC) + ";border-radius:24px;background:" + hex(chipC) + ";color:" + hex(inkC) + ";font-size:15px}.sh:active{box-shadow:0 0 0 2px " + hex(accent) + "}" +
            "a span{display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;word-break:break-word}" +
            "</style></head><body><div class=\"br\">" + logo + "<em>Klick<b>Dock</b></em></div><div class=\"g\">" + tiles + "</div>" +
            "<button class=\"sa\" id=\"sa\" hidden><svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2.2\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\"M6 9l6 6 6-6\"/></svg><span id=\"sat\">Show all</span></button>" +
            "<div class=\"sp\"></div>" +
            "<div class=\"sh\" id=\"sh\" onclick=\"KDStart.shield()\"><svg width=\"22\" height=\"22\" viewBox=\"0 0 24 24\" fill=\"" + hex(accent) + "\" aria-hidden=\"true\"><path fill-rule=\"evenodd\" d=\"M12 2.2l8.8 3.3v5.6c0 5.4-3.7 9.3-8.8 10.9c-5.1-1.6-8.8-5.5-8.8-10.9V5.5zM8.7 11l-1.6 1.6L10.9 16.4L17 10.1L15.4 8.5L10.9 13.2z\"/></svg><span id=\"shc\" style=\"display:inline\">" + count + "</span></div>" +
            "<script>var g=document.querySelector('.g'),sa=document.getElementById('sa'),held=false,tm=0;" +
            "function fit(){var a=g.querySelectorAll('a'),tops=[],all=g.classList.contains('all');g.classList.remove('all');g.style.maxHeight='none';for(var i=0;i<a.length;i++){var t=a[i].offsetTop;if(tops.indexOf(t)<0)tops.push(t)}" +
            "tops.sort(function(x,y){return x-y});if(tops.length>2){g.style.maxHeight=(tops[2]-g.offsetTop-22)+'px';sa.hidden=false}else{sa.hidden=true;all=false}g.classList.toggle('all',all);document.getElementById('sat').textContent=all?'Show less':'Show all'}" +
            // the keyboard takes a big piece off the height and nothing off the width. The page keeps its shape then, or everything on it would move
            "var W=0,H=0;function size(){var w=innerWidth,h=innerHeight;if(w===W&&h<H-120)return;H=h;document.documentElement.style.setProperty('--h',h+'px');if(w!==W){W=w;fit()}}" +
            "size();window.addEventListener('resize',size);" +
            "sa.onclick=function(){g.classList.toggle('all');document.getElementById('sat').textContent=g.classList.contains('all')?'Show less':'Show all'};" +
            // a finger is never quite still, so a hold only gives up once it has really moved
            "var at=null,sx=0,sy=0;function hold(){if(!at||held)return;held=true;clearTimeout(tm);var r=at.getBoundingClientRect();KDStart.hold(at.dataset.d,at.dataset.u,at.dataset.t,r.left,r.top,r.right,r.bottom)}" +
            "g.addEventListener('contextmenu',function(e){e.preventDefault();hold()});" +
            "g.addEventListener('pointerdown',function(e){at=e.target.closest('a');held=false;clearTimeout(tm);if(!at)return;sx=e.clientX;sy=e.clientY;tm=setTimeout(hold,520)});" +
            "g.addEventListener('pointermove',function(e){if(Math.abs(e.clientX-sx)>12||Math.abs(e.clientY-sy)>12){clearTimeout(tm);at=null}});" +
            "['pointerup','pointercancel'].forEach(function(n){g.addEventListener(n,function(){clearTimeout(tm);at=null})});" +
            "g.addEventListener('click',function(e){var a=e.target.closest('a');if(!a)return;e.preventDefault();if(held){held=false;return}KDStart.open(a.dataset.u)});" +
            (if (dim) DARK_JS else "") +
            (if (devMode && DevTools.slow(act)) DevTools.slowJs(true) else "") +
            "</script></body></html>"
        val same = html.replace(" $SEEN_DARK\"", "\"").replace(">$count</span></div>", "></span></div>")   // a tile found since then is on the page already
        if (sv.tag != same) {   // loading the same page again would blink its icons
            sv.tag = same
            sv.setBackgroundColor(bgC)
            sv.loadDataWithBaseURL("https://klickdock.invalid/", html, "text/html", "utf-8", null)
        }
        updateNav()   // a blank tab shows this page even when its data arrived after the tab was made
    }

    /** Press and hold on a pinned tile: Edit, Unpin, Share or Delete. */
    private fun pinMenu(id: String, url: String, title: String, box: android.graphics.Rect) {
        if (priv) { showThemedMenu(this, false, listOf(MItem("Share", icon = R.drawable.ic_menu_share) { act.shareText(url, title) }), at = box, tiles = true); return }
        val q = org.json.JSONObject.quote(id)
        showThemedMenu(this, false, listOf(
            MItem("Edit", icon = R.drawable.ic_menu_edit) { act.editLinkFromBrowser(id) },
            MItem("Unpin", icon = R.drawable.ic_menu_unpin) { act.js("try{KD.unpinLink(" + q + ")}catch(e){}"); act.toast("Unpinned") },
            MItem("Share", icon = R.drawable.ic_menu_share) { act.shareText(url, title) },
            MItem("Delete", icon = R.drawable.ic_menu_delete, danger = true) { confirmDelete(id, title.ifEmpty { hostOf(url) }) }
        ), at = box, tiles = true)
    }

    private fun confirmDelete(id: String, name: String) {
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        val d = AlertDialog.Builder(ctx).setTitle("Delete this link?").setMessage(name)
            .setPositiveButton("Delete") { _, _ -> act.js("try{KD.deleteLink(" + org.json.JSONObject.quote(id) + ")}catch(e){}"); act.toast("Link deleted") }
            .setNegativeButton("Cancel", null).create()
        d.show(); themeDialog(d)
    }

    private fun tabColor(t: Tab): Int {
        val host = hostOf(t.url).ifEmpty { "x" }
        val known = hueByUrl[t.web.url ?: t.url] ?: hueByUrl[t.url] ?: hueByHost[host]
        val hue = known ?: (((host.hashCode() % 360) + 360) % 360f)
        // the same colour the library uses for the letter on a link tile
        return Color.HSVToColor(floatArrayOf(hue, if (light) 0.71f else 0.60f, if (light) 0.59f else 0.89f))
    }

    private fun chipParams(side: Boolean): LinearLayout.LayoutParams {
        val lp = if (side) LinearLayout.LayoutParams(dp(48), dp(48)) else LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).also { it.gravity = Gravity.BOTTOM }
        // on top the clear ends of two tabs overlap, so the open tab's feet reach under its neighbours
        if (side) lp.setMargins(0, 0, 0, dp(10)) else lp.setMargins(-dp(6), 0, -dp(6), 0)
        return lp
    }

    // ---------- bars that get out of the way ----------

    // A page that scrolls is always as tall as the screen without the bars, so it is never resized while anything moves. With the bars
    // showing, its end is off the bottom of the screen by their height, and BarLift lifts what a page keeps stuck there.
    // The bars and the page slide as one piece (column).
    private var barsGoing: Boolean? = null   // where they are gliding to, if they are
    private var barsWhen = 0L                // when they last moved
    private var barsLead = 0f                // how much further they are about to come back
    private var barsFinger = false           // there is a finger on the page
    private var barsSlide: android.animation.ValueAnimator? = null
    private fun barsHigh(): Float = (bar.layoutParams.height + if (sideMode() || oneBar()) 0 else topRow.layoutParams.height).toFloat()
    private var barsOdd = 0   // a hair more height, so the page is a whole number of its own pixels and what is stuck to its bottom edge reaches the edge
    private fun barsExtra(): Int = -(column.layoutParams as LinearLayout.LayoutParams).bottomMargin - barsOdd   // how much of the page is off the screen with the bars showing
    private fun barsAt(): Float = -column.translationY   // how far they have gone
    private fun barsStay() = address.hasFocus() || findBar.visibility == View.VISIBLE

    /** A finger has come down, [x] and [y] on the screen. */
    private fun barsFresh(x: Float, y: Float) {
        // the real page shows as soon as it is touched, or as soon as it fits when it is touched before that
        if (switchPic != null) { if (switchReady) switchDone() else switchTouched = true }
        barsFinger = true
        pinX = x; pinY = y
        if (barsGoing == null) pinStart()   // bars that are sliding finish first
    }

    private fun barsStop() {
        barsTurn++
        barsGoing = null
        pinThen = null
        barsSlide?.cancel()
        barsSlide = null
    }

    private fun barsPut(off: Float, still: Boolean = false) {
        // A page moves what is stuck to its bottom edge a moment after the bars have moved. Coming back they would push it out of
        // sight, so then the page is told where they are about to be
        val time = android.os.SystemClock.uptimeMillis()
        val pace = if (time > barsWhen) (barsAt() - off) / (time - barsWhen) else 0f   // pixels a millisecond, coming back being more than 0
        barsLead = if (still || time - barsWhen > 100L || pace <= 0f) 0f else minOf(pace * 40f, off)
        barsWhen = time
        column.translationY = -off
        // the app's own buttons at the bottom of the page stay on the edge as well
        for (i in 0 until content.childCount) {
            val v = content.getChildAt(i)
            if (((v.layoutParams as? FrameLayout.LayoutParams)?.gravity ?: 0) and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM) v.translationY = off - barsExtra()
        }
        current?.let {
            if (still && !barsFinger) pinEnd(it) else if (pinned == null) barsTell(it, still)
        }
    }

    // What a page has stuck to its bottom edge can only be moved by the page, a few frames late, which looked like a stutter. So while
    // a finger is down a still picture of it is pinned to the edge of the screen, and the real one is hidden until all is at rest
    private class PinView(context: Context) : View(context) {
        var pic: Bitmap? = null
        var top = 0f                                   // where the picture starts
        var shapes: List<Pair<RectF, Float>> = emptyList()   // the parts of it that are shown, with how round their corners are
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val path = android.graphics.Path()
        override fun onDraw(c: Canvas) {
            val p = pic ?: return
            for ((r, round) in shapes) {
                c.save()
                path.reset(); path.addRoundRect(r, round, round, android.graphics.Path.Direction.CW)
                c.clipPath(path)
                c.drawBitmap(p, 0f, top, paint)
                c.restore()
            }
        }
    }
    private var pinned: PinView? = null
    private var pinTurn = 0
    private var pinThen: (() -> Unit)? = null   // a glide that waits for the picture
    private fun pinDone() { pinAsked = 0L; val go = pinThen; pinThen = null; go?.invoke() }
    private var pinAsked = 0L        // when a finger came down on a page that has something to pin, 0 once it is dealt with

    private var pinX = 0f; private var pinY = 0f   // where the last finger came down, on the screen

    /** The finger is on something at the bottom that scrolls by itself. A still picture of that would hide what the finger does. */
    private fun pinScrolls(t: Tab): Boolean {
        val web = IntArray(2); t.web.getLocationOnScreen(web)
        val wide = t.web.width.toFloat()
        if (wide <= 0f) return false
        val x = (pinX - web[0]) / wide; val y = (pinY - web[1]) / wide
        return (0 until t.stuck.length()).any { i ->
            val r = t.stuck.optJSONArray(i)
            r != null && r.optInt(5) == 1 && x >= r.optDouble(0) && x <= r.optDouble(2) && y >= r.optDouble(1) && y <= r.optDouble(3)
        }
    }

    private fun pinStart() {
        val t = current ?: return
        if (pinScrolls(t)) { if (pinned != null) pinEnd(t); return }
        val turn = ++pinTurn
        pinAsked = 0L
        if (pinned != null) { pinHide(t, turn); return }   // still up from the last touch
        val at = barsAt()
        if (android.os.Build.VERSION.SDK_INT < 26 || t.stuck.length() == 0 || t.stuckAt != at || barsExtra() == 0 || (at != 0f && at != barsExtra().toFloat()) || width <= 0) return
        val web = IntArray(2); t.web.getLocationInWindow(web)
        val own = IntArray(2); getLocationInWindow(own)
        val wide = t.web.width.toFloat()
        val x = (web[0] - own[0]).toFloat(); val y = (web[1] - own[1]).toFloat()
        val shapes = (0 until t.stuck.length()).mapNotNull { i ->
            t.stuck.optJSONArray(i)?.let { r ->
                Pair(RectF(x + r.optDouble(0).toFloat() * wide, y + r.optDouble(1).toFloat() * wide, x + r.optDouble(2).toFloat() * wide, minOf(y + r.optDouble(3).toFloat() * wide, height.toFloat())), r.optDouble(4).toFloat() * wide)
            }
        }
        shapes.forEach { if (height - it.first.bottom < dp(3)) it.first.bottom = height.toFloat() }
        val from = (shapes.minOfOrNull { it.first.top } ?: return).toInt().coerceIn(0, height - 1)
        val pic = Bitmap.createBitmap(width, height - from, Bitmap.Config.ARGB_8888)
        pinAsked = android.os.SystemClock.uptimeMillis()
        // the page is slow to answer, so the picture goes up from what is already known and the page is asked after
        fun show() {
            if (turn != pinTurn || t !== current || pinned != null) return
            if ((!barsFinger && barsGoing == null) || barsAt() != at) { pinDone(); return }
            val v = PinView(context)
            v.shapes = shapes
            v.pic = pic; v.top = from.toFloat()
            pinned = v
            addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            shell.invalidate()
            pinHide(t, turn)
        }
        try {
            android.view.PixelCopy.request(act.window, android.graphics.Rect(own[0], own[1] + from, own[0] + width, own[1] + height), pic, { res ->
                if (res == android.view.PixelCopy.SUCCESS) show() else if (turn == pinTurn) pinDone()
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) { pinDone() }
    }

    /** The picture is up, so the page can hide the real one. The bars wait for that, and the page scrolls as usual meanwhile. */
    private fun pinHide(t: Tab, turn: Int) {
        barsAsk(t, true) { l ->
            // what was there has gone since
            if (l.length() == 0 && turn == pinTurn) { t.stuck = JSONArray(); pinned?.let { removeView(it) }; pinned = null; shell.invalidate(); pinDone() }
            t.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { if (turn == pinTurn) pinDone() }
            })
        }
    }

    /** A window has opened over the real one, and the picture would lie on top of it. The page moves the real one itself from here. */
    private fun pinLoose(t: Tab) {
        val v = pinned ?: return
        if (t !== current) return
        pinTurn++
        t.stuck = JSONArray()   // no new picture until the page has been asked again
        removeView(v); pinned = null; shell.invalidate()
        pinDone()
        barsTell(t, !barsFinger && barsGoing == null)
    }

    /** All is still, so the real one is put in its place and shown, and then the picture goes. */
    private fun pinEnd(t: Tab) {
        val turn = ++pinTurn
        pinAsked = 0L
        val v = pinned
        fun gone() { if (v != null && pinned === v) { removeView(v); pinned = null; shell.invalidate() } }
        barsAsk(t, false) {
            if (v != null && turn == pinTurn) t.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { v.postDelayed({ if (turn == pinTurn) gone() }, 32L) }
            })
        }
        v?.postDelayed({ if (turn == pinTurn) gone() }, 600L)   // never left up, even if the page doesn't answer
    }

    /** Tells the page how much of it is on screen now that all is still, and hears what it has stuck to its bottom edge. */
    private fun barsAsk(t: Tab, hide: Boolean, then: (JSONArray) -> Unit) {
        val wide = t.web.width
        val seen = shell.height - body.top + barsAt()
        if (wide <= 0 || seen <= 0f || !barsPage(t)) { t.stuck = JSONArray(); then(t.stuck); return }
        val at = barsAt()
        t.web.evaluateJavascript(BarLift.JS + ";window.__kdb?__kdb(" + (seen / wide) + ",1," + (if (hide) 1 else 0) + "):[]") { r ->
            val l = try { JSONArray(r) } catch (e: Exception) { JSONArray() }
            if (!hide) { t.stuck = l; t.stuckAt = at }
            then(l)
        }
    }

    /** Tells the page how much of it is on screen. */
    private fun barsTell(t: Tab, still: Boolean, then: (() -> Unit)? = null) {
        val wide = t.web.width
        val seen = shell.height - body.top + barsAt() - (if (still) 0f else barsLead)
        if (wide <= 0 || seen <= 0f || !barsPage(t)) { then?.invoke(); return }
        if (still) barsAsk(t, false) { then?.invoke() }
        else t.web.evaluateJavascript("window.__kdb&&__kdb(" + (seen / wide) + ",0)", null)
    }

    /** A web page the bars can slide away on. Error pages, the start page and banking sites are left as they are. */
    private fun barsPage(t: Tab): Boolean {
        val u = t.web.url ?: return false
        return u.startsWith("http") && t.painted && !t.errorShown && t.errGen == null && !isBank(hostOf(u), t.priv)
    }

    private val barsFitRun = Runnable { barsFit() }
    private fun barsFitSoon(wait: Long = 0L) { removeCallbacks(barsFitRun); postDelayed(barsFitRun, wait) }

    /** Makes the page the height it should be. Only ever done while nothing is moving. */
    private fun barsFit() {
        if (barsFinger || barsGoing != null || column.height == 0 || address.hasFocus()) return
        val t = current ?: return
        val seen = android.graphics.Rect(); getWindowVisibleDisplayFrame(seen)
        val keys = rootView.height - seen.bottom > dp(150)   // typing: the end of the page has to be in reach
        // a page with barely anything to scroll keeps its bars
        val room = ((t.web as? PullWeb)?.room() ?: 0) + barsExtra()
        val tall = barsPage(t) && room > dp(200)
        if (!tall && barsAt() > 0f) { barsAway(false); return }
        val want = if (barsAt() > 0f || (tall && !keys)) barsHigh().toInt() else 0
        val d = resources.displayMetrics.density
        val full = shell.height - body.top + want
        val odd = if (want == 0) 0 else (Math.ceil(Math.ceil((full / d).toDouble()) * d).toInt() - full).coerceAtLeast(0)
        if (want == barsExtra() && odd == barsOdd) { if (want > 0) barsPut(if (barsAt() > 0f) want.toFloat() else 0f, true); return }
        // the page is told first, so what is stuck to its bottom edge doesn't drop as the page grows
        barsTell(t, true) {
            if (t === current && !barsFinger && barsGoing == null) {
                val lp = column.layoutParams as LinearLayout.LayoutParams
                lp.bottomMargin = -(want + odd)
                barsOdd = odd
                column.layoutParams = lp
                // the start page has no bars to hide, so it is kept to the height of the screen, or it jumps as the tab is picked
                startViews.filterNotNull().forEach { v -> (v.layoutParams as? FrameLayout.LayoutParams)?.let { it.bottomMargin = want + odd; v.layoutParams = it } }
                tabs.forEach { (it.web as? PullWeb)?.below = want + odd }
                barsPut(if (barsAt() > 0f) want.toFloat() else 0f)
            }
        }
    }

    /** Whether the bars would move if the finger went up (true) or down. */
    private fun barsCan(up: Boolean): Boolean =
        !barsStay() && barsGoing == null && barsExtra() > 0 && (pinAsked == 0L || android.os.SystemClock.uptimeMillis() - pinAsked > 400L) && (if (up) barsAt() < barsExtra() else barsAt() > 0f)

    /** Under a quick finger the bars would be there and gone in three or four frames, so they slide at their own pace instead. The page
     *  keeps the finger, and as it moves with the bars it scrolls by that much less, so what is under the finger stays under it. */
    private fun barsQuick(p: PullWeb, up: Boolean): Boolean {
        if (p.pace() < barsExtra() / 220f) return false
        barsAway(up)
        return true
    }

    /** Whether a flick that way moves the page, so the bars should go with it. */
    private fun barsWay(up: Boolean): Boolean {
        val w = current?.web as? PullWeb ?: return false
        return !barsStay() && barsExtra() > 0 && w.scrolled == (if (up) 1 else -1) && (if (up) barsAt() < barsExtra() else barsAt() > 0f)
    }

    /** The finger moving on the page, up being more than 0. Gives back what is left once the bars are all the way. */
    private fun barsDrag(d: Float): Float {
        val at = barsAt()
        val to = (at + d).coerceIn(0f, barsExtra().toFloat())
        barsPut(to)
        return d - (to - at)
    }

    /** The finger has gone. Bars left part way finish the way they were flicked, or else to whichever end is nearer. */
    private fun barsRelease(speed: Float, had: Boolean) {
        barsFinger = false
        if (barsGoing != null) return   // already on their way
        val at = barsAt()
        val high = barsExtra().toFloat()
        if (at > 0f && at < high) {
            val flick = Math.abs(speed) > dp(300)
            val away = if (had && flick) speed > 0 else at > high / 2
            // the bars had the finger, so a flick is passed on to the page
            if (had && flick) current?.web?.flingScroll(0, speed.toInt())
            barsAway(away && !barsStay() && (current?.web?.scrollY ?: 0) > 0)
        } else if (!had && Math.abs(speed) > dp(300) && barsWay(speed > 0)) {
            barsAway(speed > 0)   // flicked before the bars could take the finger
        } else {
            if (had || pinned != null) barsPut(at, true)
            pinTurn += if (pinned == null) 1 else 0
            pinAsked = 0L
            current?.let { barsFollow(it.web.scrollY) }
        }
    }

    private fun barsFollow(y: Int) {
        if (y <= 0 && barsAt() > 0f && barsGoing == null && !barsFinger) barsAway(false)
        if (!barsFinger) barsFitSoon(400L)
    }

    private fun barsAway(away: Boolean, glide: Boolean = true) {
        if (glide && barsGoing == away) return
        barsStop()
        val high = barsExtra().toFloat()
        val to = if (away) high else 0f
        val at = barsAt()
        if (at == to) return
        if (!glide || !isShown) { barsPut(to, true); return }
        barsGoing = away
        val turn = barsTurn
        val go = {
            if (turn == barsTurn && barsSlide == null) {
                barsSlide = android.animation.ValueAnimator.ofFloat(at, to).apply {
                    duration = (280 * Math.abs(to - at) / high).toLong().coerceIn(120L, 280L)
                    // from rest they ease off as well as in. Bars the finger has just let go of are moving already
                    interpolator = if (at == 0f || at == high) android.view.animation.PathInterpolator(0.3f, 0f, 0.2f, 1f) else android.view.animation.DecelerateInterpolator()
                    addUpdateListener {
                        if (turn != barsTurn) return@addUpdateListener
                        if (it.animatedFraction >= 1f) { barsStop(); barsPut(to, true); current?.let { t -> barsFollow(t.web.scrollY) } } else barsPut(it.animatedValue as Float)
                        if (barsFinger) (current?.web as? PullWeb)?.keepUp()
                    }
                    start()
                }
            }
        }
        if (pinned == null && pinAsked == 0L) pinStart()
        if (pinAsked == 0L) go() else { pinThen = go; postDelayed({ go() }, 400L) }
    }
    private var barsTurn = 0

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // menus stand at a fixed spot on the screen, which is somewhere else once it has been turned
        val across = newConfig.screenWidthDp
        if (across != acrossWas) {
            acrossWas = across
            listOf(flyPw, menuPw, transPw, editPw).forEach { try { it?.dismiss() } catch (e: Exception) { } }
            hideSuggest()
            if (listShown) hideAf()
        }
        switchDone()
        barsAway(false, false)
        railTall = 0
        applyTabLayout()
        for (r in ArrayList(resizers)) r()
    }

    private var acrossWas = resources.configuration.screenWidthDp

    /** Open windows that size themselves to the screen, so they can follow a rotation. */
    private val resizers = ArrayList<() -> Unit>()
    private fun followScreen(d: android.app.Dialog, size: () -> Unit) {
        resizers.add(size); size()
        whenGone(d) { resizers.remove(size) }
    }

    private fun hostOf(u: String): String = try { Uri.parse(u).host?.removePrefix("www.") ?: u } catch (e: Exception) { u }

    // ---------- address bar ----------

    /** The saved star: the accent, a little softer in light mode where the full amber is harsh. */
    private val starC: Int get() = if (light && !priv && skin == null) 0xFFE3A94A.toInt() else accent

    private fun paintStar() {
        starBtn.setImageResource(if (starSaved) R.drawable.ic_star_on else R.drawable.ic_star)
        starBtn.setColorFilter(if (starSaved) starC else inkC)
        starBtn.contentDescription = if (starSaved) "Edit this saved link" else "Save to KlickDock"
    }

    /** Asks the library whether this page is saved, and shows the star filled or not. */
    fun starAgain() = refreshStar()
    private var starState = "none"   // what the library said: none, saved or later
    private val starLate = Runnable { paintStar() }

    private fun refreshStar(tries: Int = 0) {
        val url = starFor
        if (url.isEmpty() || priv) return
        act.saveInfo(url) { st, id ->
            if (url != starFor) return@saveInfo
            // the library page wasn't ready to answer (just started or busy), so ask again shortly instead of leaving the star unlit
            if (st == "err") { if (tries < 4) starBtn.postDelayed({ refreshStar(tries + 1) }, 700L * (tries + 1)); return@saveInfo }
            val on = st != "none"
            removeCallbacks(starLate)
            starSaved = on; starId = id; starState = st
            paintStar()
        }
    }

    /** The page's real address, worked out from a translated one (proza-ru.translate.goog becomes proza.ru), or null if the page isn't translated. */
    private fun untranslated(u: String): String? {
        val uri = try { Uri.parse(u) } catch (e: Exception) { return null }
        val h = uri.host ?: return null
        if (!h.endsWith(".translate.goog")) return null
        val orig = h.removeSuffix(".translate.goog").replace("--", "\u0000").replace("-", ".").replace("\u0000", "-")
        val q = (uri.queryParameterNames ?: emptySet()).filter { !it.startsWith("_x_tr_") && it != "googsrc" }
            .joinToString("&") { k -> (uri.getQueryParameters(k)).joinToString("&") { v -> Uri.encode(k) + "=" + Uri.encode(v) } }
        return "https://" + orig + (uri.encodedPath ?: "/") + (if (q.isNotEmpty()) "?$q" else "")
    }

    private fun startTranslate(t: Tab, lang: String) {
        t.trLang = lang; t.trHost = hostOf(t.web.url ?: t.url); t.trFrom = ""; t.trFails = 0
        act.toast("Translating with Google Translate")
        updateNav()
        translateStep(t, ++t.trRun)
    }

    private fun stopTranslate(t: Tab) {
        t.trLang = null; t.trRun++
        t.web.evaluateJavascript("window.__kdT&&__kdT.restore()", null)
        updateNav()
    }

    /** One batch: take text from the page, translate it off the main thread, put it back, then look for more. Text a page adds later is picked up too. */
    private fun translateStep(t: Tab, run: Int) {
        val lang = t.trLang ?: return
        if (run != t.trRun || !(normalTabs.contains(t) || privateTabs.contains(t))) return
        val again = { wait: Long -> postDelayed({ translateStep(t, run) }, wait); Unit }
        if (t !== current || !isOpen) { again(1500L); return }   // nothing is sent for a tab that isn't being looked at
        t.web.evaluateJavascript(PageTranslate.JS + ";__kdT.collect()") { r ->
            val texts = try { val a = org.json.JSONArray(r); (0 until a.length()).map { a.getString(it) } } catch (e: Exception) { emptyList<String>() }
            if (run != t.trRun) return@evaluateJavascript
            if (texts.isEmpty()) { again(1500L); return@evaluateJavascript }
            Thread {
                val res = PageTranslate.translate(texts, lang)
                post {
                    if (run != t.trRun) return@post
                    if (res != null) {
                        t.trFails = 0
                        if (t.trFrom.isEmpty()) t.trFrom = res.from
                        t.web.evaluateJavascript("window.__kdT&&__kdT.apply(" + org.json.JSONArray(res.texts).toString() + ")") { translateStep(t, run) }
                    } else if (++t.trFails < 3) again(3000L)
                    else if (t.trFrom.isNotEmpty()) { t.trFails = 0; again(15000L) }   // part of it is translated, so Undo stays and the rest is tried later
                    else { t.trLang = null; act.toast("Couldn’t translate this page"); updateNav() }
                }
            }.start()
        }
    }

    /** True only when the page says it is in another language than the phone. No language given, or the same base language (en-GB and en-US match), keeps the button hidden. */
    private fun pageNeedsTranslate(t: Tab?, pageUrl: String): Boolean {
        t ?: return false
        val l = t.pageLang?.takeIf { t.langUrl == pageUrl } ?: return false
        fun base(x: String): String { val b = x.trim().lowercase().replace('_', '-').substringBefore('-'); return when (b) { "iw" -> "he"; "in" -> "id"; "ji" -> "yi"; else -> b } }
        val page = base(l)
        if (page.length < 2 || page == "x" || page == "und") return false
        return page != base(java.util.Locale.getDefault().language)
    }
    /** Reads the page's language (html lang, then the content-language meta, then og:locale) once it has loaded and refreshes the button. */
    private fun readPageLang(t: Tab, view: WebView, url: String) {
        view.evaluateJavascript("(function(){try{var d=document.documentElement,l=d&&d.getAttribute('lang');if(!l){var m=document.querySelector('meta[http-equiv=\"content-language\" i]');l=m&&m.content}if(!l){var o=document.querySelector('meta[property=\"og:locale\"]');l=o&&o.content}var s=(document.body&&document.body.innerText||'').slice(0,3000),L=(s.match(/[A-Za-z\\u00C0-\\u024F]/g)||[]).length,T=[['ja',/[\\u3040-\\u30FF]/g],['zh',/[\\u4E00-\\u9FFF]/g],['ru',/[\\u0400-\\u04FF]/g],['ko',/[\\uAC00-\\uD7AF]/g],['ar',/[\\u0600-\\u06FF]/g],['he',/[\\u0590-\\u05FF]/g],['th',/[\\u0E00-\\u0E7F]/g],['el',/[\\u0370-\\u03FF]/g],['hi',/[\\u0900-\\u097F]/g]],b='',n=0;for(var i=0;i<T.length;i++){var c=(s.match(T[i][1])||[]).length;if(T[i][0]=='ja'&&c>=5){b='ja';n=c;break}if(c>n){n=c;b=T[i][0]}}if(n>=20&&n>L&&(!l||/^en/i.test(l)))return b;return (l||'')+''}catch(e){return ''}})()") { r ->
            val v = (r ?: "").trim().trim('"').trim()
            t.pageLang = v.ifEmpty { null }; t.langUrl = url
            if (t === current) updateNav()
        }
    }
    private fun translateTap() {
        val t = current ?: return
        val url = starFor.ifEmpty { return }
        if (isBank(hostOf(url), t.priv)) return
        val phone = java.util.Locale.getDefault().language.ifEmpty { "en" }
        val lang = if (phone == "zh") "zh-CN" else phone
        val cur = t.trLang
        if (cur == null) {
            // a page still open through Google's old translated copy goes back to the real site and is translated there
            val orig = untranslated(url)
            if (orig == null) { startTranslate(t, lang); return }
            t.trLang = lang; t.trHost = hostOf(orig); t.trFrom = ""; t.trFails = 0
            go(orig)
            return
        }
        // already translated: the same options as Chrome's translate bar
        fun nameOf(c: String) = java.util.Locale.forLanguageTag(c).getDisplayLanguage(java.util.Locale.ENGLISH).ifEmpty { c }
        translatePopup((if (t.trFrom.isEmpty()) "Detected language" else nameOf(t.trFrom)) + " to " + nameOf(cur), t, cur)
    }

    /** Like Chrome's translate bar: an icon, "Page translated" with the languages, an Undo button, and the options with icons. */
    private fun translatePopup(sub: String, t: Tab, cur: String) {
        var pw: android.widget.PopupWindow? = null
        val soft = (accent and 0x00FFFFFF) or 0x33000000
        val col = LinearLayout(context)
        col.orientation = LinearLayout.VERTICAL
        fun tv(t: String, sz: Float, c: Int, bold: Boolean = false) = android.widget.TextView(context).also { it.text = t; it.textSize = sz; it.setTextColor(c); if (bold) it.setTypeface(null, Typeface.BOLD) }
        fun icon(res: Int, c: Int, pad: Int = 0) = ImageView(context).also { it.setImageResource(res); it.setColorFilter(c); it.setPadding(pad, pad, pad, pad) }
        val head = LinearLayout(context)
        head.orientation = LinearLayout.HORIZONTAL; head.gravity = Gravity.CENTER_VERTICAL; head.setPadding(dp(14), dp(14), dp(12), dp(14))
        val tile = icon(R.drawable.ic_translate, accentInk, dp(9))
        tile.background = GradientDrawable().also { it.cornerRadius = dp(12).toFloat(); it.setColor(soft) }
        head.addView(tile, LinearLayout.LayoutParams(dp(42), dp(42)).also { it.rightMargin = dp(12) })
        val tx = LinearLayout(context); tx.orientation = LinearLayout.VERTICAL
        tx.addView(tv("Page translated", 16f, inkC, true)); tx.addView(tv(sub, 13f, mutedC))
        head.addView(tx, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val undo = tv("Undo", 14f, accentInk, true)
        undo.gravity = Gravity.CENTER; undo.setPadding(dp(14), dp(8), dp(14), dp(8))
        undo.background = GradientDrawable().also { it.cornerRadius = dp(14).toFloat(); it.setColor(soft) }
        undo.setOnClickListener { pw?.dismiss(); stopTranslate(t) }
        head.addView(undo)
        col.addView(head)
        fun option(ic: Int, label: String, run: () -> Unit) {
            col.addView(View(context).also { it.setBackgroundColor(ctlC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            val r = LinearLayout(context)
            r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL; r.setPadding(dp(14), 0, dp(10), 0)
            r.background = ripple(Color.TRANSPARENT)
            r.addView(icon(ic, accentInk), LinearLayout.LayoutParams(dp(22), dp(22)).also { it.rightMargin = dp(14) })
            r.addView(tv(label, 15f, inkC), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(icon(R.drawable.ic_chevron, mutedC), LinearLayout.LayoutParams(dp(22), dp(22)))
            r.setOnClickListener { pw?.dismiss(); run() }
            col.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        }
        option(R.drawable.ic_eye, "Show original") { stopTranslate(t) }
        option(R.drawable.ic_globe, "Translate to another language") { translateLanguages(t, cur) }
        val frame = FrameLayout(context)
        frame.background = GradientDrawable().also { it.cornerRadius = dp(18).toFloat(); it.setColor(sheetC); it.setStroke(dp(1), ctlC) }
        frame.clipToOutline = true; frame.elevation = dp(10).toFloat()
        frame.addView(col)
        val clear = accent and 0x00FFFFFF   // the gold line every menu has
        frame.addView(View(context).also { it.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(clear, accent, accent, clear)) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).also { lp -> lp.gravity = Gravity.TOP })
        val sw = rightEdge()
        val w = minOf(dp(320), sw - dp(24))
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val p = android.widget.PopupWindow(frame, w, frame.measuredHeight, true)
        p.isOutsideTouchable = true; p.setBackgroundDrawable(null); p.elevation = dp(10).toFloat()
        pw = p; transPw = p
        val loc = IntArray(2); translateBtn.getLocationOnScreen(loc)
        val x = (loc[0] + translateBtn.width - w).coerceIn(dp(8), sw - w - dp(8))
        p.showAtLocation(act.window.decorView, Gravity.NO_GRAVITY, x, loc[1] + translateBtn.height + dp(6))
    }

    private fun flag(code: String) = when (code) {
        "en" -> R.drawable.flag_en; "es" -> R.drawable.flag_es; "fr" -> R.drawable.flag_fr; "de" -> R.drawable.flag_de
        "it" -> R.drawable.flag_it; "pt" -> R.drawable.flag_pt; "nl" -> R.drawable.flag_nl; "pl" -> R.drawable.flag_pl
        "ru" -> R.drawable.flag_ru; "uk" -> R.drawable.flag_uk; "tr" -> R.drawable.flag_tr; "ar" -> R.drawable.flag_ar
        "hi" -> R.drawable.flag_hi; "zh-CN" -> R.drawable.flag_zh; "ja" -> R.drawable.flag_ja; "ko" -> R.drawable.flag_ko
        else -> 0
    }

    private fun translateLanguages(t: Tab, cur: String) {
        val codes = listOf("en", "es", "fr", "de", "it", "pt", "nl", "pl", "ru", "uk", "tr", "ar", "hi", "zh-CN", "ja", "ko")
        showThemedMenu(translateBtn, true, codes.map { c ->
            val n = java.util.Locale.forLanguageTag(c).getDisplayLanguage(java.util.Locale.ENGLISH).ifEmpty { c }
            MItem(n, side = if (c == cur) "\u2713" else null, pic = flag(c), bare = true) { stopTranslate(t); startTranslate(t, c) }
        }, "Translate to", tiles = true)
    }

    private fun starTap() {
        val t = current ?: return
        val url = starFor.ifEmpty { return }
        if (priv) { act.savePrivateLink(url, t.title); return }
        if (starSaved && starId.isNotEmpty()) { act.editLinkFromBrowser(starId); return }
        act.saveToDock(url, t.title)
        // the save is answered a moment later, so look again after it has landed
        starBtn.postDelayed({ refreshStar() }, 600)
        starBtn.postDelayed({ refreshStar() }, 1500)
    }

    private fun showAddress() {
        if (address.hasFocus() && !keepKeys) return
        val u = current?.url ?: ""
        val was = filling
        filling = was || keepKeys   // the new tab's address isn't something being typed
        address.setText(if (u.isEmpty()) "" else if (u.startsWith("https://")) u.removePrefix("https://").removePrefix("www.").trimEnd('/') else u.trimEnd('/'))
        filling = was
    }

    private fun toUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty()) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(t)) return t
        val hostPart = t.substringBefore('/').substringBefore('?')
        val isIp = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$").matches(hostPart)
        if (isIp || hostPart.startsWith("localhost")) return "http://$t"
        // a device on your own network, like nas:8080
        if (Regex("^[a-zA-Z][a-zA-Z0-9-]*:\\d{1,5}$").matches(hostPart)) return "http://$t"
        // an email address or a plain number is something to search for, no site is called that
        val find = Regex("^[^\\s@/]+@[^\\s@/]+$").matches(t) || Regex("^[\\d.,]+$").matches(hostPart)
        if (find) return act.searchUrl.replace("%s", Uri.encode(t))
        if (!t.contains(' ') && hostPart.contains('.')) return "https://$t"
        return act.searchUrl.replace("%s", Uri.encode(t))
    }

    /** What the speech recogniser heard: it goes in the address bar and is opened or searched at once. */
    fun voiceResult(text: String) {
        if (text.isBlank()) return
        address.setText(text)
        go(text)
    }

    private fun go(text: String) {
        val u = toUrl(text) ?: return
        val t = current ?: return
        hideSuggest()
        address.clearFocus()
        hideKeyboard()
        val c = cleanUrl(t, u)
        t.url = c
        val bare = !Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(text.trim()) && c.startsWith("https://")
        t.bareHttps = if (bare) c else null
        t.bareHttp = if (bare) "http://" + c.removePrefix("https://") else null
        t.loaded = true
        t.retries = 0
        awaitIcon(t, c)
        t.web.loadUrl(c, privacyHeaders())
        showAddress()
        updateNav()
    }

    /** The web address to try again: where the load started, never the error page's own data: address. */
    private fun retryAddr(t: Tab): String = t.firstUrl.takeIf { it.startsWith("http") } ?: t.url

    private fun reloadOrStop() {
        val t = current ?: return
        if (progress.visibility == View.VISIBLE) t.web.stopLoading() else refresh(t)
    }

    private fun showPull(a: Float) {
        if (pullSpin.parent == null) content.addView(pullSpin, FrameLayout.LayoutParams(pullSpin.size, pullSpin.size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        pullSpin.colours(pillC, edgeC, accent)
        pullSpin.pull(a)
    }

    /** Loads the tab's page again, from the reload button or from pulling the page down. */
    private fun refresh(t: Tab) {
        if ((t.errorShown || t.errGen != null) && t.url.startsWith("http")) { t.errorShown = false; t.errGen = null; go(retryAddr(t)) } else if (t.loaded && t.web.url != null) {
            // a real refresh: fetch the page and its pictures again, and show it happening
            reloadBtn.animate().rotationBy(360f).setDuration(450).start()
            barsAway(false)
            progress.progress = 8; progress.visibility = View.VISIBLE
            t.web.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            // load the address the same way the address bar does, since that is the path known to work on every site
            t.retries = 0
            t.web.loadUrl(cleanUrl(t, t.web.url ?: t.url), privacyHeaders())
        } else { t.loaded = false; loadIfNeeded(t) }
    }

    private fun curEngine(): Eng = engines.firstOrNull { it.url == act.searchUrl } ?: engines[0]

    // Paste, copy and so on in the app's own menu instead of Android's floating bar
    private fun showEditMenu() {
        hideSuggest()   // the suggestions would sit behind the menu
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = try { cm.primaryClip?.getItemAt(0)?.coerceToText(act)?.toString() ?: "" } catch (e: Exception) { "" }
        val a = minOf(address.selectionStart, address.selectionEnd).coerceAtLeast(0)
        val b = maxOf(address.selectionStart, address.selectionEnd).coerceAtLeast(0)
        val items = ArrayList<MItem>()
        // the selection is read again when an item is tapped, because the handles can be dragged while the menu is open
        fun live(): Pair<Int, Int> = minOf(address.selectionStart, address.selectionEnd).coerceAtLeast(0) to maxOf(address.selectionStart, address.selectionEnd).coerceAtLeast(0)
        if (b > a) {
            items.add(MItem("Cut") { val (x, y) = live(); if (y > x) { cm.setPrimaryClip(android.content.ClipData.newPlainText("", address.text.substring(x, y))); address.text.delete(x, y) } })
            items.add(MItem("Copy") { val (x, y) = live(); if (y > x) cm.setPrimaryClip(android.content.ClipData.newPlainText("", address.text.substring(x, y))) })
        }
        items.add(MItem("Paste", null, clip.isNotEmpty()) { val (x, y) = live(); address.text.replace(x, y, clip) })
        if (address.text.isNotEmpty() && !(a == 0 && b == address.text.length)) items.add(MItem("Select all") { address.selectAll() })   // not offered when everything is already selected
        // the menu sits under the middle of the selected text, or the cursor when nothing is selected
        val lay = address.layout
        var box: android.graphics.Rect? = null
        if (lay != null) {
            val xy = IntArray(2); address.getLocationOnScreen(xy)
            val base = xy[0] + address.totalPaddingLeft - address.scrollX
            val x1 = base + lay.getPrimaryHorizontal(a).toInt()
            val x2 = base + lay.getPrimaryHorizontal(b).toInt()
            box = android.graphics.Rect(minOf(x1, x2), xy[1], maxOf(x1, x2), xy[1] + address.height)
        }
        val sig = items.joinToString("|") { it.label + it.enabled }
        editSig = sig
        // whatever edit menu is already up is taken away once the new one is showing, so two can never stack (the phone can ask for the menu again while a handle is dragged)
        val prev: android.widget.PopupWindow? = editPw
        showThemedMenu(address, false, items, null, false, true, box, true)
        editPw = menuPw
        editXY[0] = menuLastXY[0]; editXY[1] = menuLastXY[1]
        if (prev != null && prev !== menuPw) { try { prev.animationStyle = 0; prev.update(); prev.dismiss() } catch (e: Exception) { } }
    }

    // the cut and copy menu follows the selection while the handles are dragged: it is drawn again under the new selection, with the items that fit it
    private var editPw: android.widget.PopupWindow? = null
    private fun refreshEditMenu(): Unit {
        val old: android.widget.PopupWindow? = editPw
        if (old != null && old.isShowing && address.hasFocus()) {
            menuQuick = true
            showEditMenu()
            val np: android.widget.PopupWindow? = editPw
            if (np != null && np !== old) {
                // the menu slides back in under the new selection once the handle is let go
                val v: View = np.contentView
                v.alpha = 0f; v.translationY = -dp(8).toFloat()
                v.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
    }
    // while a handle is being dragged the menu tucks away, like Firefox, and comes back when the selection settles
    private fun hideEditMenuForDrag(): Unit {
        val v: View? = editPw?.contentView
        if (v != null) v.animate().alpha(0f).translationY(-dp(8).toFloat()).setDuration(90).start()
    }
    private val editXY = IntArray(2)
    private var editSig = ""
    private val editRefresh: Runnable = Runnable { refreshEditMenu() }

    private fun showEngineMenu() {
        val cur = curEngine()
        showThemedMenu(engBtn, false, engines.map { e -> MItem(e.name, side = if (e.key == cur.key) "\u2713" else null, pic = e.pic) { act.chooseEngine(e.key, e.url); updateNav() } }, "Search with", tiles = true)
    }

    private fun updateNav() {
        updateTopGap()
        val w = current?.web
        val blank = current != null && current!!.url.isEmpty() && w?.url == null
        val typing = address.hasFocus()
        syncAddrBtns()
        val phone = resources.configuration.screenWidthDp < 600
        maskBtn.visibility = if (phone && (typing || !priv)) View.GONE else View.VISIBLE   // on a phone only the search engine button stays beside the address while typing
        if (oneBar()) (if (typing && phone) View.GONE else View.VISIBLE).let { downBtn.visibility = it; tabsBtn.visibility = it }
        moreBtn.visibility = if (typing && phone && moreBtn.parent === bar) View.GONE else View.VISIBLE   // only a phone needs the room while typing, bigger screens keep the menu button
        val pageUrl = current?.let { t -> listOf(t.web.url, t.url).firstOrNull { it != null && it.startsWith("http") } } ?: ""
        starBtn.visibility = if (!typing && pageUrl.isNotEmpty()) View.VISIBLE else View.GONE
        translateBtn.visibility = if (!typing && pageUrl.isNotEmpty() && !hostOf(pageUrl).startsWith("translate.google") && !isBank(hostOf(pageUrl), current?.priv == true) && (current?.trLang != null || hostOf(pageUrl).endsWith(".translate.goog") || pageNeedsTranslate(current, pageUrl))) View.VISIBLE else View.GONE
        translateBtn.setColorFilter(if (current?.trLang != null) accent else inkC)
        if (pageUrl != starFor) {
            starFor = pageUrl; starSaved = false; starId = ""; starState = "none"
            // between two saved pages the star would go hollow and fill again, so it is left as it looks until the library has answered
            removeCallbacks(starLate)
            if (pageUrl.isEmpty() || priv) paintStar() else { postDelayed(starLate, 150L); refreshStar() }
        }
        siteIcon.visibility = if (!typing && pageUrl.isNotEmpty()) View.VISIBLE else View.GONE
        shieldBtn.visibility = siteIcon.visibility
        shieldLine.visibility = siteIcon.visibility
        val shieldHost = hostOf(pageUrl)
        val blocking = adsOn && !humanCheckHost(shieldHost) && !siteOff(shieldHost, current?.priv == true) && !isBank(shieldHost, current?.priv == true)
        shieldBtn.setImageResource(if (blocking) R.drawable.ic_shield_on else R.drawable.ic_shield_off)
        shieldBtn.setColorFilter(if (blocking) accent else (mutedC and 0x00FFFFFF) or 0xA0000000.toInt())
        shieldBtn.contentDescription = if (blocking) "Shield is on" else "Shield is off for this page"
        shieldLine.setBackgroundColor(splitC)
        val ic = current?.let { t -> iconOf(t, hostOf(pageUrl)) }
        if (ic != null) { siteIcon.clearColorFilter(); siteIcon.setImageBitmap(softIcon(backed(ic))) }
        else { siteIcon.setImageResource(R.drawable.ic_lock); siteIcon.setColorFilter(if (pageUrl.startsWith("https")) mutedC else 0xFFE5484D.toInt()) }
        // Banking mode shows a white padlock on a green round badge in place of the site's icon
        val bankPage = pageUrl.startsWith("https") && isBank(hostOf(pageUrl), current?.priv == true)
        if (bankPage) { siteIcon.setImageResource(R.drawable.ic_lock); siteIcon.setColorFilter(0xFFFFFFFF.toInt()) }
        siteIcon.background = if (bankPage) android.graphics.drawable.InsetDrawable(GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(0xFF2E9E57.toInt()); it.setSize(dp(28), dp(28)) }, dp(6), dp(6), dp(6), dp(6)) else null
        dp(if (bankPage) 15 else 11).let { siteIcon.setPadding(it, it, it, it) }
        siteIcon.contentDescription = if (bankPage) "Banking mode is on" else "Site"
        // the site's icon moves along to make room for the shield, a little further for the wider Banking mode badge
        (siteIcon.layoutParams as FrameLayout.LayoutParams).let { lp -> val want = if (shieldBtn.visibility != View.VISIBLE) 0 else dp(if (bankPage) 38 else 35); if (lp.leftMargin != want) { lp.leftMargin = want; siteIcon.layoutParams = lp } }
        val nav = if (blank || typing) View.GONE else View.VISIBLE
        backBtn.visibility = nav; fwdBtn.visibility = nav
        val railReload = reloadBtn.parent === railBox   // on the rail it only greys out, so the buttons under the tabs don't jump
        reloadBtn.visibility = if (railReload) View.VISIBLE else nav
        reloadBtn.isEnabled = !(railReload && blank)
        reloadBtn.alpha = if (railReload && blank) 0.35f else 1f
        engBtn.visibility = if (blank || typing) View.VISIBLE else View.GONE
        startViews[if (priv) 0 else 1]?.visibility = View.INVISIBLE
        startView?.let { sv -> if (blank) { sv.visibility = View.VISIBLE; if (content.indexOfChild(sv) != content.childCount - 1) sv.bringToFront() }   // a new tab's page view can be added after it and hide it, so it is brought up again
            if (blank) { startHeld = null; startCount(sv) }
             else hideStart(sv) }
        engBtn.text = "▾"
        act.getDrawable(curEngine().pic)?.let { d -> d.setBounds(0, 0, dp(20), dp(20)); engBtn.setCompoundDrawablesRelative(d, null, null, null) }
        engBtn.compoundDrawablePadding = dp(5)
        engBtn.setTextColor(accent)
        engBtn.background = GradientDrawable().also {   // rounded and outlined to sit inside the address bar's end, a shade lighter than the bar so it can be seen
            it.cornerRadius = dp(100).toFloat()
            it.setColor(if (priv) (if (light) 0xFFF4F1FC.toInt() else 0xFF57487F.toInt()) else skin?.lifted ?: (if (light) 0xFFF9F7F2.toInt() else 0xFF353B49.toInt()))
            it.setStroke(dp(3) / 2, if (priv && !light) 0xFF705CA8.toInt() else edgeC)
        }
        address.setPadding(if (blank || typing) dp(66) else if (siteIcon.visibility == View.VISIBLE) dp(if (siteIcon.background != null) 79 else 73) else dp(14), 0, if (typing) dp(40) else if (translateBtn.visibility == View.VISIBLE) dp(60) else if (starBtn.visibility == View.VISIBLE) dp(20) else dp(14), 0)   // under a button the text runs on into its fade
        address.invalidate()
        backBtn.isEnabled = current?.let { backSteps(it) != 0 || openerOf(it) != null } ?: false   // faded and no tap flash when there is nowhere to go
        fwdBtn.isEnabled = w != null && w.canGoForward()
        backBtn.alpha = if (backBtn.isEnabled) 1f else 0.35f
        fwdBtn.alpha = if (fwdBtn.isEnabled) 1f else 0.35f
        reloadBtn.setImageResource(if (progress.visibility == View.VISIBLE) R.drawable.ic_close else R.drawable.ic_reload)
    }

    private fun startCount(sv: WebView) {
        sv.evaluateJavascript("var e=document.getElementById('shc');if(e)e.textContent='" + startWords() + "'", null)
    }
    private fun startWords(): String { Shield.flush(); val n = Shield.week(); return if (n == 0L) "Shield is on" else "$n blocked this week" }

    private var startHeld: Tab? = null   // the tab the start page is making way for
    /** A page that has been out of sight takes a few frames to draw again, so the start page stays over it until then. */
    private fun hideStart(sv: WebView) {
        val t = current
        if (t == null || !t.painted || !isOpen || sv.visibility != View.VISIBLE) { startHeld = null; sv.visibility = View.GONE; return }
        if (startHeld === t) return
        startHeld = t
        fun go() { if (startHeld === t) { startHeld = null; if (t === current) sv.visibility = View.GONE } }
        t.web.postVisualStateCallback(0L, object : WebView.VisualStateCallback() { override fun onComplete(requestId: Long) { sv.postDelayed({ go() }, 32L) } })
        sv.postDelayed({ go() }, 250L)   // never left up, even if the page doesn't answer
    }

    private var noMenuUntil = 0L
    private var navDrawnAt = 0L

    private fun showKeyboard() {
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(address, 0)
    }

    private fun hideKeyboard() {
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    }

    private fun keysUp(): Boolean {
        val root = act.window.decorView
        if (android.os.Build.VERSION.SDK_INT >= 30) return root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
        val seen = android.graphics.Rect()
        root.getWindowVisibleDisplayFrame(seen)
        return root.height - seen.bottom > dp(150)
    }

    /** Tapping the page leaves the address bar but not the keyboard, so it is closed unless there is something to type into. */
    private fun dropIdleKeys() {
        if (!isOpen || address.hasFocus() || !keysUp()) return
        val f = act.currentFocus
        if (f is android.widget.EditText) return
        if (f !is WebView) { hideKeyboard(); return }
        f.evaluateJavascript("(function(){var e=document.activeElement;while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;" +
            "return !!e&&(e.isContentEditable||e.tagName==='TEXTAREA'||e.tagName==='IFRAME'||" +
            "e.tagName==='INPUT'&&!/^(button|submit|reset|checkbox|radio|range|color|file|image)$/i.test(e.type))})()") { typing ->
            if (typing == "false" && !address.hasFocus()) hideKeyboard()
        }
    }

    private var keysWaiting = false
    /** Closes the keyboard and runs this once it has gone. A second tap while waiting does nothing. */
    private fun afterKeys(run: () -> Unit) {
        if (keysWaiting) return
        keysWaiting = true
        var done = false
        val go = Runnable {
            if (!done) {
                done = true
                if (android.os.Build.VERSION.SDK_INT >= 30) setWindowInsetsAnimationCallback(null)
                keysWaiting = false
                if (isOpen) run()
            }
        }
        // where the phone says when the keyboard has finished sliding, that is used. The timer is the backstop
        if (android.os.Build.VERSION.SDK_INT >= 30) setWindowInsetsAnimationCallback(object : android.view.WindowInsetsAnimation.Callback(android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(insets: android.view.WindowInsets, running: MutableList<android.view.WindowInsetsAnimation>): android.view.WindowInsets = insets
            override fun onEnd(animation: android.view.WindowInsetsAnimation) {
                if (animation.typeMask and android.view.WindowInsets.Type.ime() != 0 && !keysUp()) post(go)
            }
        })
        hideKeyboard()
        val until = android.os.SystemClock.uptimeMillis() + 600
        fun look() {
            if (done) return
            if (keysUp() && android.os.SystemClock.uptimeMillis() < until) { postDelayed({ look() }, 16L); return }
            // the keyboard is still sliding out when the phone first says it has gone
            postDelayed(go, 220L)
        }
        postDelayed({ look() }, 16L)
    }

    /** Leaving the address bar hands the keyboard to the page for a moment, which redraws it with a number row before it goes.
     *  So while the keyboard is up it closes first, with the address bar still holding it, and then this runs. */
    private fun afterTyping(run: () -> Unit) {
        if (address.hasFocus() && keysUp()) { hideSuggest(); afterKeys { address.clearFocus(); run() } } else run()
    }

    private var keepKeys = false
    /** A tab tapped while the address is being typed shows at once. The address bar holds on to the keyboard until it has gone, then lets go. */
    private fun pickTab(t: Tab) {
        if (!address.hasFocus() || !keysUp()) { select(t); return }
        hideSuggest()
        keepKeys = true
        select(t)
        keepKeys = false
        afterKeys { address.clearFocus(); current?.web?.requestFocus() }
    }

    private var eatTouch = false
    /** A tap on the page while the address is being typed only closes the keyboard and the dropdown, as in Chrome. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downAt = ev.downTime
            val w = current?.web
            eatTouch = false
            if (w != null && address.hasFocus() && keysUp()) {
                val at = IntArray(2)
                w.getLocationOnScreen(at)
                eatTouch = ev.rawX >= at[0] && ev.rawX < at[0] + w.width && ev.rawY >= at[1] && ev.rawY < at[1] + w.height
                if (eatTouch) { hideSuggest(); afterTyping {} }
            }
        }
        return if (eatTouch) true else super.dispatchTouchEvent(ev)
    }

    // ---------- back ----------

    fun handleBack() {
        if (customView != null) { leaveFullscreen(); return }
        // menus that leave the keyboard alone (cut and copy, password fill) don't get the Back press themselves
        menuPw?.let { if (it.isShowing) { it.dismiss(); return } }
        if (cards?.landed == true) dropCards()   // the page is open already, so Back is for the page
        if (cards != null) { closeCards(); return }
        if (listShown) { hideAf(); return }
        if (address.hasFocus()) { address.clearFocus(); hideKeyboard(); return }
        if (findBar.visibility == View.VISIBLE) { closeFind(); return }
        val t = current
        if (t == null || !stepBack(t)) hide()
    }

    /** How far back the last page that worked is, 0 when there is none. An error page sits on top of the address that failed, and going back to that address would only fail again. */
    private fun backSteps(t: Tab): Int {
        if (!t.web.canGoBack()) return 0
        return try {
            val l = t.web.copyBackForwardList()
            fun own(u: String) = u.isEmpty() || u.startsWith("about:") || u.startsWith("data:")
            fun at(i: Int) = l.getItemAtIndex(i)?.url ?: ""
            var i = l.currentIndex
            var skip = t.errGen != null || own(at(i))   // on an error page now
            i--
            while (i >= 0) {
                val u = at(i)
                if (own(u)) skip = true
                else if (skip && (u in t.failed || u == t.url)) skip = false
                else break
                i--
            }
            if (i < 0) 0 else i - l.currentIndex
        } catch (e: Exception) { -1 }
    }

    private fun openerOf(t: Tab): Tab? = t.opener?.takeIf { it !== t && tabs.contains(it) }

    /** One step back: an earlier page, or else the tab this one was opened from. False when there is neither. */
    private fun stepBack(t: Tab): Boolean {
        val n = backSteps(t)
        if (n != 0) { t.web.goBackOrForward(n); return true }
        val from = openerOf(t) ?: return false
        select(from)
        closeTabNow(t, true)
        return true
    }

    // ---------- find in page ----------

    private fun buildFindBar() {
        findBar.orientation = LinearLayout.HORIZONTAL
        findBar.gravity = Gravity.CENTER_VERTICAL
        findBar.setPadding(dp(8), dp(4), dp(4), dp(4))
        findBar.visibility = View.GONE
        findBox.setSingleLine(true)
        findBox.hint = "Find in page"
        findBox.textSize = 15f
        findBox.setPadding(dp(14), 0, dp(14), 0)
        findBox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        findBox.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        findBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) { }
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString() ?: ""
                if (q.isEmpty()) { findWeb?.clearMatches(); findCount.text = "" } else findWeb?.findAllAsync(q)
            }
        })
        findBox.setOnEditorActionListener { _, _, ev -> if (ev == null || ev.action == KeyEvent.ACTION_DOWN) findWeb?.findNext(true); true }
        findBar.addView(findBox, LinearLayout.LayoutParams(0, dp(40), 1f))
        findCount.textSize = 13f
        findCount.gravity = Gravity.CENTER
        findCount.minWidth = dp(52)
        findBar.addView(findCount, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val up = icon(R.drawable.ic_down, "Previous match") { findWeb?.findNext(false) }
        up.rotation = 180f
        val down = icon(R.drawable.ic_down, "Next match") { findWeb?.findNext(true) }
        val shut = icon(R.drawable.ic_close, "Close find") { closeFind() }
        listOf(up, down, shut).forEach { findBtns.add(it); findBar.addView(it, LinearLayout.LayoutParams(dp(44), dp(44))) }
        column.addView(findBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun styleFind() {
        findBar.setBackgroundColor(addrRowC)
        findBox.setTextColor(inkC); findBox.setHintTextColor(mutedC)
        typeColours(findBox)
        findBox.background = GradientDrawable().also { it.cornerRadius = dp(20).toFloat(); it.setColor(addrBoxC); it.setStroke(dp(3) / 2, edgeC) }
        findCount.setTextColor(mutedC)
        findBtns.forEach { it.setColorFilter(inkC); it.background = ripple(0) }
    }

    private fun openFind() {
        val w = current?.web ?: return
        findWeb = w
        w.setFindListener { at, n, done -> if (done) findCount.text = if (findBox.text.isEmpty()) "" else if (n == 0) "0/0" else (at + 1).toString() + "/" + n }
        styleFind()
        barsAway(false)
        findBar.visibility = View.VISIBLE
        barsFitSoon(60L)
        findBox.setText("")
        findBox.requestFocus()
        findBox.post { (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(findBox, 0) }
    }

    private fun closeFind() {
        if (findBar.visibility != View.VISIBLE) return
        findWeb?.let { try { it.clearMatches(); it.setFindListener(null) } catch (e: Exception) { } }
        findWeb = null
        hideKeyboard()
        findBox.clearFocus()
        findBar.visibility = View.GONE
        barsFitSoon(60L)
    }

    private fun printPage(t: Tab) {
        try {
            val name = t.title.ifEmpty { hostOf(t.url) }.ifEmpty { "Page" }.take(80)
            (act.getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager).print(name, t.web.createPrintDocumentAdapter(name), android.print.PrintAttributes.Builder().build())
        } catch (e: Exception) { flash("Printing isn\u2019t available here") }
    }

    // ---------- bookmarks and history ----------

    private fun showPlaces(startHistory: Boolean) {
        act.bookmarks { json -> placesSheet(startHistory, json) }
    }

    private fun placesSheet(startHistory: Boolean, bookmarks: String) {
        val ctx = ContextThemeWrapper(act, dialogThemeRes)
        val body = LinearLayout(ctx)
        body.orientation = LinearLayout.VERTICAL
        var onHistory = startHistory
        var shown = 100
        var dlg: android.app.Dialog? = null
        val tabsRow = LinearLayout(ctx)
        tabsRow.orientation = LinearLayout.HORIZONTAL
        val find = field(ctx, "Search")
        val list = LinearLayout(ctx)
        list.orientation = LinearLayout.VERTICAL

        fun entry(url: String, title: String, sub: String, remove: (() -> Unit)?): View {
            val r = LinearLayout(ctx)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(8), dp(7), dp(2), dp(7))
            r.background = softRipple()
            val host = hostOf(url)
            val hue = hueByUrl[url] ?: hueByHost[host] ?: (((host.hashCode() % 360) + 360) % 360f)
            r.addView(pageMark(ctx, url, (host.firstOrNull { it.isLetterOrDigit() } ?: 'K').uppercase(), Color.HSVToColor(floatArrayOf(hue, if (light) 0.71f else 0.60f, if (light) 0.59f else 0.75f))), LinearLayout.LayoutParams(dp(36), dp(36)).also { it.rightMargin = dp(12) })
            val c = LinearLayout(ctx)
            c.orientation = LinearLayout.VERTICAL
            val a = txt(ctx, title.ifBlank { host }, 15f, inkC); a.maxLines = 1; a.ellipsize = TextUtils.TruncateAt.END
            val b = txt(ctx, sub, 12.5f, mutedC); b.maxLines = 1; b.ellipsize = TextUtils.TruncateAt.END
            c.addView(a); c.addView(b)
            r.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (remove != null) {
                val x = ImageButton(ctx)
                x.setImageResource(R.drawable.ic_close); x.setColorFilter(mutedC); x.background = softRipple()
                x.setPadding(dp(11), dp(11), dp(11), dp(11)); x.scaleType = ImageView.ScaleType.FIT_CENTER
                x.contentDescription = "Remove from history"
                x.setOnClickListener { remove() }
                r.addView(x, LinearLayout.LayoutParams(dp(40), dp(40)))
            }
            r.setOnClickListener { dlg?.dismiss(); go(url) }
            r.setOnLongClickListener { dlg?.dismiss(); if (tabs.size < maxTabs) select(addTab(url, false)) else act.toast("Too many tabs open. Close a few first."); true }
            return r
        }

        var gone: Pair<String, String>? = null   // what Clear history took, until the window closes
        fun fill() {
            list.removeAllViews()
            if (onHistory && gone != null && history.all().isEmpty()) {
                val (pages, seen) = gone!!
                val row = LinearLayout(ctx)
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(dp(4), dp(14), dp(4), dp(14))
                row.addView(txt(ctx, "History cleared", 15f, inkC), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(pill(ctx, "Undo", true, true) {
                    gone = null
                    history.load(pages); suggest.loadVisited(seen)
                    saveHistoryNow(); past.edit().putString("visited", seen).apply()
                    fill()
                })
                list.addView(row)
                return
            }
            val words = find.text.toString().lowercase().trim().split(' ').filter { it.isNotEmpty() }
            fun hit(url: String, title: String): Boolean { val h = (url + " " + title).lowercase(); return words.all { h.contains(it) } }
            var n = 0
            var more = false
            if (onHistory) {
                val day = java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.UK)
                val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
                val today = day.format(java.util.Date())
                val yesterday = day.format(java.util.Date(System.currentTimeMillis() - 86400000L))
                var last = ""
                for (e in history.all()) {
                    if (!hit(e.url, e.title)) continue
                    if (n >= shown) { more = true; break }
                    val d = day.format(java.util.Date(e.time))
                    if (d != last) { last = d; list.addView(section(ctx, if (d == today) "Today" else if (d == yesterday) "Yesterday" else d)) }
                    list.addView(entry(e.url, e.title, clock.format(java.util.Date(e.time)) + "  \u00b7  " + hostOf(e.url)) {
                        history.remove(e); saveHistoryNow()
                        suggest.forget(e.url, history.all().map { it.url }); past.edit().putString("visited", suggest.visitedJson()).apply()
                        fill()
                    })
                    n++
                }
            } else {
                try {
                    val groups = JSONArray(bookmarks)
                    var i = 0
                    while (i < groups.length() && !more) {
                        val g = groups.getJSONObject(i++)
                        val l = g.getJSONArray("l")
                        var headed = false
                        for (j in 0 until l.length()) {
                            val e = l.getJSONArray(j)
                            val url = e.getString(0); val title = e.optString(1)
                            if (!hit(url, title)) continue
                            if (n >= shown) { more = true; break }
                            if (!headed) { headed = true; list.addView(section(ctx, g.optString("n"))) }
                            list.addView(entry(url, title, hostOf(url), null))
                            n++
                        }
                    }
                } catch (e: Exception) { }
            }
            if (n == 0) list.addView(txt(ctx, if (words.isNotEmpty()) "Nothing matches." else if (onHistory) "No history yet." else "No saved links yet. Tap the star in the address bar to save a page.", 14f, mutedC).also { it.setPadding(dp(4), dp(14), dp(4), dp(14)) })
            if (more) list.addView(pill(ctx, "Show more", false, true) { shown += 100; fill() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(10) })
            if (onHistory && history.all().isNotEmpty() && words.isEmpty()) list.addView(pill(ctx, "Clear history", false, true) { gone = history.json() to suggest.visitedJson(); forgotten++; history.clear(); suggest.clearVisited(); past.edit().remove("visited").remove("history").apply(); fill(); toTop(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(10) })
        }

        fun drawTabs() {
            tabsRow.removeAllViews()
            listOf("Bookmarks" to false, "History" to true).forEach { (label, h) ->
                tabsRow.addView(chip(ctx, label, onHistory == h) { onHistory = h; shown = 100; drawTabs(); fill(); toTop(list) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { if (h) it.leftMargin = dp(8) })
            }
        }

        find.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) { }
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) { shown = 100; fill(); toTop(list) }
        })
        val head = LinearLayout(ctx); head.orientation = LinearLayout.VERTICAL
        head.isFocusableInTouchMode = true   // so the keyboard waits for a tap on the search box
        head.addView(tabsRow)
        head.addView(find, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(10) })
        body.addView(list)
        drawTabs()
        fill()
        dlg = sheet(ctx, "Library", "Tap to open, hold for a new tab", body, null, true, head = head, dock = true)
    }

    // ---------- downloads ----------

    private fun downloads(): JSONArray = try { JSONArray(past.getString("downloads", "[]")) } catch (e: Exception) { JSONArray() }

    /** A file saved from an ordinary tab goes to the top of the list. Private tabs never get here. */
    fun noteDownload(uri: String, name: String, mime: String) {
        val old = downloads()
        val now = JSONArray().put(org.json.JSONObject().put("u", uri).put("n", name).put("m", mime).put("t", System.currentTimeMillis()))
        for (i in 0 until old.length()) { if (now.length() >= 200) break; val e = old.optJSONObject(i) ?: continue; if (e.optString("u") != uri) now.put(e) }
        past.edit().putString("downloads", now.toString()).apply()
    }

    private fun openDownload(uri: String, mime: String): Boolean {
        val u = Uri.parse(uri)
        try { act.contentResolver.openFileDescriptor(u, "r")!!.close() } catch (e: Exception) { act.toast("That file has been moved or deleted"); return false }
        return try {
            act.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) { act.toast("No app on this device can open that file"); false }
    }

    private fun showDownloads() {
        val ctx = ContextThemeWrapper(act, dialogThemeRes)
        val body = LinearLayout(ctx); body.orientation = LinearLayout.VERTICAL
        var dlg: android.app.Dialog? = null
        fun fill() {
            body.removeAllViews()
            val all = downloads()
            val day = java.text.SimpleDateFormat("d MMMM, HH:mm", java.util.Locale.UK)
            for (i in 0 until all.length()) {
                val e = all.optJSONObject(i) ?: continue
                val name = e.optString("n")
                body.addView(listRow(ctx, name.substringAfterLast('.', "?").take(3).uppercase(), accent, name, day.format(java.util.Date(e.optLong("t"))), "Remove from the list", {
                    // a download may have finished since this list was drawn
                    val latest = downloads()
                    val rest = JSONArray()
                    for (j in 0 until latest.length()) { val d = latest.getJSONObject(j); if (d.optString("u") != e.optString("u")) rest.put(d) }
                    past.edit().putString("downloads", rest.toString()).apply()
                    fill()
                }) { if (openDownload(e.optString("u"), e.optString("m"))) dlg?.dismiss() })
            }
            if (all.length() == 0) {
                val icon = ImageView(ctx)
                icon.setImageResource(R.drawable.ic_menu_download); icon.setColorFilter(accent)
                icon.background = roundBg(tint(accent, 0x24), 28, tint(accent, 0x24))
                icon.setPadding(dp(14), dp(14), dp(14), dp(14))
                body.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
                body.addView(txt(ctx, "No downloads yet", 16f, inkC).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(12), 0, dp(4)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                body.addView(txt(ctx, "Files you download are listed here", 13f, mutedC).also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else body.addView(pill(ctx, "Clear list", false, true) { past.edit().remove("downloads").apply(); fill() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) })
        }
        fill()
        // with nothing to list the window is only as tall as its message
        val some = downloads().length() > 0
        dlg = sheet(ctx, "Downloads", if (some) "Removing one from the list keeps the file" else "", body, null, some, dock = some)
    }

    /** One line of the Downloads and tab lists: a small mark, two lines of text and a cross. */
    private fun listRow(ctx: Context, mark: String, markColor: Int, title: String, sub: String, crossSays: String, cross: () -> Unit, markView: View? = null, tap: () -> Unit): View {
        val r = LinearLayout(ctx)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(8), dp(7), dp(2), dp(7))
        r.background = softRipple()
        r.addView(markView ?: avatar(ctx, mark, markColor))
        val c = LinearLayout(ctx); c.orientation = LinearLayout.VERTICAL
        val a = txt(ctx, title, 15f, inkC); a.maxLines = 1; a.ellipsize = TextUtils.TruncateAt.MIDDLE
        val b = txt(ctx, sub, 12.5f, mutedC); b.maxLines = 1; b.ellipsize = TextUtils.TruncateAt.END
        c.addView(a); c.addView(b)
        r.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val x = ImageButton(ctx)
        x.setImageResource(R.drawable.ic_close); x.setColorFilter(mutedC); x.background = softRipple()
        x.setPadding(dp(11), dp(11), dp(11), dp(11)); x.scaleType = ImageView.ScaleType.FIT_CENTER
        x.contentDescription = crossSays
        x.setOnClickListener { cross() }
        r.addView(x, LinearLayout.LayoutParams(dp(40), dp(40)))
        r.setOnClickListener { tap() }
        return r
    }

    // ---------- tab search (phones) ----------

    private fun showTabSearch() {
        val ctx = ContextThemeWrapper(act, dialogThemeRes)
        val body = LinearLayout(ctx); body.orientation = LinearLayout.VERTICAL
        var dlg: android.app.Dialog? = null
        val find = field(ctx, "Search open tabs")
        fun fill() {
            body.removeAllViews()
            val words = find.text.toString().lowercase().trim().split(' ').filter { it.isNotEmpty() }
            var n = 0
            for (t in tabs.toList()) {
                val url = listOf(t.web.url, t.url).firstOrNull { it != null && it.startsWith("http") } ?: ""
                val host = hostOf(url)
                val title = t.title.ifBlank { host.ifEmpty { "New tab" } }
                val hay = (title + " " + url).lowercase()
                if (!words.all { hay.contains(it) }) continue
                val hue = hueByUrl[url] ?: hueByHost[host] ?: (((host.hashCode() % 360) + 360) % 360f)
                val color = Color.HSVToColor(floatArrayOf(hue, if (light) 0.71f else 0.60f, if (light) 0.59f else 0.75f))
                val sub = if (t === current) (if (host.isEmpty()) "Open now" else "Open now  \u00b7  $host") else host
                val letter = (host.firstOrNull { it.isLetterOrDigit() } ?: 'K').uppercase()
                body.addView(listRow(ctx, letter, color, title, sub, "Close this tab", {
                    val wasPriv = priv
                    closeTabNow(t, true)
                    if (tabs.isEmpty() || !isOpen || priv != wasPriv) dlg?.dismiss() else fill()
                }, pageMark(ctx, url, letter, color, t)) { dlg?.dismiss(); if (t in tabs) { select(t); dropCards() } })
                n++
            }
            if (n == 0) body.addView(txt(ctx, "Nothing matches.", 14f, mutedC))
        }
        find.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) { }
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) { fill() }
        })
        val head = LinearLayout(ctx); head.orientation = LinearLayout.VERTICAL
        head.isFocusableInTouchMode = true   // so the keyboard waits for a tap on the search box
        head.addView(find, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fill()
        dlg = sheet(ctx, "Tabs", "", body, null, true, head = head)
    }

    // ---------- text size ----------

    private var flyPw: android.widget.PopupWindow? = null

    private var downAt = 0L
    private var outAt = -1000L
    private var outAnchor: View? = null

    /** A tap outside an open menu closes it and still does what was tapped, so nothing needs tapping twice. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun passTaps(p: android.widget.PopupWindow, closed: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        p.isTouchModal = false
        p.setTouchInterceptor { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { outAt = e.downTime; closed(); p.dismiss(); true } else false
        }
    }

    /** The text size on web pages in percent, from the menu and from Settings. */
    var webText: Int
        get() = prefs.getInt("textzoom", 100)
        set(n) {
            val v = n.coerceIn(50, 300)
            prefs.edit().putInt("textzoom", v).apply()
            (normalTabs + privateTabs).forEach { it.web.settings.textZoom = v }
        }

    /** The sizes fly out beside the menu, which stays up. With no room beside it they sit over its left part. */
    private fun showTextSizes(from: View) {
        flyPw?.dismiss()
        val menu = menuPw ?: return
        val now = prefs.getInt("textzoom", 100)
        val p = android.widget.PopupWindow(context)
        val col = LinearLayout(context)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(6), dp(6), dp(6), dp(6))
        listOf(80, 90, 100, 115, 130, 150, 175, 200).forEach { n ->
            val row = LinearLayout(context)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), 0, dp(10), 0)
            row.background = ripple(Color.TRANSPARENT)
            val tv = android.widget.TextView(context)
            tv.text = "$n%"
            tv.textSize = 16f
            tv.setTextColor(inkC)
            row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (n == now) row.addView(android.widget.TextView(context).also { t -> t.text = "\u2713"; t.textSize = 14f; t.setTextColor(accent) })
            row.setOnClickListener {
                webText = n
                // the menu's own figure follows
                (from as? ViewGroup)?.let { g -> (g.getChildAt(g.childCount - 1) as? android.widget.TextView)?.text = "$n%" }
                p.dismiss()
            }
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        }
        val scroll = android.widget.ScrollView(context)
        scroll.addView(col)
        val frame = FrameLayout(context)
        frame.background = GradientDrawable().also { g -> g.cornerRadius = dp(18).toFloat(); g.setColor(sheetC); g.setStroke(dp(1), ctlC) }
        frame.clipToOutline = true
        frame.addView(scroll)
        val clear = accent and 0x00FFFFFF
        frame.addView(View(context).also { it.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(clear, accent, accent, clear)) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).also { lp -> lp.gravity = Gravity.TOP })
        val sw = rightEdge()
        val sh = bottomEdge()
        val w = dp(124)
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sh - dp(48), View.MeasureSpec.AT_MOST))
        val h = frame.measuredHeight
        val at = IntArray(2)
        from.getLocationOnScreen(at)
        val left = menuLastXY[0] - w - dp(6)
        val right = menuLastXY[0] + menu.width + dp(6)
        val x = if (left >= dp(8)) left else if (right + w <= sw - dp(8)) right else menuLastXY[0] + dp(6)
        // never hanging below the menu it came from
        val y = (at[1] + from.height / 2 - h / 2).coerceAtMost(minOf(menuLastXY[1] + menu.height, sh - dp(8)) - h).coerceAtLeast(dp(8))
        p.contentView = frame
        p.width = w
        p.height = h
        p.isFocusable = true
        p.isOutsideTouchable = true
        passTaps(p) {}
        p.setBackgroundDrawable(null)
        p.elevation = dp(12).toFloat()
        flyPw = p
        p.showAtLocation(act.window.decorView, Gravity.NO_GRAVITY, x, y)
    }

    private fun dangerC() = skin?.danger ?: if (light) 0xFFD33A3A.toInt() else 0xFFFF7A7A.toInt()

    // ---------- menu ----------

    private fun showMenu() {
        val t = current ?: return
        val url = t.web.url ?: t.url
        if (url.isEmpty() || priv) { openMenu(t, "none"); return }
        // the menu opens at once on what the star already knows, and is drawn again only if the library says otherwise
        val guess = if (starFor == url && starSaved) starState else "none"
        openMenu(t, guess)
        val shown = menuPw
        act.saveState(url) { st ->
            if (st == guess || current !== t) return@saveState
            lastMenuState = st
            if (menuPw === shown && shown?.isShowing == true) swapMenu()
        }
    }

    /** One row of the app's own menus. */
    private class MItem(val label: String, val on: Boolean? = null, val enabled: Boolean = true, val sub: String? = null, val side: String? = null, val picks: List<Int>? = null, val pickCur: Int = 0, val pickRun: ((Int) -> Unit)? = null, val tog: ((Boolean) -> Unit)? = null, val togOn: Boolean = false, val icon: Int = 0, val pic: Int = 0, val brief: String? = null, val opens: Boolean = false, val bare: Boolean = false, val danger: Boolean = false, val fly: ((View) -> Unit)? = null, val run: () -> Unit)

    /** The weight of a menu's words, the same as in the library's menus. */
    private val rowFace: Typeface by lazy { if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 500, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /** A menu in the app's colours, so it matches the light and dark switch (the stock popup can't be themed). */
    private fun showThemedMenu(anchor: View, endAlign: Boolean, items: List<MItem>, title: String? = null, center: Boolean = false, keepFocus: Boolean = false, at: android.graphics.Rect? = null, mid: Boolean = false, tiles: Boolean = false) {
        // the tap that has just closed this button's menu doesn't open it again
        if (at == null && anchor === outAnchor && Math.abs(outAt - downAt) < 50) return
        // a menu that takes focus closes the keyboard, and one opened while it is still closing is squashed above it
        // and then jumps as the window grows back. So the keyboard goes first and the menu follows it
        // the main menu can be opened while the address is being typed in, which ends the typing and takes the dropdown with it
        if (anchor === moreBtn && address.hasFocus() && !keysUp()) address.clearFocus()
        if (!keepFocus && anchor !== engBtn && keysUp()) {
            if (anchor === moreBtn) markMore()
            if (anchor === moreBtn) hideSuggest()
            afterKeys { if (anchor === moreBtn) address.clearFocus(); showThemedMenu(anchor, endAlign, items, title, center, keepFocus, at, mid, tiles) }
            return
        }
        val col = LinearLayout(context)
        col.orientation = if (mid) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (mid) col.setPadding(dp(6), 0, dp(6), 0) else col.setPadding(0, dp(6), 0, dp(6))
        var pw: android.widget.PopupWindow? = null
        // the main menu looks like the library's: a gold line on top, a thin line between sections and icons on tiles.
        // Headings are for larger screens only. Every menu with icons has this look, a list to pick from stays plain.
        val boxed = tiles || items.any { it.icon != 0 } || (anchor === moreBtn && title == null && !center && at == null)
        val large = resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp >= 520
        if (boxed) col.setPadding(dp(6), dp(6), dp(6), dp(6))
        // on a phone held upright the menu with icon buttons is wider, with bigger buttons
        val wideMenu = boxed && !isTablet() && resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT && items.any { it.brief != null }
        // tablets have the same bigger icon buttons and width as an upright phone, without moving the menu to the screen edge
        val bigTiles = wideMenu || (boxed && isTablet() && items.any { it.brief != null })
        val heads = ArrayList<View>()
        val boxRows = ArrayList<View>()
        var newGroup = true
        var groupName = ""
        var tileRow: LinearLayout? = null   // the row of icon buttons being filled, if any
        var tilesLast = false
        if (title != null) {
            val tv = android.widget.TextView(context)
            tv.text = title
            tv.setTextColor(mutedC)
            tv.textSize = 13f
            tv.maxLines = 1
            tv.ellipsize = TextUtils.TruncateAt.END
            tv.setPadding(dp(if (boxed) 13 else 18), dp(8), dp(if (boxed) 13 else 18), dp(8))
            col.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        items.forEach { it0 ->
            // a label starting with # begins a new section, shown as a thin line so the menu stays short
            if (it0.label.startsWith("#")) {
                tileRow = null
                if (boxed) { newGroup = true; groupName = it0.label.removePrefix("#").trim(); return@forEach }
                if (col.childCount > 0) col.addView(View(context).also { it.setBackgroundColor(if (!priv && !light && skin == null) 0xFF474E5E.toInt() else splitC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).also { it.setMargins(dp(14), dp(5), dp(14), dp(5)) })
                return@forEach
            }
            if (mid) {
                // the cut and copy menu is one row of words, as wide as the words in it
                val mt = android.widget.TextView(context)
                mt.text = it0.label; mt.textSize = 16f; mt.gravity = Gravity.CENTER
                mt.setTextColor(if (it0.enabled) inkC else (mutedC and 0x00FFFFFF) or 0x80000000.toInt())
                mt.setPadding(dp(16), 0, dp(16), 0)
                mt.background = ripple(Color.TRANSPARENT)
                mt.isEnabled = it0.enabled
                if (it0.enabled) mt.setOnClickListener { pw?.dismiss(); it0.run() }
                col.addView(mt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
                return@forEach
            }
            // an item with a short name sits with its neighbours as a row of icon buttons, so the menu fits without scrolling
            if (boxed && it0.brief != null) {
                val line = tileRow ?: LinearLayout(context).also { l ->
                    // two rows of buttons sit together, with no line between them
                    if (col.childCount > 0 && !tilesLast) col.addView(View(context).also { v -> v.setBackgroundColor(ctlC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).also { lp -> lp.setMargins(dp(8), dp(4), dp(8), dp(4)) })
                    l.orientation = LinearLayout.HORIZONTAL
                    col.addView(l, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    tileRow = l
                }
                newGroup = false
                tilesLast = true
                val tile = LinearLayout(context)
                tile.orientation = LinearLayout.VERTICAL
                tile.gravity = Gravity.CENTER
                tile.background = ripple((inkC and 0x00FFFFFF) or (if (light) 0x0D000000 else 0x14000000))
                val ic = ImageView(context)
                ic.setImageResource(it0.icon)
                ic.setColorFilter(if (it0.enabled) accent else mutedC)
                if (!it0.enabled) ic.alpha = 0.5f
                tile.addView(ic, LinearLayout.LayoutParams(dp(if (bigTiles) 24 else 20), dp(if (bigTiles) 24 else 20)))
                val name = android.widget.TextView(context)
                name.text = it0.brief
                name.textSize = if (bigTiles) 12f else 10.5f
                name.maxLines = 1
                name.gravity = Gravity.CENTER
                name.setTextColor(if (it0.enabled) inkC else (mutedC and 0x00FFFFFF) or 0x80000000.toInt())
                tile.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { lp -> lp.topMargin = dp(if (bigTiles) 5 else 3) })
                tile.contentDescription = it0.label
                tile.isEnabled = it0.enabled
                if (it0.enabled) tile.setOnClickListener { pw?.dismiss(); it0.run() }
                line.addView(tile, LinearLayout.LayoutParams(0, dp(if (bigTiles) 58 else 50), 1f).also { lp -> lp.setMargins(dp(2), dp(2), dp(2), dp(2)) })
                return@forEach
            }
            tileRow = null
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(if (boxed) 7 else 18), 0, dp(if (boxed) 7 else 18), 0)
            row.background = ripple(Color.TRANSPARENT)
            if (it0.icon != 0 && boxed) {
                val ic = ImageView(context)
                ic.setImageResource(it0.icon)
                ic.setColorFilter(if (!it0.enabled) mutedC else if (it0.danger) dangerC() else accent)
                ic.setPadding(dp(6), dp(6), dp(6), dp(6))
                ic.background = GradientDrawable().also { g -> g.cornerRadius = dp(9).toFloat(); g.setColor(if (it0.danger && it0.enabled) tint(dangerC(), 0x14) else (inkC and 0x00FFFFFF) or (if (light) 0x0D000000 else 0x14000000)) }
                if (!it0.enabled) ic.alpha = 0.5f
                row.addView(ic, LinearLayout.LayoutParams(dp(30), dp(30)).also { lp -> lp.rightMargin = dp(12) })
            } else if (it0.icon != 0) {
                val ic = ImageView(context)
                ic.setImageResource(it0.icon)
                ic.setColorFilter(if (it0.enabled) inkC else mutedC)
                if (!it0.enabled) ic.alpha = 0.5f
                row.addView(ic, LinearLayout.LayoutParams(dp(22), dp(22)).also { lp -> lp.rightMargin = dp(14) })
            }
            if (it0.pic != 0) {   // a picture in its own colours
                val ic = ImageView(context)
                ic.setImageResource(it0.pic)
                // in the boxed look a picture sits on a tile like the icons do, unless it is a round one already
                val tiled = boxed && !it0.bare
                if (tiled) {
                    ic.setPadding(dp(5), dp(5), dp(5), dp(5))
                    ic.background = GradientDrawable().also { g -> g.cornerRadius = dp(9).toFloat(); g.setColor((inkC and 0x00FFFFFF) or (if (light) 0x0D000000 else 0x14000000)) }
                }
                val side = dp(if (tiled) 30 else if (boxed) 28 else 22)
                row.addView(ic, LinearLayout.LayoutParams(side, side).also { lp -> lp.rightMargin = dp(if (boxed) 12 else 14) })
            }
            val tv = android.widget.TextView(context)
            tv.text = it0.label
            tv.textSize = 16f
            tv.typeface = rowFace
            tv.setTextColor(if (!it0.enabled) (mutedC and 0x00FFFFFF) or 0x80000000.toInt() else if (it0.danger) dangerC() else inkC)
            if (it0.sub != null) {
                val stack = LinearLayout(context)
                stack.orientation = LinearLayout.VERTICAL
                stack.addView(tv)
                val st = android.widget.TextView(context)
                st.text = it0.sub
                st.textSize = 12.5f
                st.setTextColor(mutedC)
                stack.addView(st)
                row.addView(stack, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            } else row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (it0.on != null) {
                // the same toggle as the Shield lists, and a tap anywhere on the row works it
                val box = PillToggle(context)
                box.checked = it0.on && it0.enabled
                box.isClickable = false
                if (!it0.enabled) box.alpha = 0.5f   // an option that can't be used is off and faded like its words
                row.addView(box, LinearLayout.LayoutParams(dp(46), dp(28)).also { lp -> lp.leftMargin = dp(14) })
            }
            // an arrow marks a row that opens a window
            if (it0.opens) row.addView(ImageView(context).also { v -> v.setImageResource(R.drawable.ic_chevron); v.setColorFilter(mutedC) }, LinearLayout.LayoutParams(dp(22), dp(22)).also { lp -> lp.leftMargin = dp(14) })
            if (it0.side != null) {
                val sv = android.widget.TextView(context)
                sv.text = it0.side
                sv.textSize = 14f
                sv.setTextColor(accent)
                sv.setPadding(dp(16), 0, 0, 0)
                row.addView(sv)
            }
            if (it0.picks != null) {
                val seg = LinearLayout(context)
                seg.orientation = LinearLayout.HORIZONTAL
                seg.setPadding(dp(2), dp(2), dp(2), dp(2))
                seg.background = GradientDrawable().also { g -> g.cornerRadius = dp(16).toFloat(); g.setColor(cardC); g.setStroke(dp(1), ctlC) }
                val cells = ArrayList<ImageView>()
                var cur = it0.pickCur
                fun paintSeg() = cells.forEachIndexed { n, v ->
                    val on = n == cur
                    v.setColorFilter(if (on) accent else mutedC)
                    v.background = if (on) GradientDrawable().also { g -> g.shape = GradientDrawable.OVAL; g.setColor((accent and 0x00FFFFFF) or 0x24000000); g.setStroke(dp(1), (accent and 0x00FFFFFF) or 0x8C000000.toInt()) } else null
                }
                it0.picks.forEachIndexed { n, res ->
                    val v = ImageView(context)
                    v.setImageResource(res)
                    v.scaleType = ImageView.ScaleType.FIT_CENTER
                    v.setPadding(dp(5), dp(5), dp(5), dp(5))
                    v.setOnClickListener { cur = n; paintSeg(); it0.pickRun?.invoke(n) }
                    cells.add(v)
                    seg.addView(v, LinearLayout.LayoutParams(dp(28), dp(28)).also { lp -> if (n > 0) lp.leftMargin = dp(2) })
                }
                paintSeg()
                row.addView(seg)
            }
            if (it0.tog != null) {
                var on = it0.togOn
                val sw = FrameLayout(context)
                val track = GradientDrawable(); track.cornerRadius = dp(13).toFloat()
                val knob = View(context)
                val kd = GradientDrawable(); kd.shape = GradientDrawable.OVAL; kd.setColor(Color.WHITE); knob.background = kd
                sw.addView(knob, FrameLayout.LayoutParams(dp(20), dp(20)).also { lp -> lp.gravity = Gravity.CENTER_VERTICAL; lp.leftMargin = dp(3) })
                fun paintTog() { track.setColor(if (on) accent else ctlC); sw.background = track; knob.translationX = if (on) dp(20).toFloat() else 0f }
                paintTog()
                sw.setOnClickListener { on = !on; paintTog(); it0.tog.invoke(on); pw?.dismiss() }
                row.addView(sw, LinearLayout.LayoutParams(dp(46), dp(26)).also { lp -> lp.leftMargin = dp(14) })
            }
            row.isEnabled = it0.enabled
            if (it0.enabled && it0.picks == null) row.setOnClickListener {
                if (it0.fly != null) it0.fly.invoke(row) else { pw?.dismiss(); it0.run() }   // a fly-out leaves the menu up
            }
            val rowLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (it0.sub != null) 52 else 40))
            if (!boxed) col.addView(row, rowLp)
            else {
                if (newGroup) {
                    newGroup = false
                    if (boxRows.isNotEmpty() || tilesLast) col.addView(View(context).also { it.setBackgroundColor(ctlC) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).also { it.setMargins(dp(8), dp(4), dp(8), dp(4)) })
                    if (large && groupName.isNotEmpty() && items.none { x -> x.brief != null }) {   // no headings under the icon buttons
                        val h = android.widget.TextView(context)
                        h.text = groupName.uppercase()
                        h.textSize = 11f
                        h.typeface = Typeface.DEFAULT_BOLD
                        h.letterSpacing = 0.09f
                        h.setTextColor(mutedC)
                        h.setPadding(dp(10), dp(if (boxRows.isEmpty()) 2 else 5), dp(10), dp(4))
                        heads.add(h)
                        col.addView(h)
                    }
                }
                col.addView(row, rowLp)
                boxRows.add(row)
                tilesLast = false
            }
        }
        val scroll = android.widget.ScrollView(context)
        scroll.addView(col)
        val frame = FrameLayout(context)
        val bg = GradientDrawable()
        bg.cornerRadius = dp(if (boxed) 18 else 14).toFloat()
        bg.setColor(sheetC)
        bg.setStroke(dp(1), ctlC)
        frame.background = bg
        frame.clipToOutline = true
        frame.elevation = dp(8).toFloat()
        frame.addView(scroll)
        if (boxed) {
            val gold = View(context)
            val clear = accent and 0x00FFFFFF
            gold.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(clear, accent, accent, clear))
            frame.addView(gold, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).also { lp -> lp.gravity = Gravity.TOP })
        }
        val sw = rightEdge()
        val sh = bottomEdge()
        // the cut and copy menu is only as wide as its words, the other menus keep their usual width
        val w = if (mid) { col.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); col.measuredWidth.coerceIn(dp(60), sw - dp(24)) } else if (bigTiles) minOf(maxOf(dp(318), if (wideMenu) 0 else sw / 4), sw - dp(18)) else minOf(maxOf(dp(if (items.any { it.icon != 0 }) 266 else 230), sw / 4), sw - dp(24))
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sh - dp(48), View.MeasureSpec.AT_MOST))
        var h = frame.measuredHeight
        // the main menu never covers its own button: under it with tabs on top, above it with tabs at the side
        var clearY = -1
        if (anchor === moreBtn && title == null && !center && at == null) {
            val spot = IntArray(2)
            anchor.getLocationOnScreen(spot)
            val below = spot[1] + anchor.height + dp(12)
            val room = if (sideMode()) spot[1] - dp(12) - dp(8) else sh - below - dp(8)
            if (h > room && heads.isNotEmpty()) {
                // headings go first when there isn't room for them
                heads.forEach { it.visibility = View.GONE }
                col.requestLayout(); scroll.requestLayout()
                frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sh - dp(48), View.MeasureSpec.AT_MOST))
                h = frame.measuredHeight
            }
            if (h > room) {
                // a little tighter first, and it only scrolls if that is still not enough
                val rows = (if (boxed) boxRows else (0 until col.childCount).map { col.getChildAt(it) }).filter { it.layoutParams.height >= dp(40) }
                if (rows.isNotEmpty()) {
                    val cut = (h - room + rows.size - 1) / rows.size
                    rows.forEach { r -> r.layoutParams.height = maxOf(dp(36), r.layoutParams.height - cut) }
                    col.requestLayout(); scroll.requestLayout()
                    frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sh - dp(48), View.MeasureSpec.AT_MOST))
                    h = frame.measuredHeight
                }
                h = minOf(h, room)
            }
            clearY = if (sideMode()) spot[1] - h - dp(12) else below
        }
        val p = android.widget.PopupWindow(frame, w, h, !keepFocus)
        p.isOutsideTouchable = true
        passTaps(p) { outAnchor = anchor }
        p.setBackgroundDrawable(null)
        p.elevation = dp(8).toFloat()
        if (menuQuick) { p.animationStyle = 0; menuQuick = false }
        pw = p
        menuPw = p
        // the menu button stays lit while its menu is up
        if (anchor === moreBtn) {
            markMore()
            p.setOnDismissListener {
                flyPw?.dismiss()
                // a menu that was swapped for another one leaves the button lit
                if (menuPw === p || menuPw?.isShowing != true) { moreBtn.background = ripple(0); moreBtn.setColorFilter(inkC) }
            }
        }
        menuAgain = if (title == null && anchor === moreBtn) { { current?.let { t -> openMenu(t, lastMenuState) } } } else null
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val aw = at?.width() ?: anchor.width
        val ah = at?.height() ?: anchor.height
        if (at != null) { loc[0] = at.left; loc[1] = at.top }
        val host = act.window.decorView
        if (center) {
            p.showAtLocation(host, Gravity.CENTER, 0, 0)
        } else {
            var x = if (endAlign) loc[0] + aw - w else if (at != null && mid) loc[0] + aw / 2 - w / 2 else if (at != null) loc[0] + aw / 2 else loc[0]
            // the wide phone menu keeps only a thin gap at the right
            x = if (wideMenu) sw - w - dp(6) else x.coerceIn(dp(8), sw - w - dp(8))
            // the menus off the menu button stand clear of its box and the toolbar edge, when there is room
            val gap = if (anchor === moreBtn && at == null && loc[1] + ah + dp(12) + h <= sh - dp(8)) dp(12) else dp(4)
            var y = loc[1] + ah + gap
            if (y + h > sh - dp(8)) y = (loc[1] - h - dp(4)).coerceAtLeast(dp(8))
            if (clearY >= 0) y = clearY
            menuLastXY[0] = x; menuLastXY[1] = y
            val from = menuGlideFrom; menuGlideFrom = null
            if (from != null) {
                // the menu slid from where the old one was, instead of snapping to the new spot
                p.showAtLocation(host, Gravity.NO_GRAVITY, from[0], from[1])
                val fx0 = from[0]; val fy0 = from[1]
                android.animation.ValueAnimator.ofFloat(0f, 1f).also { va ->
                    va.duration = 150
                    va.interpolator = android.view.animation.DecelerateInterpolator()
                    va.addUpdateListener { a -> val t = a.animatedValue as Float; try { if (p.isShowing) p.update((fx0 + (x - fx0) * t).toInt(), (fy0 + (y - fy0) * t).toInt(), -1, -1) } catch (e: Exception) { } }
                    va.start()
                }
            } else p.showAtLocation(host, Gravity.NO_GRAVITY, x, y)
        }
    }
    private val menuLastXY = IntArray(2)
    private var menuGlideFrom: IntArray? = null

    private var saveToast: View? = null
    /** The message after saving a page, with the same look and time as the library's messages (.toast in style.css). */
    fun editToast(msg: String, id: String) = actToast(msg, "Edit") { act.editLinkFromBrowser(id) }

    fun actToast(msg: String, label: String, tap: () -> Unit) {
        saveToast?.let { removeView(it) }
        val box = LinearLayout(context)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(dp(16), dp(10), dp(10), dp(10))
        val fill = android.animation.ArgbEvaluator().evaluate(if (light && skin == null) 0.24f else 0.15f, bgC, accent) as Int
        box.background = roundBg(fill, 16, accent)
        box.elevation = dp(8).toFloat()
        val big = resources.configuration.screenWidthDp >= 900
        if (big) box.minimumHeight = dp(60)
        val face = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.DEFAULT_BOLD
        val b = txt(context, label, if (big) 15.5f else 15f, onAccent, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(16), 0, dp(16), 0)
        b.background = roundBg(accent, 11)
        fx(b, 11)
        b.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val tv = txt(context, msg, if (big) 15.5f else 15f, inkC)
        tv.typeface = face
        // long words wrap, and never push the button out
        tv.maxWidth = (minOf(dp(520), width - dp(28)) - b.measuredWidth - dp(38)).coerceAtLeast(dp(80))
        box.addView(tv)
        box.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).also { it.leftMargin = dp(12) })
        addView(box, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.setMargins(dp(14), 0, dp(14), dp(24)) })
        saveToast = box
        box.alpha = 0f; box.translationY = dp(12).toFloat()
        box.animate().alpha(1f).translationY(0f).setDuration(180).start()
        val end = Runnable { if (saveToast === box) { saveToast = null; b.isClickable = false; box.animate().alpha(0f).setDuration(140).withEndAction { removeView(box) }.start() } }
        postDelayed(end, 7000L)
        b.setOnClickListener { removeCallbacks(end); end.run(); tap() }
    }

    private var lastMenuState = "none"
    private fun openMenu(t: Tab, state: String) {
        lastMenuState = state
        val saved = state != "none"
        val url = listOf(t.web.url, t.url).firstOrNull { it != null && it.startsWith("http") } ?: (t.web.url ?: t.url)
        val hasPage = url.startsWith("http")
        val items = ArrayList<MItem>()
        // the first two groups are rows of icon buttons under short names, so those items carry a `brief`
        if (oneBar() && backBtn.parent == null) {   // one bar on an upright phone has no room for these
            val loading = progress.visibility == View.VISIBLE
            items.add(MItem("# Go") { })
            items.add(MItem("Back", null, backBtn.isEnabled, icon = R.drawable.ic_back, brief = "Back") { current?.let { stepBack(it) } })
            items.add(MItem("Forward", null, t.web.canGoForward(), icon = R.drawable.ic_forward, brief = "Forward") { if (t.web.canGoForward()) t.web.goForward() })
            items.add(MItem(if (loading) "Stop loading" else "Refresh", null, hasPage, icon = if (loading) R.drawable.ic_close else R.drawable.ic_reload, brief = if (loading) "Stop" else "Refresh") { reloadOrStop() })
            items.add(MItem("New tab", icon = R.drawable.ic_menu_newtab, brief = "New tab") { newTabUp() })
        }
        if (!priv) {
            items.add(MItem("# Browse") { })
            items.add(MItem("Bookmarks", icon = R.drawable.ic_menu_star, brief = "Bookmarks") { showPlaces(false) })
            items.add(MItem("History", icon = R.drawable.ic_menu_history, brief = "History") { showPlaces(true) })
            items.add(MItem("Downloads", icon = R.drawable.ic_menu_download, brief = "Downloads") { showDownloads() })
            items.add(MItem("New incognito tab", icon = R.drawable.ic_menu_private, brief = "Incognito") { newPrivateTab() })
        }
        items.add(MItem("# Page") { })
        // a large tablet has the height to list these by name under the one row of icons, smaller screens keep two rows
        val listed = !priv && resources.configuration.smallestScreenWidthDp >= 720
        fun short(name: String): String? = if (listed) null else name
        val shareUrl = if (Shield.stripOn) Shield.stripTracking(url) ?: url else url
        if (priv) {
            items.add(MItem("Save to KlickDock…", null, hasPage, icon = R.drawable.ic_menu_star, brief = "Save") { act.savePrivateLink(url, t.title) })
        } else {
            items.add(MItem(if (saved) "Saved in KlickDock" else "Save to KlickDock", null, hasPage && !saved, icon = R.drawable.ic_menu_star, brief = short(if (saved) "Saved" else "Save")) { act.saveToDock(url, t.title) })
            if (state == "later") items.add(MItem("Remove from reading list", icon = R.drawable.ic_menu_unlater, brief = short("Unlist")) { act.removeLater(url) })
            else items.add(MItem("Read later in KlickDock", null, hasPage, icon = R.drawable.ic_menu_read, brief = short("Later")) { act.saveToDock(url, t.title, true) })
        }
        items.add(MItem("Find in page", null, hasPage, icon = R.drawable.ic_menu_find, brief = short("Find")) { openFind() })
        // the large tablet list leaves Share out while its toolbar button is showing
        if (!listed || shareBtn.visibility != View.VISIBLE) items.add(MItem("Share", null, hasPage, icon = R.drawable.ic_menu_share, brief = short("Share")) { act.shareText(shareUrl, t.title) })
        items.add(MItem("Print or save as PDF", null, hasPage, icon = R.drawable.ic_menu_print, brief = short("Print")) { printPage(t) })
        items.add(MItem("# Protection") { })
        items.add(MItem("Shield", null, true, if (!adsOn) "Shield is off" else if (t.blocked == 0) "Shield is on" else t.blocked.toString() + " blocked on this page", icon = R.drawable.ic_menu_shield, opens = true) { showShield(t) })
        val ph = AdEngine.hostOf(url).ifEmpty { try { Uri.parse(url).host ?: "" } catch (e: Exception) { "" } }
        val bank = isBank(ph, t.priv)
        // above Banking mode, so a tap that lands a little high only opens the Shield panel. It stays in Banking mode, greyed, so nothing moves or goes missing.
        if (adsOn) {
            val off = ph.isNotEmpty() && siteOff(ph, t.priv)
            items.add(MItem("Block ads on this site", !off, ph.isNotEmpty() && !bank, icon = R.drawable.ic_menu_block) { toggleSite(ph, t.priv); act.toast(if (siteOff(ph, t.priv)) "Ads allowed on " + ph.removePrefix("www.") else "Blocking ads on " + ph.removePrefix("www.")); t.web.reload() })
        }
        items.add(MItem("Banking mode", bank, ph.isNotEmpty() && url.startsWith("https"), icon = R.drawable.ic_menu_lock) { setBank(t, ph, !bank); act.toast(if (bank) "Banking mode off" else "Banking mode on for " + bankKey(ph)) })
        // stays in the menu with Shield off, which is when a page often needs looking at
        if (devMode && !bank && act.getSharedPreferences("kd_native", 0).getBoolean("pagereport", true)) items.add(MItem("Page report", null, ph.isNotEmpty(), icon = R.drawable.ic_menu_shield) { pageReport(t) })
        items.add(MItem("# View") { })
        items.add(MItem("Desktop site", t.desktop, icon = R.drawable.ic_menu_desktop) {
            t.desktop = !t.desktop
            t.resetZoom = true
            identityFor(t, t.web.url ?: t.url)
            chromeLike(t.web)
            t.web.reload()
        })
        items.add(MItem("Full screen", act.libFull, icon = R.drawable.ic_menu_full) { act.toggleLibFull() })
        val themeKeys = listOf("system", "dark", "light")
        items.add(MItem("Theme", picks = listOf(R.drawable.ic_theme_device, R.drawable.ic_theme_dark, R.drawable.ic_theme_light), pickCur = themeKeys.indexOf(if (themeMode == "dark" || themeMode == "light") themeMode else "system"), pickRun = { n ->
            val k = themeKeys[n]
            themeMode = k
            act.js("try{db.settings.theme='" + k + "';persist();applyTheme();}catch(e){}")
        }, icon = R.drawable.ic_menu_theme) { })
        items.add(MItem("Text size", side = prefs.getInt("textzoom", 100).toString() + "%", icon = R.drawable.ic_menu_text, fly = { row -> showTextSizes(row) }) {})
        items.add(MItem("# Tabs") { })
        items.add(MItem("Close this tab", icon = R.drawable.ic_menu_close) { closeTab(t) })
        if (!oneBar()) items.add(MItem("Close all tabs", icon = R.drawable.ic_menu_closeall) { if (tabs.size < 2) closeAll() else askCloseAll() })   // with one bar it is on the cards and behind a hold on their button
        if (priv) items.add(MItem("Exit private mode", icon = R.drawable.ic_menu_private) { leavePrivate(false); act.toast("Private tabs closed and cleared") })
        showThemedMenu(moreBtn, true, items)
    }

    /** What the ad hiding did on this page, and what is still large on screen, so a missed ad can be named from any site. */
    private fun pageReport(t: Tab) {
        val host = AdEngine.hostOf(t.url)
        t.web.evaluateJavascript(REPORT_JS) { res ->
            val page = try { org.json.JSONTokener(res).nextValue().toString() } catch (e: Exception) { "The page gave no answer" }
            val ver = try { act.packageManager.getPackageInfo(act.packageName, 0).versionName } catch (e: Throwable) { "?" }
            val head = "KlickDock " + ver + "\nShield for this site: " + (if (adsOn && !siteOff(host, t.priv)) "on" else "off") + "  lists still loading: " + AdBlock.isLoading() +
                "  blocked on this page: " + t.blocked + "\nDesktop site: " + t.desktop + "  identity: " + t.ident + "  sites kept off the PC identity: " + pcSites().joinToString(" ").ifEmpty { "none" } +
                "\nHTTPS-only: " + Shield.httpsOn + "  strip tracking: " + Shield.stripOn + "  Do Not Track: " + Shield.dntOn + "  block 3rd-party cookies: " + Shield.thirdOff + "  reduce fingerprinting: " + Shield.fpOn + "  private tab: " + t.priv + "\n\n"
            fun list(name: String, l: ArrayList<String>) = synchronized(l) { "\n\n" + name + "\n" + (if (l.isEmpty()) "none" else l.joinToString("\n")) }
            val full = head + page + list("Stopped on this page", t.stopped) + list("Page script errors", t.errors) + loadHistory(t)
            val body = txt(context, full, 12.5f, inkC).also { it.setTextIsSelectable(true) }
            sheet(context, "Page report", "Copy it and send it in", body, "Copy", true) { act.copyText(full); it.dismiss() }
        }
    }

    private fun longPress(w: WebView): Boolean {
        val r = w.hitTestResult
        val u = r.extra ?: return false
        if (r.type == WebView.HitTestResult.IMAGE_TYPE) { pageMenu(w, "", u); return true }
        if (r.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            // for a picture that is a link the address above is the picture's, so both are asked for
            val h = android.os.Handler(android.os.Looper.getMainLooper()) { m ->
                pageMenu(w, m.data.getString("url") ?: "", m.data.getString("src") ?: u)
                true
            }
            w.requestFocusNodeHref(h.obtainMessage())
            return true
        }
        if (r.type != WebView.HitTestResult.SRC_ANCHOR_TYPE || !u.startsWith("http")) return false
        pageMenu(w, u, "")
        return true
    }

    /** The menu for a link, a picture, or a picture that is a link. */
    private fun pageMenu(w: WebView, link: String, img: String) {
        val u = if (link.startsWith("http")) link else ""
        val items = ArrayList<MItem>()
        if (u.isNotEmpty()) {
            items.add(MItem("Open in a new tab", icon = R.drawable.ic_menu_newtab) { openOnTop(u) })
            items.add(MItem("Open in background", icon = R.drawable.ic_menu_background) { openBehind(u) })
            if (!priv) items.add(MItem("Open in a private tab", icon = R.drawable.ic_menu_private) { openPrivately(u) })
            items.add(MItem("Open in external browser", icon = R.drawable.ic_menu_external) { act.openExternal(u, false) })
            items.add(MItem("#") { })
            items.add(MItem("Copy link", icon = R.drawable.ic_copy) { act.copyText(u) })
            items.add(MItem("Share link", icon = R.drawable.ic_menu_share) { act.shareText(u, "") })
            items.add(MItem("#") { })
            if (priv) {
                items.add(MItem("Save to KlickDock\u2026", icon = R.drawable.ic_menu_star) { act.savePrivateLink(u, "") })
            } else {
                items.add(MItem("Save to KlickDock", icon = R.drawable.ic_menu_star) { act.saveToDock(u, "") })
                items.add(MItem("Read later in KlickDock", icon = R.drawable.ic_menu_read) { act.saveToDock(u, "", true) })
            }
        }
        if (img.isNotEmpty()) {
            if (items.isNotEmpty()) items.add(MItem("#") { })
            items.add(MItem("Download image", icon = R.drawable.ic_menu_download) {
                if (img.startsWith("blob:")) w.evaluateJavascript("(function(u){var a=document.createElement('a');a.href=u;a.download='image';a.click()})(" + org.json.JSONObject.quote(img) + ")", null)
                else { val tb = (normalTabs + privateTabs).firstOrNull { it.web === w }; act.handleDownload(img, w.settings.userAgentString, null, null, tb?.let { jarFor(it) }, tb?.let { pageOf(it) }, keep = tb != null && !tb.priv) }
            })
            if (img.startsWith("http")) {
                items.add(MItem("Open image in a new tab", icon = R.drawable.ic_menu_image) { openOnTop(img) })
                items.add(MItem("Copy image address", icon = R.drawable.ic_copy) { act.copyText(img) })
            }
        }
        if (items.isEmpty()) return
        showThemedMenu(this, false, items, if (img.startsWith("data:")) "Picture" else hostOf(if (u.isNotEmpty()) u else img), true, tiles = true)
    }

    // ---------- web clients ----------

    /** Sites the person chose to open despite a certificate warning. Kept only until the app closes. */
    private val sslOk = HashSet<String>()
    private val privSslOk = HashSet<String>()   // the same for private tabs, forgotten when they close

    private var loadingNote = false
    /** While the saved filter lists are read in after start-up, pages wait for them. This says so, again every few seconds until they are ready. */
    private fun noteLoadingLists() {
        if (loadingNote) return
        loadingNote = true
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        lateinit var again: Runnable
        again = Runnable { if (AdBlock.isLoading()) { act.toast("Loading filter lists\u2026"); h.postDelayed(again, 2500) } else loadingNote = false }
        again.run()
    }

    private fun client(t: Tab) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (request.isForMainFrame && t.popupFrom != null && popupCheck(t, u.toString())) return true
            val scheme = (u.scheme ?: "").lowercase()
            if (scheme == "http" || scheme == "https") {
                if (request.isForMainFrame && request.method == "GET") {
                    val idBefore = t.ident
                    val c = cleanUrl(t, u.toString())
                    if (c != u.toString() || t.ident != idBefore) { view.post { view.loadUrl(c) }; return true }
                }
                if (request.isForMainFrame && request.isRedirect) t.trace = (if (t.trace.isEmpty()) t.firstUrl else t.trace) + "  ->  " + u
                return false
            }
            if (scheme == "kd") {
                // only the app's own error pages know the key, so a website or an advert can't press their buttons
                if (u.isOpaque || u.getQueryParameter("k") != docKey) return true   // "kd:x" has no parts to ask for, and asking would close the app
                if (u.host == "retry") { if (u.getQueryParameter("m") != null) t.retries = 0; t.errorShown = false; view.post { t.web.loadUrl(cleanUrl(t, retryAddr(t)), privacyHeaders()) } }
                else if (u.host == "probe") { if (!t.priv && t.probe.isNotEmpty()) { val p = t.probe; t.probe = ""; probeSite(view, p) } }
                else if (u.host == "external") { act.openExternal(t.url, false) }
                else if (u.host == "log") { act.saveTextFile("KlickDock-error-log.txt", "KlickDock error log, " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.UK).format(java.util.Date()) + "\n\n" + t.errLog + (if (lastProbe.isNotEmpty() && !t.priv && lastProbeFor == hostOf(t.url)) "\n\n" + lastProbe else "")) }
                else if (u.host == "docok") { if (u.getQueryParameter("k") == docKey) { docOk.add(AdEngine.hostOf(t.url)); view.post { t.web.loadUrl(t.url) } } }
                else if ((u.host == "sslok" || u.host == "http") && isBank(hostOf(t.url), t.priv)) { }
                else if (u.host == "sslok") { hostOf(t.url).let { if (it.isNotEmpty()) (if (t.priv) privSslOk else sslOk).add(it) }; view.post { t.web.loadUrl(t.url) } }
                else if (u.host == "http") { Shield.allowHttp(hostOf(t.url), t.priv); t.httpTried = hostOf(t.url); val plain = "http://" + t.url.substringAfter("://"); t.httpOriginal = null; t.upgraded = null; t.url = plain; view.post { t.web.loadUrl(plain) } }
                return true
            }
            if (scheme == "about" || scheme == "data" || scheme == "blob" || scheme == "javascript") return false
            // other apps (intent:, market:, mailto:, tel: ...) only when the person tapped something
            if (request.hasGesture()) openOtherApp(u.toString())
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!request.isForMainFrame && t.ident == "pc" && request.url.host == "challenges.cloudflare.com") view.post { dropPc(t, t.url) }
            if (request.isForMainFrame) {
                t.asking = hostOf(request.url.toString())
                if (!request.isRedirect && request.url.scheme.let { it == "http" || it == "https" }) { t.firstUrl = request.url.toString(); t.trace = ""; t.httpFail = false; t.httpGone = false }
                synchronized(t.stopped) { t.stopped.clear() }; synchronized(t.errors) { t.errors.clear() }
                if (request.url.scheme == "http" || request.url.scheme == "https") { if (devMode && !isBank(request.url.host ?: "", t.priv)) noteLoad(t, request) }
                t.ownPage = false
                t.blocked = 0   // a new page starts here, ahead of every request it makes, so the page count can't be wiped late by the page-started callback
                request.url.host?.let { AdProxy.page(it); if (adsOn && !t.priv && !isBank(it, false)) QueryLog.add(it.lowercase(), "", false, request.url.toString()) }   // opening a site as a page always works
                if (t.popupFrom != null && popupCheck(t, request.url.toString())) return blockedResponse(request, true)
                val ph = request.url.host ?: ""
                // Hiding rules and scriptlets are only asked for as the page starts, so just after start-up the page itself waits for the lists
                if (adsOn && !siteOff(ph, t.priv)) {
                    if (AdBlock.isLoading()) view.post { noteLoadingLists() }
                    AdBlock.awaitReady()
                }
                if (adsOn && !siteOff(ph, t.priv) && ph.lowercase() !in docOk && AdBlock.docBlocked(request.url.toString())) {
                    val page = errorPage(t.priv, request.url.toString(), "A filter list says this page is unsafe or only there for ads.", "Blocked by Shield", "<a href=\"kd://docok?k=$docKey\">Open it anyway</a>", blocked = true)
                    t.ownPage = true
                    return WebResourceResponse("text/html", "utf-8", page.byteInputStream())
                }
                if (adsOn && !siteOff(ph, t.priv) && AdBlock.pagePathBlocked(act, ph, request.url.path ?: "")) {
                    val page = errorPage(t.priv, request.url.toString(), "The KlickDock filter list blocks this address.", "Blocked by Shield", blocked = true)
                    t.ownPage = true
                    return WebResourceResponse("text/html", "utf-8", page.byteInputStream())
                }
                return null
            }
            if (!adsOn) return null
            if (AdBlock.isLoading()) view.post { noteLoadingLists() }
            AdBlock.awaitReady()   // right after start-up the saved lists are still being read in, so the page waits for them and nothing slips through
            val u = request.url.toString()
            if (!u.startsWith("http")) return null
            // the proxy goes by the host alone, so one that another page had blocked is let through for a page that may use it
            fun pass(): WebResourceResponse? { request.url.host?.let { AdProxy.pass(it) }; return null }
            if (humanCheckUrl(request.url)) return pass()
            val page = AdEngine.hostOf(t.url)
            if (page.isNotEmpty() && siteOff(page, t.priv)) return pass()
            val isBlocked = AdBlock.shouldBlock(u, page, reqType(request))
            if (!t.priv) QueryLog.add((request.url.host ?: "").lowercase(), page, isBlocked, u)
            if (!isBlocked) return pass()
            t.blocked++
            Shield.count(Shield.ADS)
            // a rule may name a harmless file to hand over, so the page carries on as if the real one had loaded
            val fetched = u in t.fetched
            var name = AdBlock.redirect(u, page, if (fetched) AdEngine.T_XHR else reqType(request))
            // what the page fetches itself fails outright, unless the lists name a stand-in for this site in particular
            if (fetched && name == AdBlock.redirect(u, "kd-check.invalid", AdEngine.T_XHR)) name = null
            val swap = name?.let { Standins.get(it) }
            keep(t.stopped, (if (swap != null) "swapped " else "blocked ") + (request.url.host ?: "") + (request.url.path ?: ""))
            if (swap != null) return swapResponse(request, swap)
            // When the whole host is blocked, the request goes on to the app's own proxy, which drops it, so the page gets a real network error.
            val h = request.url.host
            if (h != null && AdProxy.active() && !standIn(request) && AdBlock.shouldBlock(request.url.scheme + "://" + h + "/", page, reqType(request))) {
                if (AdProxy.mark(h)) return null
            }
            return blockedResponse(request)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (t === current && switchPic != null) switchDone()   // the picture is of the page before
            t.painted = true; view.tag = Color.WHITE; view.setBackgroundColor(Color.WHITE)
            settleIcon(t, 3000L)   // a page can go on loading for long after it shows. An icon that comes later still takes the letter's place
            if (t === current) shell.invalidate()
            if (adsOn) view.evaluateJavascript(AD_JS, null)
            view.postDelayed({
                readPageColour(t)
            }, 500)
            if (t === current) { if (barsExtra() > 0) barsPut(barsAt(), true); barsFitSoon(300L) }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (t === current && switchPic != null) switchDone()   // the picture is of the page before
            t.painted = false; view.tag = bgC; view.setBackgroundColor(bgC)
            if (t === current) { hideAf(); closeFind() }
            if (url.startsWith("http")) { t.waiting.clear(); t.boxes = 0; t.hush = false }
            t.lastGood = System.currentTimeMillis()
            // a translation carries on to the next page of the same site and ends on any other
            t.trRun++
            if (url.startsWith("http") && (hostOf(url) != t.trHost || isBank(hostOf(url), t.priv))) t.trLang = null
            if (!url.startsWith("data:") && !url.startsWith("about:")) {
                // the tab keeps its name while a page on the same site loads, so the chip doesn't flick to the address and back
                if (hostOf(url) != hostOf(t.url)) t.title = ""
                t.url = url; t.errorShown = false; t.errGen = null   // a new address is loading, so the old error page is gone
                awaitIcon(t, url)
            }
            if (t === current) { showAddress(); updateNav() }
            redrawChips()
        }

        // A page that came from a form post can't be reloaded the usual way. The default answer drops the reload without a sound, so load the address again instead.
        override fun onFormResubmission(view: WebView, dontResend: android.os.Message, resend: android.os.Message) {
            dontResend.sendToTarget()
            val u = view.url
            if (u != null && u.startsWith("http")) view.post { view.loadUrl(u) }
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (t === current) pullSpin.loaded()
            snapSoon(t, 600L)
            if (t === current) { barsFitSoon(150L); view.postDelayed({ if (t === current) barsFitSoon() }, 2500L) }
            t.asking = ""
            val bad = t.errorShown || t.errGen != null   // the engine says this for a page that failed too, after the error
            if (url.startsWith("http") && !bad && !t.httpFail) t.failed.remove(url)
            settleIcon(t)
            if (t === current) postDelayed({ startView?.let { if (it.visibility != View.VISIBLE) startCount(it) } }, 1500)   // the number is right before the next new tab shows it
            if (url.startsWith("http") && !bad) view.postDelayed({ findOwnIcon(t, url) }, 900)   // after the engine has had its turn
            if (view.settings.cacheMode == android.webkit.WebSettings.LOAD_NO_CACHE) view.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            if (t.popupShown) t.popupFrom = null
            if (t.resetZoom) { t.resetZoom = false; view.postDelayed({ view.zoomBy(0.1f) }, 300) }   // all the way out, which is how a fresh page sits
            if (adsOn) view.evaluateJavascript(AD_JS, null)
            if (t.trLang != null && url.startsWith("http") && hostOf(url) == t.trHost) translateStep(t, ++t.trRun)
            if (url.startsWith("http")) readPageLang(t, view, url)
            if (url.startsWith("http")) view.postDelayed({ if (t.pageLang == null && t.url.isNotEmpty()) readPageLang(t, view, url) }, 2500)   // pages that fill in their text late
            if (!url.startsWith("data:") && !url.startsWith("about:")) { t.url = url; if (!bad) t.retries = 0 }
            if (!bad && !t.httpFail && url != t.failedUrl && url.startsWith("http")) view.postDelayed({
                // a holding or "not found" page can answer as if all is well, so the page is read before a Dead mark comes off
                if (view.url == url && !t.httpFail) view.evaluateJavascript(LinkProbe.JUNK_JS) { junk -> if (junk != "true") pageWorks(t, url) }
            }, 1500)
            // a page can answer "not found" and still be all there, so its headings are checked against the saved name
            if (!bad && t.httpGone && url.startsWith("http")) view.postDelayed({
                if (view.url == url && t.httpGone) view.evaluateJavascript(LinkProbe.HEADS_JS) { heads -> pageWorks(t, url, heads) }
            }, 1500)
            t.failedUrl = ""
            if (!t.priv && !bad && !t.httpGone && (url.startsWith("http://") || url.startsWith("https://"))) { suggest.visit(url, view.title ?: ""); saveVisitedSoon() }
            bgDone(t)
            if (t === current) { showAddress(); updateNav(); refreshStar() }   // the star is checked again once the page has loaded
            saveTabs()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (!isReload && !t.priv && !t.errorShown && (t.popupFrom == null || t.popupShown) && (url.startsWith("http://") || url.startsWith("https://"))) {
                history.add(url, if (view.url == url) t.title else "")
                saveHistorySoon()
            }
            if (t === current) updateNav()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val raw = error.description?.toString() ?: ""
            val real = realError(AdEngine.hostOf(request.url.toString()), raw)
            val said = real ?: raw
            val code = if (real == null) error.errorCode else if (real.contains("NAME_NOT") || real.contains("DISCONNECTED")) WebViewClient.ERROR_HOST_LOOKUP else if (real.contains("TIMED_OUT")) WebViewClient.ERROR_TIMEOUT else WebViewClient.ERROR_CONNECT
            // no site at all, or no connection, has nothing to do with the secure address
            val nowhere = listOf("NAME_NOT_RESOLVED", "INTERNET_DISCONNECTED", "ADDRESS_UNREACHABLE", "NETWORK_CHANGED").any { said.contains(it) }
            var orig = t.httpOriginal.takeIf { !nowhere }
            if (orig == null && !nowhere) {
                val ru = request.url.toString()
                val typed = t.bareHttp != null && ru == t.bareHttps
                val d = said
                // a site with no working https answers nothing or hangs up. That is the same whether the name was typed, picked from the dropdown or opened from a saved link
                val httpsOnly = code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE || (d.contains("CONNECTION_REFUSED") && request.url.port == -1) || d.contains("EMPTY_RESPONSE") || d.contains("CONNECTION_CLOSED") || d.contains("CONNECTION_RESET")
                if (ru.startsWith("https://") && hostOf(ru) != t.httpTried && (httpsOnly || (typed && code == WebViewClient.ERROR_CONNECT))) {
                    orig = if (typed) t.bareHttp else "http://" + ru.removePrefix("https://")
                    t.httpOriginal = orig; t.upgraded = ru
                }
            }
            if (orig != null && request.url.toString() == t.upgraded) {
                t.url = orig
                // this page gets the same details and log as every other error page, it had neither so its check never finished
                val det0 = "Secure connection to " + hostOf(request.url.toString()) + " failed.\nError: " + said + " (code " + code + ")"
                t.errLog = errReport(t, request.url.toString(), how(request), said + " (code " + code + ")", det0)
                devNote(t, "error", t.errLog)
                showError(view, t) { errorPage(t.priv, orig, "KlickDock tries a secure connection first, and this site wouldn’t make one.", "No secure connection", if (isBank(hostOf(orig), t.priv)) "" else "<a href=\"kd://http?k=$docKey\">Continue over http</a>", details = det0) }
                t.probe = orig
                return
            }
            t.url = request.url.toString()
            val whyText = if (request.url.scheme == "https" && hostOf(t.url) == t.httpTried) "This site pushes you to its secure address, but that address isn’t working, so it can’t be opened." else why(code, said)
            // a dropped connection while opening a page is often a one-off, so the error page tries again by itself a few times, with a visible countdown
            val transient = code == WebViewClient.ERROR_UNKNOWN || code == WebViewClient.ERROR_IO || code == WebViewClient.ERROR_CONNECT
            val det = AdProxy.noteFor(AdEngine.hostOf(t.url)) + (if (t.trace.contains("->")) "\nRedirects: " + t.trace else "") + "\nError: " + said + " (code " + code + ")" + (if (t.blocked > 0) "\n" + t.blocked + " blocked on this page" else "")
            t.errLog = errReport(t, t.url, how(request), said + " (code " + code + ")", det)
            devNote(t, "error", t.errLog)
            if (transient && request.method == "GET" && t.retries < 3 && hostOf(t.url) != t.httpTried) {
                val secs = intArrayOf(5, 6, 8)[t.retries]
                t.retries++
                t.errorShown = true
                showError(view, t) { errorPage(t.priv, t.url, whyText, auto = secs, details = det) }
                t.probe = t.url
                return
            }
            t.errorShown = true
            showError(view, t) { errorPage(t.priv, t.url, whyText, details = det) }
            t.probe = t.url
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) {
                t.failedUrl = request.url.toString(); t.httpFail = true
                t.httpGone = errorResponse.statusCode == 404 || errorResponse.statusCode == 410
                if (errorResponse.responseHeaders?.any { it.key.equals("cf-mitigated", true) } == true) dropPc(t, request.url.toString())
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            val bad = hostOf(error.url ?: "")
            // a picture, script or frame on the page with a bad certificate must not replace the page. Only the page's own address gets the error screen.
            val pageHost = hostOf(view.url ?: t.url)
            if (bad != pageHost && bad != hostOf(t.url) && (bad.isEmpty() || bad != t.asking)) { handler.cancel(); return }
            val bank = isBank(bad, t.priv) || isBank(pageHost, t.priv) || isBank(hostOf(t.url), t.priv)
            if (!bank && bad.isNotEmpty() && (sslOk.contains(bad) || (t.priv && privSslOk.contains(bad)))) { handler.proceed(); return }
            handler.cancel()
            t.url = error.url ?: t.url
            val cert = certReport(error)
            t.errLog = errReport(t, t.url, "", "The certificate was turned down", cert)
            devNote(t, "error", t.errLog)
            t.probe = t.url
            showError(view, t) { errorPage(t.priv, t.url, "This site’s security certificate doesn’t check out, so the page wasn’t opened. Someone could be listening in.", "Connection not secure", if (bank) "" else "<a href=\"kd://sslok?k=$docKey\">Continue anyway<small>NOT SAFE</small></a>", details = cert) }
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            fun ask() {
                val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
                val box = LinearLayout(ctx)
                box.orientation = LinearLayout.VERTICAL
                box.setPadding(dp(22), dp(8), dp(22), 0)
                val user = EditText(ctx); user.hint = "User name"; user.setSingleLine(true)
                val pass = EditText(ctx); pass.hint = "Password"; pass.setSingleLine(true)
                pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                listOf(user, pass).forEach { winField(it); it.textSize = 15f }
                box.addView(user)
                box.addView(pass, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(10) })
                AlertDialog.Builder(ctx).setTitle("Sign in to $host").setMessage(realm).setView(box)
                    .setPositiveButton("Sign in") { _, _ -> handler.proceed(user.text.toString(), pass.text.toString()) }
                    .setNegativeButton("Cancel") { _, _ -> handler.cancel() }
                    .setOnCancelListener { handler.cancel() }
                    .create().also { it.show(); themeDialog(it) }
            }
            if (onView(t)) ask() else if (t.signIns.size < 5) t.signIns.add { ask() } else handler.cancel()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            revive(t, view)
            return true
        }
    }

    /** A page's process died, which can take every tab with it. The tab keeps its place and gets a fresh web view at the same address, and only the one on screen loads again straight away. */
    private fun revive(t: Tab, dead: WebView) {
        if (t.web !== dead || !(normalTabs.contains(t) || privateTabs.contains(t))) return
        devNote(t, "crash", "A page's process died: " + t.url)
        if (t === current && customView != null) leaveFullscreen()
        if (covering === t) covering = null
        val shown = t === current
        if (shown && switchPic != null) switchDone()
        val seen = dead.visibility
        content.removeView(dead)
        dead.destroy()
        t.web = PullWeb(act)
        t.ident = "?"; t.loaded = false; t.painted = false; t.errGen = null; t.errorShown = false; t.failed.clear(); t.asking = ""
        t.waiting.clear(); t.signIns.clear()
        wire(t)
        if (shown) (t.web as? PullWeb)?.below = barsExtra() + barsOdd
        t.web.visibility = seen
        if (t === bgWait) post(bgTimeout)
        if (shown && isOpen) {
            val now = System.currentTimeMillis()
            val again = now - t.crashedAt < 60000
            t.crashedAt = now
            if (again && t.url.startsWith("http")) {
                // loading it by itself once more could go round for ever
                t.loaded = true; t.errorShown = true; t.firstUrl = t.url
                showError(t.web, t) { errorPage(t.priv, t.url, "This page stopped working twice in a row. It may be too heavy for this device.", "Page crashed") }
                t.errLog = errReport(t, t.url, "", "The page's process died twice within a minute", ""); t.probe = t.url
            } else { loadIfNeeded(t); act.toast("The page stopped working, so it was loaded again") }
        }
        if (shown) updateNav()
        redrawChips()
    }

    /** What went wrong in everyday words. The engine's own error name stays under Show details. */
    private fun why(code: Int, raw: String): String {
        fun has(x: String) = raw.contains(x)
        return when {
            has("INTERNET_DISCONNECTED") -> "You\u2019re offline. Check your Wi-Fi or mobile data."
            has("NETWORK_CHANGED") -> "Your connection changed while the page was loading. Try again."
            has("NAME_NOT_RESOLVED") || code == WebViewClient.ERROR_HOST_LOOKUP -> "There\u2019s no site at this address, or you\u2019re offline. Check the spelling and your connection."
            has("EMPTY_RESPONSE") -> "The site hung up without sending anything. It may be busy or down, so give it a moment."
            has("CONNECTION_REFUSED") -> "The site turned the connection away. It may be down for now."
            has("CONNECTION_RESET") || has("CONNECTION_CLOSED") -> "The connection was cut off before the page arrived. Trying again often fixes it."
            has("TIMED_OUT") || code == WebViewClient.ERROR_TIMEOUT -> "The site took too long to reply. It may be busy, so give it a moment."
            has("ADDRESS_UNREACHABLE") -> "This device couldn\u2019t reach the site. Check your connection, or your VPN if you use one."
            has("TOO_MANY_REDIRECTS") || code == WebViewClient.ERROR_REDIRECT_LOOP -> "The site keeps sending you round in circles. Clearing your cookies may help."
            has("SSL_") || code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "A secure connection couldn\u2019t be set up with this site."
            code == WebViewClient.ERROR_UNSUPPORTED_SCHEME -> "This kind of link can\u2019t be opened here."
            code == WebViewClient.ERROR_CONNECT -> "Couldn\u2019t connect to the site. It may be down for now."
            code == WebViewClient.ERROR_IO -> "The connection dropped while the page was loading."
            else -> "Something went wrong loading this page. Show details says what."
        }
    }

    /** With Shield on the page only sees its connection to the app's proxy close, whatever was wrong. This is what the proxy ran into, or null when it had no trouble. */
    private fun realError(host: String, raw: String): String? {
        if (listOf("EMPTY_RESPONSE", "CONNECTION_CLOSED", "CONNECTION_RESET", "TUNNEL_CONNECTION_FAILED").none { raw.contains(it) }) return null
        val r = AdProxy.failure(host) ?: return null
        val offline = try { (act.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork == null } catch (e: Exception) { false }
        return if (offline) "net::ERR_INTERNET_DISCONNECTED" else r
    }

    private fun certReport(e: SslError): String {
        val what = when (e.primaryError) {
            SslError.SSL_EXPIRED -> "it has expired"
            SslError.SSL_IDMISMATCH -> "it is for another address"
            SslError.SSL_NOTYETVALID -> "it isn\u2019t valid yet"
            SslError.SSL_UNTRUSTED -> "nobody this device trusts has signed it"
            SslError.SSL_DATE_INVALID -> "its dates are wrong"
            else -> "it is faulty"
        }
        val c = e.certificate ?: return "Certificate: $what"
        val day = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK)
        return "Certificate: " + what + "\nIssued to: " + (c.issuedTo?.cName ?: "?") + "\nIssued by: " + (c.issuedBy?.let { it.oName?.takeIf { n -> n.isNotEmpty() } ?: it.cName } ?: "?") +
            (if (c.validNotBeforeDate != null && c.validNotAfterDate != null) "\nValid: " + day.format(c.validNotBeforeDate) + " to " + day.format(c.validNotAfterDate) else "")
    }

    private var lastProbe = ""
    private var lastProbeFor = ""   // the site it was for

    // what a private tab did is never written down
    private fun devNote(t: Tab, kind: String, text: String) { if (devMode && !t.priv) DevTools.note(act, kind, text) }

    /** Shows one of the "can't load" pages in a new tab, without needing anything to be broken. */
    fun previewError(kind: String) {
        if (tabs.size >= maxTabs) { act.toast("Too many tabs open. Close a few first."); return }
        if (priv) switchMode(false)
        show()
        val url = "https://example.com/preview"
        val t = addTab(url, false)
        t.loaded = true; t.probe = url
        showError(t.web, t) {
            when (kind) {
                "offline" -> errorPage(false, url, why(0, "INTERNET_DISCONNECTED"))
                "address" -> errorPage(false, url, why(0, "NAME_NOT_RESOLVED"))
                "slow" -> errorPage(false, url, why(0, "TIMED_OUT"))
                "refused" -> errorPage(false, url, why(0, "CONNECTION_REFUSED"))
                "loop" -> errorPage(false, url, why(0, "TOO_MANY_REDIRECTS"))
                "secure" -> errorPage(false, url, "KlickDock tries a secure connection first, and this site wouldn\u2019t make one.", "No secure connection", "<a href=\"kd://http?k=$docKey\">Continue over http</a>")
                "cert" -> errorPage(false, url, "This site\u2019s security certificate doesn\u2019t check out, so the page wasn\u2019t opened. Someone could be listening in.", "Connection not secure", "<a href=\"kd://sslok?k=$docKey\">Continue anyway<small>NOT SAFE</small></a>")
                else -> errorPage(false, url, "This page stopped working twice in a row. It may be too heavy for this device.", "Page crashed")
            }
        }
        select(t)
    }

    /** Draws the new tab page again after a testing switch changes. */
    fun refreshStart() { for (v in startViews) v?.tag = null; if (isOpen) buildStart() }

    private fun how(r: WebResourceRequest) = "Method: " + r.method + "  redirect: " + r.isRedirect + "  tapped by you: " + r.hasGesture() + "\n"

    /** Everything about the failed page that helps to find the cause. Goes at the top of the error log. */
    private fun errReport(t: Tab, address: String, how: String, error: String, det: String): String {
        val sb = StringBuilder()
        sb.append("PAGE\n")
        sb.append("Failed address: ").append(address).append('\n').append(how)
        sb.append("Opened from: ").append(t.firstUrl).append('\n')
        sb.append("Tab address: ").append(t.url).append("  private tab: ").append(t.priv).append("  desktop site: ").append(t.desktop).append('\n')
        sb.append("Moved to https by HTTPS-only: ").append(t.upgraded ?: "no").append("  retries so far: ").append(t.retries).append('\n')
        sb.append("Error: ").append(error).append('\n')
        if (det.startsWith("Certificate")) sb.append(det).append('\n')
        sb.append("Extra headers KlickDock adds: ").append(privacyHeaders().entries.joinToString(", ") { it.key + ": " + it.value }.ifEmpty { "none" }).append('\n')
        sb.append("Blocked on this page so far: ").append(t.blocked).append('\n')
        sb.append("\nSETTINGS\n")
        sb.append("Shield: ").append(if (adsOn) "on" else "off").append("  proxy: ").append(if (AdProxy.active()) "on" else "off").append('\n')
        sb.append("HTTPS-only: ").append(Shield.httpsOn).append("  strip tracking: ").append(Shield.stripOn).append("  Do Not Track/GPC: ").append(Shield.dntOn)
            .append("  block 3rd-party cookies: ").append(Shield.thirdOff).append("  reduce fingerprinting: ").append(Shield.fpOn).append("  safe browsing: ").append(Shield.safeOn).append('\n')
        sb.append(det.lines().filter { it.startsWith("Shield proxy") }.joinToString("\n")).append('\n')
        sb.append("\nDEVICE\n")
        val ver = try { act.packageManager.getPackageInfo(act.packageName, 0).versionName } catch (e: Throwable) { "?" }
        sb.append("KlickDock ").append(ver).append("  Android ").append(android.os.Build.VERSION.RELEASE).append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")  ")
            .append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append('\n')
        sb.append("WebView: ").append(try { WebViewCompat.getCurrentWebViewPackage(act)?.let { it.packageName + " " + it.versionName } } catch (e: Throwable) { null } ?: "?").append('\n')
        sb.append("Identity: the engine's own, with the Chrome look on Google sign-in pages only\n")
        sb.append("Identity sent: ").append(t.web.settings.userAgentString).append('\n')
        val host = hostOf(t.url)
        val recent = QueryLog.list().filter { it.host == host || it.page == host }.takeLast(12)
        if (recent.isNotEmpty()) {
            sb.append("\nRECENT REQUESTS FOR THIS SITE (newest last)\n")
            for (e in recent) sb.append(if (e.blocked) "blocked  " else "allowed  ").append(e.host).append("  x").append(e.count).append('\n')
        }
        return sb.toString().trim()
    }

    /** When the details of a failed page are opened, the app tries the same site itself, outside the page, and puts what it finds there and in the log. */
    private fun probeSite(view: WebView, url: String) {
        val host = hostOf(url)
        if (host.isEmpty() || !url.startsWith("http")) return
        val wvUa = view.settings.userAgentString ?: ""
        val ffUa = "Mozilla/5.0 (Android 16; Mobile; rv:134.0) Gecko/134.0 Firefox/134.0"
        val path = try { java.net.URI(url).rawPath.orEmpty().ifEmpty { "/" } } catch (e: Throwable) { "/" }
        val net = try {
            val cm = act.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val c = cm.getNetworkCapabilities(cm.activeNetwork)
            if (c == null) "no network" else listOfNotNull(
                if (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) "VPN" else null,
                if (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) "Wi-Fi" else null,
                if (c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) "mobile data" else null,
                if (c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "internet confirmed" else "internet not confirmed"
            ).joinToString(", ")
        } catch (e: Throwable) { "unknown" }
        Thread {
            val sb = StringBuilder("CHECK MADE BY THE APP (outside the page)\nNetwork: " + net + "\n")
            try {
                val t0 = System.currentTimeMillis()
                val all = java.net.InetAddress.getAllByName(host)
                sb.append("DNS for ").append(host).append(": ").append(all.joinToString(", ") { it.hostAddress ?: "?" }.take(200)).append(" (").append(System.currentTimeMillis() - t0).append(" ms)\n")
                for (a in all.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }.take(3)) {
                    val t1 = System.currentTimeMillis()
                    try {
                        val raw = java.net.Socket()
                        raw.connect(java.net.InetSocketAddress(a, 443), 4000)
                        val c1 = System.currentTimeMillis() - t1
                        try {
                            val ss = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory).createSocket(raw, host, 443, true) as javax.net.ssl.SSLSocket
                            ss.soTimeout = 6000
                            ss.startHandshake()
                            sb.append("Connect ").append(a.hostAddress).append(": ok (").append(c1).append(" ms), secure handshake ok (").append(ss.session.protocol).append(", ").append(System.currentTimeMillis() - t1).append(" ms)\n")
                            ss.close()
                        } catch (e: Throwable) { sb.append("Connect ").append(a.hostAddress).append(": ok (").append(c1).append(" ms), secure handshake FAILED ").append(e.javaClass.simpleName).append(" ").append((e.message ?: "").take(80)).append('\n'); try { raw.close() } catch (x: Throwable) { } }
                    } catch (e: Throwable) { sb.append("Connect ").append(a.hostAddress).append(": ").append(e.javaClass.simpleName).append(" ").append((e.message ?: "").take(60)).append('\n') }
                }
            } catch (e: Throwable) { sb.append("DNS failed: ").append(e.javaClass.simpleName).append(" ").append((e.message ?: "").take(60)).append('\n') }
            // the same route the page takes: through the Shield proxy inside the app
            val pp = AdProxy.port()
            if (AdProxy.active() && pp > 0) {
                val t3 = System.currentTimeMillis()
                var step = "connecting to the proxy"
                try {
                    val raw = java.net.Socket()
                    raw.connect(java.net.InetSocketAddress("127.0.0.1", pp), 3000)
                    raw.soTimeout = 9000
                    step = "asking the proxy for a tunnel"
                    raw.getOutputStream().write(("CONNECT " + host + ":443 HTTP/1.1\r\nHost: " + host + ":443\r\n\r\n").toByteArray())
                    raw.getOutputStream().flush()
                    val ins = raw.getInputStream()
                    val head = StringBuilder()
                    while (head.length < 2000) { val b = ins.read(); if (b < 0) break; head.append(b.toChar()); if (head.endsWith("\r\n\r\n")) break }
                    val status = head.lines().firstOrNull().orEmpty().ifEmpty { "(closed with no answer)" }
                    sb.append("Through Shield proxy: tunnel answer '").append(status).append("' (").append(System.currentTimeMillis() - t3).append(" ms)\n")
                    if (status.contains(" 200")) {
                        step = "secure handshake through the tunnel"
                        val ss = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory).createSocket(raw, host, 443, true) as javax.net.ssl.SSLSocket
                        ss.soTimeout = 9000
                        ss.startHandshake()
                        step = "page request through the tunnel"
                        ss.outputStream.write(("GET / HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: " + wvUa + "\r\nConnection: close\r\n\r\n").toByteArray())
                        ss.outputStream.flush()
                        val first = ss.inputStream.bufferedReader().readLine() ?: "(closed with no answer)"
                        sb.append("Through Shield proxy: handshake ok, page answer '").append(first.take(60)).append("' (").append(System.currentTimeMillis() - t3).append(" ms)\n")
                        ss.close()
                    } else raw.close()
                } catch (e: Throwable) { sb.append("Through Shield proxy: FAILED while ").append(step).append(": ").append(e.javaClass.simpleName).append(" ").append((e.message ?: "").take(80)).append(" (").append(System.currentTimeMillis() - t3).append(" ms)\n") }
            } else sb.append("Through Shield proxy: not used (proxy off)\n")
            val out = java.util.concurrent.ConcurrentHashMap<Int, String>()
            fun get(n: Int, label: String, addr: String, agent: String) = Thread {
                val t2 = System.currentTimeMillis()
                val r = try {
                    val c = java.net.URL(addr).openConnection() as javax.net.ssl.HttpsURLConnection
                    c.connectTimeout = 6000; c.readTimeout = 8000; c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", agent)
                    val code = c.responseCode
                    val hd = listOf("Server", "CF-RAY", "Location", "Content-Type", "Retry-After").mapNotNull { k -> c.getHeaderField(k)?.let { k + ": " + it.take(80) } }.joinToString(" | ")
                    var body = ""
                    if (addr.contains("cdn-cgi/trace")) body = "\n    " + (try { c.inputStream.bufferedReader().readText().lines().filter { it.startsWith("ip=") || it.startsWith("colo=") || it.startsWith("loc=") || it.startsWith("http=") || it.startsWith("tls=") || it.startsWith("warp=") }.joinToString("  ") } catch (e: Throwable) { "" })
                    c.disconnect()
                    "HTTP " + code + " (" + (System.currentTimeMillis() - t2) + " ms)" + (if (hd.isNotEmpty()) "  " + hd else "") + body
                } catch (e: Throwable) { "FAILED " + e.javaClass.simpleName + " " + (e.message ?: "").take(80) + " (" + (System.currentTimeMillis() - t2) + " ms)" }
                out[n] = label + ": " + r
            }
            val jobs = listOf(
                get(1, "Front page as KlickDock", "https://" + host + "/", wvUa),
                get(2, "Front page as Firefox", "https://" + host + "/", ffUa),
                get(3, "Failed page as KlickDock", "https://" + host + path, wvUa),
                get(4, "Failed page as Firefox", "https://" + host + path, ffUa),
                get(5, "Site's own connection info", "https://" + host + "/cdn-cgi/trace", ffUa),
                get(6, "Control, Cloudflare", "https://www.cloudflare.com/cdn-cgi/trace", ffUa),
                get(7, "Control, BBC", "https://www.bbc.co.uk/", ffUa)
            )
            jobs.forEach { it.start() }
            jobs.forEach { try { it.join(16000) } catch (e: Throwable) { } }
            for (n in 1..7) sb.append(out[n] ?: "(no answer in time)").append('\n')
            val text = sb.toString().trim()
            lastProbe = text; lastProbeFor = host
            try { Thread.sleep(300) } catch (e: Throwable) { }
            view.post { try { view.evaluateJavascript("var e=document.getElementById('kdx');if(e)e.textContent=" + org.json.JSONObject.quote(text), null) } catch (e: Throwable) { } }
        }.start()
    }

    private fun errPal(): Map<String, String> = mapOf(
        "ink" to (skin?.let { hex(it.ink) } ?: if (light) "#181a20" else "#eef1f6"),
        "muted" to (skin?.let { hex(it.muted) } ?: if (light) "#5f6676" else "#98a1b3"),
        "bg" to (skin?.let { hex(it.bg) } ?: if (light) "#f5f3ef" else "#0f1115"),
        "card" to (skin?.let { "rgba(" + Color.red(it.chip) + "," + Color.green(it.chip) + "," + Color.blue(it.chip) + ",.86)" } ?: if (light) "rgba(255,255,255,.86)" else "rgba(23,26,33,.84)"),
        "line" to (skin?.let { hex(it.line) } ?: if (light) "#d8d2c4" else "#2a2f3a"),
        "edge" to (skin?.let { hex(it.edge) } ?: if (light) "#6f6753" else "#8a93a8"),
        "acc" to (skin?.let { hex(it.accent) } ?: if (light) "#c27800" else "#ffb224"),
        "orb" to (if (light) "0.45" else "0.3"))

    /** Switches an open error page to the current theme in place, so the orbs keep floating and the colours fade. */
    private fun errThemeJs() = "if(window.kdTheme)kdTheme({" + errPal().entries.joinToString(",") { "\"" + it.key + "\":\"" + it.value + "\"" } + "});"

    /**
     * Where the right and bottom of the app are on the screen, for placing pop-ups. That is the screen's size, except
     * in the box a forced tablet layout is drawn in, which starts further in.
     */
    private fun rightEdge(): Int = boxEdge()?.right ?: resources.displayMetrics.widthPixels
    private fun bottomEdge(): Int = boxEdge()?.bottom ?: resources.displayMetrics.heightPixels
    private fun boxEdge(): android.graphics.Rect? = if (devMode) DevTools.boxOnScreen(act) else null

    /** How the app's own pages are laid out. While a layout is forced the width is given, or the page comes out too wide and off centre. */
    private fun ownViewport(): String {
        val wide = if (devMode) DevTools.webWidth(act) else 0
        return if (wide > 0) "width=$wide" else "width=device-width,initial-scale=1"
    }

    private fun errorPage(secret: Boolean, url: String, why: String, title: String = "Can\u2019t open this page", extra: String = "", auto: Int = 0, details: String = "", blocked: Boolean = false): String {
        val pal = errPal()
        val vars = pal.entries.joinToString(";") { "--" + it.key + ":" + it.value }
        val host = hostOf(url).removePrefix("www.").ifEmpty { url.take(40) }
        val letter = TextUtils.htmlEncode((host.firstOrNull { it.isLetterOrDigit() } ?: 'K').uppercase())
        val kicker = if (auto > 0) "Trying again" else if (title == "Can\u2019t open this page") "Couldn\u2019t open" else title
        val primary = if (auto > 0) "Try now" else "Try again"
        val retry = if (auto > 0) "kd://retry?k=$docKey" else "kd://retry?m=1&k=$docKey"
        val moreInfo = TextUtils.htmlEncode(url + (if (details.isNotEmpty()) "\n" + details else ""))
        val probeInfo = TextUtils.htmlEncode(if (secret) "Not looked into any further, as this is a private tab." else if (lastProbe.isEmpty() || lastProbeFor != hostOf(url)) "Checking the site from the app…" else "Previous check:\n" + lastProbe)
        val script = if (auto > 0) "<script>var tm=setTimeout(function(){location.href='kd://retry?k=$docKey'}," + (auto * 1000) + ");document.querySelector('details').addEventListener('toggle',function(){if(this.open){clearTimeout(tm);var b=document.querySelector('.bar');if(b)b.style.display='none';var k=document.querySelector('.k');if(k)k.textContent='Paused'}})</script>" else ""
        val bar = if (auto > 0) "<div class=\"bar\"><i style=\"animation-duration:" + auto + "s\"></i></div>" else ""
        val ways = if (blocked) "" else "<div class=\"r\"><a class=\"p\" href=\"$retry\">$primary</a><a href=\"kd://external?k=$docKey\">Other browser</a></div>"
        // a page Shield blocked didn't fail, so there is nothing to try again or to look into
        val more = if (blocked) "" else """<details ontoggle="this.firstChild.textContent=this.open?'Hide details ‹':'Show details ›';if(this.open&&!window.kdAsked){window.kdAsked=1;location.href='kd://probe?k=$docKey'}"><summary>Show details ›</summary><pre>$moreInfo</pre><pre id="kdx">$probeInfo</pre><a class="lg" href="kd://log?k=$docKey">Download log</a></details>"""
        return """${if (blocked) "<!doctype html><title>" + TextUtils.htmlEncode(host) + "</title>" else ""}<html><head><meta name="viewport" content="${ownViewport()}"><style>
:root{$vars}
body,.c,a,pre,p,.k,.bar,.o,details,summary{transition:color .35s,background-color .35s,border-color .35s,opacity .35s}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html{overflow-x:hidden}body{margin:0;min-height:100vh;box-sizing:border-box;padding:20px;display:flex;font-family:sans-serif;color:var(--ink);background:var(--bg);overflow-x:hidden;overflow-y:auto}
.o{position:fixed;inset:-20%;z-index:0;pointer-events:none;opacity:var(--orb);animation:d 9s ease-in-out infinite alternate;background:radial-gradient(40% 35% at 20% 25%,rgba(255,170,30,.70),transparent 70%),radial-gradient(35% 40% at 80% 70%,rgba(255,110,50,.52),transparent 70%)}
.o.b{animation-duration:13s;animation-direction:alternate-reverse;background:radial-gradient(30% 30% at 60% 15%,rgba(160,90,255,.45),transparent 70%),radial-gradient(45% 30% at 30% 85%,rgba(255,200,70,.40),transparent 70%)}
@keyframes d{from{transform:translate3d(-4%,-3%,0) scale(1)}to{transform:translate3d(4%,3%,0) scale(1.08)}}
.c{position:relative;z-index:1;margin:auto;padding:26px 24px;max-width:430px;width:100%;border-radius:22px;border:1px solid var(--line);background:var(--card);box-shadow:0 20px 60px rgba(0,0,0,.35)}
.t{width:50px;height:50px;border-radius:15px;display:grid;place-items:center;font-weight:800;font-size:24px;color:#1b1204;background:linear-gradient(135deg,#ffb224,#ff7a45);box-shadow:0 6px 18px rgba(255,140,40,.35)}
.k{margin-top:14px;color:var(--acc);font-size:12px;font-weight:700;letter-spacing:.09em;text-transform:uppercase}
h1{font-size:1.6rem;margin:6px 0;overflow-wrap:anywhere}
p{color:var(--muted);line-height:1.5;margin:6px 0}
.bar{height:3px;border-radius:2px;background:var(--line);margin-top:16px;overflow:hidden}.bar i{display:block;height:100%;width:0;background:var(--acc);animation:f linear forwards}
@keyframes f{to{width:100%}}
.r{display:flex;gap:10px;margin-top:18px}
a{display:block;text-align:center;padding:12px;border-radius:13px;font-weight:700;text-decoration:none;color:var(--ink);border:1.5px solid var(--edge)}
.r a{flex:1}
.x a{color:var(--ink);border-color:var(--edge);font-weight:600}.x small{color:#e5484d;font-size:.75rem;font-weight:700;margin-left:8px;letter-spacing:.04em}
a.p{background:rgba(255,178,36,.16);color:var(--acc);border-color:var(--acc)}
.x a{margin-top:10px}
a.lg{display:inline-block;margin-top:12px;padding:9px 16px;border:1px solid var(--acc);border-radius:999px;color:var(--acc);font-size:.85rem;text-decoration:none}details{margin-top:14px;color:var(--muted);font-size:.85rem}summary{cursor:pointer;list-style:none}summary::-webkit-details-marker{display:none}
pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:8px 0 0;padding:10px;border-radius:10px;border:1px solid var(--line);font:12px/1.5 monospace}
</style></head><body><i class="o"></i><i class="o b"></i><script>(function(){var o=document.querySelectorAll(".o"),t=Date.now()/1000;o[0].style.animationDelay=-(t%18)+"s";o[1].style.animationDelay=-(t%26)+"s"})();window.kdTheme=function(v){var s=document.documentElement.style;for(var k in v)s.setProperty("--"+k,v[k])}</script><div class="c"><div class="t">$letter</div><div class="k">${TextUtils.htmlEncode(kicker)}</div><h1>${TextUtils.htmlEncode(host)}</h1><p>${TextUtils.htmlEncode(why)}</p>$bar
$ways<div class="x"${if (blocked) " style=\"margin-top:18px\"" else ""}>$extra</div>
$more</div>$script</body></html>"""
    }

    private fun openOtherApp(url: String) {
        var fallback = ""
        try {
            val i = if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
            fallback = i.getStringExtra("browser_fallback_url") ?: ""
            // a page chooses the app and the address, nothing more: no say in what that app may read, and none of this app's own files
            i.flags = 0
            val to = (i.data?.scheme ?: "").lowercase()
            if (to == "content" || to == "file") throw Exception("not for a page to hand out")
            i.addCategory(Intent.CATEGORY_BROWSABLE)
            i.component = null
            i.selector = null
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            act.startActivity(i)
        } catch (e: Exception) {
            val t = current
            if (t != null && (fallback.startsWith("https://") || fallback.startsWith("http://"))) t.web.loadUrl(cleanUrl(t, fallback))
            else act.toast("No app can open that link")
        }
    }

    private fun onView(t: Tab) = t === current && isOpen && act.inFront

    /** Runs now when the tab is on screen, otherwise once it is, so a page out of sight can't put a question over something else. */
    private fun whenSeen(t: Tab, go: () -> Unit) { if (onView(t)) go() else if (t.waiting.size < 5) t.waiting.add(go) }
    private fun askWaiting() {
        val t = current ?: return
        if ((t.waiting.isEmpty() && t.signIns.isEmpty()) || !onView(t)) return
        val list = t.waiting + t.signIns; t.waiting.clear(); t.signIns.clear()
        list.forEach { it() }
    }

    /** A page's own message boxes. While one is up every page stands still, so one from a tab out of sight can't wait and is answered with No. */
    private fun pageBox(t: Tab, url: String, message: String, cancelable: Boolean, input: EditText?, ok: () -> Unit, no: () -> Unit) {
        if (!onView(t) || t.hush) { no(); return }
        val now = System.currentTimeMillis()
        t.boxes = if (now - t.boxAt < 10000) t.boxes + 1 else 1
        dialog(url, message, cancelable, input, { t.boxAt = System.currentTimeMillis(); ok() }, { t.boxAt = System.currentTimeMillis(); no() }, if (t.boxes >= 3) ({ t.hush = true; no() }) else null)
    }

    private fun chrome(t: Tab) = object : WebChromeClient() {
        override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
            if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) keep(t.errors, m.message())
            return false
        }
        // a video with no picture of its own gets a clear one, not the engine's huge blurry play icon, so the site's thumbnail shows through
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (newProgress >= 100) settleIcon(t)
            if (t !== current) return
            if (newProgress < 30) barsAway(false)   // a new page starts with its bars showing
            progress.progress = newProgress
            val was = progress.visibility
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.INVISIBLE
            // this is called many times a second while a page loads, and redrawing the whole bar each time made it stutter
            val at = android.os.SystemClock.uptimeMillis()
            if (was != progress.visibility || newProgress >= 100 || at - navDrawnAt > 300) { navDrawnAt = at; updateNav() }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon == null) return
            pileIcon(t, view, icon)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (title == null || title.startsWith("data:") || title.startsWith("about:") || t.errorShown) return
            if (t.title.isNotEmpty() && (title.startsWith("http") || title == hostOf(t.url))) return   // a page's own address used as a title is only a stop on the way
            // a title that changes again within a moment is only a stop on the way, so the chip waits for it to settle
            t.pendingTitle = title
            val at = view.url
            if (!t.priv && at != null) { history.retitle(at, title); saveHistorySoon() }
            view.postDelayed({ if (t.pendingTitle == title && !t.closing && t.title != title) { t.title = title; redrawChips() } }, if (t.title.isEmpty()) 0 else 450)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || tabs.size >= maxTabs) return false
            val hit = try { view.hitTestResult.type } catch (e: Exception) { 0 }
            val link = hit == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
            val href = try { view.hitTestResult.extra } catch (e: Exception) { null }
            val from = AdEngine.hostOf(t.url)
            val guard = adsOn && !siteOff(from, t.priv)
            val n = addTab("", !guard, PullWeb(act))
            n.loaded = true
            n.opener = t
            if (guard) {
                n.popupFrom = from
                n.popupLink = link
                n.popupHref = href
                n.popupOrigin = t
                n.popupAt = System.currentTimeMillis()
                n.chip?.visibility = View.GONE
                postDelayed({ popupTimeout(n) }, 5000)
            }
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = n.web
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            tabs.firstOrNull { it.web === window }?.let { closeTab(it) }
        }

        override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
            act.chooseFile(callback, params)

        override fun onPermissionRequest(request: PermissionRequest) {
            val want = request.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
            if (want.isEmpty()) {
                // copy protected video. It gives the site an id for this device, so it is asked for and never given to a private tab
                val drm = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                if (t.priv || drm !in request.resources) { request.deny(); return }
                val site = request.origin?.host ?: ""
                post { whenSeen(t) { sitePermission(site, "protected video", "ask", "Play protected video?", (if (site.isEmpty()) "This page" else site) + " wants to play video that is copy protected. It needs an identifier from this device to do that.") { ok ->
                    try { if (ok) request.grant(arrayOf(drm)) else request.deny() } catch (e: Exception) { }
                } } }
                return
            }
            val host = request.origin?.host ?: ""
            val what = if (want.size == 2) "camera and microphone" else if (want[0] == PermissionRequest.RESOURCE_VIDEO_CAPTURE) "camera" else "microphone"
            val need = ArrayList<String>()
            if (want.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) need.add(android.Manifest.permission.CAMERA)
            if (want.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) need.add(android.Manifest.permission.RECORD_AUDIO)
            post { whenSeen(t) {
                sitePermission(host, what, Shield.camMode, inPrivate = t.priv) { ok ->
                    if (!ok) { try { request.deny() } catch (e: Exception) { }; return@sitePermission }
                    act.askAndroidPerms(need.toTypedArray()) { granted ->
                        try { if (granted) request.grant(want.toTypedArray()) else request.deny() } catch (e: Exception) { }
                    }
                }
            } }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            val host = try { Uri.parse(origin).host ?: origin } catch (e: Exception) { origin }
            post { whenSeen(t) {
                sitePermission(host, "location", Shield.locMode, inPrivate = t.priv) { ok ->
                    if (!ok) { callback.invoke(origin, false, false); return@sitePermission }
                    act.askAndroidPerms(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), any = true) { granted ->
                        callback.invoke(origin, granted, false)
                    }
                }
            } }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) { callback.onCustomViewHidden(); return }
            customView = view
            customCb = callback
            view.setBackgroundColor(Color.BLACK)
            addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            shell.visibility = View.GONE
            act.setFullscreen(true)
        }

        override fun onHideCustomView() { leaveFullscreen() }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
            pageBox(t, url, message, false, null, { result.confirm() }, { result.cancel() })
            return true
        }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            pageBox(t, url, message, true, null, { result.confirm() }, { result.cancel() })
            return true
        }

        override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
            val input = EditText(act)
            input.setText(defaultValue ?: "")
            input.setSingleLine(true)
            pageBox(t, url, message, true, input, { result.confirm(input.text.toString()) }, { result.cancel() })
            return true
        }
    }

    /** The system dialogs (sign-in, page alerts) in the app's colours instead of Android's blue. */
    val dialogThemeRes: Int get() = if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert

    /** The Shield windows come up from the bottom edge of the screen: rounded on top, square at the bottom where they meet the edge. */
    private fun dockWindow(w: android.view.Window?, fill: Int, width: Int, height: Int) {
        if (w == null) return
        easyButtons(w)
        val r = dp(22).toFloat()
        w.setBackgroundDrawable(goldTop(fill, r, if (devMode) DevTools.foot else 0f))
        // the panel's colour runs on under the gesture bar, to the very bottom of the screen
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        if (android.os.Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false)
        w.navigationBarColor = fill
        if (android.os.Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        w.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        w.setWindowAnimations(R.style.ShieldWindowOut)   // closing slides it back down
        w.setLayout(width, height)
        // the window is placed above the system bar, so it is pushed down by the bar's height and its colour reaches the screen edge
        val inset = if (android.os.Build.VERSION.SDK_INT >= 30) (act.window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0) else 0
        val lift = if (devMode) DevTools.lift(act) else 0
        w.attributes = w.attributes.also { it.y = lift - (if (inset > 0) inset else navH()) }
    }

    /**
     * Gives the small buttons of a window a wide margin. A finger that comes down beside one, on nothing else that can be tapped,
     * counts as on the nearest button. The whole touch is moved over by the same amount, so swiping from there still scrolls.
     */
    private inner class NearTaps(val win: android.view.Window, val was: android.view.Window.Callback) : android.view.Window.Callback by was {
        private var dx = 0f
        private var dy = 0f
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) aim(e.x, e.y)
            if (dx == 0f && dy == 0f) return was.dispatchTouchEvent(e)
            e.offsetLocation(dx, dy)
            val used = was.dispatchTouchEvent(e)
            e.offsetLocation(-dx, -dy)
            return used
        }
        private fun aim(x: Float, y: Float) {
            dx = 0f; dy = 0f
            val top = win.decorView
            if (x < 0 || y < 0 || x >= top.width || y >= top.height) return   // outside the window, which closes it
            var best = dp(18).toFloat()
            var taken = false
            val r = android.graphics.Rect()
            fun look(v: View) {
                if (taken || v.visibility != View.VISIBLE || !v.getGlobalVisibleRect(r)) return
                val on = x >= r.left && x < r.right && y >= r.top && y < r.bottom
                if (on && (v.isClickable || v.tag == STRIP)) { taken = true; return }
                if (v.isClickable && v.isEnabled && v.height <= dp(48) && v !is EditText && v !is android.widget.CompoundButton && (v is TextView || v is ImageView) && r.width() > 4 && r.height() > 4) {
                    val mx = x.coerceIn(r.left + 2f, r.right - 2f) - x
                    val my = y.coerceIn(r.top + 2f, r.bottom - 2f) - y
                    val far = Math.hypot(mx.toDouble(), my.toDouble()).toFloat()
                    if (far < best) { best = far; dx = mx; dy = my }
                }
                if (v is ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k))
            }
            look(top)
            if (taken) { dx = 0f; dy = 0f }
        }
    }
    private fun easyButtons(w: android.view.Window) {
        val was = w.callback ?: return
        if (was !is NearTaps) w.callback = NearTaps(w, was)
    }

    /** A window's background with the gold line along the top, as on the menus. [foot] rounds the bottom corners. */
    private fun goldTop(fill: Int, r: Float, foot: Float): android.graphics.drawable.LayerDrawable {
        fun shape(c: Int) = GradientDrawable().also { it.setColor(c); it.cornerRadii = floatArrayOf(r, r, r, r, foot, foot, foot, foot) }
        return android.graphics.drawable.LayerDrawable(arrayOf(shape(accent), shape(fill))).also { it.setLayerInset(1, 0, dp(2), 0, 0) }
    }

    /**
     * Brings a small window up from the bottom. One with a box to type in floats just above the bottom,
     * so the keyboard can still push it up. The rest sit on the screen edge like the Shield windows.
     */
    private fun placeLow(w: android.view.Window?, fill: Int, width: Int = 0) {
        if (w == null) return
        if (devMode) DevTools.keepLayout(act)
        val dm = resources.displayMetrics
        val winDp = (maxOf(dm.widthPixels, 1) / dm.density).toInt()
        val wide = if (width > 0) width else if (winDp >= 600) dp(minOf(winDp - 32, 600)) else dm.widthPixels
        fun typing(v: View): Boolean = v is EditText || (v is ViewGroup && (0 until v.childCount).any { typing(v.getChildAt(it)) })
        if (typing(w.decorView)) {
            easyButtons(w)
            val r = dp(22).toFloat()
            w.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(goldTop(fill, r, r), dp(8)))
            w.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            w.setWindowAnimations(R.style.ShieldWindowOut)
            w.setLayout(wide, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            dockWindow(w, fill, wide, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.decorView.setPadding(0, dp(6), 0, dp(12) + navH())
        }
    }

    /** The window rises from the bottom edge, quick at first and settling gently. */
    /** Height of the system gesture or button bar, so buttons sit above it while the panel colour runs under it. */
    private fun navH(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun slideIn(w: android.view.Window?) {
        val v = w?.decorView ?: return
        val far = (resources.displayMetrics.heightPixels * 0.9f)
        v.translationY = far
        v.post { v.animate().translationY(0f).setDuration(300).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start() }
    }

    /** How dark it gets behind a window, the same as behind the library's. */
    private fun shade(w: android.view.Window?) { w?.setDimAmount(if (light) 0.45f else 0.55f) }

    /** Runs when the window is gone, without taking its dismiss listener, which can have another job. */
    private fun whenGone(d: android.app.Dialog, run: () -> Unit) {
        d.window?.decorView?.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { }
            override fun onViewDetachedFromWindow(v: View) { run() }
        })
    }

    /** The keyboard's own key goes from box to box, and from the last one it does what the main button does. */
    private fun keysGo(inside: View, run: () -> Unit) {
        val boxes = ArrayList<EditText>()
        fun look(v: View) { if (v is EditText) { if (v.maxLines == 1) boxes.add(v) } else if (v is ViewGroup) for (k in 0 until v.childCount) look(v.getChildAt(k)) }
        look(inside)
        boxes.forEachIndexed { i, e ->
            val last = i == boxes.size - 1
            e.imeOptions = (if (last) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            if (last) e.setOnEditorActionListener { _, a, ev -> if (a == EditorInfo.IME_ACTION_DONE || ev?.action == KeyEvent.ACTION_DOWN) { run(); true } else false }
        }
    }

    /** The cursor, the handles and the marked words of a box in the app's colour instead of Android's. */
    private fun typeColours(e: EditText) {
        e.highlightColor = tint(accent, if (light) 0x55 else 0x4D)
        if (android.os.Build.VERSION.SDK_INT < 29) return
        e.textCursorDrawable = cursorPic()
        e.setTextSelectHandleLeft(DropHandle(0.75f)); e.setTextSelectHandleRight(DropHandle(0.25f)); e.setTextSelectHandle(DropHandle(0.5f))
    }
    private fun cursorPic() = GradientDrawable().also { it.setColor(accent); it.setSize(dp(2), 0) }

    /** [follow] fits the window again when the screen is turned. The Shield panel is made again instead. */
    fun themeDialog(d: AlertDialog, follow: Boolean = true) {
        placeLow(d.window, sheetC)
        shade(d.window)
        slideIn(d.window)
        if (follow) { val fit = { placeLow(d.window, sheetC) }; resizers.add(fit); whenGone(d) { resizers.remove(fit) } }
        d.window?.decorView?.let { v -> keysGo(v) { d.getButton(AlertDialog.BUTTON_POSITIVE)?.performClick() } }
        // the same buttons as the app's own windows
        listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { which ->
            val b = d.getButton(which) ?: return@forEach
            val main = which == AlertDialog.BUTTON_POSITIVE
            b.isAllCaps = false
            b.setTextColor(if (main) onAccent else inkC)
            b.background = if (main) roundBg(accent, 12, accent) else roundBg(cardC, 12, lineCtl())
            fx(b, 12)
            b.setPadding(dp(18), 0, dp(18), 0)
            (b.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.leftMargin = dp(8); b.layoutParams = it }
        }
        d.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(mutedC)
        d.findViewById<android.widget.TextView>(resources.getIdentifier("alertTitle", "id", "android"))?.setTextColor(inkC)
        d.findViewById<android.widget.TextView>(android.R.id.title)?.setTextColor(inkC)
    }

    // ---------- shield panel and clearing browsing data ----------

    private fun agoText(ms: Long): String {
        if (ms <= 0) return "not downloaded"
        val h = (System.currentTimeMillis() - ms) / 3600000L
        return "updated " + (if (h < 1) "just now" else if (h < 48) "${h}h ago" else "${h / 24}d ago")
    }

    private val pageThemeRes: Int get() = if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert
    private val okC = 0xFF3DD68C.toInt()
    private val badC = 0xFFFF6B6F.toInt()

    private fun tint(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a shl 24)
    private val fieldC: Int get() = skin?.field ?: (if (priv) (if (light) 0xFFF3EEFB.toInt() else 0xFF211A36.toInt()) else if (light) 0xFFF4F0E6.toInt() else 0xFF11141A.toInt())
    private fun roundBg(fill: Int, r: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().also { it.cornerRadius = dp(r).toFloat(); it.setColor(fill); if (stroke != 0) it.setStroke(dp(1), stroke) }
    private fun lineSoft(): Int = if (light) tint(lineC, 0x88) else edgeC   // round the cards in a window
    /** Round buttons, chips, fields and switches, which keep the address bar's brighter outline in the dark. */
    private val ctlC: Int get() = if (light) lineC else edgeC
    private fun lineCtl(): Int = if (light) tint(lineC, 0x88) else edgeC

    private fun card(ctx: Context, padV: Int = 14): LinearLayout {
        val c = LinearLayout(ctx); c.orientation = LinearLayout.VERTICAL
        c.background = roundBg(cardC, 16, lineSoft())
        c.setPadding(dp(16), dp(padV), dp(16), dp(padV))
        c.tag = CARD
        return c
    }
    private fun cardLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) }

    private fun txt(ctx: Context, t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(ctx); v.text = t; v.textSize = size; v.setTextColor(color)
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD)
        return v
    }

    /** Another list has come in place of this one, so it starts at its top. */
    private fun toTop(v: View) {
        var p = v.parent
        while (p is View) { if (p is android.widget.ScrollView) { p.scrollTo(0, 0); return }; p = (p as View).parent }
    }

    private fun section(ctx: Context, t: String): TextView {
        val v = txt(ctx, t, 11.5f, mutedC); v.letterSpacing = 0.09f; v.setPadding(dp(2), dp(14), 0, dp(8)); return v
    }

    /** An amber grab handle on the right edge of a long scrolling window. Fingers still scroll the list as before, the handle can also be dragged to jump through it. It shows only when the list is long enough to need it. */
    private val CARD = "kdCard"   // marks a card, so a scroll handle can start level with it
    private val STRIP = "kdStrip"   // marks the touch strip of a scroll handle, which keeps its own touches
    private fun attachHandle(ctx: Context, box: FrameLayout, sc: android.widget.ScrollView, edge: Int = 8, top: Int = 0, under: () -> Int = { 0 }) {
        val pillW = dp(10).toFloat(); val pillH = dp(54).toFloat(); val gap = dp(6)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = accent }
        val grip = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = onAccent }
        val h = object : View(ctx) {
            override fun onDraw(c: Canvas) {
                val r = width.toFloat(); val l = r - pillW
                c.drawRoundRect(l, 0f, r, pillH, pillW / 2, pillW / 2, fill)
                val cx1 = l + pillW * 0.32f; val cx2 = l + pillW * 0.68f
                for (k in -1..1) { val cy = pillH / 2 + k * dp(7); c.drawCircle(cx1, cy, dp(1).toFloat() + 0.3f, grip); c.drawCircle(cx2, cy, dp(1).toFloat() + 0.3f, grip) }
            }
        }
        h.visibility = View.GONE
        box.addView(h, FrameLayout.LayoutParams(dp(26), pillH.toInt(), Gravity.END or Gravity.TOP).also { it.rightMargin = dp(edge); it.topMargin = top })
        fun range(): Int = ((sc.getChildAt(0)?.height ?: 0) - sc.height).coerceAtLeast(0)
        // the grip starts level with the top of the first card in the list, not up by whatever sits above that card
        var level = gap.toFloat()
        var seen = -1
        fun cardTop(v: View, above: Int): Int? {
            if (v.visibility != View.VISIBLE) return null
            val y = above + v.top
            if (v.tag == CARD) return y
            if (v is ViewGroup) for (k in 0 until v.childCount) cardTop(v.getChildAt(k), y)?.let { return it }
            return null
        }
        fun track(): Float = (box.height - top - level - gap - pillH - under()).coerceAtLeast(1f)
        sc.viewTreeObserver.addOnPreDrawListener {
            val long = range() > maxOf(dp(200), sc.height / 2)
            val want = if (long) View.VISIBLE else View.GONE
            if (h.visibility != want) h.visibility = want
            if (long) {
                // only looked for again when the list's length changes
                if (range() != seen) {
                    seen = range()
                    val y = sc.getChildAt(0)?.let { cardTop(it, 0) }?.minus(top) ?: 0
                    level = if (y > 0 && y < box.height / 3) y.toFloat() else gap.toFloat()
                }
                h.translationY = level + track() * (sc.scrollY.toFloat() / range()).coerceIn(0f, 1f)
            }
            true
        }
        // What the finger meets: a clear strip as tall as the list. The grip has a wide margin round it, and the narrow
        // track above and below it works too, where a touch brings the grip to the finger. Anything else goes to the list.
        val reachX = dp(24); val reachY = dp(16); val lane = dp(edge + 14)
        val strip = object : View(ctx) {
            // only ever as tall as the list makes the box, or a short window would be stretched by it
            override fun onMeasure(w: Int, hh: Int) = setMeasuredDimension(MeasureSpec.getSize(w), if (MeasureSpec.getMode(hh) == MeasureSpec.EXACTLY) MeasureSpec.getSize(hh) else 0)
        }
        strip.visibility = View.GONE
        strip.tag = STRIP
        box.addView(strip, FrameLayout.LayoutParams(dp(edge + 10) + reachX, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.TOP).also { it.topMargin = top })
        var held = 0f   // where on the grip the finger is, so it doesn't jump when picked up
        fun follow(y: Float) = sc.scrollTo(0, (range() * ((y - held - level) / track()).coerceIn(0f, 1f)).toInt())
        strip.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val on = e.y - h.translationY
                    val onGrip = on >= -reachY && on <= pillH + reachY
                    if (!onGrip && e.x < v.width - lane) false
                    else {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        // a list still gliding is stopped first: the second call ends what the first one starts
                        sc.smoothScrollBy(0, 0); sc.smoothScrollBy(0, 0)
                        held = if (onGrip) on else pillH / 2
                        if (!onGrip) follow(e.y)
                        true
                    }
                }
                MotionEvent.ACTION_MOVE -> { follow(e.y); true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.parent?.requestDisallowInterceptTouchEvent(false); true }
                else -> false
            }
        }
        sc.viewTreeObserver.addOnPreDrawListener { if (strip.visibility != h.visibility) strip.visibility = h.visibility; true }
    }

    /**
     * For a list that runs off the bottom of the screen: scrolled to its end, the last card stops level with the foot of the
     * scroll handle, which is the gesture bar and 6dp up. Margins the list already ends with count towards that.
     */
    private fun endLevel(holder: FrameLayout) {
        // room under the last thing drawn, looking down through plain boxes and stopping at a card
        fun spare(v: View): Int {
            if (v !is LinearLayout || v.orientation != LinearLayout.VERTICAL || v.background != null) return 0
            val last = (v.childCount - 1 downTo 0).map { v.getChildAt(it) }.firstOrNull { it.visibility != View.GONE && (it !is ViewGroup || it.childCount > 0) } ?: return 0
            return v.paddingBottom + ((last.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0) + spare(last)
        }
        // lists fill in after the window opens, so it is worked out again before each draw and only set when it changes
        holder.viewTreeObserver.addOnPreDrawListener {
            val want = (navH() + dp(6) - (holder.getChildAt(0)?.let { spare(it) } ?: 0)).coerceAtLeast(0)
            if (holder.paddingBottom == want) true
            else { holder.setPadding(holder.paddingLeft, holder.paddingTop, holder.paddingRight, want); false }
        }
    }

    private fun divider(ctx: Context): View { val v = View(ctx); v.setBackgroundColor(if (light) tint(lineC, 0x66) else edgeC); return v }

    /** The accent colour for small text and outlines. In the light theme it is a deeper shade so it can be read on white. */
    /** Text and marks that sit on a filled accent colour: white on the violet of the private light look, near black on the others. */
    private val onAccent: Int get() = skin?.onAccent ?: (if (priv && light) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
    private val accentInk: Int get() = skin?.accent ?: (if (light) (if (priv) 0xFF5B34D6.toInt() else 0xFFC27800.toInt()) else accent)

    private fun pill(ctx: Context, label: String, filled: Boolean, small: Boolean = false, onClick: () -> Unit): TextView {
        val v = TextView(ctx)
        v.text = label; v.textSize = if (small) 13.5f else 15f; v.gravity = Gravity.CENTER
        v.setTypeface(null, android.graphics.Typeface.BOLD)
        if (small) v.setPadding(dp(14), dp(8), dp(14), dp(8)) else v.setPadding(dp(18), dp(10), dp(18), dp(10))
        // the same shape and colours as the buttons in the library's windows
        val r = if (small) 10 else 12
        v.background = if (filled) roundBg(accent, r) else roundBg(cardC, r, lineCtl())
        v.setTextColor(if (filled) onAccent else inkC)
        v.setOnClickListener { onClick() }
        fx(v, r)
        return v
    }

    /** A rounded chip, used for the page tabs and the log filters. */
    private fun chip(ctx: Context, label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val v = TextView(ctx)
        v.text = label; v.textSize = 13.5f; v.gravity = Gravity.CENTER
        v.setPadding(dp(14), dp(8), dp(14), dp(8))
        styleChip(v, selected)
        v.setOnClickListener { onClick() }
        fx(v, 20)
        return v
    }
    private fun styleChip(v: TextView, selected: Boolean) {
        v.background = if (selected) roundBg(accent, 20) else roundBg(cardC, 20, lineCtl())
        v.setTextColor(if (selected) onAccent else inkC)
        // the same size for every chip, the text in the orange one is extra bold so it reads clearly, the others stay as they were
        if (selected) { if (android.os.Build.VERSION.SDK_INT >= 28) v.typeface = android.graphics.Typeface.create(null, 800, false) else v.setTypeface(null, android.graphics.Typeface.BOLD) }
        else v.setTypeface(null, android.graphics.Typeface.NORMAL)
        v.textSize = 13.5f
        // always as wide as it is when bold, so picking one doesn't shove the others sideways
        val bold = android.graphics.Paint(v.paint)
        bold.typeface = if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(null, 800, false) else android.graphics.Typeface.DEFAULT_BOLD
        v.minWidth = kotlin.math.ceil(bold.measureText(v.text.toString())).toInt() + v.paddingLeft + v.paddingRight
    }

    private fun field(ctx: Context, hint: String, text: String = ""): EditText {
        val e = EditText(ctx)
        e.hint = hint; e.setText(text); e.setSingleLine(true)
        e.setTextColor(inkC); e.setHintTextColor(mutedC); e.textSize = 15f
        typeColours(e)
        e.background = roundBg(fieldC, 14, lineCtl())
        e.setPadding(dp(14), dp(11), dp(14), dp(11))
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        return e
    }

    /** A list row's mark for a page: its chosen or own icon as on the tabs, and the letter only while there is neither. */
    private fun pageMark(ctx: Context, url: String, letter: String, color: Int, t: Tab? = null): TextView {
        val v = avatar(ctx, letter, color)
        (markFor(url) ?: iconOf(t, hostOf(url)))?.let { v.text = ""; v.background = roundMark(backed(it)) }
        return v
    }

    private fun avatar(ctx: Context, label: String, color: Int): TextView {
        val v = TextView(ctx)
        v.text = label; v.textSize = 13f; v.gravity = Gravity.CENTER; v.setTextColor(color)
        v.setTypeface(null, android.graphics.Typeface.BOLD)
        v.background = roundBg(tint(color, 0x2E), 10)
        v.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).also { it.rightMargin = dp(12) }
        return v
    }

    private val LIST_COLORS = mapOf(
        "EasyList" to 0xFF6EA8FF, "EasyPrivacy" to 0xFF4DD2C6, "HaGeZi Pro" to 0xFFB48CFF, "uBlock Origin filters" to 0xFFFF8A5C,
        "uBlock Origin privacy" to 0xFFE6E36A, "Peter Lowe's ad servers" to 0xFF7AD7FF, "HaGeZi Amazon trackers" to 0xFFFF7EB6,
        "Anti-adblock filters" to 0xFFC0C6D4, "uBlock Origin badware" to 0xFFFF6B6B, "uBlock Origin unbreak" to 0xFF9FE870,
        "uBlock Origin quick fixes" to 0xFFFFC9A0, "uBlock Origin annoyances" to 0xFFE36BFF, "uBlock Origin cookie notices" to 0xFF8C9BFF,
        "HaGeZi Xiaomi trackers" to 0xFFFF9F43, "HaGeZi Apple trackers" to 0xFF9DB4D0, "HaGeZi Oppo and Realme trackers" to 0xFF2FBF8F,
        "HaGeZi TikTok trackers" to 0xFFFF5C8A)
    private val SPARE_COLORS = longArrayOf(0xFF6EA8FF, 0xFF4DD2C6, 0xFFB48CFF, 0xFFFF8A5C, 0xFF7AD7FF, 0xFFFF7EB6)
    /** The colour of a list, the same everywhere: its bar and its chip. */
    private fun listTone(name: String): Int {
        if (name == "KlickDock") return accent
        if (name == "Your custom rules" || name == "Your rules") return okC
        if (name == "a general filter rule" || name == "General rule") return mutedC
        val c = (LIST_COLORS[name] ?: SPARE_COLORS[(name.hashCode() and 0x7fffffff) % SPARE_COLORS.size]).toInt()
        if (!light) return c
        val r = ((c shr 16) and 0xFF) * 7 / 10; val g = ((c shr 8) and 0xFF) * 7 / 10; val b = (c and 0xFF) * 7 / 10
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    /** "EasyList, HaGeZi Light +2" as its names and the "+2". */
    private fun splitSrc(sn: String): Pair<List<String>, String> {
        val m = Regex("^(.*?)( \\+\\d+)?$").find(sn)
        val names = (m?.groupValues?.get(1) ?: sn).split(", ").filter { it.isNotEmpty() }
        return Pair(names, (m?.groupValues?.get(2) ?: "").trim())
    }
    /** The colour to use for text and chips: as it is on dark, and darker on the light looks so it can be read. */
    private fun inkTone(c: Int): Int {
        if (!light) return c
        val r = ((c shr 16) and 0xFF) * 62 / 100; val g = ((c shr 8) and 0xFF) * 62 / 100; val b = (c and 0xFF) * 62 / 100
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    private fun tag(ctx: Context, label: String, color: Int): TextView {
        val v = txt(ctx, "\u25CF  " + label, 11f, inkTone(color), true)
        v.background = roundBg(tint(color, 0x24), 14)
        v.setPadding(dp(9), dp(3), dp(10), dp(3))
        return v
    }
    private fun tagRow(ctx: Context, box: LinearLayout, tags: List<Pair<String, Int>>) {
        box.removeAllViews()
        tags.forEach { (l, c) -> box.addView(tag(ctx, l, c), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(6) }) }
        box.visibility = if (tags.isEmpty()) View.GONE else View.VISIBLE
    }
    private fun leftBar(ctx: Context): View { val v = View(ctx); return v }
    private fun paintBar(v: View, color: Int) { v.background = GradientDrawable().also { it.setColor(color); val r = dp(4).toFloat(); it.cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f) } }
    /** One flat card that rows are added to with a divider between them, clipped so the left bars follow its rounded corners. */
    private fun listCard(ctx: Context): LinearLayout {
        val c = LinearLayout(ctx); c.orientation = LinearLayout.VERTICAL
        c.background = roundBg(cardC, 18, lineSoft())
        c.clipToOutline = true
        c.tag = CARD
        return c
    }
    /** A row with a colour bar on the left. Returns the row, the bar and the column for the text. */
    private fun barRow(ctx: Context): Triple<LinearLayout, View, LinearLayout> {
        val row = LinearLayout(ctx); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, 0, dp(12), 0)
        val bar = leftBar(ctx)
        row.addView(bar, LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT).also { it.rightMargin = dp(12) })
        val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, dp(12), 0, dp(12))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return Triple(row, bar, col)
    }
    /** The shield beside "Shield is on", the same one as in the address bar. */
    private fun shieldPic(ctx: Context): ImageView = ImageView(ctx).also { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; paintShield(it) }
    private fun paintShield(v: ImageView) { v.setImageResource(if (adsOn) R.drawable.ic_shield_on else R.drawable.ic_shield_off); v.setColorFilter(if (adsOn) accent else mutedC) }

    /** The on/off toggle of every window here: a pill track and a round knob, drawn by hand. Android's own Switch draws its track see-through, so the accent came out dull. */
    private inner class PillToggle(ctx: Context) : View(ctx) {
        var checked = false
            set(v) {
                if (field == v) return
                field = v
                slide?.cancel(); slide = null
                if (!isAttachedToWindow || !isShown) { at = if (v) 1f else 0f; invalidate(); return }
                slide = android.animation.ValueAnimator.ofFloat(at, if (v) 1f else 0f).apply { duration = 150; addUpdateListener { at = it.animatedValue as Float; invalidate() }; start() }
            }
        var onChange: ((Boolean) -> Unit)? = null
        private var at = 0f   // where the knob is, 0 off and 1 on
        private var slide: android.animation.ValueAnimator? = null
        private val mix = android.animation.ArgbEvaluator()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        init { setOnClickListener { checked = !checked; onChange?.invoke(checked) } }
        override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(dp(46), dp(28)) }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); (parent as? ViewGroup)?.clipChildren = false }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            paint.color = mix.evaluate(at, tint(mutedC, 0x55), accent) as Int
            box.set(0f, 0f, w, h)
            c.drawRoundRect(box, h / 2, h / 2, paint)
            val r = h / 2 - dp(4)
            paint.color = mix.evaluate(at, Color.WHITE, knobC) as Int
            c.drawCircle(h / 2 + (w - h) * at, h / 2, r, paint)
        }
        override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.Switch"; info.isCheckable = true; info.isChecked = checked
        }
    }
    /** A row for a card in one of the small windows: an optional picture, the words, and whatever sits at the end. */
    fun winRow(ctx: Context, label: CharSequence, pic: android.graphics.drawable.Drawable? = null, tinted: Boolean = false, end: View? = null, onClick: () -> Unit): View {
        val row = LinearLayout(ctx)
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(52)
        row.setPadding(0, dp(6), 0, dp(6))
        row.background = ripple(Color.TRANSPARENT)
        if (pic != null) {
            val ic = ImageView(ctx)
            ic.setImageDrawable(if (tinted) pic.mutate() else pic)
            if (tinted) {
                ic.setColorFilter(accent)
                ic.setPadding(dp(7), dp(7), dp(7), dp(7))
                ic.background = roundBg((inkC and 0x00FFFFFF) or (if (light) 0x0D000000 else 0x14000000), 9)
            }
            row.addView(ic, LinearLayout.LayoutParams(dp(34), dp(34)).also { it.rightMargin = dp(12) })
        }
        row.addView(txt(ctx, label.toString(), 16f, inkC), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (end != null) row.addView(end, LinearLayout.LayoutParams(dp(46), dp(28)).also { it.leftMargin = dp(12) })
        row.setOnClickListener { onClick() }
        return row
    }

    /** A row with the app's toggle, worked by a tap anywhere on it. */
    private fun winToggle(ctx: Context, label: String, checked: Boolean, changed: (Boolean) -> Unit): View {
        val sw = PillToggle(ctx)
        sw.checked = checked
        sw.onChange = changed
        return winRow(ctx, label, end = sw) { sw.checked = !sw.checked; changed(sw.checked) }
    }

    /** The rows together on a card, set in from the window's edges, scrolling if there are many. */
    fun winCard(ctx: Context, rows: List<View>): View {
        val c = card(ctx, 2)
        rows.forEachIndexed { i, r ->
            if (i > 0) c.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            c.addView(r)
        }
        val scroll = android.widget.ScrollView(ctx)
        scroll.setPadding(dp(16), dp(10), dp(16), 0)
        scroll.addView(c)
        return scroll
    }

    /** The app's rounded box around a field to type in. */
    fun winField(e: EditText) {
        e.background = roundBg(fieldC, 12, lineCtl())
        e.setPadding(dp(14), dp(12), dp(14), dp(12))
        e.setTextColor(inkC); e.setHintTextColor(mutedC)
        typeColours(e)
    }

    private fun toggleBox(ctx: Context, sw: View, lbl: TextView): LinearLayout {
        lbl.gravity = Gravity.CENTER
        val b = LinearLayout(ctx); b.orientation = LinearLayout.VERTICAL; b.gravity = Gravity.CENTER_HORIZONTAL
        b.clipChildren = false; b.clipToPadding = false
        b.minimumWidth = dp(54)
        b.addView(sw, LinearLayout.LayoutParams(dp(46), dp(28)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
        b.addView(lbl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(2); it.gravity = Gravity.CENTER_HORIZONTAL })
        return b
    }

    /** A switch's knob when it is on, as in the library: white, but dark on the themes with a pale colour. */
    private val knobC: Int get() = if (light) Color.WHITE else skin?.onAccent ?: Color.WHITE

    private var shieldDlg: AlertDialog? = null
    private var flashFn: ((String) -> Unit)? = null
    /** A short message in the app's own colours. Inside the Shield filters window it shows at the bottom of that window, anywhere else it is a normal toast. */
    private fun flash(m: String) { act.runOnUiThread { val f = flashFn; if (f != null) f(m) else act.toast(m) } }

    /** Everything about the ad blocker in one window that opens over the Shield panel, with a tab for each part: statistics, filter lists, custom rules, query log and the check tool. */
    /** From under the row of tabs to the bottom of the screen. */
    private fun underTabs(): Int {
        val over = if (oneBar()) bar else topRow
        if (!over.isShown || over.height == 0) return (resources.displayMetrics.heightPixels * 0.9f).toInt()
        val at = IntArray(2); over.getLocationOnScreen(at)
        val all = act.window.decorView; val base = IntArray(2); all.getLocationOnScreen(base)
        return base[1] + all.height - (at[1] + over.height) - dp(4)
    }
    /** Height for the Shield panel and Filters window: under the tabs on phones, otherwise most of the screen. */
    private fun filtersHeight(): Int {
        val dm = resources.displayMetrics
        return if (!isTablet()) underTabs() else minOf((dm.heightPixels * 0.9f).toInt(), dp(840))
    }
    private fun showShieldPage(start: Int, host: String = "", onClosed: () -> Unit = {}) {
        val ctx = ContextThemeWrapper(act, pageThemeRes)
        val dlg = android.app.Dialog(ctx, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar else android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val frame = FrameLayout(ctx)
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // the same heading as the Shield panel, with the switch that turns ad blocking on and off
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(8), dp(18), dp(20), 0)
        // this window is only opened from the Shield panel, so it has a way back to it. Android Back does the same
        val back = ImageButton(ctx)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(inkC)
        back.background = null
        back.scaleType = ImageView.ScaleType.CENTER
        back.contentDescription = "Back to Shield"
        fx(back, 20)
        back.setOnClickListener { dlg.dismiss() }
        head.addView(back, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.rightMargin = dp(4) })
        val shield = shieldPic(ctx)
        head.addView(shield, LinearLayout.LayoutParams(dp(30), dp(30)))
        val phone = resources.displayMetrics.widthPixels / resources.displayMetrics.density < 600
        val title = txt(ctx, "", 19f, inkC, true)
        title.setPadding(dp(12), 0, dp(8), 0)
        head.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // the arrow goes back to Shield, the cross closes this and Shield together. Shield goes first and without
        // its animation, so it doesn't show itself on the way out
        head.addView(cross(ctx) {
            shieldDlg?.let { it.window?.setWindowAnimations(0); it.dismiss() }
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.rightMargin = -dp(10) })
        root.addView(head)
        // under the title: what is loaded, and the switch with its knob in line with the cross
        val under = LinearLayout(ctx)
        under.orientation = LinearLayout.HORIZONTAL
        under.gravity = Gravity.CENTER_VERTICAL
        under.setPadding(dp(20), 0, dp(16), dp(4))
        val sub = txt(ctx, "", 12.5f, mutedC)
        under.addView(sub, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = dp(10) })
        // a small label beside the switch so it is clear what it controls: "AD BLOCKING" over a bold On or Off
        val swLbl = LinearLayout(ctx); swLbl.orientation = LinearLayout.VERTICAL; swLbl.gravity = Gravity.END
        val swCap = txt(ctx, "AD BLOCKING", 10.5f, mutedC, true)
        swCap.letterSpacing = 0.08f
        val swState = txt(ctx, "", 15f, accentInk, true)
        swState.gravity = Gravity.END
        swLbl.addView(swCap); swLbl.addView(swState)
        under.addView(swLbl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(10) })
        val sw = PillToggle(ctx)
        sw.checked = adsOn
        under.addView(sw)
        root.addView(under)
        fun refreshHead() {
            swState.text = if (adsOn) "On" else "Off"
            swState.setTextColor(if (adsOn) accentInk else mutedC)
            title.text = if (adsOn) "Shield is on" else "Shield is off"
            paintShield(shield)
            sub.text = if (adsOn) AdBlock.status(phone) else "Ads and trackers are not blocked right now"
        }
        refreshHead()
        sw.onChange = { v -> setAdblock(v); refreshHead(); flash(if (v) "Shield is on" else "Shield is off") }
        val tabScroll = android.widget.HorizontalScrollView(ctx)
        tabScroll.isHorizontalScrollBarEnabled = false
        val tabs = LinearLayout(ctx); tabs.orientation = LinearLayout.HORIZONTAL
        tabs.setPadding(dp(if ((maxOf(resources.displayMetrics.widthPixels, 1) / resources.displayMetrics.density) < 600) 16 else 20), dp(11), dp(20), dp(7))
        tabScroll.addView(tabs)
        root.addView(tabScroll)
        root.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val scroll = android.widget.ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        // the list runs off the bottom of the screen, see endLevel
        val holder = FrameLayout(ctx)
        scroll.addView(holder)
        endLevel(holder)
        val scrollBox = FrameLayout(ctx)
        scrollBox.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        attachHandle(ctx, scrollBox, scroll, 6) { navH() }
        // a tab's search box and buttons stay here, above the list, so the scroll handle starts under them
        val pinned = LinearLayout(ctx); pinned.orientation = LinearLayout.VERTICAL
        pinned.setPadding(dp(20), dp(14), dp(20), 0)
        pinned.visibility = View.GONE
        root.addView(pinned)
        root.addView(scrollBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // message strip at the bottom
        val snack = txt(ctx, "", 14f, inkC, true)
        snack.background = roundBg(chipOnC, 14, accent)
        snack.setPadding(dp(16), dp(11), dp(16), dp(11))
        snack.visibility = View.GONE
        frame.addView(snack, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(70) })
        val hide = Runnable { snack.visibility = View.GONE }
        flashFn = { m -> snack.text = m; snack.visibility = View.VISIBLE; snack.removeCallbacks(hide); snack.postDelayed(hide, 2400) }
        // phones get short names so all five tabs fit on one row without scrolling
        val shortNames = (maxOf(resources.displayMetrics.widthPixels, 1) / resources.displayMetrics.density) < 600
        val names = if (shortNames) arrayOf("Stats", "Filters", "Rules", "Logs", "Check") else arrayOf("Statistics", "Filter lists", "Custom rules", "Query log", "Check")
        fun select(i: Int, h: String) {
            holder.removeAllViews()
            pinned.removeAllViews()
            val pin = if (roomToPin()) pinned else null
            val v: View = when (i) {
                0 -> statsView(ctx)
                1 -> listsView(ctx, pin)
                2 -> rulesView(ctx)
                3 -> logView(ctx, pin) { hh -> select(4, hh) }
                else -> checkView(ctx, h)
            }
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, 0)
            holder.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            pinned.visibility = if (pinned.childCount > 0) View.VISIBLE else View.GONE
            scroll.scrollTo(0, 0)
            for (k in 0 until tabs.childCount) styleChip(tabs.getChildAt(k) as TextView, k == i)
        }
        names.forEachIndexed { i, n ->
            val c = chip(ctx, n, false) { select(i, "") }
            if (shortNames) c.setPadding(dp(11), dp(8), dp(11), dp(8))
            tabs.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(if (shortNames) 6 else 8) })
        }
        select(start, host)
        dlg.setContentView(frame)
        dlg.show()
        followScreen(dlg) {
            val dm = resources.displayMetrics
            val winDp = (maxOf(dm.widthPixels, 1) / dm.density).toInt()
            val hgt = filtersHeight()
            dockWindow(dlg.window, sheetC, if (winDp >= 600) dp(minOf(winDp - 32, 600)) else dm.widthPixels, hgt)
        }
        val keepOnDismiss = resizers.last()
        dlg.setOnDismissListener { resizers.remove(keepOnDismiss); flashFn = null; onClosed() }
        dockWindow(dlg.window, sheetC, if ((maxOf(resources.displayMetrics.widthPixels, 1) / resources.displayMetrics.density) >= 600) dp(minOf((resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 32, 600)) else resources.displayMetrics.widthPixels, filtersHeight())
        shade(dlg.window)
        slideIn(dlg.window)
    }

    /** Room to keep search boxes and buttons fixed above a scrolling list. A phone on its side hasn't, they scroll with it there. */
    private fun roomToPin(): Boolean = resources.displayMetrics.heightPixels / resources.displayMetrics.density >= 520

    /** A small window over the Shield filters window, in the same cards-and-pills look. [onPrimary] gets the window and decides when to close it. */
    /** The cross at the top right of every window. */
    private fun cross(ctx: Context, onClick: () -> Unit): View {
        val x = ImageButton(ctx)
        x.setImageResource(R.drawable.ic_close); x.setColorFilter(inkC); x.background = ripple(0)
        x.setPadding(dp(10), dp(10), dp(10), dp(10)); x.scaleType = ImageView.ScaleType.FIT_CENTER
        x.contentDescription = "Close"
        x.setOnClickListener { onClick() }
        return x
    }

    /** The Save file box, built like the app's other windows: at the bottom on a phone, in the middle on a wide screen.
     *  It slides up and back down. [onSave] is null on phones that can only save through Android's own picker. */
    fun saveBox(name: String, onSave: ((String) -> Unit)?, onFolder: (String) -> Unit, onCancel: () -> Unit) {
        val ctx = ContextThemeWrapper(act, dialogThemeRes)
        val dlg = android.app.Dialog(ctx, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar else android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val wide = resources.configuration.screenWidthDp >= 720
        val sheet = LinearLayout(ctx)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.isClickable = true
        sheet.isFocusableInTouchMode = true   // so the name box doesn't take the focus and raise the keyboard by itself
        val r = dp(22).toFloat()
        sheet.background = goldTop(sheetC, r, if (wide) r else 0f)
        sheet.setPadding(dp(20), dp(20), dp(20), dp(18))
        fun full(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(top) }

        // the page darkens and clears as the window moves, not in one frame
        val dark = ColorDrawable(if (light) 0x73000000 else 0x8C000000.toInt())
        fun dusk(from: Int, to: Int, ms: Long) { android.animation.ValueAnimator.ofInt(from, to).apply { duration = ms; addUpdateListener { dark.alpha = it.animatedValue as Int }; start() } }
        var shut = false
        fun leave(then: () -> Unit) {
            if (shut) return
            shut = true
            (act.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(sheet.windowToken, 0)
            dusk(255, 0, 220L)
            sheet.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(220)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { try { dlg.dismiss() } catch (e: Exception) { }; then() }.start()
        }

        val head = LinearLayout(ctx)
        head.gravity = Gravity.CENTER_VERTICAL
        val pic = ImageView(ctx)
        pic.setImageResource(R.drawable.ic_menu_download)
        pic.setColorFilter(accent)
        pic.setPadding(dp(11), dp(11), dp(11), dp(11))
        pic.background = roundBg(tint(accent, 0x24), 12, tint(accent, 0x55))
        head.addView(pic, LinearLayout.LayoutParams(dp(44), dp(44)).also { it.rightMargin = dp(14) })
        head.addView(txt(ctx, "Save file", 19f, inkC, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(cross(ctx) { leave(onCancel) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        sheet.addView(head)

        sheet.addView(txt(ctx, "Name", 13f, mutedC, true), full(18))
        val input = EditText(ctx)
        input.setText(name); input.setSingleLine(true); input.textSize = 15f
        winField(input)
        sheet.addView(input, full(6))
        val chosen = { input.text.toString().trim().ifEmpty { name }.replace(Regex("[\\\\/:*?\"<>|]"), "_") }

        if (onSave != null) {
            sheet.addView(txt(ctx, "Saves to Downloads/KlickDock", 14f, mutedC), full(10))
            val row = LinearLayout(ctx)
            row.setPadding(dp(8), dp(10), dp(8), dp(10))
            row.background = ripple(Color.TRANSPARENT)
            val ic = ImageView(ctx)
            ic.setImageResource(R.drawable.ic_folder)
            ic.setColorFilter(mutedC)
            row.addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)).also { it.rightMargin = dp(12); it.topMargin = dp(2) })
            val words = LinearLayout(ctx); words.orientation = LinearLayout.VERTICAL
            words.addView(txt(ctx, "Choose another folder", 15f, inkC, true))
            words.addView(txt(ctx, "Pick where this file goes.", 13f, mutedC))
            row.addView(words)
            row.setOnClickListener { val n = chosen(); leave { onFolder(n) } }
            sheet.addView(row, full(6))
        }

        val foot = LinearLayout(ctx)
        foot.gravity = Gravity.END
        fun button(label: String, main: Boolean, tap: () -> Unit) {
            val b = txt(ctx, label, 15f, if (main) onAccent else inkC, true)
            b.gravity = Gravity.CENTER
            b.minWidth = dp(110)
            b.setPadding(dp(18), 0, dp(18), 0)
            b.background = if (main) roundBg(accent, 12) else roundBg(cardC, 12, lineCtl())
            b.foreground = ripple(Color.TRANSPARENT)
            b.setOnClickListener { tap() }
            foot.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).also { it.leftMargin = dp(10) })
        }
        button("Cancel", false) { leave(onCancel) }
        val save = { val n = chosen(); leave { if (onSave != null) onSave(n) else onFolder(n) } }
        keysGo(input) { save() }
        button(if (onSave != null) "Save" else "Choose folder", true) { save() }
        sheet.addView(foot, full(16))

        val frame = FrameLayout(ctx)
        dark.alpha = 0; frame.background = dark
        if (wide) frame.setPadding(dp(20), dp(20), dp(20), dp(20))
        frame.setOnClickListener { leave(onCancel) }
        val width = if (wide) dp(520) else ViewGroup.LayoutParams.MATCH_PARENT
        frame.addView(sheet, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
            if (wide) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        dlg.setContentView(frame)
        // Back closes it the same way as the cross
        dlg.setOnKeyListener { _, key, ev -> if (key == android.view.KeyEvent.KEYCODE_BACK) { if (ev.action == android.view.KeyEvent.ACTION_UP) leave(onCancel); true } else false }
        dlg.window?.let {
            it.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            it.setWindowAnimations(0)
            it.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        }
        sheet.translationY = resources.displayMetrics.heightPixels.toFloat()
        dlg.show()
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        sheet.post { dusk(0, 255, 200L); sheet.animate().translationY(0f).setDuration(300).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start() }
    }

    private fun sheet(ctx: Context, title: String, sub: String, body: View, primary: String?, tall: Boolean = false, narrow: Boolean = false, head: View? = null, dock: Boolean = false, onPrimary: (android.app.Dialog) -> Unit = {}): android.app.Dialog {
        val dlg = android.app.Dialog(ctx, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar else android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        // on a phone the long lists rise from the bottom and fill the screen under the tabs
        val docked = (dock || tall) && !isTablet()
        // on tablets the long ones come up from the bottom edge and slide back down, like the Shield windows
        val low = isTablet() && (dock || tall)
        val long = dock || tall
        val side = if (docked) 18 else 22
        // only a window with something to do has buttons at the bottom
        val buttons = primary != null && !docked
        // without them a long list runs right down to the bottom and only fades at the very end
        val bare = long && !buttons
        val runsOff = bare && (docked || low)
        val under = if (runsOff) 0 else if (docked) dp(8) + navH() else if (low) dp(16) + navH() else if (bare) dp(4) else dp(18)
        root.setPadding(dp(side), dp(side), dp(side), under)
        root.clipToPadding = false
        val names = LinearLayout(ctx); names.orientation = LinearLayout.VERTICAL
        names.addView(txt(ctx, title, 20f, inkC, true))
        if (sub.isNotEmpty()) names.addView(txt(ctx, sub, 13.5f, mutedC).also { it.setPadding(0, dp(4), 0, 0) })
        val top = LinearLayout(ctx); top.orientation = LinearLayout.HORIZONTAL; top.gravity = Gravity.CENTER_VERTICAL
        top.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (docked && primary != null) top.addView(pill(ctx, primary, true) { onPrimary(dlg) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(10) })
        top.addView(cross(ctx) { dlg.dismiss() }, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.leftMargin = dp(8); it.topMargin = -dp(6); it.bottomMargin = -dp(6); it.rightMargin = -dp(8) })
        root.addView(top)
        // a long list fades out at its end, into the window itself
        val sc = object : android.widget.ScrollView(ctx) { override fun getTopFadingEdgeStrength(): Float = 0f }
        sc.isVerticalScrollBarEnabled = false
        if (long && !runsOff) { sc.isVerticalFadingEdgeEnabled = true; sc.setFadingEdgeLength(dp(if (buttons) 100 else 28)) }
        // the scrolling part reaches into the window's right margin, so the scroll handle sits there and not on the words
        val holder = FrameLayout(ctx)
        holder.setPadding(0, 0, dp(side), if (!long || runsOff) 0 else dp(if (buttons) 70 else 12))
        sc.addView(holder)
        val pin = if (roomToPin()) head else null
        // the list runs up behind a pinned search box by its corner radius, so rows go out of sight under its curve with no gap
        val tuck = if ((pin as? ViewGroup)?.let { it.getChildAt(it.childCount - 1) } is EditText) dp(14) else 0
        if (tuck > 0) { holder.setPadding(0, tuck, holder.paddingRight, holder.paddingBottom); pin?.translationZ = 1f }
        if (head != null && pin == null) {
            val all = LinearLayout(ctx); all.orientation = LinearLayout.VERTICAL
            all.addView(head); all.addView(body)
            holder.addView(all)
        } else holder.addView(body)
        if (runsOff) { body.setPadding(body.paddingLeft, body.paddingTop, body.paddingRight, 0); endLevel(holder) }
        val lpBody = if (tall) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpBody.topMargin = dp(if (pin == null) 14 else 4) - tuck
        // a head stays put above the scrolling part, so the scroll handle starts under it
        if (pin != null) root.addView(pin, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(14) })
        val scBox = FrameLayout(ctx)
        scBox.addView(sc, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        attachHandle(ctx, scBox, sc, if (docked) 4 else 6, tuck) { if (runsOff) navH() else 0 }
        lpBody.rightMargin = -dp(side)
        root.addView(scBox, lpBody)
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(if (long) 4 else 16), 0, 0)
        // Cancel sits beside the action, except for a plain Copy, which leaves nothing to cancel
        if (primary != null && primary != "Copy") {
            val shut = pill(ctx, "Cancel", false) { dlg.dismiss() }
            // filled with the window colour, so the fading list doesn't show through it
            if (long) shut.background = roundBg(cardC, 12, lineCtl())
            row.addView(shut)
        }
        if (primary != null) row.addView(pill(ctx, primary, true) { onPrimary(dlg) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(10) })
        // on a long window the buttons sit over the end of the list, which fades out behind them
        if (buttons) {
            if (long) scBox.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).also { it.rightMargin = dp(side) })
            else root.addView(row)
        }
        if (primary != null) keysGo(body) { onPrimary(dlg) }
        dlg.setContentView(root)
        dlg.show()
        if (docked || low) {
            followScreen(dlg) {
                if (low) {
                    val dm = resources.displayMetrics
                    val winDp = (maxOf(dm.widthPixels, 1) / dm.density).toInt()
                    dockWindow(dlg.window, sheetC, dp(minOf(winDp - 32, 600)), filtersHeight())
                    return@followScreen
                }
                dockWindow(dlg.window, sheetC, resources.displayMetrics.widthPixels, underTabs())
            }
            // the window doesn't move for the keyboard, so the list makes room for it
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                root.setOnApplyWindowInsetsListener { v, ins ->
                    val keys = ins.getInsets(android.view.WindowInsets.Type.ime()).bottom
                    v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, if (bare) keys else dp(if (low) 16 else 8) + maxOf(keys, navH()))
                    ins
                }
            }
            shade(dlg.window)
            slideIn(dlg.window)
            return dlg
        }
        followScreen(dlg) {
            val dm = resources.displayMetrics
            val winDp = (maxOf(dm.widthPixels, 1) / dm.density).toInt()
            val w = if (winDp >= 600) dp(minOf(winDp - 64, if (narrow) 480 else 560)) else dm.widthPixels
            placeLow(dlg.window, sheetC, w)
        }
        slideIn(dlg.window)
        shade(dlg.window)
        return dlg
    }

    /** A big tappable choice for the sheets. */
    private fun choiceCard(ctx: Context, title: String, sub: String, onClick: () -> Unit): View {
        val c = card(ctx, 14)
        val row = LinearLayout(ctx); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
        col.addView(txt(ctx, title, 16f, inkC, true)); col.addView(txt(ctx, sub, 13f, mutedC).also { it.setPadding(0, dp(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(txt(ctx, "\u203A", 26f, accentInk, true))
        c.addView(row)
        c.setOnClickListener { onClick() }
        fx(c, 16)
        return c
    }

    private fun initials(t: String): String {
        val w = t.split(' ', '-', '\'').filter { it.isNotEmpty() && it[0].isLetterOrDigit() }
        return when { w.isEmpty() -> "?"; w.size == 1 -> w[0].take(2).uppercase(); else -> (w[0].take(1) + w[1].take(1)).uppercase() }
    }

    /** Which filter lists are on, with the person's own added, like the blocklists page in AdGuard Home. */
    private fun listsView(ctx: Context, pin: LinearLayout?): View {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(20), dp(if (pin == null) 14 else 0), dp(20), dp(24))
        val builtBox = LinearLayout(ctx); builtBox.orientation = LinearLayout.VERTICAL
        val mineBox = LinearLayout(ctx); mineBox.orientation = LinearLayout.VERTICAL
        val countTv = txt(ctx, "", 12.5f, mutedC)
        fun fill() {
            builtBox.removeAllViews(); mineBox.removeAllViews()
            val all = AdBlock.infos(act)
            countTv.text = all.size.toString() + " lists"
            fun rows(target: LinearLayout, list: List<AdBlock.Info>, empty: String) {
                if (list.isEmpty()) {
                    val c = card(ctx, 4)
                    val e = txt(ctx, empty, 13.5f, mutedC); e.setPadding(0, dp(12), 0, dp(12)); c.addView(e)
                    target.addView(c, cardLp())
                }
                val lc = listCard(ctx)
                list.forEachIndexed { idx, inf ->
                    val (row, bar, col) = barRow(ctx)
                    // the bar and chip use the list's own colour, grey while it is off
                    val own = if (inf.def.id.startsWith("klickdock-")) "KlickDock" else if (!inf.def.builtin) "Your custom rules" else inf.def.title
                    val tone = if (!inf.on) mutedC else listTone(own)
                    paintBar(bar, tone)
                    val t1 = txt(ctx, inf.def.title, 15.5f, inkC, true); t1.maxLines = 1; t1.ellipsize = TextUtils.TruncateAt.END
                    val meta = if (!inf.on) "off" else if (inf.failed && inf.updated == 0L) "couldn\u2019t download" else (if (inf.count > 0) String.format("%,d", inf.count) + " rules  \u00B7  " else "") + agoText(inf.updated)
                    val t3 = txt(ctx, meta, 12f, if (inf.failed) badC else mutedC)
                    val tags = LinearLayout(ctx); tags.orientation = LinearLayout.HORIZONTAL
                    tagRow(ctx, tags, listOf(Pair(if (inf.def.id.startsWith("klickdock-")) "KlickDock" else if (!inf.def.builtin) "Added by you" else "Filter list", tone)))
                    col.addView(t1); col.addView(t3, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(2) })
                    col.addView(tags, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(6) })
                    if (!inf.def.builtin) {
                        val rm = txt(ctx, "Remove", 13.5f, accentInk, true)
                        rm.setPadding(dp(10), dp(8), dp(10), dp(8))
                        fx(rm, 10)
                        rm.setOnClickListener {
                            val msg = txt(ctx, inf.def.title, 15f, inkC)
                            sheet(ctx, "Remove this list?", "It stops blocking and its file is deleted.", msg, "Remove") { d ->
                                AdBlock.remove(act, inf.def.id) { act.runOnUiThread { fill() } }
                                d.dismiss()
                            }
                        }
                        row.addView(rm)
                    }
                    val sw = PillToggle(ctx)
                    sw.checked = inf.on
                    sw.onChange = { on -> AdBlock.setOn(act, inf.def.id, on) { act.runOnUiThread { fill() } } }
                    row.addView(toggleBox(ctx, sw, txt(ctx, if (inf.on) "On" else "Off", 10.5f, mutedC)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(6) })
                    lc.addView(row)
                    if (idx < list.size - 1) lc.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
                }
                if (list.isNotEmpty()) target.addView(lc, cardLp())
            }
            builtBox.addView(section(ctx, "BUILT IN"))
            rows(builtBox, all.filter { it.def.builtin }.sortedBy { it.def.title.lowercase() }, "")
            mineBox.addView(section(ctx, "YOURS"))
            rows(mineBox, all.filter { !it.def.builtin }, "Nothing added yet. Tap Add list to pick from the catalogue or add your own.")
        }
        fun addCustom() {
            val form = LinearLayout(ctx)
            form.orientation = LinearLayout.VERTICAL
            val name = field(ctx, "Name (optional)")
            name.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            val url = field(ctx, "https://example.com/list.txt")
            form.addView(name)
            form.addView(url, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(10) })
            form.addView(txt(ctx, "Adblock lists, hosts files and plain lists of domains all work.", 12.5f, mutedC).also { it.setPadding(dp(2), dp(10), 0, 0) })
            sheet(ctx, "Add a custom list", "Give it a name and the address of the list.", form, "Add", narrow = true) { d ->
                flash("Adding the list")
                AdBlock.add(act, name.text.toString(), url.text.toString()) { err -> act.runOnUiThread { if (err != null) flash(err) else { d.dismiss(); fill() } } }
            }
        }
        val btns = LinearLayout(ctx)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.gravity = Gravity.CENTER_VERTICAL
        btns.addView(pill(ctx, "+ Add list", true, true) {
            val choices = LinearLayout(ctx); choices.orientation = LinearLayout.VERTICAL
            var sh: android.app.Dialog? = null
            choices.addView(choiceCard(ctx, "Choose from the list", "Ready-made blocklists, the same ones AdGuard Home offers") { sh?.dismiss(); showCatalog { fill() } }, cardLp())
            choices.addView(choiceCard(ctx, "Add a custom list", "Type the address of a list of your own") { sh?.dismiss(); addCustom() }, cardLp())
            sh = sheet(ctx, "New filter list", "", choices, null)
        })
        btns.addView(pill(ctx, "Check for updates", false, true) {
            flash("Checking the lists")
            AdBlock.update(act) { ok, bad -> act.runOnUiThread { flash(if (bad == 0) "All lists are up to date" else "$ok updated, $bad couldn\u2019t be downloaded"); fill() } }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(10) })
        btns.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        btns.addView(countTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(if (pin == null) 16 else 0) })
        (pin ?: outer).addView(btns)
        fill()
        outer.addView(builtBox)
        outer.addView(mineBox)
        return outer
    }

    /** The blocklists from AdGuard's registry, grouped like in AdGuard Home. Turning one on adds the list, off removes it. */
    private fun showCatalog(onDone: () -> Unit) {
        val ctx = ContextThemeWrapper(act, pageThemeRes)
        val have = AdBlock.infos(act).map { it.def.id }.toSet()
        val picked = HashSet<String>(have.filter { it.startsWith("g") })
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.addView(txt(ctx, "Big lists use more memory and make the start a little slower.", 12.5f, mutedC))
        AdCatalog.GROUPS.forEachIndexed { gi, g ->
            box.addView(txt(ctx, g.first, 16f, inkC, true).also { it.setPadding(dp(2), dp(16), 0, dp(2)) })
            box.addView(txt(ctx, g.second, 12.5f, mutedC).also { it.setPadding(dp(2), 0, 0, dp(8)) })
            val c = card(ctx, 2)
            val list = AdCatalog.ALL.filter { it.group == gi + 1 }
            list.forEachIndexed { idx, ct ->
                c.addView(winToggle(ctx, ct.name, ct.id in picked) { on -> if (on) picked.add(ct.id) else picked.remove(ct.id) })
                if (idx < list.size - 1) c.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
            box.addView(c)
        }
        sheet(ctx, "Choose blocklists", "Turn on the lists you want, then save.", box, "Save", true) { d ->
            val add = AdCatalog.ALL.filter { it.id in picked && it.id !in have }
            val rem = have.filter { it.startsWith("g") && it !in picked }
            if (add.isEmpty() && rem.isEmpty()) { d.dismiss(); return@sheet }
            flash("Updating the lists")
            AdBlock.applyCatalog(act, add, rem) { bad -> act.runOnUiThread { d.dismiss(); if (bad > 0) flash("$bad couldn\u2019t be downloaded"); onDone() } }
        }
    }

    /** The person's own rules in a text box, like "Custom filtering rules" in AdGuard Home. */
    private fun rulesView(ctx: Context): View {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(20), dp(14), dp(20), dp(24))
        val cardsBox = LinearLayout(ctx); cardsBox.orientation = LinearLayout.VERTICAL
        val textBox = LinearLayout(ctx); textBox.orientation = LinearLayout.VERTICAL
        textBox.visibility = View.GONE
        var drawCards: () -> Unit = {}
        var swapText: () -> Unit = {}
        var addMode = 0   // 0 block, 1 allow
        val modeRow = LinearLayout(ctx); modeRow.orientation = LinearLayout.HORIZONTAL
        val input = field(ctx, "ads.example.com")
        val listBox = LinearLayout(ctx); listBox.orientation = LinearLayout.VERTICAL
        fun drawMode() {
            modeRow.removeAllViews()
            arrayOf("Block", "Allow").forEachIndexed { i, n ->
                modeRow.addView(chip(ctx, n, i == addMode) { addMode = i; drawMode() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(6) })
            }
        }
        drawMode()
        val addCard = card(ctx, 14)
        addCard.addView(txt(ctx, "Custom filtering rules", 17f, inkC, true))
        addCard.addView(txt(ctx, "Add a host to block, or allow one a list blocks.", 13f, mutedC).also { it.setPadding(0, dp(2), 0, dp(10)) })
        val topRow = LinearLayout(ctx); topRow.orientation = LinearLayout.HORIZONTAL; topRow.gravity = Gravity.CENTER_VERTICAL
        topRow.addView(modeRow)
        topRow.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(chip(ctx, "Edit as text", false) { swapText() })
        addCard.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        val addRow = LinearLayout(ctx); addRow.orientation = LinearLayout.HORIZONTAL; addRow.gravity = Gravity.CENTER_VERTICAL
        addRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val addPill = pill(ctx, "Add", true, true) {
            val h = input.text.toString().trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore('?').substringBefore(':')
            if (h.isEmpty() || !h.contains('.')) { flash("Type a host name, like ads.example.com") }
            else AdBlock.userHost(act, h, addMode == 0) { act.runOnUiThread { input.setText(""); drawCards(); flash(if (addMode == 0) h + " is blocked now" else h + " is allowed now") } }
        }
        keysGo(input) { addPill.performClick() }
        addRow.addView(addPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(10) })
        addCard.addView(addRow)
        cardsBox.addView(addCard, cardLp())
        cardsBox.addView(listBox)
        drawCards = {
            listBox.removeAllViews()
            val lines = AdBlock.userRules(act).split('\n').map { it.trimEnd('\r') }
            var shownAny = false
            val rulesCard = listCard(ctx)
            lines.forEach { raw ->
                val l = raw.trim()
                if (l.isEmpty() || l.startsWith("!") || l.startsWith("#")) return@forEach
                var kind = 2; var title = l; var sub = "Custom rule"
                fun hostOf(x: String): String { var i = 0; while (i < x.length && x[i] != '^' && x[i] != '$' && x[i] != '/' && x[i] != '*' && x[i] != '|' && x[i] != ':' && x[i] != ' ') i++; return x.substring(0, i) }
                val hosts = Regex("^(127\\.0\\.0\\.1|0\\.0\\.0\\.0)\\s+(\\S+)").find(l)
                if (l.startsWith("@@||")) { val h = hostOf(l.substring(4)); if (h.isNotEmpty()) { kind = 1; title = h; sub = "Allowed, with its subdomains" } }
                else if (l.startsWith("||")) { val h = hostOf(l.substring(2)); if (h.isNotEmpty()) { kind = 0; title = h; sub = "Blocked, with its subdomains" } }
                else if (hosts != null) { kind = 0; title = hosts.groupValues[2]; sub = "Blocked, this exact host only" }
                shownAny = true
                val tone = if (kind == 0) badC else if (kind == 1) okC else mutedC
                val (row, bar, col) = barRow(ctx)
                paintBar(bar, tone)
                val t1 = txt(ctx, title, 15.5f, inkC, true); t1.maxLines = 1; t1.ellipsize = TextUtils.TruncateAt.END
                if (kind == 2) t1.typeface = android.graphics.Typeface.MONOSPACE
                val tags = LinearLayout(ctx); tags.orientation = LinearLayout.HORIZONTAL
                tagRow(ctx, tags, listOf(Pair(if (kind == 0) "Block rule" else if (kind == 1) "Allow rule" else "Rule", tone)))
                col.addView(t1); col.addView(txt(ctx, sub, 12f, mutedC), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(2) })
                col.addView(tags, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(6) })
                val rm = txt(ctx, "Remove", 13.5f, accentInk, true)
                rm.setPadding(dp(10), dp(8), dp(10), dp(8))
                fx(rm, 10)
                rm.setOnClickListener {
                    val keep = AdBlock.userRules(act).split('\n').map { it.trimEnd('\r') }.toMutableList()
                    val at = keep.indexOfFirst { it.trim() == l }
                    if (at >= 0) keep.removeAt(at)
                    AdBlock.setUserRules(act, keep.joinToString("\n")) { act.runOnUiThread { drawCards(); flash("Rule removed") } }
                }
                row.addView(rm)
                if (kind != 2) {
                    val sw = PillToggle(ctx)
                    sw.checked = kind == 0
                    sw.onChange = { on -> AdBlock.userHost(act, title, on) { act.runOnUiThread { drawCards(); flash(if (on) title + " is blocked now" else title + " is allowed now") } } }
                    row.addView(toggleBox(ctx, sw, txt(ctx, if (kind == 0) "Blocked" else "Allowed", 10.5f, mutedC)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(6) })
                }
                if (rulesCard.childCount > 0) rulesCard.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
                rulesCard.addView(row)
            }
            if (rulesCard.childCount > 0) listBox.addView(rulesCard, cardLp())
            if (!shownAny) {
                val c = card(ctx, 4)
                c.addView(txt(ctx, "No rules yet. Add a host above, or use Edit as text for adblock rules.", 13.5f, mutedC).also { it.setPadding(0, dp(12), 0, dp(12)) })
                listBox.addView(c, cardLp())
            }
        }
        val c = card(ctx, 16)
        c.addView(txt(ctx, "Custom filtering rules", 17f, inkC, true))
        c.addView(txt(ctx, "One rule per line. Adblock rules and hosts file lines both work.", 13f, mutedC).also { it.setPadding(0, dp(2), 0, dp(10)) })
        // in the same spot as Edit as text, so it takes one tap there and back
        val backRow = LinearLayout(ctx); backRow.gravity = Gravity.END
        backRow.addView(chip(ctx, "Back to rule cards", false) { swapText() })
        c.addView(backRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        val ed = EditText(ctx)
        ed.setText(AdBlock.userRules(act))
        ed.typeface = android.graphics.Typeface.MONOSPACE
        ed.textSize = 13.5f
        ed.setTextColor(inkC)
        typeColours(ed)
        ed.minLines = 8
        ed.gravity = Gravity.TOP or Gravity.START
        ed.background = roundBg(fieldC, 12, lineCtl())
        ed.setPadding(dp(14), dp(12), dp(14), dp(12))
        ed.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        ed.setHorizontallyScrolling(true)
        c.addView(ed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c.addView(pill(ctx, "Apply", true, true) {
            flash("Applying the rules")
            AdBlock.setUserRules(act, ed.text.toString()) { act.runOnUiThread { flash("Rules applied"); drawCards() } }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(14) })
        textBox.addView(c, cardLp())
        textBox.addView(section(ctx, "EXAMPLES"))
        val ex = card(ctx, 6)
        val items = listOf(
            Pair("||example.org^", "blocks example.org and all its subdomains"),
            Pair("@@||example.org^", "unblocks example.org and all its subdomains"),
            Pair("127.0.0.1 example.org", "blocks example.org (but not its subdomains)"),
            Pair("! Here goes a comment.", "just a comment"),
            Pair("# Also a comment.", "just a comment"),
            Pair("/REGEX/", "blocks addresses matching the regular expression"))
        items.forEachIndexed { i, ex1 ->
            val r = LinearLayout(ctx); r.orientation = LinearLayout.VERTICAL; r.setPadding(0, dp(10), 0, dp(10))
            val code = txt(ctx, ex1.first, 13f, accent, true); code.typeface = android.graphics.Typeface.MONOSPACE
            code.background = roundBg(fieldC, 6); code.setPadding(dp(8), dp(3), dp(8), dp(3))
            r.addView(code, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            r.addView(txt(ctx, ex1.second, 13f, mutedC).also { d -> d.setPadding(dp(2), dp(4), 0, 0) })
            ex.addView(r)
            if (i < items.size - 1) ex.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        }
        textBox.addView(ex, cardLp())
        swapText = {
            val toText = textBox.visibility == View.GONE
            if (toText) ed.setText(AdBlock.userRules(act)) else drawCards()
            textBox.visibility = if (toText) View.VISIBLE else View.GONE
            cardsBox.visibility = if (toText) View.GONE else View.VISIBLE
        }
        outer.addView(cardsBox)
        outer.addView(textBox)
        drawCards()
        return outer
    }

    /** "Check the filtering": type a host name and see if it is blocked and which list does it. */
    private fun checkView(ctx: Context, start: String): View {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(20), dp(14), dp(20), dp(24))
        val c = card(ctx, 16)
        c.addView(txt(ctx, "Check the filtering", 17f, inkC, true))
        c.addView(txt(ctx, "Check if a host name is filtered.", 13f, mutedC).also { it.setPadding(0, dp(2), 0, dp(12)) })
        val row = LinearLayout(ctx); row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        val ed = field(ctx, "ads.example.com", start)
        row.addView(ed, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val resBox = LinearLayout(ctx); resBox.orientation = LinearLayout.VERTICAL
        var run2: () -> Unit = {}
        fun show(answer: String, host: String) {
            resBox.removeAllViews()
            val lines = answer.split('\n')
            val first = lines[0]
            val isBlocked = first.startsWith("Blocked")
            val isOk = first.startsWith("Not blocked")
            val rc = card(ctx, 14)
            if (isBlocked || isOk) {
                val col = if (isBlocked) badC else okC
                val head = LinearLayout(ctx); head.orientation = LinearLayout.HORIZONTAL; head.gravity = Gravity.CENTER_VERTICAL
                val av = TextView(ctx); av.text = if (isBlocked) "\u2715" else "\u2713"; av.textSize = 18f; av.gravity = Gravity.CENTER; av.setTextColor(col)
                av.background = roundBg(tint(col, 0x2E), 12)
                head.addView(av, LinearLayout.LayoutParams(dp(44), dp(44)).also { it.rightMargin = dp(12) })
                val tc = LinearLayout(ctx); tc.orientation = LinearLayout.VERTICAL
                tc.addView(txt(ctx, if (isBlocked) "Blocked" else "Not blocked", 18f, col, true))
                tc.addView(txt(ctx, host, 13f, mutedC))
                head.addView(tc)
                rc.addView(head)
                val note = first.substringAfter(". ", "")
                if (note.isNotEmpty()) rc.addView(txt(ctx, note, 13.5f, inkC).also { it.setPadding(0, dp(10), 0, 0) })
                val detail = lines.drop(1).filter { it.isNotBlank() }
                rc.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).also { it.topMargin = dp(12) })
                if (detail.isNotEmpty()) {
                    val label = detail[0].trimEnd(':')
                    rc.addView(section(ctx, label.uppercase()))
                    detail.drop(1).forEach { d ->
                        val parts = d.removePrefix("\u2022 ").split('\u0001')
                        rc.addView(txt(ctx, parts[0], 15f, inkC).also { it.setPadding(0, dp(3), 0, 0) })
                        if (parts.size > 1 && parts[1].isNotEmpty()) rc.addView(txt(ctx, parts[1], 12f, mutedC).also { it.typeface = android.graphics.Typeface.MONOSPACE; it.setPadding(0, 0, 0, dp(3)) })
                    }
                } else {
                    rc.addView(section(ctx, "WHY"))
                    rc.addView(txt(ctx, if (isBlocked) "A general filter pattern blocks it." else "No list has a rule for this host.", 14.5f, inkC).also { it.setPadding(0, dp(2), 0, 0) })
                }
                val hostOnly = host.substringBefore('?').substringBefore(':')
                rc.addView(pill(ctx, if (isBlocked) "Unblock this host" else "Block this host", true, true) {
                    AdBlock.userHost(act, hostOnly, !isBlocked) { act.runOnUiThread { flash(if (isBlocked) hostOnly + " is allowed now" else hostOnly + " is blocked now"); run2() } }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(12) })
                rc.background = roundBg(cardC, 16, tint(col, 0x80))
            } else rc.addView(txt(ctx, answer, 15f, inkC))
            resBox.addView(rc, cardLp())
        }
        var asked = 0
        fun run() {
            val h = ed.text.toString().trim()
            val turn = ++asked
            // the answer is usually there at once, so the one before stays until then instead of the card closing and opening
            val slow = Runnable { if (turn == asked) { resBox.removeAllViews(); resBox.addView(txt(ctx, "Checking\u2026", 14f, mutedC).also { it.setPadding(dp(4), dp(12), 0, 0) }) } }
            postDelayed(slow, 300L)
            AdBlock.check(act, h) { answer -> act.runOnUiThread { removeCallbacks(slow); if (turn == asked) show(answer, h.lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')) } }
        }
        run2 = { run() }
        row.addView(pill(ctx, "Check", true, true) { run() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(10) })
        c.addView(row)
        outer.addView(c, cardLp())
        if (!adsOn) outer.addView(txt(ctx, "Ad blocking is switched off, so nothing is blocked right now. This shows what the lists would do.", 12.5f, mutedC).also { it.setPadding(dp(4), 0, dp(4), dp(10)) })
        outer.addView(resBox)
        keysGo(ed) { run() }
        if (start.isNotEmpty()) run()
        return outer
    }

    /** Which lists block a host, as last found. Shown at once the next time, so rows don't grow as the answer comes in. */
    private val srcKnown = HashMap<String, String>()
    private fun knowSources(m: Map<String, String>) { if (srcKnown.size > 2000) srcKnown.clear(); srcKnown.putAll(m) }
    /** Holds the room for tags that are still being looked up. */
    private fun tagRoom(ctx: Context, box: LinearLayout) { tagRow(ctx, box, listOf(Pair("-", mutedC))); box.visibility = View.INVISIBLE }

    /** The requests pages made, blocked or processed, with a button to block or unblock a host. Like the query log in AdGuard Home. */
    private fun logView(ctx: Context, pin: LinearLayout?, openCheck: (String) -> Unit): View {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(20), dp(if (pin == null) 14 else 0), dp(20), dp(24))
        var mode = 0   // 0 all, 1 blocked, 2 processed
        val search = field(ctx, "Search domains")
        (pin ?: outer).addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        val chips = LinearLayout(ctx)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.gravity = Gravity.CENTER_VERTICAL
        (pin ?: outer).addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        val narrow = resources.displayMetrics.widthPixels / resources.displayMetrics.density < 600
        val actions = LinearLayout(ctx)
        actions.orientation = LinearLayout.HORIZONTAL
        actions.gravity = Gravity.CENTER_VERTICAL
        if (narrow) (pin ?: outer).addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(10) })
        var refill: () -> Unit = {}
        var drawChipsRef: () -> Unit = {}
        val painters = HashMap<String, MutableList<() -> Unit>>()
        val srcMap = HashMap<String, String>()   // blocked host -> the lists that block it
        val listBox = LinearLayout(ctx)
        listBox.orientation = LinearLayout.VERTICAL
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        var drawing = 0   // goes up on every redraw, so rows still waiting from the one before are dropped
        fun fill() {
            val run = ++drawing
            val q = search.text.toString().trim().lowercase()
            listBox.removeAllViews()
            val all = QueryLog.list().filter { (mode == 0 || (mode == 1) == it.blocked) && (q.isEmpty() || it.host.contains(q)) }
            val reqs = all.sumOf { it.count }
            val sum = txt(ctx, if (all.isEmpty()) "0 requests" else String.format("%,d", all.size) + " hosts, " + String.format("%,d", reqs) + " requests" + (if (all.size > 300) " (newest 300 shown)" else ""), 13f, mutedC)
            sum.setPadding(dp(2), 0, 0, dp(8)); listBox.addView(sum)
            if (all.isEmpty()) {
                val c = card(ctx, 4)
                val e = txt(ctx, if (QueryLog.list().isEmpty()) "Nothing yet. Open a page and what it asks for shows up here. Private tabs are not logged." else "No requests match", 14f, mutedC)
                e.setPadding(0, dp(16), 0, dp(16)); c.addView(e)
                listBox.addView(c, cardLp())
            }
            val shown = all.take(300)
            painters.clear()
            val logCard = listCard(ctx)
            fun addRow(idx: Int, en: QueryLog.Entry) {
                if (idx > 0) logCard.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
                val (row, bar, col) = barRow(ctx)
                val line1 = LinearLayout(ctx); line1.orientation = LinearLayout.HORIZONTAL; line1.gravity = Gravity.CENTER_VERTICAL
                val h = txt(ctx, en.host, 15.5f, inkC, true); h.maxLines = 1; h.ellipsize = TextUtils.TruncateAt.END
                val badge = txt(ctx, "", 12f, inkTone(badC), true)
                badge.background = roundBg(tint(badC, 0x24), 14); badge.setPadding(dp(8), dp(2), dp(8), dp(2))
                h.maxWidth = dp(250)
                line1.addView(h, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                line1.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(8) })
                val meta = txt(ctx, "", 12f, mutedC)
                meta.maxLines = 1; meta.ellipsize = TextUtils.TruncateAt.END
                val tags = LinearLayout(ctx); tags.orientation = LinearLayout.HORIZONTAL
                col.addView(line1)
                col.addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(2) })
                col.addView(tags, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(6) })
                col.setOnClickListener { openCheck(en.host) }
                fx(col, 8)
                val sw = PillToggle(ctx)
                val swLbl = txt(ctx, "", 10.5f, mutedC)
                val swBox = toggleBox(ctx, sw, swLbl)
                // Repaints this row from the entry, in place, so a tap shows at once and the list never jumps.
                val paint = {
                    val sn = if (en.blocked) srcMap[en.host] ?: srcKnown[en.host] else null
                    val parts = if (sn != null) splitSrc(sn) else null
                    val tone = if (parts != null && parts.first.isNotEmpty()) listTone(parts.first[0]) else mutedC
                    paintBar(bar, tone)
                    badge.text = "\u00D7" + en.count
                    val sb = android.text.SpannableStringBuilder("\u21B3 ")
                    val pg = if (en.page.isNotEmpty() && en.page != en.host) en.page.removePrefix("www.") else if (en.blocked) "" else "opened as a page"
                    if (pg.isNotEmpty()) sb.append(pg + "  \u00B7  ")
                    sb.append(fmt.format(java.util.Date(en.time)))
                    meta.text = sb
                    val tl = ArrayList<Pair<String, Int>>()
                    if (!en.blocked) tl.add(Pair("Processed", mutedC))
                    else if (parts != null) {
                        parts.first.take(2).forEach { n -> tl.add(Pair(if (n == "Your custom rules") "Your rules" else if (n == "a general filter rule") "General rule" else n, listTone(n))) }
                        val more = (parts.first.size - 2).coerceAtLeast(0)
                        if (parts.second.isNotEmpty()) tl.add(Pair(parts.second, mutedC)) else if (more > 0) tl.add(Pair("+$more", mutedC))
                    }
                    if (en.blocked && sn == null) tagRoom(ctx, tags) else tagRow(ctx, tags, tl)
                    sw.checked = en.blocked
                    swLbl.text = if (en.blocked) "Blocked" else "Allowed"
                    sw.onChange = { on ->
                        QueryLog.setBlockedFor(en.host, on)
                        if (on) srcMap[en.host] = "Your custom rules" else srcMap.remove(en.host)
                        painters[en.host]?.forEach { it() }
                        drawChipsRef()
                        flash(if (on) en.host + " is blocked now" else en.host + " is allowed now")
                        AdBlock.userHost(act, en.host, on) {}
                    }
                }
                paint()
                painters.getOrPut(en.host) { ArrayList() }.add(paint)
                row.addView(swBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(8) })
                logCard.addView(row)
            }
            // Only the first screenful is built before the tab shows. Building all 300 at once held the tap up.
            fun addRows(from: Int, many: Int) {
                if (run != drawing) return
                val to = minOf(from + many, shown.size)
                for (i in from until to) addRow(i, shown[i])
                if (to < shown.size) logCard.postDelayed({ addRows(to, 20) }, 16)
            }
            addRows(0, 20)
            if (shown.isNotEmpty()) listBox.addView(logCard, cardLp())
            val ask = shown.filter { it.blocked }.map { it.host }.distinct().filter { !srcMap.containsKey(it) }
            if (ask.isNotEmpty()) AdBlock.sourcesFor(act, ask) { m -> act.runOnUiThread { knowSources(m); ask.forEach { srcMap[it] = m[it] ?: "" }; painters.values.forEach { l -> l.forEach { it() } } } }
        }
        refill = { fill() }
        fun drawChips() {
            chips.removeAllViews()
            val every = QueryLog.list()
            val counts = intArrayOf(every.size, every.count { it.blocked }, every.count { !it.blocked })
            arrayOf("All", "Blocked", "Processed").forEachIndexed { i, name ->
                chips.addView(chip(ctx, name + " " + String.format("%,d", counts[i]), i == mode) { mode = i; drawChips(); fill(); toTop(listBox) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(6) })
            }
            // a phone has no room for the buttons beside the chips, so they get a row of their own under them
            actions.removeAllViews()
            val row = if (narrow) actions else chips
            row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            row.addView(pill(ctx, "\u21BB", false, true) { drawChips(); fill() })
            row.addView(pill(ctx, "Export", false, true) {
                if (QueryLog.list().isEmpty()) flash("Nothing to export yet")
                else act.saveTextFile("KlickDock-query-log.txt", QueryLog.export())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(6) })
            row.addView(pill(ctx, "Clear", false, true) { QueryLog.clear(); drawChips(); fill() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(6); it.rightMargin = dp(if (pin == null) 16 else 0) })
        }
        drawChipsRef = { drawChips() }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { fill() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        drawChips(); fill()
        outer.addView(listBox)
        return outer
    }

    /** Totals for the last 24 hours and the busiest hosts, like the dashboard in AdGuard Home. */
    private fun statsView(ctx: Context): View {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(dp(20), dp(12), dp(20), dp(24))
        var range = 0       // 0 = 24 hours, 1 = 7 days
        var listMode = 0    // 0 = most blocked, 1 = most requested
        val segRow = LinearLayout(ctx); segRow.orientation = LinearLayout.HORIZONTAL
        val body = LinearLayout(ctx); body.orientation = LinearLayout.VERTICAL
        outer.addView(segRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(12) })
        outer.addView(body)
        fun num(n: Long) = String.format("%,d", n)
        fun draw() {
            segRow.removeAllViews(); body.removeAllViews()
            arrayOf("24 hours", "7 days").forEachIndexed { i, n ->
                segRow.addView(chip(ctx, n, i == range) { range = i; draw() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(6) })
            }
            val hours = if (range == 0) 24 else 24 * 7
            val st = QueryLog.stats(hours)
            // buckets for the chart: one per hour, or one per calendar day for the week
            val nb = if (range == 0) 24 else 7
            val bt = LongArray(nb); val bb = LongArray(nb)
            val nowH = System.currentTimeMillis() / 3600000L
            if (range == 0) { for (k in 0 until 24) { bt[k] = st.perHourTotal[k]; bb[k] = st.perHourBlocked[k] } }
            else {
                val off = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 3600000L
                val today = (nowH + off) / 24
                for (k in 0 until hours) {
                    val h = nowH - (hours - 1 - k)
                    val di = (today - (h + off) / 24).toInt()
                    if (di in 0..6) { bt[6 - di] += st.perHourTotal[k]; bb[6 - di] += st.perHourBlocked[k] }
                }
            }
            val total = bt.sum(); val blocked = bb.sum()
            val pct = if (total > 0) String.format("%.1f%%", blocked * 100.0 / total) else "0%"
            // the big card
            val big = card(ctx, 14)
            val cap = txt(ctx, "BLOCKED", 11f, mutedC); cap.letterSpacing = 0.08f
            big.addView(cap)
            val bn = txt(ctx, num(blocked), 44f, accentInk, true)
            big.addView(bn)
            big.addView(txt(ctx, "of " + num(total) + " requests  \u00B7  " + pct, 13.5f, mutedC))
            val mx = (bt.maxOrNull() ?: 0L).coerceAtLeast(1L)
            val bars = LinearLayout(ctx); bars.orientation = LinearLayout.HORIZONTAL; bars.gravity = Gravity.BOTTOM
            bars.setPadding(0, dp(14), 0, 0)
            for (k in 0 until nb) {
                val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.BOTTOM
                val tall = (bt[k].toFloat() / mx * dp(70)).toInt()
                val bl = if (bt[k] > 0) (bb[k].toFloat() / bt[k] * tall).toInt() else 0
                val rest = View(ctx); rest.background = roundBg(tint(mutedC, 0x66), 2)
                val hit = View(ctx); hit.background = roundBg(accent, 2)
                col.addView(rest, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(tall - bl, dp(2))))
                if (bl > 0) col.addView(hit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, bl))
                val gap = if (range == 0) 2 else 5
                bars.addView(col, LinearLayout.LayoutParams(0, dp(72), 1f).also { it.leftMargin = dp(gap); it.rightMargin = dp(gap) })
            }
            big.addView(bars)
            val ax = LinearLayout(ctx); ax.orientation = LinearLayout.HORIZONTAL; ax.setPadding(0, dp(6), 0, 0)
            if (range == 0) {
                ax.addView(txt(ctx, "24h ago", 11f, mutedC), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                ax.addView(txt(ctx, "now", 11f, mutedC))
            } else {
                val dayFmt = java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault())
                for (k in 0 until 7) {
                    val t = txt(ctx, dayFmt.format(java.util.Date(System.currentTimeMillis() - (6 - k) * 86400000L)).take(3), 11f, mutedC)
                    t.gravity = Gravity.CENTER
                    ax.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            }
            big.addView(ax)
            body.addView(big, cardLp())
            // three tiles
            var bi = 0
            for (k in 1 until nb) if (bt[k] > bt[bi]) bi = k
            val busiest = if (total == 0L) "-" else if (range == 0) java.text.SimpleDateFormat("HH:00", java.util.Locale.getDefault()).format(java.util.Date((nowH - (23 - bi)) * 3600000L)) else java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(System.currentTimeMillis() - (6 - bi) * 86400000L))
            fun tile(label: String, value: String, color: Int): LinearLayout {
                val c = card(ctx, 10)
                val l = txt(ctx, label, 10.5f, mutedC); l.letterSpacing = 0.06f
                c.addView(l); c.addView(txt(ctx, value, 21f, color, true))
                return c
            }
            val tiles = LinearLayout(ctx); tiles.orientation = LinearLayout.HORIZONTAL
            fun lp(first: Boolean) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { if (!first) it.leftMargin = dp(8) }
            tiles.addView(tile("REQUESTS", num(total), inkC), lp(true))
            tiles.addView(tile("ALLOWED", num(total - blocked), inkTone(okC)), lp(false))
            tiles.addView(tile(if (range == 0) "BUSIEST HOUR" else "BUSIEST DAY", busiest, inkC), lp(false))
            body.addView(tiles, cardLp())
            // the chips and the list
            val chipRow = LinearLayout(ctx); chipRow.orientation = LinearLayout.HORIZONTAL
            arrayOf("Most blocked", "Most requested").forEachIndexed { i, n ->
                chipRow.addView(chip(ctx, n, i == listMode) { listMode = i; draw() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(6) })
            }
            body.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(4); it.bottomMargin = dp(10) })
            val rows = if (listMode == 0) QueryLog.topBlocked(10, hours) else QueryLog.topAll(10, hours)
            if (rows.isEmpty()) {
                val c = card(ctx, 4)
                c.addView(txt(ctx, "Nothing yet", 14f, mutedC).also { it.setPadding(0, dp(12), 0, dp(12)) })
                body.addView(c, cardLp())
            }
            val top = (rows.firstOrNull()?.second ?: 1).coerceAtLeast(1)
            val subs = HashMap<String, Pair<View, LinearLayout>>()
            fun dress(bar: View, tags: LinearLayout, src: String) {
                val parts = splitSrc(src)
                if (parts.first.isNotEmpty()) paintBar(bar, listTone(parts.first[0]))
                val tl = ArrayList<Pair<String, Int>>()
                parts.first.take(2).forEach { n -> tl.add(Pair(if (n == "Your custom rules") "Your rules" else if (n == "a general filter rule") "General rule" else n, listTone(n))) }
                val more = (parts.first.size - 2).coerceAtLeast(0)
                if (parts.second.isNotEmpty()) tl.add(Pair(parts.second, mutedC)) else if (more > 0) tl.add(Pair("+$more", mutedC))
                tagRow(ctx, tags, tl)
            }
            val topCard = listCard(ctx)
            rows.forEachIndexed { idx, r ->
                val fr = FrameLayout(ctx)
                val (row, bar, col) = barRow(ctx)
                paintBar(bar, mutedC)
                val h = txt(ctx, r.first, 15.5f, inkC, true); h.maxLines = 1; h.ellipsize = TextUtils.TruncateAt.END
                val tags = LinearLayout(ctx); tags.orientation = LinearLayout.HORIZONTAL
                tags.visibility = View.GONE
                col.addView(h)
                col.addView(txt(ctx, if (listMode == 0) "blocked" else "requests", 12f, mutedC), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(2) })
                // shared out by weight, so the meter has its length from the first frame
                val track = LinearLayout(ctx); track.background = roundBg(lineC, 2)
                val meter = View(ctx); meter.background = roundBg(if (listMode == 0) accent else mutedC, 2)
                val part = (r.second.toFloat() / top).coerceIn(0.02f, 1f)
                track.addView(meter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, part))
                track.addView(View(ctx), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - part))
                col.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).also { it.topMargin = dp(8); it.rightMargin = dp(12) })
                col.addView(tags, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = dp(6) })
                if (listMode == 0) {
                    subs[r.first] = Pair(bar, tags)
                    srcKnown[r.first]?.let { dress(bar, tags, it) } ?: tagRoom(ctx, tags)
                }
                row.addView(txt(ctx, num(r.second.toLong()), 15f, if (listMode == 0) accentInk else inkC, true))
                fr.addView(row)
                topCard.addView(fr)
                if (idx < rows.size - 1) topCard.addView(divider(ctx), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            }
            if (rows.isNotEmpty()) body.addView(topCard, cardLp())
            if (listMode == 0 && rows.isNotEmpty()) AdBlock.sourcesFor(act, rows.map { it.first }) { m ->
                act.runOnUiThread {
                    knowSources(m)
                    subs.forEach { (host, t) -> dress(t.first, t.second, m[host] ?: "") }
                }
            }
        }
        draw()
        return outer
    }

    private fun showShield(t: Tab) {
        Shield.flush()
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(20), dp(24), 0)
        fun text(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
            val v = TextView(ctx)
            v.text = s; v.textSize = size; v.setTextColor(color)
            if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD)
            return v
        }
        fun rounded(c: Int, r: Int = 3) = GradientDrawable().also { it.cornerRadius = dp(r).toFloat(); it.setColor(c) }
        val on = adsOn
        // header: shield, "Shield is on" and the date counting started
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val ic = shieldPic(ctx)
        head.addView(ic, LinearLayout.LayoutParams(dp(30), dp(30)))
        val ht = text(if (on) "Shield is on" else "Shield is off", 19f, inkC, true)
        ht.setPadding(dp(12), 0, 0, 0)
        head.addView(ht, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(cross(ctx) { shieldDlg?.dismiss() }, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.rightMargin = -dp(6) })
        head.clipChildren = false; box.clipChildren = false
        box.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // the switch that turns ad blocking on and off. Only the title and the status line change, so the panel is not drawn again.
        val mainSw = PillToggle(ctx)
        mainSw.checked = on
        // "AD BLOCKING" over a bold On or Off beside the switch, same as in the filters window
        val swLbl = LinearLayout(ctx); swLbl.orientation = LinearLayout.VERTICAL; swLbl.gravity = Gravity.END
        val swCap = text("AD BLOCKING", 10.5f, mutedC, true); swCap.letterSpacing = 0.08f
        val swState = text("", 15f, accentInk, true); swState.gravity = Gravity.END
        swLbl.addView(swCap); swLbl.addView(swState)
        fun showState(v: Boolean) { swState.text = if (v) "On" else "Off"; swState.setTextColor(if (v) accentInk else mutedC) }
        showState(on)
        // under the title: the two lines on the left, the switch on the right.
        // Every switch stays inside the box, so none is cut off, and the cross sits centred over their knobs
        // A phone gets shorter wording so both fit beside it
        val phone = act.resources.displayMetrics.let { it.widthPixels / it.density < 600 }
        val lines = LinearLayout(ctx); lines.orientation = LinearLayout.VERTICAL
        val since = Shield.since(phone)
        val sinceLine = text("Counting since $since", 12.5f, mutedC)
        if (since.isNotEmpty()) lines.addView(sinceLine)
        val st = text(AdBlock.status(phone), 12.5f, mutedC); st.setPadding(0, dp(2), 0, 0)
        st.visibility = if (on) View.VISIBLE else View.INVISIBLE
        lines.addView(st)
        val swRow = LinearLayout(ctx)
        swRow.orientation = LinearLayout.HORIZONTAL
        swRow.gravity = Gravity.CENTER_VERTICAL
        swRow.addView(lines, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.rightMargin = dp(10) })
        swRow.addView(swLbl, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = dp(10) })
        swRow.addView(mainSw)
        box.addView(swRow)
        fun applyOn(v: Boolean) {
            ht.text = if (v) "Shield is on" else "Shield is off"
            paintShield(ic)
            showState(v)
            st.text = AdBlock.status(phone)
            st.visibility = if (v) View.VISIBLE else View.INVISIBLE
        }
        mainSw.onChange = { v -> setAdblock(v); applyOn(v) }
        val ml = text("Filters, rules and logs  \u203A", 13.5f, accent, true)
        ml.setPadding(0, dp(8), 0, dp(4))
        fx(ml, 8)
        ml.setOnClickListener {
            // the panel drops away while the filters window rises, and when the filters window closes they swap back
            val pv = shieldDlg?.window?.decorView
            pv?.animate()?.translationY(resources.displayMetrics.heightPixels * 0.9f)?.setDuration(230)?.setInterpolator(android.view.animation.AccelerateInterpolator(1.6f))?.start()
            val builtFor = resources.configuration.screenWidthDp
            showShieldPage(0) {
                // turned meanwhile: the panel behind was made for the other shape
                val old = shieldDlg
                if (old?.isShowing == true && builtFor != resources.configuration.screenWidthDp) { old.window?.setWindowAnimations(0); old.dismiss(); showShield(t); return@showShieldPage }
                if (adsOn != mainSw.checked) { mainSw.checked = adsOn; applyOn(adsOn) }
                pv?.animate()?.translationY(0f)?.setDuration(300)?.setInterpolator(android.view.animation.DecelerateInterpolator(2f))?.start()
            }
        }
        box.addView(ml)
        // big number and the week as seven bars
        val hero = LinearLayout(ctx)
        hero.orientation = LinearLayout.HORIZONTAL
        hero.gravity = Gravity.TOP
        hero.setPadding(0, dp(16), 0, dp(4))
        val numCol = LinearLayout(ctx); numCol.orientation = LinearLayout.VERTICAL
        val roomy = act.resources.displayMetrics.let { it.widthPixels / it.density >= 600 }
        val big = text(Shield.week().toString(), 44f, accent, true)
        val under = text("blocked this week", 14f, mutedC)
        numCol.addView(big)
        numCol.addView(under)
        // how much of the week's traffic that was, worded like the Statistics tab
        val wk = QueryLog.stats(24 * 7)
        val share = if (wk.total > 0) text("of " + String.format("%,d", wk.total) + " requests  \u00B7  " + String.format("%.1f%%", wk.blocked * 100.0 / wk.total), 12.5f, mutedC) else null
        if (share != null) numCol.addView(share)
        hero.addView(numCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val d = Shield.days()
        val mx = (d.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val bars = LinearLayout(ctx)
        bars.orientation = LinearLayout.HORIZONTAL
        bars.gravity = Gravity.BOTTOM
        // on tablets the graph is wide with day names. The tallest bar stops level with the top of the number
        // and the names sit level with the last line under it
        var barTop = 0
        var barBox = dp(48)
        var names: LinearLayout? = null
        if (roomy) {
            fun tall(v: TextView): Int { v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED); return v.measuredHeight }
            val digits = android.graphics.Rect()
            val bigH = tall(big)
            big.paint.getTextBounds("0", 0, 1, digits)
            barTop = big.baseline + digits.top
            val underH = tall(under)
            val lineMid = if (share != null) bigH + underH + tall(share) / 2 else bigH + underH / 2
            val row = LinearLayout(ctx); row.orientation = LinearLayout.HORIZONTAL
            val dayName = java.text.SimpleDateFormat("EEE", java.util.Locale.UK)
            var nameH = 0
            for (k in 0..6) {
                val cal = java.util.Calendar.getInstance(); cal.add(java.util.Calendar.DAY_OF_YEAR, k - 6)
                val n = text(dayName.format(cal.time), 12.5f, mutedC)
                n.gravity = Gravity.CENTER_HORIZONTAL; n.maxLines = 1
                nameH = tall(n)
                row.addView(n, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT).also { it.leftMargin = dp(8) })
            }
            names = row
            barBox = (lineMid - nameH / 2 - barTop).coerceAtLeast(dp(48))
        }
        // on phones the tallest bar stops level with the top of the number and the bars stand on the line under it,
        // wide enough together to balance it
        var numBottom = 0
        if (!roomy) {
            big.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val digits = android.graphics.Rect()
            big.paint.getTextBounds("0", 0, 1, digits)
            barTop = big.baseline + digits.top
            numBottom = big.measuredHeight
            under.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            barBox = numBottom + under.baseline - barTop
        }
        for (k in 0..6) {
            val least = dp(if (roomy) 6 else 9)
            val h = least + ((d[k].toFloat() / mx) * (barBox - least)).toInt()
            val bar = View(ctx)
            bar.background = rounded(if (k == 6) accent else lineC, 2)
            bars.addView(bar, LinearLayout.LayoutParams(dp(if (roomy) 32 else 12), h).also { it.leftMargin = dp(if (roomy) 8 else 3) })
        }
        // the graph sits level with the big number and Show stats level with the line under it
        val bshow = text("Show stats  ▾", 13f, accent, true)
        val rightCol = LinearLayout(ctx); rightCol.orientation = LinearLayout.VERTICAL; rightCol.gravity = Gravity.END
        rightCol.addView(bars, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, barBox).also { it.gravity = Gravity.END; it.topMargin = barTop })
        names?.let { rightCol.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { p -> p.gravity = Gravity.END }) }
        bshow.gravity = Gravity.END; bshow.setPadding(dp(8), dp(4), 0, dp(4))
        var statsGap = dp(4)
        if (!roomy) {
            // Show stats shares a text line with the requests line, or with "blocked this week" when there is none
            bshow.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            share?.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val line = if (share != null) under.measuredHeight + share.baseline else under.baseline
            statsGap = numBottom + line - bshow.baseline - (barTop + barBox)
        }
        rightCol.addView(bshow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.gravity = Gravity.END; it.topMargin = statsGap })
        // on phones the last bar stands under the cross and the switches rather than out at the edge
        hero.addView(rightCol, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.rightMargin = if (roomy) 0 else dp(8) })
        box.addView(hero)
        // what was blocked, each with its own colour dot
        val cats = listOf(
            Triple("Ads and trackers", Shield.total(Shield.ADS), accent),
            Triple("Tracking parameters", Shield.total(Shield.PARAMS), 0xFF4F8CFF.toInt()),
            Triple("Pop-ups", Shield.total(Shield.POPUPS), 0xFF4CC38A.toInt()),
            Triple("Moved to HTTPS", Shield.total(Shield.HTTPS), 0xFFE5484D.toInt()),
            Triple("Permission requests", Shield.total(Shield.PERMS), 0xFF9B7BFF.toInt())
        )
        val bhead = LinearLayout(ctx)
        bhead.orientation = LinearLayout.HORIZONTAL
        bhead.gravity = Gravity.CENTER_VERTICAL
        bhead.setPadding(0, dp(4), 0, dp(2))
        val bh = text("BLOCKED", 11f, mutedC)
        bh.letterSpacing = 0.08f
        bhead.addView(bh, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bhead.visibility = View.GONE
        box.addView(bhead)
        val blockedBox = LinearLayout(ctx)
        blockedBox.orientation = LinearLayout.VERTICAL
        blockedBox.visibility = View.GONE
        box.addView(blockedBox)
        // on tablets the Protection part sits lower to use the height, and moves back up while the stats are open
        val sec = text("PROTECTION", 11f, mutedC)
        sec.letterSpacing = 0.08f
        var secTop = if (roomy) 20 else 16
        var secBottom = if (roomy) 8 else 2
        fun secPad(open: Boolean) = sec.setPadding(0, dp(if (open) 16 else secTop), 0, dp(secBottom))
        secPad(false)
        val toggleStats = View.OnClickListener {
            val open = blockedBox.visibility != View.VISIBLE
            blockedBox.visibility = if (open) View.VISIBLE else View.GONE
            bhead.visibility = blockedBox.visibility
            secPad(open)
            bshow.text = if (open) "Hide stats  ▴" else "Show stats  ▾"
        }
        bhead.setOnClickListener(toggleStats)
        bshow.setOnClickListener(toggleStats)
        val statRows = ArrayList<View>()
        val statValues = ArrayList<TextView>()
        fun row(label: String, value: String, dot: Int) {
            val r = LinearLayout(ctx)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(7), 0, dp(7))
            val dv = View(ctx); dv.background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(dot) }
            r.addView(dv, LinearLayout.LayoutParams(dp(9), dp(9)).also { it.rightMargin = dp(10) })
            r.addView(text(label, 15f, inkC), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val count = text(value, 15f, mutedC, true)
            r.addView(count)
            statValues.add(count)
            statRows.add(r)
        }
        row("On this page", t.blocked.toString(), mutedC)
        cats.forEach { row(it.first, it.second.toString(), it.third) }
        box.addView(sec)
        // columns for the protection settings: read the real window size, and treat any sideways screen as wide
        val dm = act.resources.displayMetrics
        val winDp = (maxOf(dm.widthPixels, 1) / dm.density).toInt()
        val sideways = act.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val cols = if (winDp >= 560 || sideways) 2 else 1
        val wide = cols > 1
        // the blocked counts sit two to a line on wide screens, so the whole panel still fits with the stats open
        statRows.chunked(cols).forEach { pair ->
            val line = LinearLayout(ctx); line.orientation = LinearLayout.HORIZONTAL
            pair.forEachIndexed { c, v ->
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (c > 0) lp.leftMargin = dp(12)
                if (c < cols - 1) lp.rightMargin = dp(12)
                line.addView(v, lp)
            }
            blockedBox.addView(line)
        }
        val segs = ArrayList<View>()
        val items = ArrayList<View>()   // the protection settings, laid out in two columns on wide screens so nothing needs scrolling
        // more room between the settings on tablets, phones stay tight so they scroll less
        val air = if (winDp >= 600) 10 else 7
        fun toggle(label: String, caption: String, isOn: Boolean, change: (Boolean) -> Unit) {
            val r = LinearLayout(ctx)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(air), 0, dp(air))
            val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
            col.addView(text(label, 15f, inkC))
            col.addView(text(caption, 12f, mutedC))
            r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = PillToggle(ctx)
            sw.checked = isOn
            sw.onChange = { v -> change(v) }
            r.addView(sw)
            fx(r, 12)
            r.setOnClickListener { sw.performClick() }
            items.add(r)
        }
        toggle("HTTPS-only mode", "Opens sites securely", Shield.httpsOn) { Shield.httpsOn = it }
        toggle("Remove tracking parameters", "Cleans links you open and share", Shield.stripOn) { Shield.stripOn = it }
        toggle("Send Do Not Track", "Asks sites not to follow you", Shield.dntOn) { Shield.dntOn = it }
        toggle("Block third-party cookies", "May break some sign-ins", Shield.thirdOff) { Shield.thirdOff = it; applyShield() }
        toggle("Reduce fingerprinting", "Gives sites a generic device", Shield.fpOn) { Shield.fpOn = it }
        toggle("Warn about dangerous sites", "Android safe browsing", Shield.safeOn) { Shield.safeOn = it; applyShield() }
        fun choice(label: String, caption: String, cur: String, change: (String) -> Unit) {
            val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
            col.setPadding(0, dp(air), 0, dp(air))
            col.addView(text(label, 15f, inkC))
            col.addView(text(caption, 12f, mutedC))
            // the choices joined in one outlined box, as in Settings. The box sits in a holder that has the room above it
            val seg = LinearLayout(ctx); seg.orientation = LinearLayout.HORIZONTAL
            seg.setPadding(0, dp(12), 0, 0)
            segs.add(seg)
            val track = LinearLayout(ctx); track.orientation = LinearLayout.HORIZONTAL
            track.background = roundBg(Color.TRANSPARENT, 12, ctlC)
            track.setPadding(dp(3), dp(3), dp(3), dp(3))
            seg.addView(track, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val opts = listOf("ask" to "Ask", "always" to "Always", "off" to "Off")
            val views = ArrayList<TextView>()
            fun paint(sel: String) {
                views.forEachIndexed { i, v ->
                    val on = opts[i].first == sel
                    v.setTextColor(if (on) accentInk else mutedC)
                    v.background = if (on) roundBg(tint(accent, 0x28), 9, accent) else null
                    v.isSelected = on
                }
            }
            opts.forEach { (k, n) ->
                val v = text(n, 13.5f, mutedC, true)
                v.gravity = Gravity.CENTER
                v.setPadding(0, dp(6), 0, dp(6))
                v.setOnClickListener { change(k); paint(k) }
                fx(v, 9)
                views.add(v)
                track.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { if (k != "ask") it.leftMargin = dp(2) })
            }
            paint(cur)
            col.addView(seg)
            items.add(col)
        }
        choice("Camera and microphone", "What to do when a site asks", Shield.camMode) { Shield.camMode = it }
        choice("Location", "What to do when a site asks", Shield.locMode) { Shield.locMode = it }
        if (wide) {
            var k = 0
            while (k < items.size) {
                val rowL = LinearLayout(ctx); rowL.orientation = LinearLayout.HORIZONTAL
                for (c in 0 until cols) {
                    val v = items.getOrNull(k + c)
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    if (c > 0) lp.leftMargin = dp(12)
                    if (c < cols - 1) lp.rightMargin = dp(12)
                    rowL.addView(v ?: View(ctx), lp)
                }
                box.addView(rowL)
                k += cols
            }
        } else items.forEach { box.addView(it) }
        val note = text("Fingerprinting and cookie changes apply to pages you open next.", 12f, mutedC)
        box.addView(note)
        // the list runs down behind the buttons and fades out, gone by the bottom of the Done button, like the filters window
        note.setPadding(0, dp(if (roomy) air + 7 else air + 3), 0, dp(8))
        box.setPadding(dp(24), dp(14), dp(24), dp(44))
        val sc = android.widget.ScrollView(ctx)
        sc.isVerticalScrollBarEnabled = false
        sc.isVerticalFadingEdgeEnabled = true
        sc.setFadingEdgeLength(dp(100))
        sc.addView(box)
        // the figures are put right as soon as they are cleared, without drawing the panel again
        fun recount() {
            sinceLine.text = "Counting since ${Shield.since(phone)}"
            big.text = Shield.week().toString()
            val now = QueryLog.stats(24 * 7)
            share?.text = "of " + String.format("%,d", now.total) + " requests  \u00B7  " + String.format("%.1f%%", if (now.total > 0) now.blocked * 100.0 / now.total else 0.0)
            val week = Shield.days()
            val most = (week.maxOrNull() ?: 0L).coerceAtLeast(1L)
            for (k in 0..6) {
                val bar = bars.getChildAt(k)
                val least = dp(if (roomy) 6 else 9)
                bar.layoutParams = bar.layoutParams.also { it.height = least + ((week[k].toFloat() / most) * (barBox - least)).toInt() }
            }
            // the first row is this page's own count, which clearing leaves alone
            cats.forEachIndexed { i, c -> statValues[i + 1].text = Shield.total(if (i == 0) Shield.ADS else if (i == 1) Shield.PARAMS else if (i == 2) Shield.POPUPS else if (i == 3) Shield.HTTPS else Shield.PERMS).toString() }
        }
        var dl: AlertDialog? = null
        val frame = FrameLayout(ctx)
        frame.addView(sc, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = dp(32) })   // the list ends just inside the top of the buttons, so the fade is fully gone there and nothing shows through Clear data
        val btnRow = LinearLayout(ctx)
        btnRow.orientation = LinearLayout.HORIZONTAL
        btnRow.gravity = Gravity.CENTER_VERTICAL
        btnRow.setPadding(dp(20), 0, dp(20), 0)
        btnRow.addView(pill(ctx, "Clear data", false) { showClearData { recount() } })
        btnRow.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        frame.addView(btnRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.VERTICAL
        outer.setPadding(0, 0, 0, dp(16) + navH())
        // on tablets the panel is at least as tall as the filters window, and still grows when the stats are opened
        val dmP = resources.displayMetrics
        val wideP = maxOf(dmP.widthPixels, 1) / dmP.density >= 600
        val tall = if (wideP || !isTablet()) filtersHeight() else ViewGroup.LayoutParams.WRAP_CONTENT
        if (tall > 0) outer.minimumHeight = tall
        outer.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // a minimum alone lets the content push this panel past the filters window, so spacing is taken back until they match
        // on an upright phone it is squeezed only as far as it needs to show without scrolling
        val phoneUp = !wideP && !sideways
        if ((wideP && isTablet()) || phoneUp) {
            val across = View.MeasureSpec.makeMeasureSpec(if (phoneUp) dmP.widthPixels else dp(minOf(winDp - 32, 600)), View.MeasureSpec.EXACTLY)
            fun over(): Boolean { outer.measure(across, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); return outer.measuredHeight > tall }
            var gap = air
            var noteTop = air + 7
            var foot = 44
            // a phone also gives up some of the room at the bottom, which otherwise leaves it scrolling over nothing
            var segTop = 12
            var botRoom = 16
            var noteFoot = 8
            var headTop = 14
            while (over()) {
                if (secTop > 12) secTop -= 2
                else if (noteTop > gap + 3) noteTop -= 2
                else if (secBottom > 4) secBottom -= 2
                else if (gap > 7) { gap--; noteTop = gap + 3; items.forEach { it.setPadding(0, dp(gap), 0, dp(gap)) } }
                else if (foot > 32) foot -= 4
                else if (phoneUp && gap > 3) { gap--; noteTop = gap + 3; items.forEach { it.setPadding(0, dp(gap), 0, dp(gap)) } }
                else if (phoneUp && foot > 12) foot -= 4
                else if (phoneUp && segTop > 6) { segTop -= 2; segs.forEach { it.setPadding(0, dp(segTop), 0, 0) } }
                else if (phoneUp && botRoom > 6) { botRoom -= 2; outer.setPadding(0, 0, 0, dp(botRoom) + navH()) }
                else if (phoneUp && noteFoot > 2) noteFoot -= 2
                else if (phoneUp && headTop > 8) headTop -= 2
                else break
                secPad(false)
                note.setPadding(0, dp(noteTop), 0, dp(noteFoot))
                box.setPadding(dp(24), dp(headTop), dp(24), dp(foot))
            }
        }
        AlertDialog.Builder(ctx).setView(outer)
            .create().also {
                dl = it
                shieldDlg = it
                it.show(); themeDialog(it, false)
                it.window?.decorView?.setPadding(0, 0, 0, 0)
                run { val dm0 = act.resources.displayMetrics; val wd = (maxOf(dm0.widthPixels, 1) / dm0.density).toInt(); dockWindow(it.window, sheetC, if (wd >= 600) dp(minOf(wd - 32, 600)) else dm0.widthPixels, ViewGroup.LayoutParams.WRAP_CONTENT); slideIn(it.window) }
                // the columns depend on the screen shape, so a rotation builds the panel again
                val sz = { if (flashFn == null) { resizers.clear(); it.window?.setWindowAnimations(0); it.dismiss(); showShield(t) } }
                resizers.add(sz)
                it.setOnDismissListener { resizers.remove(sz) }
            }
    }

    // sites the person allowed during this session, so a call doesn't ask again at every reload
    private val sitePermOk = HashSet<String>()
    private val privPermOk = HashSet<String>()

    /** Applies the Shield setting for camera, microphone or location. Off blocks, Always allows and Ask shows a box. */
    private fun sitePermission(host: String, what: String, mode: String, title: String = "Use your $what?", ask: String = "", inPrivate: Boolean = false, done: (Boolean) -> Unit) {
        if (mode == "off") { Shield.count(Shield.PERMS); act.toast("Blocked a $what request"); done(false); return }
        if (mode == "always" || sitePermOk.contains("$host/$what") || (inPrivate && privPermOk.contains("$host/$what"))) { done(true); return }
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        var answered = false
        val name = if (host.isEmpty()) "This page" else host
        AlertDialog.Builder(ctx).setTitle(title)
            .setMessage(ask.ifEmpty { "$name wants to use your $what." })
            .setPositiveButton("Allow") { _, _ -> answered = true; (if (inPrivate) privPermOk else sitePermOk).add("$host/$what"); done(true) }
            .setNegativeButton("Block") { _, _ -> answered = true; Shield.count(Shield.PERMS); done(false) }
            .setOnDismissListener { if (!answered) { Shield.count(Shield.PERMS); done(false) } }
            .create().also { it.show(); themeDialog(it) }
    }

    /** The app's theme setting, sent by the library: "system", "light" or "dark". */
    // ---------- password autofill (the vault is in the library page, see web/js/06-vault.js) ----------
    // The page may only say "a login field was tapped" and "a login form was sent". Passwords never travel to the page through a bridge:
    // the app puts them in with evaluateJavascript after the person taps the chip, and only on the site the logins were saved for.
    private var afOn = prefs.getBoolean("autofill", true)
    private var afChip: View? = null
    private var afHideRun: Runnable? = null
    private var lastSubmit = 0L
    // the offer to save a password has its own button, so it stays while the sign-in moves from page to page
    private var saveChip: View? = null
    private var saveHideRun: Runnable? = null

    fun setAutofill(on: Boolean) { afOn = on; prefs.edit().putBoolean("autofill", on).apply(); if (!on) { hideAf(); hideSave() } }
    fun autofillOn(): Boolean = afOn

    // The vault's autofill choices, sent by the library page: copy the one-time code, ask to save, how sites match, and sites to leave alone.
    private var afTotp = true
    private var afAsk = true
    private var afMatch = "base"
    fun setAfOpts(json: String) {
        try {
            val o = JSONObject(json)
            afTotp = o.optBoolean("totp", true); afAsk = o.optBoolean("ask", true); afMatch = o.optString("match", "base")
            val b = o.optJSONArray("block"); val set = HashSet<String>()
            if (b != null) for (i in 0 until b.length()) set.add(b.getString(i))
            prefs.edit().putStringSet("pwnever", set).apply()
        } catch (e: Exception) { }
    }
    private fun afBlocked(host: String) = (prefs.getStringSet("pwnever", emptySet()) ?: emptySet()).any { x -> host.removePrefix("www.").let { it == x || it.endsWith(".$x") } }
    fun vaultLocked() { hideAf() }

    // made fresh at each start. Frames inside a page, such as adverts, never see it
    private val afKey = java.util.UUID.randomUUID().toString()

    private val AF_JS = """(function(){try{
if(window.top!==window||!window.kdpw)return;
var P=window.kdpw,K='$afKey';
function vis(e){try{var r=e.getBoundingClientRect();if(r.width<2||r.height<2)return false;var s=getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none'}catch(x){return false}}
function ty(e){return (e.type||'text').toLowerCase()}
function isPw(e){return !!e&&e.tagName==='INPUT'&&ty(e)==='password'}
function isUser(e){if(!e||e.tagName!=='INPUT')return false;var t=ty(e);if(t!=='text'&&t!=='email'&&t!=='tel')return false;var ac=(e.autocomplete||'').toLowerCase();if(ac.indexOf('username')>=0||ac.indexOf('email')>=0)return true;var s=((e.name||'')+' '+(e.id||'')+' '+(e.placeholder||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();return /user|login|e-?mail|account|phone/.test(s)}
function isOtp(e){if(!e||e.tagName!=='INPUT')return false;var t=ty(e),ac=(e.autocomplete||'').toLowerCase();if(ac.indexOf('one-time-code')>=0)return true;if(t!=='text'&&t!=='tel'&&t!=='number')return false;if(ac.indexOf('cc-')===0||ac.indexOf('username')>=0)return false;var s=((e.name||'')+' '+(e.id||'')+' '+(e.placeholder||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();if(/card|cvv|cvc|csc/.test(s))return false;if(e.maxLength===1){var sb=e.parentNode?e.parentNode.querySelectorAll('input'):[],n=0,i;for(i=0;i<sb.length;i++)if(sb[i].maxLength===1)n++;if(n>=4&&n<=8)return true}return /otp|totp|one.?time|2fa|two.?factor|mfa|verification.?code|verify.?code|auth(entication|enticator)?.?code|security.?code|passcode|6.?digit/.test(s)}
function pwFields(){return [].filter.call(document.querySelectorAll('input[type=password]'),vis)}
function userFor(p){var all=[].slice.call((p&&p.form?p.form:document).querySelectorAll('input')),i=all.indexOf(p),k,t;for(k=i-1;k>=0;k--){t=ty(all[k]);if((t==='text'||t==='email'||t==='tel')&&vis(all[k]))return all[k]}return null}
function isLogin(e){return !!e&&!isOtp(e)&&(isPw(e)||isUser(e))}
function kind(e){return !isPw(e)?'user':(e.autocomplete||'').toLowerCase()==='new-password'||(e.form?e.form.querySelectorAll('input[type=password]').length:pwFields().length)>1?'newpw':'pw'}
function where(e){var r=e.getBoundingClientRect(),v=window.visualViewport;return [r.left-(v?v.offsetLeft:0),r.top-(v?v.offsetTop:0),r.width,r.height,v?v.width:window.innerWidth]}
function open(e,asked){var p=where(e);P.list(K,kind(e),p[0],p[1],p[2],p[3],p[4],asked)}
var wait=0,mv=0,st=0,hid=0;
document.addEventListener('focusin',function(ev){var e=ev.target;clearTimeout(wait);P.close(K);if(isOtp(e)){P.focus(K,'otp')}else if(isLogin(e)&&!e.value){wait=setTimeout(function(){if(document.activeElement===e&&!e.value)open(e,false)},350)}},true);
document.addEventListener('focusout',function(){setTimeout(function(){if(!isLogin(document.activeElement)){clearTimeout(wait);P.close(K)}},200)},true);
document.addEventListener('input',function(ev){if(ev.isTrusted){clearTimeout(wait);P.close(K)}},true);
function follow(){if(!mv&&!hid)mv=setTimeout(function(){mv=0;if(!hid)stick()},80)}
function stick(){var e=document.activeElement;if(isLogin(e)){var p=where(e);P.move(K,p[0],p[1],p[2],p[3],p[4])}}
function scrolled(){if(!hid){if(!isLogin(document.activeElement))return;hid=1;P.move(K,0,0,0,0,0)}clearTimeout(st);st=setTimeout(function(){hid=0;stick()},160)}
window.addEventListener('scroll',scrolled,true);window.addEventListener('resize',follow);if(window.visualViewport){visualViewport.addEventListener('resize',follow);visualViewport.addEventListener('scroll',scrolled)}
function acIs(e,s){return (e.autocomplete||'').toLowerCase().indexOf(s)>=0}
function newOne(f){var a=f.filter(function(e){return acIs(e,'new-password')}),o=f.filter(function(e){return acIs(e,'current-password')})[0]||null;if(a.length){if(a.length>1&&a[0].value!==a[1].value)return null;return [a[0],o||f.filter(function(e){return a.indexOf(e)<0})[0]||null]}if(f.length<2)return [f[0],null];var x=f[0].value,y=f[1].value;if(f.length===2)return x===y?[f[0],null]:[f[1],f[0]];var z=f[2].value;if(y===z)return x===y?[f[0],null]:[f[1],f[0]];if(x===y)return [f[0],f[2]];return null}
function hiddenUser(form){var l=[].filter.call((form||document).querySelectorAll('input'),function(e){var t=ty(e);return e.value&&(t==='text'||t==='email'||t==='hidden')&&acIs(e,'username')});return l.length?l[0].value:''}
function grab(form){var fs=(form&&form.querySelectorAll?[].slice.call(form.querySelectorAll('input[type=password]')):pwFields()).filter(function(e){return !!e.value});if(!fs.length)return;var w=newOne(fs);if(!w)return;var u=userFor(fs[0]);P.submit(K,u?u.value:hiddenUser(form),w[0].value,w[1]?w[1].value:'')}
document.addEventListener('submit',function(ev){try{grab(ev.target)}catch(x){}},true);
document.addEventListener('click',function(ev){try{var b=ev.target.closest&&ev.target.closest('button,input[type=submit],input[type=button],[role=button]');if(!b)return;var tx=(b.innerText||b.value||'');if(b.type==='submit'||/log|sign|continue|submit|register|create|join|enter|next/i.test(tx))grab(b.form||null)}catch(x){}},true);
document.addEventListener('keydown',function(ev){try{if(ev.key==='Enter'&&isPw(ev.target)&&ev.target.value)grab(ev.target.form||null)}catch(x){}},true);
var KEY='url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="#7a8494" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="8" cy="15" r="4"/><path d="M11 12l9-9M16 7l3 3M14 9l2 2"/></svg>')+'")';
function keyable(e){if(isOtp(e))return false;if(isPw(e))return true;if(!isUser(e))return false;return (e.autocomplete||'').toLowerCase().indexOf('username')>=0||[].some.call(document.querySelectorAll('input[type=password]'),function(p){return p.form===e.form&&vis(p)})}
function mark(e){if(e.__kdk!=null||!vis(e))return;var r=e.getBoundingClientRect();if(r.width<120||r.height<22)return;var s=getComputedStyle(e);if(s.backgroundImage!=='none')return;
var off=8,hit=document.elementFromPoint(r.right-20,r.top+r.height/2);if(hit&&hit!==e){var h=hit.getBoundingClientRect();if(h.width<=Math.max(60,r.width*0.3)&&h.height<=r.height*2)off=44}
function put(k,v){e.style.setProperty(k,v,'important')}
put('background-image',KEY);put('background-repeat','no-repeat');put('background-position','right '+off+'px center');put('background-size','22px 22px');if(s.boxSizing==='border-box'&&parseFloat(s.paddingRight)<off+28)put('padding-right',(off+28)+'px');e.__kdk=off}
function scan(){try{var all=[].filter.call(document.querySelectorAll('input'),function(e){return e.__kdk==null&&keyable(e)});if(all.length&&P.can(K))all.forEach(mark)}catch(x){}}
var due=0;function soon(){if(!due)due=setTimeout(function(){due=0;scan()},400)}
document.addEventListener('DOMContentLoaded',soon);window.addEventListener('load',soon);document.addEventListener('focusin',soon,true);
new MutationObserver(soon).observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['style','class','type','hidden']});soon();
function onKey(ev,e){var x=e.getBoundingClientRect().right-e.__kdk;return ev.clientX>=x-32&&ev.clientX<=x+8}
// a tap on the key picks the box without bringing the keyboard up, a tap anywhere else in it types as usual
function quiet(e){if(e.__kdq)return;e.__kdq=1;e.__kdim=e.getAttribute('inputmode');e.setAttribute('inputmode','none')}
function loud(e){if(!e||!e.__kdq)return;e.__kdq=0;if(e.__kdim==null)e.removeAttribute('inputmode');else e.setAttribute('inputmode',e.__kdim)}
document.addEventListener('pointerdown',function(ev){var e=ev.target;if(!ev.isTrusted||!e||e.__kdk==null)return;e.__kdt=onKey(ev,e);if(!e.__kdt)loud(e);else if(document.activeElement!==e)quiet(e)},true);
document.addEventListener('focusout',function(ev){loud(ev.target)},true);
document.addEventListener('click',function(ev){var e=ev.target;if(!ev.isTrusted||!e||e.__kdk==null)return;if(e.__kdt){ev.preventDefault();open(e,true)}},true);
}catch(e){}})();"""

    /** Puts a login (or, with strong = true, a new password in every password box) into the page. */
    private fun fillJs(user: String, pass: String, strong: Boolean): String = """(function(u,p,all){try{
function vis(e){try{var r=e.getBoundingClientRect();if(r.width<2||r.height<2)return false;var s=getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none'}catch(x){return false}}
function setv(e,v){var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}))}
var pws=[].filter.call(document.querySelectorAll('input[type=password]'),vis),ae=document.activeElement;
var pw=(ae&&ae.tagName==='INPUT'&&ae.type==='password')?ae:pws[0];
if(u){var us=null,t=ae&&ae.tagName==='INPUT'?(ae.type||'text').toLowerCase():'';
if(t==='text'||t==='email'||t==='tel')us=ae;
else{var ins=[].slice.call(((pw&&pw.form)||document).querySelectorAll('input')),i=pw?ins.indexOf(pw)-1:ins.length-1,k;
for(k=i;k>=0;k--){var tt=(ins[k].type||'text').toLowerCase();if((tt==='text'||tt==='email'||tt==='tel')&&vis(ins[k])){us=ins[k];break}}
if(!us&&!pw){for(k=0;k<ins.length;k++){var t2=(ins[k].type||'text').toLowerCase();if((t2==='text'||t2==='email'||t2==='tel')&&vis(ins[k])){us=ins[k];break}}}}
if(us)setv(us,u)}
if(p){if(all){pws.forEach(function(e){setv(e,p)})}else if(pw){setv(pw,p)}}
}catch(e){}})(${JSONObject.quote(user)},${JSONObject.quote(pass)},$strong);"""

    /** Puts a one-time code into the box that has focus. Boxes that take one digit each (six small boxes in a row) get a digit apiece. */
    private fun fillOtpJs(code: String): String = """(function(c){try{
function vis(e){try{var r=e.getBoundingClientRect();if(r.width<2||r.height<2)return false;var s=getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none'}catch(x){return false}}
function setv(e,v){var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');d.set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}))}
var ae=document.activeElement;if(!ae||ae.tagName!=='INPUT')return;
if(ae.maxLength===1){var all=[].filter.call(document.querySelectorAll('input'),function(x){return vis(x)&&x.maxLength===1}),i=all.indexOf(ae);
while(i>0&&all[i-1].parentNode&&(all[i-1].parentNode===ae.parentNode||all[i-1].parentNode.parentNode===ae.parentNode.parentNode))i--;
for(var k=0;k<c.length&&i+k<all.length;k++)setv(all[i+k],c.charAt(k));
var last=all[Math.min(i+c.length,all.length)-1];if(last)last.focus();}
else setv(ae,c);
}catch(e){}})(${JSONObject.quote(code)});"""

    private fun hideAf() {
        afHideRun?.let { removeCallbacks(it) }; afHideRun = null
        afChip?.let { (it.parent as? ViewGroup)?.removeView(it) }
        afChip = null
        listShown = false; listAsked = false
    }

    private fun showAfChip(label: String, ms: Long = 25000L, onTap: (View) -> Unit) {
        val fresh = afChip == null
        hideAf()
        val v = pill(context, label, true, true) { }
        v.setOnClickListener { onTap(v) }
        v.elevation = dp(6).toFloat()
        v.minHeight = dp(42)
        val ic = context.getDrawable(R.drawable.ic_key)!!.mutate()
        ic.setTint(onAccent); ic.setBounds(0, 0, dp(18), dp(18))
        v.setCompoundDrawables(ic, null, null, null); v.compoundDrawablePadding = dp(8)
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(14) })
        afChip = v
        if (fresh) { v.alpha = 0f; v.animate().alpha(1f).setDuration(150).start() }
        v.translationY = barsAt() - barsExtra()
        val r = Runnable { hideAf() }
        afHideRun = r
        postDelayed(r, ms)
        liftAf()
    }

    private fun hideSave() {
        saveHideRun?.let { removeCallbacks(it) }; saveHideRun = null
        saveChip?.let { (it.parent as? ViewGroup)?.removeView(it) }
        saveChip = null
        liftAf()
    }

    /** The fill button sits above the save offer while both are showing. */
    private fun liftAf() {
        val v = afChip ?: return
        if (listShown) return   // sits by its box, not at the bottom
        val lp = v.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.bottomMargin = dp(if (saveChip != null) 62 else 14)
        v.layoutParams = lp
    }

    private fun showSaveChip(url: String, host: String, user: String, pass: String, old: String) {
        hideSave()
        val at = if (Vault.open) Vault.place(host, user, pass, old, afMatch) else null
        val had = at?.login   // the login this one will change
        val v = pill(context, if (had != null) "Update password?" else "Save password?", true, true) { }
        val r = Runnable { hideSave() }
        v.setOnClickListener {
            removeCallbacks(r)   // once it has been tapped it waits for the answer
            val items = ArrayList<MItem>()
            if (had != null) {
                val who = listOf(had.user, if (at.far) Vault.from(host, had) ?: "" else "").filter { it.isNotEmpty() }.joinToString(" · ")
                items.add(MItem("Update password", sub = who.ifEmpty { host }, icon = R.drawable.ic_key) { saveLogin(url, host, user, pass, old, false) })
                // the same name on another address can be another account
                if (at.far) items.add(MItem("Save as a new login", sub = host, icon = R.drawable.ic_key) { saveLogin(url, host, user, pass, old, true) })
            } else items.add(MItem("Save to Passwords", sub = if (user.isNotEmpty()) user else host, icon = R.drawable.ic_key) { saveLogin(url, host, user, pass, old, false) })
            showThemedMenu(v, false, items + listOf(
                MItem("Not now", icon = R.drawable.ic_menu_later) { hideSave() },
                MItem("Never for this site", icon = R.drawable.ic_menu_block) { neverSave(host); hideSave() }
            ), keepFocus = true, tiles = true)
        }
        v.elevation = dp(6).toFloat()
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also { it.bottomMargin = dp(14) })
        saveChip = v
        v.alpha = 0f; v.animate().alpha(1f).setDuration(150).start()
        v.translationY = barsAt() - barsExtra()
        saveHideRun = r
        postDelayed(r, 10000L)
        liftAf()
    }

    private fun afHost(t: Tab): String? {
        if (t.priv) return null   // never in private tabs
        val u = Uri.parse(t.web.url ?: return null)
        return if (u.scheme == "https") u.host else null   // never offered on plain http
    }

    private fun onFormFocus(t: Tab, kind: String) {
        if (kind != "otp" || !afOn || t !== current || !isOpen) return
        val host = afHost(t) ?: return
        if (!Vault.exists(act) || afBlocked(host)) return
        if (!Vault.open) { showAfChip("Unlock passwords") { askUnlock { onFormFocus(t, kind) } }; return }
        val withCode = Vault.match(host, afMatch).filter { it.totp.isNotEmpty() && Totp.parse(it.totp) != null }
        if (withCode.isEmpty()) return
        val say = if (withCode.size == 1) "Fill code" else "Fill code (" + withCode.size + ")"
        showAfChip(say) { v ->
            if (withCode.size == 1) { fillCode(t, withCode[0]); return@showAfChip }
            val items = ArrayList<MItem>()
            withCode.forEach { l -> items.add(MItem(l.user.ifEmpty { l.name }, sub = if (l.user.isNotEmpty()) l.name else null, icon = R.drawable.ic_key) { fillCode(t, l) }) }
            showThemedMenu(v, false, items, keepFocus = true, tiles = true)
        }
    }

    private fun fillLogin(t: Tab, l: Vault.Login) {
        val host = afHost(t) ?: return
        if (Vault.match(host, afMatch).none { it.id == l.id }) return   // the page changed under the chip
        putLogin(t, l)
    }

    private fun putLogin(t: Tab, l: Vault.Login) {
        t.web.evaluateJavascript(fillJs(l.user, l.pass, false), null)
        if (afTotp) act.evalJs("(function(){try{KD.vaultTotp(" + JSONObject.quote(l.id) + ")}catch(e){}})()") { }
        hideAf()
    }

    // ---- the names logins go by ----
    private var linkNames: List<Pair<String, String>> = emptyList()   // saved links as address and name

    /** Reads the saved links again, and calls changed only when they differ from last time. */
    private fun readNames(changed: () -> Unit) {
        act.bookmarks { json ->
            val out = ArrayList<Pair<String, String>>()
            try {
                val groups = JSONArray(json)
                for (i in 0 until groups.length()) {
                    val l = groups.getJSONObject(i).getJSONArray("l")
                    for (j in 0 until l.length()) { val e = l.getJSONArray(j); out.add(e.getString(0) to e.optString(1)) }
                }
            } catch (e: Exception) { }
            if (out != linkNames) { linkNames = out; changed() }
        }
    }

    /** What the saved link for this login's site is called. A name typed by hand stays, and so does the address when nothing is saved for it. */
    private fun savedName(l: Vault.Login, page: String? = null): String {
        fun bare(u: String) = (Uri.parse(u).host ?: "").lowercase().removePrefix("www.")
        if (l.name.isNotEmpty() && l.name.lowercase().removePrefix("www.") !in l.hosts) return l.name
        val mine = linkNames.filter { (u, _) -> val h = bare(u); l.hosts.any { h == it || h.endsWith(".$it") } }
        val best = mine.firstOrNull { it.first == page } ?: mine.minByOrNull { (u, _) -> u.length + if (bare(u) in l.hosts) 0 else 10000 }
        return best?.second?.ifBlank { null } ?: l.name
    }

    // ---- the list under a login box ----
    private var listShown = false
    private var listAsked = false   // opened with the key, so it shows even with nothing saved for this site
    private var listAt = DoubleArray(5)

    /** This site's logins, with a way through to all of them. It takes no focus, so the keyboard and the box stay as they are. */
    private fun showList(t: Tab, kind: String, at: DoubleArray, asked: Boolean) {
        if (!afOn || t !== current || !isOpen) return
        val host = afHost(t) ?: return
        if (!Vault.exists(act) || afBlocked(host)) return
        val want = asked || (listShown && listAsked)
        val strong = kind == "newpw"
        readNames { if (listShown) showList(t, kind, listAt, asked) }
        val m = if (Vault.open) Vault.match(host, afMatch) else emptyList()
        if (Vault.open && m.isEmpty() && !strong && !want) return
        val ctx: Context = act
        val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, dp(4), 0, dp(4))
        fun row(title: String, sub: String, icon: Int, go: () -> Unit) {
            val r = LinearLayout(ctx); r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(14), dp(6), dp(14), dp(6)); r.minimumHeight = dp(48)
            r.background = ripple(Color.TRANSPARENT)
            val ic = ImageView(ctx); ic.setImageResource(icon); ic.setColorFilter(accent)
            r.addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)).also { it.rightMargin = dp(12) })
            val words = LinearLayout(ctx); words.orientation = LinearLayout.VERTICAL
            words.addView(txt(ctx, title, 15.5f, inkC))
            if (sub.isNotEmpty()) words.addView(txt(ctx, sub, 12.5f, mutedC))
            r.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.setOnClickListener { go() }
            col.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        if (!Vault.open) row("Unlock passwords", "", R.drawable.ic_menu_lock) { askUnlock { showList(t, kind, at, true) } }
        else {
            m.forEach { l ->
                val name = savedName(l, t.web.url)
                // one saved on another address of this site says which
                val from = Vault.from(host, l)?.takeIf { !name.contains(it, true) } ?: ""
                row(l.user.ifEmpty { name }, listOf(if (l.user.isNotEmpty()) name else "", from).filter { it.isNotEmpty() }.joinToString(" · "), R.drawable.ic_key) { fillLogin(t, l) }
            }
            if (strong) row("Use a strong password", "", R.drawable.ic_key) { fillStrong(t) }
            row("Go to my passwords", "", R.drawable.ic_search) { searchLogins(t, host) }
        }
        val sc = android.widget.ScrollView(ctx)
        sc.isVerticalScrollBarEnabled = false
        sc.addView(col)
        sc.background = roundBg(sheetC, 16, ctlC)
        sc.clipToOutline = true
        sc.elevation = dp(8).toFloat()
        hideAf()
        content.addView(sc, FrameLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
        afChip = sc; listShown = true; listAsked = want
        placeList(t, at)
    }

    /** Under the box, lined up with its right hand end, or above it when there is more room there. */
    private fun placeList(t: Tab, at: DoubleArray) {
        val v = afChip as? android.widget.ScrollView ?: return
        if (!listShown) return
        // the page is scrolling: the list steps aside, since it cannot keep pace with it, and comes back under the box when it stops
        if (at[4] <= 0) { v.animate().cancel(); v.visibility = View.INVISIBLE; return }
        if (t.web.width <= 0 || content.width <= 0) return
        if (v.visibility != View.VISIBLE) { v.alpha = 0f; v.visibility = View.VISIBLE; v.animate().alpha(1f).setDuration(120).start() }
        listAt = at
        val k = t.web.width / at[4]
        val a = IntArray(2); t.web.getLocationInWindow(a)
        val b = IntArray(2); content.getLocationInWindow(b)
        val left = a[0] - b[0] + (at[0] * k).toInt()
        val top = a[1] - b[1] + (at[1] * k).toInt()
        val bw = (at[2] * k).toInt(); val bh = (at[3] * k).toInt()
        val w = bw.coerceIn(dp(230), dp(300)).coerceAtMost(content.width - dp(16))
        val inner = v.getChildAt(0)
        inner.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val full = inner.measuredHeight.coerceAtMost(dp(280))
        val below = content.height - (barsExtra() - Math.round(barsAt())) - (top + bh + dp(4)) - dp(6)
        val above = top - dp(4) - dp(6)
        val under = below >= full || below >= above
        val h = full.coerceAtMost(maxOf(if (under) below else above, dp(52)))
        val lp = v.layoutParams as FrameLayout.LayoutParams
        lp.width = w; lp.height = h
        lp.leftMargin = (left + bw - w).coerceIn(dp(8), maxOf(dp(8), content.width - w - dp(8)))
        lp.topMargin = if (under) top + bh + dp(4) else maxOf(dp(6), top - dp(4) - h)
        v.layoutParams = lp
    }

    private fun searchLogins(t: Tab, host: String) {
        val ctx: Context = act
        hideAf()
        val box = LinearLayout(ctx); box.orientation = LinearLayout.VERTICAL
        val f = field(ctx, "Search")
        f.inputType = InputType.TYPE_CLASS_TEXT
        val head = LinearLayout(ctx); head.orientation = LinearLayout.VERTICAL
        head.isFocusableInTouchMode = true   // takes the focus first, so the keyboard waits until the search box is tapped
        head.addView(f)
        val list = LinearLayout(ctx); list.orientation = LinearLayout.VERTICAL
        box.addView(list)
        var dlg: android.app.Dialog? = null
        val all = Vault.logins
        fun fill() {
            list.removeAllViews()
            val q = f.text.toString().trim().lowercase()
            val hit = all.map { it to savedName(it) }.filter { (l, name) -> q.isEmpty() || name.lowercase().contains(q) || l.name.lowercase().contains(q) || l.user.lowercase().contains(q) || l.hosts.any { it.contains(q) } }.sortedBy { it.second.lowercase() }
            hit.take(100).forEach { (l, name) ->
                val row = LinearLayout(ctx); row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(dp(4), dp(8), dp(4), dp(8))
                row.background = ripple(Color.TRANSPARENT)
                row.addView(avatar(ctx, initials(name), accentInk))
                val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
                col.addView(txt(ctx, name, 16f, inkC))
                // the address name sits with the username, unless it is already the name above
                val under = listOf(l.user, l.hosts.firstOrNull() ?: l.name).filter { it.isNotEmpty() && !it.equals(name, true) }.joinToString(" · ")
                if (under.isNotEmpty()) col.addView(txt(ctx, under, 13f, mutedC))
                row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.setOnClickListener { dlg?.dismiss(); chooseLogin(t, host, l) }
                list.addView(row)
            }
            if (hit.isEmpty()) list.addView(txt(ctx, "Nothing matches.", 13.5f, mutedC).also { it.setPadding(dp(4), dp(12), 0, 0) })
        }
        f.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) { fill() }
        })
        fill()
        dlg = sheet(ctx, "My passwords", "", box, null, tall = true, head = head)
        readNames { fill() }
    }

    private fun chooseLogin(t: Tab, host: String, l: Vault.Login) {
        val ctx: Context = act
        val box = LinearLayout(ctx); box.orientation = LinearLayout.VERTICAL
        var dlg: android.app.Dialog? = null
        fun add(title: String, sub: String, go: () -> Unit) { box.addView(choiceCard(ctx, title, sub) { dlg?.dismiss(); go() }, cardLp()) }
        // the address was read when the list opened, nothing goes in if the page has moved since
        fun put() { if (afHost(t) == host) putLogin(t, l) else act.toast("The page changed, nothing was filled") }
        add("Autofill", "Fill it in on $host") { put() }
        add("Autofill and save", "Fill it in and offer it on this site from now on") {
            if (afHost(t) == host) act.evalJs("(function(){try{KD.vaultAddSite(" + JSONObject.quote(l.id) + "," + JSONObject.quote("https://$host/") + ")}catch(e){}})()") { }
            put()
        }
        add("View", "Open this login in Passwords") {
            act.js("try{KD.vaultShow(" + JSONObject.quote(l.id) + ")}catch(e){}")
            hide()
        }
        dlg = sheet(ctx, savedName(l, t.web.url), l.user, box, null, narrow = true)
    }

    private fun fillCode(t: Tab, l: Vault.Login) {
        val host = afHost(t) ?: return
        if (Vault.match(host, afMatch).none { it.id == l.id }) return
        val code = Totp.parse(l.totp)?.code() ?: return
        t.web.evaluateJavascript(fillOtpJs(code), null)
        hideAf()
    }

    private fun fillStrong(t: Tab) {
        if (afHost(t) == null) return
        t.web.evaluateJavascript(fillJs("", Vault.generate(20), true), null)
        hideAf()
        act.toast("Strong password filled in")
    }

    private fun onFormSubmit(t: Tab, user: String, pass: String, old: String) {
        val nowMs = System.currentTimeMillis()
        if (!afOn || !afAsk || t.priv || pass.isEmpty() || nowMs - lastSubmit < 3000L || t !== current) return
        val host = afHost(t) ?: return
        if (!Vault.exists(act)) return
        if (afBlocked(host)) return
        if (Vault.open && Vault.place(host, user, pass, old, afMatch).same) return
        lastSubmit = nowMs
        val url = t.web.url ?: return
        postDelayed({
            // a sign-in window may have closed itself by now, the offer still shows
            if (isOpen && current?.priv != true) showSaveChip(url, host, user, pass, old)
        }, 1200L)
    }

    private fun neverSave(host: String) {
        val set = HashSet(prefs.getStringSet("pwnever", emptySet()) ?: emptySet())
        set.add(host.removePrefix("www."))
        prefs.edit().putStringSet("pwnever", set).apply()
        act.evalJs("(function(){try{KD.vaultBlockAdd(" + JSONObject.quote(host) + ")}catch(e){}})()") { }
        act.toast("Won’t ask again for this site")
    }

    private fun saveLogin(url: String, host: String, user: String, pass: String, old: String, apart: Boolean) {
        hideSave()
        val go = {
            act.evalJs("(function(){try{return KD.vaultSaveLogin(" + JSONObject.quote(url) + "," + JSONObject.quote(user) + "," + JSONObject.quote(pass) + "," + JSONObject.quote(old) + "," + apart + ")}catch(e){return 'bad'}})()") { r ->
                act.toast(when (r) { "added" -> "Password saved"; "updated" -> "Password updated"; "same" -> "Already saved"; else -> "Couldn’t save it" })
            }
        }
        if (Vault.open) go()
        // now that the passwords are open, one that would change a login from another address asks first
        else askUnlock { val at = Vault.place(host, user, pass, old, afMatch); if (at.far && !at.same) showSaveChip(url, host, user, pass, old) else go() }
    }

    /** Opens the vault from the browser: with the phone's lock if that is on, otherwise with a box for the master password. */
    private fun askUnlock(done: () -> Unit) {
        hideAf()
        if (Vault.quickOn(act)) {
            val id = "q" + System.nanoTime()
            Vault.wait(id) { ok -> if (ok) done() else unlockSheet(done) }
            act.js("try{KD.vaultUnlockQuick(" + JSONObject.quote(id) + ")}catch(e){}")
            return
        }
        unlockSheet(done)
    }

    private fun unlockSheet(done: () -> Unit) {
        val ctx: Context = act
        val box = LinearLayout(ctx); box.orientation = LinearLayout.VERTICAL
        val f = field(ctx, "KlickDock password")
        f.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val err = txt(ctx, "That isn’t the KlickDock password.", 13f, badC)
        err.visibility = View.GONE
        err.setPadding(dp(4), dp(8), 0, 0)
        box.addView(f); box.addView(err)
        sheet(ctx, "Unlock passwords", "Type your KlickDock password.", box, "Unlock") { d ->
            val pw = f.text.toString()
            if (pw.isEmpty()) return@sheet
            val id = "p" + System.nanoTime()
            Vault.wait(id) { ok -> if (ok) { d.dismiss(); done() } else { err.visibility = View.VISIBLE } }
            act.js("try{KD.vaultUnlockPw(" + JSONObject.quote(pw) + "," + JSONObject.quote(id) + ")}catch(e){}")
        }
    }

    /** The KlickDock password for private browsing. The page does the checking. Closing the window answers no. */
    fun askPrivatePassword(id: String) {
        hideAf()
        val ctx: Context = act
        val box = LinearLayout(ctx); box.orientation = LinearLayout.VERTICAL
        val f = field(ctx, "KlickDock password")
        f.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val err = txt(ctx, "That isn’t the KlickDock password.", 13f, badC)
        err.visibility = View.GONE
        err.setPadding(dp(4), dp(8), 0, 0)
        box.addView(f); box.addView(err)
        var right = false
        val dlg = sheet(ctx, "Private browsing", "Type your KlickDock password.", box, "Unlock") { d ->
            val pw = f.text.toString()
            if (pw.isEmpty()) return@sheet
            val check = "c" + System.nanoTime()
            Vault.wait(check) { ok -> if (ok) { right = true; d.dismiss() } else err.visibility = View.VISIBLE }
            act.js("try{KD.checkPw(" + JSONObject.quote(pw) + "," + JSONObject.quote(check) + ")}catch(e){}")
        }
        dlg.setOnDismissListener { Vault.result(id, right) }
    }

    var themeMode = "system"

    /** Removes what websites stored. That also empties the library page's own storage, so the page keeps it first and puts it back after. */
    private fun clearSiteStorage() {
        act.evalJs("KD.keepStore()") {
            val back = Runnable { act.js("KD.putStoreBack()") }
            WebStorage.getInstance().deleteAllData()
            // the call above leaves a site's background worker and its stored files behind, this one takes everything like Chrome does
            var waiting = false
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) try { WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) { post(back) }; waiting = true } catch (e: Exception) { }
            if (!waiting) postDelayed(back, 1500L)
        }
    }

    /** on: cookies and site data, cache, browsing history, Shield statistics, query log. */
    fun clearData(on: BooleanArray, part: Int) {
        if (on[0]) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            clearSiteStorage()
        }
        if (on[1]) {
            (normalTabs + privateTabs).forEach { try { it.web.clearCache(true) } catch (e: Exception) { } }
            // every ordinary web view shares one cache, so with no tab open any of them will do
            if (normalTabs.isEmpty()) try { WebView(act).let { it.clearCache(true); it.destroy() } } catch (e: Exception) { }
        }
        if (on[2]) { (normalTabs + privateTabs).forEach { try { it.web.clearHistory(); it.web.clearFormData() } catch (e: Exception) { } }; forgotten++; suggest.clearVisited(); history.clear(); past.edit().remove("visited").remove("history").remove("downloads").apply() }
        // the remembered tab icons show which sites were visited, so they go with any of these
        if (on[0] || on[1] || on[2]) { forgetIcons(); forgetShots() }
        // the Shield's busiest sites include the ones that were opened, so they go with the history. The totals stay
        if (on[2]) { QueryLog.clear(); QueryLog.forgetSites() }
        if (on[3]) { Shield.resetStats(); QueryLog.resetStats() }
        if (on[4]) QueryLog.clear()
        if (on[2] || on[4]) srcKnown.clear()
        act.toast(if (part == 2) "Shield data cleared" else "Browsing data cleared")
    }

    /** part: 0 is everything (the Shield panel), 1 only the browsing data, 2 only Shield's own. Settings has its own window for the last two. */
    fun showClearData(part: Int = 0, cleared: () -> Unit = {}) {
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        val items = arrayOf("Cookies and site data", "Cache", "Browsing history", "Shield statistics", "Query log")
        val on = booleanArrayOf(part != 2, part != 2, false, part == 2, part == 2)
        val rows = when (part) { 1 -> intArrayOf(0, 1, 2); 2 -> intArrayOf(3, 4); else -> intArrayOf(0, 1, 2, 3, 4) }
        // Clear is only offered while something is ticked
        fun offerClear(d: AlertDialog) = d.getButton(AlertDialog.BUTTON_POSITIVE)?.let { it.isEnabled = on.any { v -> v }; it.alpha = if (it.isEnabled) 1f else 0.4f }
        var win: AlertDialog? = null
        val choices = rows.map { i -> winToggle(ctx, items[i], on[i]) { v -> on[i] = v; win?.let { offerClear(it) } } }
        AlertDialog.Builder(ctx).setTitle(if (part == 2) "Clear Shield data" else "Clear browsing data")
            .setView(winCard(ctx, choices))
            .setPositiveButton("Clear") { _, _ -> clearData(on, part); cleared() }
            .setNegativeButton("Cancel", null)
            .create().also { win = it; it.show(); themeDialog(it); offerClear(it) }
    }

    private fun dialog(url: String, message: String, cancelable: Boolean, input: EditText?, ok: () -> Unit, cancel: () -> Unit, stop: (() -> Unit)? = null) {
        val ctx = ContextThemeWrapper(act, if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else android.R.style.Theme_DeviceDefault_Dialog_Alert)
        val b = AlertDialog.Builder(ctx).setTitle(hostOf(url)).setMessage(message)
            .setPositiveButton("OK") { _, _ -> ok() }
            .setOnCancelListener { cancel() }
        if (cancelable) b.setNegativeButton("Cancel") { _, _ -> cancel() }
        if (stop != null) b.setNeutralButton("Stop these messages") { _, _ -> stop() }
        if (input != null) {
            val box = FrameLayout(ctx)
            box.setPadding(dp(22), dp(10), dp(22), dp(4))
            winField(input); input.textSize = 15f
            box.addView(input)
            b.setView(box)
        }
        b.create().also { it.show(); themeDialog(it) }
    }

    private fun leaveFullscreen() {
        val v = customView ?: return
        removeView(v)
        customView = null
        customCb?.onCustomViewHidden()
        customCb = null
        shell.visibility = View.VISIBLE
        refreshStar()   // the link may have been changed or deleted in the library meanwhile
        act.setFullscreen(false)
    }

    // ---------- saving the tabs, so they are still there after the app is closed ----------

    private fun saveTabs() {
        val arr = JSONArray()
        normalTabs.forEach { if (it.url.startsWith("http")) arr.put(it.url) }
        // beside the addresses: the tab last on screen, and each one's name and Desktop site choice
        val kept = normalTabs.filter { it.url.startsWith("http") }
        val more = JSONObject().put("cur", kept.indexOf(if (priv) otherCurrent else current))
        more.put("names", JSONArray().also { a -> kept.forEach { a.put(it.title.take(200)) } })
        more.put("desk", JSONArray().also { a -> kept.forEach { a.put(it.desktop) } })
        more.put("tablet", isTablet())
        prefs.edit().putString("tabs", arr.toString()).putString("tabinfo", more.toString()).apply()
    }

    fun restore() {
        try {
            val arr = JSONArray(prefs.getString("tabs", "[]") ?: "[]")
            val more = try { JSONObject(prefs.getString("tabinfo", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
            val names = more.optJSONArray("names"); val desk = more.optJSONArray("desk")
            val same = names != null && desk != null && names.length() == arr.length() && desk.length() == arr.length()
            // a choice made on a tablet's screen says nothing about a phone's, so after a change of the two each tab starts as a new one would
            val sameKind = if (more.has("tablet")) more.optBoolean("tablet") == isTablet() else !(devMode && DevTools.layout(act) == "phone")
            for (i in 0 until minOf(arr.length(), maxTabs)) {
                val t = addTab(arr.getString(i), false)
                t.kept = arr.getString(i)
                if (same) { t.title = names!!.optString(i); if (sameKind) t.desktop = desk!!.optBoolean(i, t.desktop); identityFor(t, t.url) }
            }
            if (normalTabs.isNotEmpty()) {
                select(normalTabs.getOrNull(if (same) more.optInt("cur", 0) else 0) ?: normalTabs[0])
                loadRest = true
                saveTabs()
                // the app always starts on the library. The tabs are kept but not loaded until the browser is opened, so nothing loads before the filter lists are ready
                prefs.edit().putBoolean("open", false).apply()
            }
        } catch (e: Exception) {
            // a damaged list just means no saved tabs
        }
    }

    fun onPause() {
        (normalTabs + privateTabs).forEach { it.web.onPause() }
        CookieManager.getInstance().flush()
        saveTabs()
        tidyShots()
        saveHistoryNow()
    }

    fun onResume() { if (isOpen) current?.web?.onResume(); post { askWaiting() } }

    fun destroy() {
        leaving.forEach { it.destroy() }
        leaving.clear()
        (normalTabs + privateTabs).forEach { it.web.destroy() }
        normalTabs.clear(); privateTabs.clear()
    }
}
