package app.flump.klickdock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.webkit.WebViewCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The testing tools in developer options. Nothing here does anything with developer mode off. */
object DevTools {
    private fun prefs(c: Context) = c.getSharedPreferences("kd_native", 0)

    // ---------- crash and error log ----------
    private var watching = false
    private fun file(c: Context, kind: String) = File(c.filesDir, "dev-$kind.txt")

    /** Keeps the last one of each kind, so a page error can't push a crash out. */
    fun note(c: Context, kind: String, text: String) {
        try {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK).format(Date())
            file(c, kind).writeText("$stamp  ${version(c)}\n${text.take(12000)}")
        } catch (e: Throwable) { }
    }

    fun watchCrashes(c: Context, on: () -> Boolean) {
        if (watching) return
        watching = true
        val app = c.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { if (on()) note(app, "crash", "Thread: ${t.name}\n" + android.util.Log.getStackTraceString(e)) } catch (x: Throwable) { }
            before?.uncaughtException(t, e)
        }
    }

    fun log(c: Context): String = listOf("crash" to "LAST CRASH", "error" to "LAST ERROR").mapNotNull { (k, head) ->
        val f = file(c, k)
        if (f.exists()) head + "\n" + f.readText() else null
    }.joinToString("\n\n")

    fun clearLog(c: Context) { file(c, "crash").delete(); file(c, "error").delete() }

    // ---------- device details ----------
    private fun version(c: Context): String = try { "KlickDock " + c.packageManager.getPackageInfo(c.packageName, 0).versionName } catch (e: Throwable) { "KlickDock" }

    fun device(act: Activity): String {
        val real = Resources.getSystem().displayMetrics
        val conf = act.resources.configuration
        val web = try { WebViewCompat.getCurrentWebViewPackage(act)?.let { it.packageName + " " + it.versionName } } catch (e: Throwable) { null } ?: "unknown"
        val forced = layout(act)
        return listOf(
            version(act),
            "Device: " + Build.MANUFACTURER + " " + Build.MODEL,
            "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
            "WebView: " + web,
            "Screen: " + real.widthPixels + " x " + real.heightPixels + " px, density " + real.density,
            "App sees: " + conf.screenWidthDp + " x " + conf.screenHeightDp + " dp, smallest " + conf.smallestScreenWidthDp + " dp",
            "Layout: " + (if (conf.smallestScreenWidthDp >= 600) "tablet" else "phone") + (if (forced.isEmpty()) "" else " (forced)"),
            "Text size: " + conf.fontScale + "x",
            "Turned: " + (if (conf.orientation == Configuration.ORIENTATION_LANDSCAPE) "sideways" else "upright")
        ).joinToString("\n")
    }

    // ---------- force phone or tablet layout ----------
    fun layout(c: Context): String = prefs(c).getString("forcelayout", "") ?: ""
    fun setLayout(c: Context, v: String) { prefs(c).edit().putString("forcelayout", if (v == "phone" || v == "tablet") v else "").commit() }

    /**
     * Most Android tablets are 16:10. On a squarer one, a forced tablet layout is drawn in a 16:10 box. This is the
     * box's short side in pixels, or 0 when there is no box.
     */
    private fun boxShort(want: String): Int {
        if (want != "tablet") return 0
        val real = Resources.getSystem().displayMetrics
        val short = min(real.widthPixels, real.heightPixels)
        val usual = max(real.widthPixels, real.heightPixels) * 10 / 16
        return if (short / real.density >= 600 && usual < short * 97 / 100) usual else 0
    }

    /** The short side of a forced screen in dp. A boxed tablet is the everyday 800, a phone passing as one only just fits. */
    private fun forcedShort(want: String): Int = if (want == "phone") 400 else if (boxShort(want) > 0) 800 else 640

    /** The size a dp has to be for the screen to pass as a phone or a tablet. */
    private fun forcedDpi(want: String): Int {
        val real = Resources.getSystem().displayMetrics
        val box = boxShort(want)
        return (if (box > 0) box else min(real.widthPixels, real.heightPixels)) * 160 / forcedShort(want)
    }

    /** The width and height in pixels the forced screen has to draw in. */
    private fun forcedSize(want: String): Pair<Int, Int> {
        val real = Resources.getSystem().displayMetrics
        val box = boxShort(want)
        val w = real.widthPixels
        val h = real.heightPixels
        return if (box == 0) w to h else if (w > h) w to min(h, box) else min(w, box) to h
    }

    /** Keeps the screen inside the box, with black around it. It sits on the bottom edge, where the pop-up windows come from. */
    fun box(act: Activity, root: View) {
        val want = layout(act)
        val short = boxShort(want)
        val holder = root.parent as? View ?: return
        if (short == 0 || holder.width == 0) return
        holder.setBackgroundColor(Color.BLACK)
        val across = holder.width > holder.height
        // the keyboard makes the holder short, which must not be read as the screen having been turned
        val sideways = across && Resources.getSystem().displayMetrics.let { it.widthPixels > it.heightPixels }
        val w = if (sideways) ViewGroup.LayoutParams.MATCH_PARENT else min(holder.width, short)
        val h = if (sideways && holder.height > short) short else ViewGroup.LayoutParams.MATCH_PARENT
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val g = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        if (lp.width == w && lp.height == h && lp.gravity == g) return
        lp.width = w; lp.height = h; lp.gravity = g
        root.post { root.layoutParams = lp }
    }

    /**
     * The context the screen is built on while a layout is forced. It is needed as well as [applyLayout]: making the
     * first web view puts the screen's settings back to the real ones, and only what is built into the context stays.
     */
    fun wrap(base: Context): Context {
        // reading a setting now would bring it back after "Reset everything" had wiped it
        if (Reset.pending(base)) return base
        val want = layout(base)
        if (want.isEmpty()) return base
        val over = Configuration()
        over.fontScale = 0f   // left as the phone has it
        over.densityDpi = forcedDpi(want)
        over.smallestScreenWidthDp = forcedShort(want)
        return base.createConfigurationContext(over)
    }

    /** Tells the app its screen is narrower or wider than it is, by changing how big a dp is. Called again on every turn of the screen. */
    fun applyLayout(act: Activity) {
        val want = layout(act)
        if (want.isEmpty()) return
        val real = Resources.getSystem().displayMetrics
        val dpi = forcedDpi(want)
        val res = act.resources
        val conf = Configuration(res.configuration)
        conf.densityDpi = dpi
        val (wide, high) = forcedSize(want)
        conf.screenWidthDp = wide * 160 / dpi
        conf.screenHeightDp = high * 160 / dpi
        conf.smallestScreenWidthDp = min(conf.screenWidthDp, conf.screenHeightDp)
        val dm = res.displayMetrics
        dm.densityDpi = dpi
        dm.density = dpi / 160f
        dm.widthPixels = wide
        dm.heightPixels = high
        @Suppress("DEPRECATION") run {
            dm.scaledDensity = dm.density * conf.fontScale
            res.updateConfiguration(conf, dm)
        }
    }

    /** The width web pages of the app's own are laid out at while a layout is forced, or 0. */
    fun webWidth(c: Context): Int = layout(c).let { if (it.isEmpty()) 0 else forcedSize(it).first * 160 / forcedDpi(it) }

    // ---------- slow animations ----------
    fun slow(c: Context): Boolean = prefs(c).getBoolean("slowanim", false)
    fun setSlow(c: Context, on: Boolean) { prefs(c).edit().putBoolean("slowanim", on).apply() }

    fun applySlow(c: Context, on: Boolean) {
        // Android keeps this one to itself, so it is only asked for and left alone when refused
        try {
            val usual = android.provider.Settings.Global.getFloat(c.contentResolver, "animator_duration_scale", 1f)
            android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, if (on) 5f else usual)
        } catch (e: Throwable) { }
    }

    /** Slows a page's animations and transitions, or puts them back. */
    fun slowJs(on: Boolean): String = "(function(){var W=window;W.__kdSlow=" + on + ";if(W.__kdSlowRun)return;W.__kdSlowRun=1;(function f(){var s=W.__kdSlow;" +
        "document.getAnimations().forEach(function(a){var r=s?0.2:1;if(a.playbackRate!==r)a.playbackRate=r});if(s)requestAnimationFrame(f);else W.__kdSlowRun=0})()})();"

    // ---------- gesture log ----------
    private var label: TextView? = null
    private val lines = ArrayList<String>()
    private val hand = Handler(Looper.getMainLooper())
    private val hide = Runnable { label?.visibility = View.GONE }
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var far = 0f
    private var fingers = 1
    private var target = ""

    fun gestureOn(c: Context): Boolean = prefs(c).getBoolean("gesturelog", false)
    fun setGesture(c: Context, on: Boolean) { prefs(c).edit().putBoolean("gesturelog", on).apply() }

    fun gestureOff() {
        label?.let { (it.parent as? ViewGroup)?.removeView(it) }
        label = null
        lines.clear()
    }

    fun gesture(act: Activity, ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; downAt = ev.eventTime; far = 0f; fingers = 1; target = ""
                describe(act.window.decorView, ev.x, ev.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> fingers = max(fingers, ev.pointerCount)
            MotionEvent.ACTION_MOVE -> far = max(far, max(abs(ev.x - downX), abs(ev.y - downY)))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val ms = ev.eventTime - downAt
                val dp = (far / act.resources.displayMetrics.density).toInt()
                val moved = far > ViewConfiguration.get(act).scaledTouchSlop
                var kind = when {
                    fingers > 1 -> "$fingers fingers"
                    moved -> "Drag, $dp dp"
                    ms >= ViewConfiguration.getLongPressTimeout() -> "Hold, $ms ms"
                    else -> "Tap, $ms ms"
                }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) kind += ", then taken away"
                // a moment's wait, so a page has time to say what was under the finger
                hand.postDelayed({ say(act, kind + "  on  " + target) }, 60)
            }
        }
    }

    private fun describe(root: View, x: Float, y: Float) {
        val v = under(root, x, y) ?: return
        if (v is WebView) {
            val at = IntArray(2)
            v.getLocationInWindow(at)
            @Suppress("DEPRECATION") val scale = v.scale
            target = "page"
            v.evaluateJavascript("(function(){var e=document.elementFromPoint(" + (x - at[0]) / scale + "," + (y - at[1]) / scale + ");if(!e)return 'page';" +
                "e=e.closest('a,button,input,select,textarea,label,[role=button],[data-id]')||e;var t=(e.getAttribute('aria-label')||e.innerText||'').trim().replace(/\\s+/g,' ').slice(0,30);" +
                "var c=e.classList[0];return e.tagName.toLowerCase()+(c?'.'+c:'')+(t?' \"'+t+'\"':'')})()") { r ->
                try { target = org.json.JSONTokener(r).nextValue() as? String ?: "page" } catch (e: Exception) { }
            }
            return
        }
        var n: View? = v
        var words = ""
        while (n != null && words.isEmpty()) {
            words = (n.contentDescription ?: (n as? TextView)?.text)?.toString()?.trim()?.take(30) ?: ""
            n = n.parent as? View
        }
        target = v.javaClass.simpleName + (if (words.isEmpty()) "" else " \"$words\"")
    }

    private fun under(v: View, x: Float, y: Float): View? {
        if (v.visibility != View.VISIBLE || v === label || v is TouchView) return null
        val at = IntArray(2)
        v.getLocationInWindow(at)
        if (!Rect(at[0], at[1], at[0] + v.width, at[1] + v.height).contains(x.toInt(), y.toInt())) return null
        if (v is WebView) return v
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) under(v.getChildAt(i), x, y)?.let { return it }
        return v
    }

    private fun say(act: Activity, line: String) {
        if (!gestureOn(act)) return
        val dp = act.resources.displayMetrics.density
        val t = label?.takeIf { it.context === act } ?: TextView(act).also {
            it.setTextColor(0xFFFFFFFF.toInt())
            it.textSize = 12f
            it.setBackgroundColor(0xCC000000.toInt())
            it.setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            lp.topMargin = (40 * dp).toInt()
            (act.window.decorView as ViewGroup).addView(it, lp)
            label = it
        }
        lines.add(line)
        while (lines.size > 3) lines.removeAt(0)
        t.text = lines.joinToString("\n")
        t.visibility = View.VISIBLE
        t.bringToFront()
        hand.removeCallbacks(hide)
        hand.postDelayed(hide, 5000)
    }

    /** Closes the app and opens it again, for a change that only takes hold at the start. */
    fun restart(act: Activity) {
        val launch = act.packageManager.getLaunchIntentForPackage(act.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        act.startActivity(Intent(act, RelaunchActivity::class.java).putExtra("next", launch))
        act.finishAffinity()
        Handler(Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
    }
}
