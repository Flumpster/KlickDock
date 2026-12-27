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
import android.widget.LinearLayout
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
            "Layout: " + (if (conf.smallestScreenWidthDp >= 600) "tablet" else "phone") + (if (forced.isEmpty()) "" else " (forced" + (if (onTablet()) ", " + model(act, forced).name else "") + ")"),
            "Text size: " + conf.fontScale + "x",
            "Turned: " + (if (conf.orientation == Configuration.ORIENTATION_LANDSCAPE) "sideways" else "upright")
        ).joinToString("\n")
    }

    // ---------- force phone or tablet layout ----------
    fun layout(c: Context): String = prefs(c).getString("forcelayout", "") ?: ""
    fun setLayout(c: Context, v: String) { prefs(c).edit().putString("forcelayout", if (v == "phone" || v == "tablet") v else "").commit() }

    /**
     * A screen to try the app at: its pixels and pixels per inch, and [short], the width in dp of the narrower side
     * at the display size it usually comes set to.
     */
    private class Model(val id: String, val name: String, val wide: Int, val high: Int, val ppi: Int, val short: Int, val phone: Boolean) {
        val long: Int = Math.round(short * high.toFloat() / wide)
    }

    private val MODELS = listOf(
        Model("a15", "Samsung Galaxy A15", 1080, 2340, 396, 384, true),
        Model("a16", "Samsung Galaxy A16", 1080, 2340, 385, 384, true),
        Model("a07", "Samsung Galaxy A07", 720, 1600, 262, 360, true),
        Model("r13c", "Xiaomi Redmi 13C", 720, 1600, 260, 360, true),
        Model("r14c", "Xiaomi Redmi 14C", 720, 1640, 260, 360, true),
        Model("rn13", "Xiaomi Redmi Note 13 / 14 5G", 1080, 2400, 395, 393, true),
        Model("t4x", "Vivo T4x 5G", 1080, 2408, 393, 393, true),
        Model("a3p", "OPPO A3 Pro 5G", 720, 1604, 264, 360, true),
        Model("ce4", "OnePlus Nord CE 4", 1080, 2412, 394, 412, true),
        Model("n6", "OnePlus Nord 6", 1272, 2772, 450, 424, true),
        Model("e60", "Motorola Edge 60 Fusion", 1220, 2712, 446, 407, true),
        Model("s24u", "Samsung Galaxy S24 Ultra", 1440, 3120, 505, 384, true),
        Model("s26u", "Samsung Galaxy S26 Ultra", 1440, 3120, 498, 412, true),
        Model("p10", "Google Pixel 10", 1080, 2424, 422, 412, true),
        Model("a9p", "Samsung Galaxy Tab A9+", 1200, 1920, 206, 800, false),
        Model("a8", "Samsung Galaxy Tab A8", 1200, 1920, 216, 800, false),
        Model("s9fe", "Samsung Galaxy Tab S9 FE", 1440, 2304, 249, 823, false),
        Model("s9", "Samsung Galaxy Tab S9", 1600, 2560, 274, 800, false),
        Model("s11u", "Samsung Galaxy Tab S11 Ultra", 1848, 2960, 239, 924, false),
        Model("fold", "Pixel 10 Pro Fold (open)", 2076, 2152, 374, 692, false),
        Model("m10", "Lenovo Tab M10 Plus 3rd Gen", 1200, 2000, 220, 800, false),
        Model("air", "OPPO Pad Air", 1200, 2000, 225, 800, false),
        Model("hp9", "Honor Pad 9", 1600, 2560, 249, 800, false),
        Model("op2", "OnePlus Pad 2", 2120, 3000, 303, 808, false),
        Model("mi6", "Xiaomi Pad 6", 1800, 2880, 309, 800, false),
        Model("a9", "Samsung Galaxy Tab A9", 800, 1340, 179, 600, false)
    )

    private fun model(c: Context, want: String): Model {
        val phone = want == "phone"
        val usual = if (phone) "a15" else "s9"
        val id = prefs(c).getString("forcemodel-$want", usual)
        return MODELS.firstOrNull { it.id == id && it.phone == phone } ?: MODELS.first { it.id == usual && it.phone == phone }
    }

    /** Only a tablet has room to draw another screen inside its own. */
    private fun onTablet(): Boolean = Resources.getSystem().displayMetrics.let { min(it.widthPixels, it.heightPixels) / it.density >= 600 }

    /** The strip kept clear for the list of screens, in pixels. */
    private fun listRoom(): Int = (150 * Resources.getSystem().displayMetrics.density).toInt()

    /**
     * Pixels for each dp of the screen being tried. The same whichever way the tablet is held.
     * Phones are drawn the size they are in the hand, so a bigger one looks bigger. Tablets are fitted to what is free.
     */
    private fun scaleOf(c: Context, want: String): Float {
        val real = Resources.getSystem().displayMetrics
        val short = min(real.widthPixels, real.heightPixels).toFloat()
        val long = max(real.widthPixels, real.heightPixels).toFloat()
        if (!onTablet()) return short / (if (want == "phone") 400 else 640)
        val m = model(c, want)
        if (m.phone) {
            // some tablets report a nonsense figure here, the screen's density is near enough then
            val ppi = real.xdpi.let { if (it > 100f && it < 700f) it else real.densityDpi.toFloat() }
            return min(m.wide.toFloat() / m.ppi * ppi / m.short, short * 0.93f / m.long)
        }
        val room = listRoom()
        val sideways = min((long - 2 * room) / m.long, short * 0.93f / m.short)
        val upright = min(short / m.short, (long * 0.93f - room) / m.long)
        return min(sideways, upright)
    }

    /**
     * The width and height in pixels of the box a forced layout is drawn in, or null when it has the whole screen.
     * A phone is always upright. A tablet turns with the screen.
     */
    private fun boxOf(c: Context, want: String): Pair<Int, Int>? {
        if (want.isEmpty() || !onTablet()) return null
        val real = Resources.getSystem().displayMetrics
        val m = model(c, want)
        val scale = scaleOf(c, want)
        val across = !m.phone && real.widthPixels > real.heightPixels
        return ((if (across) m.long else m.short) * scale).toInt() to ((if (across) m.short else m.long) * scale).toInt()
    }

    /** The short side of the forced screen in dp. */
    private fun forcedShort(c: Context, want: String): Int =
        if (onTablet()) model(c, want).short else if (want == "phone") 400 else 640

    private fun forcedDpi(c: Context, want: String): Int = (scaleOf(c, want) * 160).toInt()

    /** The width and height in pixels the forced screen has to draw in. */
    private fun forcedSize(c: Context, want: String): Pair<Int, Int> =
        boxOf(c, want) ?: Resources.getSystem().displayMetrics.let { it.widthPixels to it.heightPixels }

    /** Where the box is on the screen, or null when there is none. */
    fun boxOnScreen(act: Activity): Rect? {
        if (boxOf(act, layout(act)) == null) return null
        val root = act.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return null
        val at = IntArray(2)
        root.getLocationOnScreen(at)
        return Rect(at[0], at[1], at[0] + root.width, at[1] + root.height)
    }

    /** Keeps the screen inside the box, with black around it. It sits on the bottom edge, where the pop-up windows come from. */
    fun box(act: Activity, root: View) {
        val (wide, high) = boxOf(act, layout(act)) ?: return
        val holder = root.parent as? ViewGroup ?: return
        if (holder.width == 0) return
        holder.setBackgroundColor(Color.BLACK)
        val w = min(holder.width, wide)
        // shorter than the box, as with the keyboard up, it takes what there is
        val h = if (holder.height > high) high else ViewGroup.LayoutParams.MATCH_PARENT
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val g = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        if (lp.width != w || lp.height != h || lp.gravity != g) {
            lp.width = w; lp.height = h; lp.gravity = g
            root.post { root.layoutParams = lp }
        }
        modelList(act, holder, wide, high)
    }

    /** The screens to pick from, in the black beside the box, or above it when the tablet is upright. */
    private fun modelList(act: Activity, holder: ViewGroup, wide: Int, high: Int) {
        val real = Resources.getSystem().displayMetrics
        val across = real.widthPixels > real.heightPixels
        val w = if (across) (holder.width - wide) / 2 else holder.width
        val h = if (across) holder.height else holder.height - high
        val tag = "kd-models $w $h"
        val old = (0 until holder.childCount).map { holder.getChildAt(it) }.firstOrNull { (it.tag as? String)?.startsWith("kd-models") == true }
        // the keyboard leaves no room above the box, the list comes back when it goes
        if (old?.tag == tag || w <= 0 || h <= 0) return
        // sizes here are the tablet's own, not those of the screen being tried
        fun px(n: Int) = (n * real.density).toInt()
        val want = layout(act)
        val now = model(act, want)
        fun words(t: String, size: Int, colour: Int) = TextView(act).also {
            it.text = t; it.setTextColor(colour); it.includeFontPadding = false
            it.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * real.density)
        }
        fun row(name: String, size: String, on: Boolean, pick: () -> Unit): View {
            val r = LinearLayout(act)
            r.orientation = LinearLayout.VERTICAL
            r.setPadding(px(10), px(6), px(8), px(6))
            r.background = android.graphics.drawable.GradientDrawable().also {
                it.cornerRadius = px(10).toFloat()
                it.setColor(if (on) 0x33FFB224 else 0x14FFFFFF)
                if (on) it.setStroke(px(1), 0xFFFFB224.toInt())
            }
            r.addView(words(name, 13, if (on) 0xFFFFB224.toInt() else Color.WHITE))
            if (size.isNotEmpty()) r.addView(words(size, 11, 0x99FFFFFF.toInt()))
            r.setOnClickListener { if (!on) pick() }
            r.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = px(4) }
            return r
        }
        fun column(phones: Boolean) = LinearLayout(act).also { col ->
            col.orientation = LinearLayout.VERTICAL
            val head = words(if (phones) "PHONES" else "TABLETS", 11, 0x99FFFFFF.toInt())
            head.setPadding(px(4), px(8), 0, px(2))
            col.addView(head)
            MODELS.filter { it.phone == phones }.forEach { m ->
                col.addView(row(m.name, "${m.wide} × ${m.high} · ${m.ppi} ppi", m.id == now.id && m.phone == now.phone) {
                    val kind = if (m.phone) "phone" else "tablet"
                    prefs(act).edit().putString("forcemodel-$kind", m.id).commit()
                    setLayout(act, kind)
                    restart(act)
                })
            }
        }
        val all = LinearLayout(act)
        all.orientation = if (across) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        all.setPadding(px(8), px(8), px(8), px(8))
        fun part() = LinearLayout.LayoutParams(if (across) ViewGroup.LayoutParams.MATCH_PARENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (across) 0f else 1f).also { if (!across) it.rightMargin = px(8) }
        all.addView(column(true), part())
        all.addView(column(false), part())
        val last = LinearLayout(act)
        last.orientation = LinearLayout.VERTICAL
        last.setPadding(0, px(if (across) 8 else 28), 0, 0)
        last.addView(row("Real screen", "", false) { setLayout(act, ""); restart(act) })
        all.addView(last, part())
        val list = android.widget.ScrollView(act)
        list.tag = tag
        list.addView(all)
        val lp = FrameLayout.LayoutParams(if (across) min(w, px(220)) else w, h, Gravity.TOP or Gravity.START)
        holder.post {
            // whatever list is there goes, so two changes in a row can't leave two of them
            (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-models") == true }.forEach { holder.removeView(it) }
            holder.addView(list, lp)
        }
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
        over.densityDpi = forcedDpi(base, want)
        over.smallestScreenWidthDp = forcedShort(base, want)
        return base.createConfigurationContext(over)
    }

    /** Tells the app its screen is narrower or wider than it is, by changing how big a dp is. Called again on every turn of the screen. */
    fun applyLayout(act: Activity) {
        val want = layout(act)
        if (want.isEmpty()) return
        val real = Resources.getSystem().displayMetrics
        val dpi = forcedDpi(act, want)
        val res = act.resources
        val conf = Configuration(res.configuration)
        conf.densityDpi = dpi
        val (wide, high) = forcedSize(act, want)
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
    fun webWidth(c: Context): Int = layout(c).let { if (it.isEmpty()) 0 else forcedSize(c, it).first * 160 / forcedDpi(c, it) }

    /** The zoom a web page starts at while a layout is forced, as device pixels per CSS pixel times 100, or 0. */
    fun pageScale(c: Context): Int = layout(c).let { if (it.isEmpty()) 0 else forcedDpi(c, it) * 100 / 160 }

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
