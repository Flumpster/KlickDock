package app.flump.klickdock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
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

    /** The rate the app gets now, the one it asked for and all that the screen offers it. */
    private fun rates(act: Activity): String = try {
        @Suppress("DEPRECATION") val d = act.windowManager.defaultDisplay
        fun hz(f: Float) = Math.round(f).toString()
        hz(d.refreshRate) + " now, asked for " + hz(act.window.attributes.preferredRefreshRate) + ", screen offers " +
            d.supportedModes.map { Math.round(it.refreshRate) }.distinct().sorted().joinToString(", ")
    } catch (e: Exception) { "unknown" }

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
            "Refresh rate: " + rates(act),
            "App sees: " + conf.screenWidthDp + " x " + conf.screenHeightDp + " dp, smallest " + conf.smallestScreenWidthDp + " dp",
            "Layout: " + (if (conf.smallestScreenWidthDp >= 600) "tablet" else "phone") + (if (forced.isEmpty()) "" else " (forced" + (if (onTablet()) ", " + model(act, forced).name else "") + ")"),
            "Text size: " + conf.fontScale + "x",
            "Turned: " + (if (conf.orientation == Configuration.ORIENTATION_LANDSCAPE) "sideways" else "upright")
        ).joinToString("\n")
    }

    // ---------- force phone or tablet layout ----------
    /** Always the real screen on a phone, which has no room for another one inside it, even if one was picked there before. */
    fun layout(c: Context): String = if (!onTablet()) "" else prefs(c).getString("forcelayout", "") ?: ""

    fun canPreview(): Boolean = onTablet()
    fun setLayout(c: Context, v: String) {
        val kind = if (v == "phone" || v == "tablet") v else ""
        val edit = prefs(c).edit().putString("forcelayout", kind)
        if (kind.isNotEmpty()) edit.putString("lastlayout", kind)
        edit.commit()
    }

    /** What the one button in Settings opens: the kind looked at last. */
    fun previewKind(c: Context): String = prefs(c).getString("lastlayout", "phone") ?: "phone"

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
        Model("f6p", "POCO F6 Pro", 1440, 3200, 526, 411, true),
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
        Model("fold", "Google Pixel 10 Pro Fold (open)", 2076, 2152, 374, 692, false),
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

    /** The strip kept clear for the rail of screens, in pixels. */
    private fun railRoom(): Int = (64 * Resources.getSystem().displayMetrics.density).toInt()

    // the picture of a phone the screen is shown inside, and where in that picture the screen is
    private const val FRAME_W = 602
    private const val FRAME_H = 1283
    private const val HOLE_X = 19
    private const val HOLE_Y = 17
    private const val HOLE_W = 560
    private const val HOLE_H = 1245
    /** The status and button bars of that phone in dp, which the app isn't drawn under. */
    private const val PHONE_TOP = 39
    private const val PHONE_FOOT = 47
    // and a tablet's status bar and buttons
    private const val TAB_TOP = 32
    private const val TAB_FOOT = 48

    /** Full screen is on, which on a forced phone is the phone's to answer and not the tablet's. */
    var full = false

    /** Any screen being tried on a tablet, phone or tablet. Full screen stays inside it. */
    fun fakeScreen(c: Context): Boolean = layout(c).isNotEmpty() && onTablet()

    private fun framed(c: Context, want: String): Boolean = want.isNotEmpty() && onTablet()

    /** The bar over a screen being tried is put away, leaving one button to bring it back. */
    private fun bare(c: Context): Boolean = prefs(c).getBoolean("previewbare", false)

    /** A tablet is drawn bigger without the bar, which only takes hold on a fresh start. A phone is already its true size. */
    private fun setBare(act: Activity, holder: ViewGroup, on: Boolean) {
        prefs(act).edit().putBoolean("previewbare", on).commit()
        listOpen = ""
        specsOpen = false
        if (layout(act) == "phone") rail(act, holder) else restart(act)
    }

    /** How big a phone's whole body is and where its screen sits in it, all in the screen's own dp. */
    private class Body(val unit: Float, val side: Float, val above: Float, val below: Float)

    /** Worked out from the body's size in millimetres. Null for the POCO, which has a picture of its own. */
    private fun bodyOf(m: Model): Body? {
        val s = PhoneShape.ALL[m.id] ?: return null
        val across = m.wide * 25.4f / m.ppi
        val unit = m.short / across
        val side = (s.wide - across) / 2f
        val spare = s.high - m.high * 25.4f / m.ppi
        val above = if (s.even) spare / 2f else min(side, spare / 2f)
        return Body(unit, (side + PhoneShape.PROUD) * unit, above * unit, (spare - above) * unit)
    }

    /** The tablet's height less its own bars. */
    private fun standing(): Int {
        val res = Resources.getSystem()
        fun bar(name: String): Int = res.getIdentifier(name, "dimen", "android").let { if (it > 0) res.getDimensionPixelSize(it) else 0 }
        return res.displayMetrics.heightPixels - bar("status_bar_height") - bar("navigation_bar_height")
    }

    /** A tablet's bezels beside and above its screen as held upright, in the screen's own dp. */
    private fun rim(m: Model): Triple<Float, Float, Float>? {
        val s = TabletShape.ALL[m.id] ?: return null
        val across = m.wide * 25.4f / m.ppi
        val unit = m.short / across
        return Triple(unit, (s.wide - across) / 2f * unit, (s.high - m.high * 25.4f / m.ppi) / 2f * unit)
    }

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
            val truth = min(m.wide.toFloat() / m.ppi * ppi / m.short, short * 0.93f / m.long)
            // with its frame round it the whole phone has to fit, so it is shrunk if it must be
            val body = bodyOf(m)
            val tall = if (body != null) m.long + body.above + body.below else m.long * FRAME_H.toFloat() / HOLE_H
            return min(truth, (min(short.toInt(), standing()) - 8 * real.density) / tall)
        }
        // held wide the rail lies along the top and the screen fills nearly all the width. Upright it is down the side, with the same strip on the other so the screen stays in the middle
        val room = railRoom()
        // the body round the screen has to fit too
        val r = rim(m)
        val across = m.short + if (r != null) 2 * (r.second + TabletShape.PROUD * r.first) else 0f
        val down = m.long + if (r != null) 2 * (r.third + TabletShape.PROUD * r.first) else 0f
        if (bare(c)) {
            // nearly the width of the screen. The one button sits above the body's rounded corner, so no room is kept for it
            val side = 16 * real.density
            val taken = if (prefs(c).getBoolean("full", false)) 0 else real.heightPixels - standing()
            return min(min((long - 2 * side) / down, (short - taken) * 0.98f / across), min((short - 2 * side) / across, (long - taken) * 0.98f / down))
        }
        val sideways = min(long * 0.96f / down, (short * 0.95f - room) / across)
        val upright = min((short - 2 * room) / across, long * 0.93f / down)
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
        val bars = if (full) 0 else if (m.phone) PHONE_TOP + PHONE_FOOT else TAB_TOP + TAB_FOOT
        return ((if (across) m.long else m.short) * scale).toInt() to (((if (across) m.short else m.long) - bars) * scale).toInt()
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

    /**
     * Puts the phone's screen behind the app, with its frame over the top, and gives back how far down the app starts.
     */
    private fun surround(act: Activity, holder: ViewGroup, want: String): Int {
        val m = model(act, want)
        val scale = scaleOf(act, want)
        val sw = m.short * scale
        val sh = m.long * scale
        val frame = framed(act, want)
        val sx = sw / HOLE_W
        val sy = sh / HOLE_H
        val body = bodyOf(m)
        val wide = if (!frame) sw.toInt() else if (body != null) (sw + 2 * body.side * scale).toInt() else (FRAME_W * sx).toInt()
        val high = if (!frame) sh.toInt() else if (body != null) (sh + (body.above + body.below) * scale).toInt() else (FRAME_H * sy).toInt()
        // the room between the tablet's own bars, which the keyboard doesn't change
        val bars = if (Build.VERSION.SDK_INT >= 30) act.window.decorView.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars()) else null
        val room = if (bars != null) act.window.decorView.height - bars.top - bars.bottom else holder.height
        val top = maxOf(0, (room - high) / 2)
        val dark = prefs(act).getBoolean("dark", true)
        val tag = "kd-frame ${m.id} $wide $high $top $dark"
        val inside = top + if (!frame) 0 else if (body != null) (body.above * scale).toInt() else (HOLE_Y * sy).toInt()
        val shape = PhoneShape.ALL[m.id]
        val corner = if (!frame) 18 * Resources.getSystem().displayMetrics.density else if (body != null && shape != null) shape.corner * body.unit * scale else 62 * sx
        if (holder.findViewWithTag<View>(tag) == null) {
            val screen = PhoneBars(act, scale, dark, false)
            screen.tag = if (frame) "$tag back" else tag
            screen.background = GradientDrawable().also { it.setColor(if (dark) 0xFF0F1115.toInt() else 0xFFE8E4DA.toInt()); it.cornerRadius = corner }
            val over: View? = if (!frame) null else if (body != null && shape != null)
                PhoneFrame(act, shape, body.unit * scale, sw, sh, body.above * scale, body.below * scale).also { it.tag = tag }
            else ImageView(act).also {
                it.tag = tag
                it.setImageResource(R.drawable.frame_f6p)
                it.scaleType = ImageView.ScaleType.FIT_XY
                // the screen isn't quite in the middle of the picture
                it.translationX = wide / 2f - (HOLE_X + HOLE_W / 2f) * sx
            }
            holder.post {
                dismissAway()
                (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }.forEach { holder.removeView(it) }
                holder.addView(screen, 0, FrameLayout.LayoutParams(sw.toInt(), sh.toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = inside })
                if (over != null) holder.addView(over, FrameLayout.LayoutParams(wide, high, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = top })
            }
        }
        return inside + if (full) 0 else (PHONE_TOP * scale).toInt()
    }

    /** The fake phone's screen with its own status bar and buttons, seen whenever the app isn't covering them. */
    private class PhoneBars(c: Context, private val dp: Float, dark: Boolean, val tablet: Boolean, val passing: Boolean = false) : View(c) {
        /** How tall the strip with the buttons is. */
        val foot = if (tablet) TAB_FOOT else PHONE_FOOT

        /** Where a button sits across the screen, in its own dp: 0 recents, 1 home, 2 back. */
        private fun spot(i: Int): Float =
            if (tablet) width / dp / 2 + (i - 1) * 100f else floatArrayOf(118f, 205.5f, 292f)[i] * (width / dp) / 411f

        private var ink = if (dark) 0xFFE9EAEE.toInt() else 0xFF2B2E36.toInt()
        /** The buttons are quieter than the time and battery, as on a real phone. */
        private val keys = if (passing) 0xFFC8C9CD.toInt() else if (dark) 0xFF9D9EA2.toInt() else 0xFF6B6E76.toInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())

        private fun solid() { paint.style = Paint.Style.FILL; paint.color = ink }

        /** The button under the mouse, the one being held, and where the finger started: 0 recents, 1 home, 2 back, -1 none. */
        private var over = -1
        private var held = -1
        private var first = -1
        private val letGo = Runnable { held = -1; invalidate() }

        private fun at(x: Float, y: Float): Int {
            if (y < height - foot * dp) return -1
            return (0..2).firstOrNull { kotlin.math.abs(x - spot(it) * dp) <= 40 * dp } ?: -1
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION", "ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val now = at(ev.x, ev.y)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (now < 0) return false
                    first = now
                    removeCallbacks(letGo)
                    held = now
                }
                MotionEvent.ACTION_MOVE -> held = if (now == first) first else -1
                MotionEvent.ACTION_UP -> {
                    // left lit for a moment, so a quick tap still shows
                    postDelayed(letGo, 140)
                    if (now == first) when (now) {
                        0 -> leave(2)
                        1 -> leave(1)
                        2 -> { if (passing) linger(); (context as? Activity)?.onBackPressed() }
                    }
                }
                MotionEvent.ACTION_CANCEL -> held = -1
            }
            invalidate()
            return true
        }

        override fun onHoverEvent(ev: MotionEvent): Boolean {
            val now = if (ev.actionMasked == MotionEvent.ACTION_HOVER_EXIT) -1 else at(ev.x, ev.y)
            if (now != over) { over = now; invalidate() }
            // bars lying over the app only take the mouse on their buttons
            return !passing || now >= 0
        }

        /** Home or recents. Bars lying over the app go first, so they aren't in the picture of it. */
        private fun leave(what: Int) {
            if (!passing) { away(this, what); return }
            val holder = parent as? ViewGroup ?: return
            val own = (0 until holder.childCount).map { holder.getChildAt(it) }.filterIsInstance<PhoneBars>().firstOrNull { !it.passing } ?: return
            unpeek()
            own.postDelayed({ away(own, what) }, 60)
        }

        /** The wallpaper over these, which has to redraw the buttons whenever they change. */
        var covered: View? = null

        override fun invalidate() {
            super.invalidate()
            covered?.invalidate()
        }

        /** The buttons in white, straight onto a wallpaper. */
        fun buttonsOver(c: Canvas) {
            buttons(c, width / dp, 0xFFFFFFFF.toInt())
        }

        override fun onDraw(c: Canvas) {
            val w = width / dp
            if (passing) {
                paint.style = Paint.Style.FILL
                paint.color = 0x4A000000
                c.drawRect(0f, 0f, width.toFloat(), (if (tablet) TAB_TOP else PHONE_TOP) * dp, paint)
                c.drawRect(0f, height - foot * dp, width.toFloat(), height.toFloat(), paint)
            }
            status(c, w)
            buttons(c, w, keys)
            // keeps the time right
            postInvalidateDelayed(10_000)
        }

        /** Everything here is measured in the phone's own dp. */
        fun status(c: Canvas, w: Float) {
            c.save()
            c.scale(dp, dp)
            c.translate(0f, if (tablet) 16f else 19f)
            solid()
            paint.textSize = 14.5f
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.textAlign = Paint.Align.LEFT
            c.drawText(clock.format(Date()), 27f, 5f, paint)

            val power = (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            // battery
            paint.textSize = 12.5f
            paint.textAlign = Paint.Align.RIGHT
            c.drawText("$power%", w - 24f, 4.5f, paint)
            val right = w - 24f - paint.measureText("$power%") - 4f
            val left = right - 20f
            c.drawRect(left + 2f, -3f, left + 2f + 14f * power / 100f, 3f, paint)
            c.drawRect(right - 1.5f, -2f, right, 2f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.3f
            c.drawRoundRect(RectF(left, -5f, right - 2f, 5f), 2.5f, 2.5f, paint)
            // wifi
            val wx = left - 13f
            for (r in floatArrayOf(10f, 6.5f)) c.drawArc(RectF(wx - r, 5f - r, wx + r, 5f + r), 225f, 90f, false, paint)
            paint.style = Paint.Style.FILL
            c.drawArc(RectF(wx - 3.5f, 1.5f, wx + 3.5f, 8.5f), 225f, 90f, true, paint)
            // signal
            val sx = wx - 24f
            for (i in 0..3) c.drawRect(sx + i * 3.6f, 3f - i * 3f, sx + i * 3.6f + 2.4f, 5f, paint)
            // bluetooth
            val bx = sx - 9f
            paint.style = Paint.Style.STROKE
            path.reset()
            path.moveTo(bx - 3.5f, -3f); path.lineTo(bx + 3.5f, 3.5f); path.lineTo(bx, 6.5f)
            path.lineTo(bx, -6.5f); path.lineTo(bx + 3.5f, -3.5f); path.lineTo(bx - 3.5f, 3f)
            c.drawPath(path, paint)
            c.restore()
        }

        /** Recent apps, home, back and the accessibility button. */
        private fun buttons(c: Canvas, w: Float, colour: Int) {
            val was = ink
            ink = colour
            // spread as they are on a screen 411 wide, a tablet's are gathered in the middle
            val y = height / dp - if (tablet) 24f else 23f
            c.save()
            c.scale(dp, dp)
            solid()
            val lit = if (held >= 0) held else over
            if (lit >= 0) {
                paint.color = (ink and 0xFFFFFF) or (if (held >= 0) 0x4D000000 else 0x24000000)
                val mid = spot(lit)
                c.drawRoundRect(RectF(mid - 30f, y - 17f, mid + 30f, y + 17f), 17f, 17f, paint)
                solid()
            }
            var x = spot(0)
            c.drawRoundRect(RectF(x - 7f, y - 7f, x + 7f, y + 7f), 1.5f, 1.5f, paint)
            x = spot(1)
            c.drawCircle(x, y, 5.5f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            c.drawCircle(x, y, 8.7f, paint)
            x = spot(2)
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeJoin = Paint.Join.ROUND
            path.reset()
            path.moveTo(x - 6f, y); path.lineTo(x + 6f, y - 7.5f); path.lineTo(x + 6f, y + 7.5f); path.close()
            c.drawPath(path, paint)
            // the accessibility button, which only the phone has
            if (tablet) { c.restore(); ink = was; return }
            x = 357f * w / 411f
            paint.style = Paint.Style.FILL
            c.drawCircle(x, y - 6f, 3f, paint)
            path.reset()
            path.moveTo(x - 9f, y - 2f); path.lineTo(x - 3.5f, y - 0.5f); path.lineTo(x + 3.5f, y - 0.5f); path.lineTo(x + 9f, y - 2f)
            path.lineTo(x + 8f, y + 1.5f); path.lineTo(x + 3f, y + 2.5f); path.lineTo(x, y + 9f); path.lineTo(x - 3f, y + 2.5f); path.lineTo(x - 8f, y + 1.5f); path.close()
            c.drawPath(path, paint)
            c.restore()
            ink = was
        }
    }

    /** The pretend home screen or recent apps, while one is over the app. */
    private var awayView: AwayScreen? = null

    /** What Back does while the pretend home screen or recent apps is showing. False when neither is. */
    fun comeBack(act: Activity): Boolean {
        val v = awayView?.takeIf { it.context === act && it.parent != null } ?: return false
        // as on a phone, Back does nothing on the home screen
        if (v.recents) dismissAway()
        return true
    }

    /** Leaving the app from a pretend screen lands on its home screen. False when there is no pretend screen to do it on. */
    fun goHome(act: Activity): Boolean {
        if (!fakeScreen(act)) return false
        val holder = act.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val bars = (0 until holder.childCount).map { holder.getChildAt(it) }.filterIsInstance<PhoneBars>().firstOrNull() ?: return false
        away(bars, 1)
        return true
    }

    /** The bars swiped into view over a full screen app. */
    private var peekView: PhoneBars? = null
    private val peekDone = Runnable {
        val v = peekView ?: return@Runnable
        peekView = null
        v.animate().alpha(0f).setDuration(220).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }
    }

    /** They go by themselves a little after the last touch. */
    private fun linger() {
        val v = peekView ?: return
        v.removeCallbacks(peekDone)
        v.postDelayed(peekDone, 2300)
    }

    fun unpeek() {
        val v = peekView ?: return
        peekView = null
        v.removeCallbacks(peekDone)
        (v.parent as? ViewGroup)?.removeView(v)
    }

    /** A swipe in from the top or bottom of a full screen app shows the status bar and buttons for a moment, over the app. */
    fun peek(act: Activity) {
        if (!full || !fakeScreen(act) || awayView?.parent != null) return
        if (peekView?.context === act && peekView?.parent != null) { linger(); return }
        unpeek()
        val holder = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val own = (0 until holder.childCount).map { holder.getChildAt(it) }.filterIsInstance<PhoneBars>().firstOrNull() ?: return
        val from = IntArray(2)
        val to = IntArray(2)
        holder.getLocationOnScreen(from)
        own.getLocationOnScreen(to)
        val v = PhoneBars(act, scaleOf(act, layout(act)), true, own.tablet, true)
        v.tag = "kd-peek"
        val round = (own.background as? GradientDrawable)?.cornerRadius ?: 0f
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, round) }
        }
        v.clipToOutline = true
        holder.addView(v, FrameLayout.LayoutParams(own.width, own.height, Gravity.TOP or Gravity.LEFT).also { it.leftMargin = to[0] - from[0]; it.topMargin = to[1] - from[1] })
        v.alpha = 0f
        v.animate().alpha(1f).setDuration(140)
        peekView = v
        linger()
    }

    private fun dismissAway() {
        unpeek()
        val v = awayView ?: return
        awayView = null
        v.animate().alpha(0f).setDuration(140).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }
    }

    /** Puts the home screen (1) or recent apps (2) over the app, as the phone's own buttons would. */
    private fun away(bars: PhoneBars, what: Int) {
        val act = bars.context as? Activity ?: return
        val holder = bars.parent as? ViewGroup ?: return
        val shown = awayView?.takeIf { it.context === act && it.parent === holder }
        if (shown != null) {
            // Recents a second time goes back to the app
            if (what == 2 && shown.recents) { dismissAway(); return }
            if ((what == 2) == shown.recents) return
            cover(act, bars, holder, what, shown, shown.shot)
            return
        }
        if (taking) return
        taking = true
        snap(act, bars) { shot ->
            taking = false
            if (bars.isAttachedToWindow) cover(act, bars, holder, what, null, shot)
        }
    }

    private var taking = false

    /** A picture of the pretend screen as it looks now, less its buttons, or null when Android won't give one. */
    private fun snap(act: Activity, bars: PhoneBars, done: (Bitmap?) -> Unit) {
        val wide = bars.width
        val high = bars.height - (bars.foot * scaleOf(act, layout(act))).toInt()
        if (Build.VERSION.SDK_INT < 26 || wide <= 0 || high <= 0) { done(null); return }
        val at = IntArray(2)
        bars.getLocationInWindow(at)
        try {
            val b = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
            // copied from what is on the glass, so web pages come out as well
            PixelCopy.request(act.window, Rect(at[0], at[1], at[0] + wide, at[1] + high), b, { r ->
                done(if (r == PixelCopy.SUCCESS) b else null)
            }, Handler(Looper.getMainLooper()))
        } catch (e: Throwable) { done(null) }
    }

    private fun cover(act: Activity, bars: PhoneBars, holder: ViewGroup, what: Int, shown: AwayScreen?, shot: Bitmap?) {
        val root = act.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
        val scale = scaleOf(act, layout(act))
        // every model keeps a wallpaper of its own
        val on = model(act, layout(act))
        val v = AwayScreen(act, scale, what == 2, shot, bars, MODELS.indexOf(on))
        bars.covered = v
        val round = (bars.background as? GradientDrawable)?.cornerRadius ?: 0f
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, round) }
        }
        v.clipToOutline = true
        v.elevation = root.elevation
        val frame = (0 until holder.childCount).firstOrNull {
            val c = holder.getChildAt(it)
            c !== bars && (c.tag as? String)?.startsWith("kd-frame") == true
        } ?: -1
        holder.addView(v, frame, FrameLayout.LayoutParams(bars.width, bars.height, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = bars.top })
        if (shown != null) holder.removeView(shown) else { v.alpha = 0f; v.animate().alpha(1f).setDuration(160) }
        awayView = v
    }

    /** A wallpaper with the app's icon on it, or recent apps with the app's card in the middle. */
    private class AwayScreen(c: Context, private val dp: Float, val recents: Boolean, val shot: Bitmap?, private val real: PhoneBars, private val wall: Int) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val bar = PhoneBars(c, dp, true, real.tablet)
        /** Very fine grain over the wallpaper, so its dark shades don't step into bands. */
        private val grain = Paint().also {
            val dots = java.util.Random(7)
            val pixels = IntArray(128 * 128) { val n = dots.nextInt(5) - 2; if (n > 0) Color.argb(n, 255, 255, 255) else Color.argb(-n, 0, 0, 0) }
            it.shader = BitmapShader(Bitmap.createBitmap(pixels, 128, 128, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        private val icon = c.applicationInfo.loadIcon(c.packageManager)
        private val name = c.applicationInfo.loadLabel(c.packageManager).toString()
        /** Where the app can be tapped to bring it back. */
        private val target = RectF()
        private var over = false
        private var held = false
        /** The touch going on belongs to the buttons. */
        private var onKeys = false

        private fun text(c: Canvas, t: String, x: Float, y: Float, size: Float, colour: Int) {
            paint.color = colour
            paint.textSize = size * dp
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            c.drawText(t, x, y, paint)
        }

        private fun mark(c: Canvas, x: Float, y: Float, size: Float) {
            icon.setBounds((x - size / 2).toInt(), (y - size / 2).toInt(), (x + size / 2).toInt(), (y + size / 2).toInt())
            icon.draw(c)
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            // the icon goes top left, under the status bar, a tablet's a little further in
            val iconX = (if (real.tablet) 80 else 60) * dp
            val iconY = (if (real.tablet) 94 else 100) * dp
            Wallpapers.draw(c, w, h, wall)
            c.drawRect(0f, 0f, w, h, grain)
            if (recents) { paint.color = 0x80000000.toInt(); c.drawPaint(paint) }
            bar.status(c, w / dp)
            val lit = if (held) 0x40FFFFFF else if (over) 0x22FFFFFF else 0
            if (recents) cards(c, w, h - real.foot * dp, lit) else {
                val x = iconX
                val y = iconY
                target.set(x - 46 * dp, y - 46 * dp, x + 46 * dp, y + 58 * dp)
                paint.color = lit
                c.drawRoundRect(target, 22 * dp, 22 * dp, paint)
                mark(c, x, y - 6 * dp, (if (held) 54 else 60) * dp)
                text(c, name, x, y + 45 * dp, 13f, Color.WHITE)
            }
            c.save()
            real.buttonsOver(c)
            c.restore()
        }

        private fun cards(c: Canvas, w: Float, h: Float, lit: Int) {
            val top = h * 0.17f
            val tall = h * 0.68f
            val wide = w * 0.68f
            target.set((w - wide) / 2, top, (w + wide) / 2, top + tall)
            // two made up apps peeking in from the sides
            for ((i, other) in listOf("Notes" to 0xFFF4E7B5.toInt(), "Weather" to 0xFF8EC5EF.toInt()).withIndex()) {
                val left = if (i == 0) target.left - 14 * dp - wide else target.right + 14 * dp
                val r = RectF(left, top, left + wide, top + tall)
                paint.color = other.second
                c.drawRoundRect(r, 20 * dp, 20 * dp, paint)
                paint.color = 0x33000000
                for (n in 0..4) c.drawRoundRect(RectF(r.left + 20 * dp, r.top + (34 + n * 30) * dp, r.right - (20 + n % 2 * 50) * dp, r.top + (46 + n * 30) * dp), 6 * dp, 6 * dp, paint)
                text(c, other.first, if (i == 0) r.right - 36 * dp else r.left + 36 * dp, top - 14 * dp, 12f, 0xCCFFFFFF.toInt())
            }
            c.save()
            val round = Path().also { it.addRoundRect(target, 20 * dp, 20 * dp, Path.Direction.CW) }
            c.clipPath(round)
            paint.color = 0xFF0F1115.toInt()
            c.drawRect(target, paint)
            if (shot != null) {
                // filled from the top, keeping its shape
                val cut = min(shot.height, (shot.width * tall / wide).toInt())
                paint.color = Color.WHITE
                c.drawBitmap(shot, Rect(0, 0, shot.width, cut), target, paint)
            } else stock(c, target)
            paint.color = lit
            c.drawRect(target, paint)
            c.restore()
            mark(c, w / 2, top, 40 * dp)
            text(c, name, w / 2, top + tall + 26 * dp, 13f, Color.WHITE)
        }

        /** A plain stand-in screen, a search bar over rows of cards. */
        private fun stock(c: Canvas, r: RectF) {
            val gap = r.width() * 0.04f
            val round = 8 * dp
            paint.color = 0xFF232833.toInt()
            c.drawRoundRect(RectF(r.left + gap, r.top + r.height() * 0.1f, r.right - gap, r.top + r.height() * 0.17f), round, round, paint)
            val across = if (r.width() > r.height()) 4 else 2
            val wide = (r.width() - gap * (across + 1)) / across
            val tall = wide * 0.8f
            var y = r.top + r.height() * 0.22f
            var n = 0
            while (y < r.bottom) {
                for (i in 0 until across) {
                    val x = r.left + gap + i * (wide + gap)
                    paint.color = 0xFF1B202B.toInt()
                    c.drawRoundRect(RectF(x, y, x + wide, y + tall), round, round, paint)
                    paint.color = intArrayOf(0xFF2E7D5B.toInt(), 0xFF4A5A9C.toInt(), 0xFF8A4F7D.toInt(), 0xFF9C6B30.toInt())[n++ % 4]
                    c.drawRoundRect(RectF(x, y, x + wide, y + tall * 0.6f), round, round, paint)
                }
                y += tall + gap
            }
        }

        @Suppress("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            // the buttons answer for their own strip. Handed over rather than let through, as in full screen the app lies over them
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) onKeys = ev.y >= height - real.foot * dp
            if (onKeys) return real.onTouchEvent(ev)
            val on = target.contains(ev.x, ev.y)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> held = on
                MotionEvent.ACTION_UP -> {
                    if (held && on) dismissAway()
                    // beside the cards is the way home
                    else if (recents && !on && (ev.y < target.top || ev.y > target.bottom)) (parent as? ViewGroup)?.let { p ->
                        (0 until p.childCount).map { p.getChildAt(it) }.filterIsInstance<PhoneBars>().firstOrNull()?.let { away(it, 1) }
                    }
                    held = false
                }
                MotionEvent.ACTION_CANCEL -> held = false
            }
            invalidate()
            return true
        }

        override fun onHoverEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked != MotionEvent.ACTION_HOVER_EXIT && ev.y >= height - real.foot * dp) return false
            val on = ev.actionMasked != MotionEvent.ACTION_HOVER_EXIT && target.contains(ev.x, ev.y)
            if (on != over) { over = on; invalidate() }
            return true
        }
    }

    /** How far up the bottom windows have to sit to stay on the screen being tried, or 0. */
    fun lift(act: Activity): Int {
        if (!onTablet()) return 0
        val box = boxOnScreen(act) ?: return 0
        return maxOf(0, act.window.decorView.height - box.bottom)
    }

    /** Which list is out beside the rail: "phone", "tablet" or nothing. */
    private var listOpen = ""

    /** The specs panel on the right is out. */
    private var specsOpen = false

    /** Keeps the screen inside the box on a soft backdrop. It sits in the middle, and the pop-up windows are lifted to meet its bottom edge. */
    fun box(act: Activity, root: View) {
        val backdrop = if (prefs(act).getBoolean("dark", true)) 0xFF262E3F.toInt() else 0xFFCFC9BB.toInt()
        (act as? MainActivity)?.setPreviewNav(if (boxOf(act, layout(act)) != null) backdrop else null)
        val (wide, high) = boxOf(act, layout(act)) ?: return
        val holder = root.parent as? ViewGroup ?: return
        if (holder.width == 0) return
        holder.setBackgroundColor(backdrop)
        val want = layout(act)
        val phone = want == "phone"
        val frame = framed(act, want)
        if (frame) root.elevation = 0f
        val w = min(holder.width, wide)
        var top = 0
        if (phone) top = surround(act, holder, want)
        // a tablet's screen is the app with its own bars above and below, like the phone's
        val px = scaleOf(act, want)
        val bars = if (phone || full) 0 else (TAB_TOP * px).toInt() + (TAB_FOOT * px).toInt()
        val whole = high + bars
        // shorter than the box, as with the keyboard up, it takes what there is
        val h = if (phone) min(high, holder.height - top) else if (holder.height > whole) high else ViewGroup.LayoutParams.MATCH_PARENT
        // a tablet held wide has the rail along the top, so it is centred in what is left under that
        val real = Resources.getSystem().displayMetrics
        val tablet = if (phone) null else tabletFrame(act, holder, w, if (h > 0) h + bars else h)
        val outside = tablet?.second ?: h
        if (want == "tablet" && real.widthPixels > real.heightPixels && h > 0 && !bare(act)) top = min(railRoom(), maxOf(0, holder.height - outside)) / 2
        if (!phone) place(act, holder, tablet, top, w, if (h > 0) whole else 0)
        // the app sits between the two bars, which aren't the same height
        val rootTop = if (phone || h <= 0 || full) top else top + ((TAB_TOP * px).toInt() - (TAB_FOOT * px).toInt()) / 2
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val g = (if (phone) Gravity.TOP else Gravity.CENTER_VERTICAL) or Gravity.CENTER_HORIZONTAL
        if (lp.width != w || lp.height != h || lp.gravity != g || lp.topMargin != rootTop) {
            lp.width = w; lp.height = h; lp.gravity = g; lp.topMargin = rootTop
            root.post { root.layoutParams = lp }
        }
        if (frame) {
            val m = model(act, want)
            val edge = if (phone) PhoneShape.ALL[m.id].let { b -> bodyOf(m).let { if (b != null && it != null) b.corner * it.unit * px else 62 * m.short * px / HOLE_W } }
                else if (tablet != null) (TabletShape.ALL[m.id]?.corner ?: 0f) * (rim(m)?.first ?: 0f) * px else 0f
            roundOff(root, if (full) 0 else -((if (phone) PHONE_TOP else TAB_TOP) * px).toInt(), if (phone) (m.long * px).toInt() else whole, edge)
        }
        rail(act, holder)
    }

    private var rounded = ""

    /** How round the bottom of a window has to be to follow the screen it stands on. Nothing while the fake buttons are under it. */
    var foot = 0f
        private set

    /**
     * Cuts the app to the rounded screen it is on, or its square corners show outside a frame that is thin and very round.
     * The screen starts [from] the top of the app, which is above it when the fake bars are showing. It is a little less round
     * than the glass, so the cut itself stays hidden under the frame.
     */
    private fun roundOff(root: View, from: Int, high: Int, corner: Float) {
        foot = if (full) corner else 0f
        val key = "${System.identityHashCode(root)} $from $high $corner"
        if (key == rounded) return
        rounded = key
        root.clipToOutline = corner > 0f
        root.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, from, v.width, from + high, corner * 0.9f) }
        }
    }

    /** How big the tablet's frame is round a screen of this size, or null while there isn't room for it, as with the keyboard up. */
    private fun tabletFrame(act: Activity, holder: ViewGroup, w: Int, h: Int): Pair<Int, Int>? {
        val m = model(act, layout(act))
        val r = rim(m) ?: return null
        if (!onTablet() || h <= 0) return null
        val scale = scaleOf(act, layout(act))
        val real = Resources.getSystem().displayMetrics
        val lying = real.widthPixels > real.heightPixels
        val proud = TabletShape.PROUD * r.first
        val x = (2 * ((if (lying) r.third else r.second) + proud) * scale).toInt()
        val y = (2 * ((if (lying) r.second else r.third) + proud) * scale).toInt()
        return (w + x) to (h + y)
    }

    /** Puts the tablet's frame over the screen, or takes it away. */
    private fun place(act: Activity, holder: ViewGroup, size: Pair<Int, Int>?, top: Int, wide: Int, high: Int) {
        val m = model(act, layout(act))
        val dark = prefs(act).getBoolean("dark", true)
        val tag = if (size == null) "" else "kd-frame ${m.id} ${size.first} ${size.second} $top $dark"
        val old = (0 until holder.childCount).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }
        if (old.size == (if (size == null) 0 else 2) && old.all { (it.tag as String).removeSuffix(" back") == tag }) return
        val r = rim(m)
        val shape = TabletShape.ALL[m.id]
        val scale = scaleOf(act, layout(act))
        holder.post {
            dismissAway()
            (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }.forEach { holder.removeView(it) }
            if (size != null && r != null && shape != null) {
                // the tablet's screen with its bars, behind the app
                val screen = PhoneBars(act, scale, dark, true)
                screen.tag = "$tag back"
                screen.background = GradientDrawable().also { it.setColor(if (dark) 0xFF0F1115.toInt() else 0xFFE8E4DA.toInt()); it.cornerRadius = shape.corner * r.first * scale }
                holder.addView(screen, 0, FrameLayout.LayoutParams(wide, high, Gravity.CENTER).also { it.topMargin = top })
                val over = TabletFrame(act, shape, r.first * scale, r.second * scale, r.third * scale)
                over.tag = tag
                holder.addView(over, FrameLayout.LayoutParams(size.first, size.second, Gravity.CENTER).also { it.topMargin = top })
            }
        }
    }

    /** A thin rail with a button for phones and one for tablets, down the left, or along the top for a tablet held wide. Their list comes out from it. */
    private fun rail(act: Activity, holder: ViewGroup) {
        val real = Resources.getSystem().displayMetrics
        val dark = prefs(act).getBoolean("dark", true)
        val tag = "kd-rail ${holder.width} ${holder.height} $listOpen $specsOpen $dark ${bare(act)}"
        val old = (0 until holder.childCount).map { holder.getChildAt(it) }.firstOrNull { (it.tag as? String)?.startsWith("kd-rail") == true }
        if (old?.tag == tag) return
        // sizes here are the tablet's own, not those of the screen being tried
        fun px(n: Int) = (n * real.density).toInt()
        val gold = 0xFFFFB224.toInt()
        val want = layout(act)
        val now = model(act, want)
        val flat = want == "tablet" && real.widthPixels > real.heightPixels
        fun words(t: String, size: Int, colour: Int) = TextView(act).also {
            it.text = t; it.setTextColor(colour); it.includeFontPadding = false
            it.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * real.density)
        }
        fun shape(fill: Int, corner: Int, edge: Int = 0) = GradientDrawable().also {
            it.cornerRadius = px(corner).toFloat()
            it.setColor(fill)
            if (edge != 0) it.setStroke(px(2), edge)
        }

        if (bare(act)) {
            // only the arrow and the cross are left, outlined and not filled, each exactly where it sits on the bar
            val ink = if (dark) Color.WHITE else 0xFF1B202B.toInt()
            val show = words("▼", 14, ink)
            show.gravity = Gravity.CENTER
            show.contentDescription = "Show the bar"
            show.setOnClickListener { setBare(act, holder, false) }
            val shut = words("✕", 18, ink)
            shut.gravity = Gravity.CENTER
            shut.contentDescription = "Real screen"
            shut.setOnClickListener { listOpen = ""; specsOpen = false; setLayout(act, ""); restart(act) }
            val edge = (ink and 0x00FFFFFF) or 0x40000000
            show.background = shape(0, 10, edge)
            shut.background = shape(0, 10, edge)
            val pair = LinearLayout(act)
            pair.orientation = if (flat) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (flat) {
                pair.addView(show, LinearLayout.LayoutParams(px(44), px(38)).also { it.rightMargin = px(8) })
                pair.addView(shut, LinearLayout.LayoutParams(px(44), px(38)))
            } else {
                pair.addView(shut, LinearLayout.LayoutParams(px(38), px(44)).also { it.bottomMargin = px(8) })
                pair.addView(show, LinearLayout.LayoutParams(px(38), px(44)))
            }
            pair.tag = tag
            pair.elevation = px(16).toFloat()
            pair.outlineProvider = null
            val at = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                .also { it.setMargins(0, px(if (flat) 13 else 16), px(if (flat) 14 else 13), 0) }
            val name = if (want == "phone") nameplate(act, holder, now, dark) else null
            holder.post {
                (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-rail") == true }.forEach { holder.removeView(it) }
                holder.addView(pair, at)
                name?.let { holder.addView(it.first, it.second) }
            }
            return
        }

        val bar = LinearLayout(act)
        bar.orientation = if (flat) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        bar.gravity = if (flat) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
        bar.background = shape(0xFF1B202B.toInt(), 14)
        if (flat) bar.setPadding(px(8), 0, px(8), 0) else bar.setPadding(0, px(8), 0, px(8))
        bar.isClickable = true
        fun slot() = if (flat) LinearLayout.LayoutParams(px(44), px(38)) else LinearLayout.LayoutParams(px(38), px(44))
        fun button(kind: String, inner: View, iw: Int, ih: Int) {
            val on = if (listOpen.isEmpty()) want == kind else listOpen == kind
            val b = FrameLayout(act)
            b.background = shape(if (on) gold else 0x14FFFFFF, 10)
            b.addView(inner, FrameLayout.LayoutParams(px(iw), px(ih), Gravity.CENTER))
            b.contentDescription = if (kind == "phone") "Phones" else "Tablets"
            b.setOnClickListener { listOpen = if (listOpen == kind) "" else kind; rail(act, holder) }
            bar.addView(b, slot().also { if (flat) { it.rightMargin = px(8) } else { it.bottomMargin = px(8) } })
        }
        fun outline(kind: String) = View(act).also {
            val on = if (listOpen.isEmpty()) want == kind else listOpen == kind
            it.background = shape(0, 3, if (on) 0xFF15120A.toInt() else Color.WHITE)
        }
        button("phone", outline("phone"), 14, 26)
        button("tablet", outline("tablet"), 28, 20)
        bar.addView(View(act), if (flat) LinearLayout.LayoutParams(0, 1, 1f) else LinearLayout.LayoutParams(1, 0, 1f))
        // a circled i with its name, stacked on the side rail and in a row on the top bar
        fun info(): View {
            val ink = if (specsOpen) 0xFF15120A.toInt() else Color.WHITE
            val ring = object : View(act) {
                private val pt = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = ink; it.strokeCap = Paint.Cap.ROUND }
                override fun onDraw(c: Canvas) {
                    val u = width / 24f
                    pt.strokeWidth = 2f * u
                    pt.style = Paint.Style.STROKE
                    c.drawCircle(12f * u, 12f * u, 9f * u, pt)
                    c.drawLine(12f * u, 11f * u, 12f * u, 16f * u, pt)
                    c.drawPoint(12f * u, 8f * u, pt)
                }
            }
            val name = words("Specs", 10, ink).also { it.typeface = Typeface.DEFAULT_BOLD }
            val b = LinearLayout(act)
            b.orientation = if (flat) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            b.gravity = Gravity.CENTER
            b.addView(ring, LinearLayout.LayoutParams(px(20), px(20)))
            b.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { if (flat) it.leftMargin = px(5) else it.topMargin = px(3) })
            b.background = shape(if (specsOpen) gold else 0x14FFFFFF, 10)
            b.contentDescription = "Specs"
            b.setOnClickListener { specsOpen = !specsOpen; rail(act, holder) }
            return b
        }
        fun infoSlot() = if (flat) LinearLayout.LayoutParams(px(72), px(38)) else LinearLayout.LayoutParams(px(38), px(50))
        // held wide the button sits on the bar along the top, otherwise it has a rail of its own on the right
        if (flat) bar.addView(info(), infoSlot().also { it.rightMargin = px(8) })
        val hide = words("▲", 14, Color.WHITE)
        hide.gravity = Gravity.CENTER
        hide.background = shape(0x14FFFFFF, 10)
        hide.contentDescription = "Hide the bar"
        hide.setOnClickListener { setBare(act, holder, true) }
        if (flat) bar.addView(hide, slot().also { it.rightMargin = px(8) })
        val back = words("✕", 18, Color.WHITE)
        back.gravity = Gravity.CENTER
        back.contentDescription = "Real screen"
        back.setOnClickListener { listOpen = ""; specsOpen = false; setLayout(act, ""); restart(act) }
        if (flat) bar.addView(back, slot())

        val all = LinearLayout(act)
        if (flat) all.orientation = LinearLayout.VERTICAL
        all.addView(bar, if (flat) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(52)) else LinearLayout.LayoutParams(px(52), ViewGroup.LayoutParams.MATCH_PARENT))
        if (listOpen.isNotEmpty()) {
            val col = LinearLayout(act)
            col.orientation = LinearLayout.VERTICAL
            col.setPadding(px(8), px(4), px(8), px(8))
            // by make, in the order each make first turns up
            MODELS.filter { it.phone == (listOpen == "phone") }.groupBy { it.name.substringBefore(' ') }.forEach { (make, models) ->
                val head = words(make, 11, gold)
                head.setPadding(px(4), px(10), 0, px(2))
                col.addView(head)
                models.forEach { m ->
                    val on = m.id == now.id && m.phone == now.phone
                    val r = LinearLayout(act)
                    r.orientation = LinearLayout.VERTICAL
                    r.setPadding(px(10), px(7), px(8), px(7))
                    r.background = shape(if (on) 0x33FFB224 else 0, 10, if (on) gold else 0)
                    r.addView(words(m.name.removePrefix("$make "), 13, if (on) gold else Color.WHITE))
                    r.addView(words("${m.wide} × ${m.high} · ${m.ppi} ppi", 11, 0x99FFFFFF.toInt()).also { it.setPadding(0, px(3), 0, 0) })
                    r.setOnClickListener {
                        val kind = if (m.phone) "phone" else "tablet"
                        listOpen = ""
                        if (on) rail(act, holder) else {
                            prefs(act).edit().putString("forcemodel-$kind", m.id).commit()
                            setLayout(act, kind)
                            restart(act)
                        }
                    }
                    col.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = px(2) })
                }
            }
            val list = ScrollView(act)
            list.background = shape(0xFF1B202B.toInt(), 14)
            list.clipToOutline = true
            list.isClickable = true
            list.addView(col)
            all.addView(list, if (flat) LinearLayout.LayoutParams(px(216), 0, 1f).also { it.topMargin = px(6) }
                else LinearLayout.LayoutParams(px(216), ViewGroup.LayoutParams.MATCH_PARENT).also { it.leftMargin = px(6) })
        }
        all.tag = tag
        // above the screen being tried, which the open list may cover part of
        all.elevation = px(16).toFloat()
        all.outlineProvider = null
        val lp = FrameLayout.LayoutParams(if (flat) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START)
        lp.setMargins(px(6), px(if (flat) 6 else 8), if (flat) px(6) else 0, px(8))
        val extra = ArrayList<Pair<View, FrameLayout.LayoutParams>>()
        if (!flat) {
            val side = LinearLayout(act)
            side.orientation = LinearLayout.VERTICAL
            side.gravity = Gravity.CENTER_HORIZONTAL
            side.background = shape(0xFF1B202B.toInt(), 14)
            side.setPadding(0, px(8), 0, px(8))
            side.isClickable = true
            // the cross in the top right corner, where it is on a tablet held wide
            side.addView(back, slot().also { it.bottomMargin = px(8) })
            side.addView(hide, slot().also { it.bottomMargin = px(8) })
            side.addView(info(), infoSlot())
            side.tag = "kd-rail-side"
            side.elevation = px(16).toFloat()
            side.outlineProvider = null
            extra.add(side to FrameLayout.LayoutParams(px(52), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.END).also { it.setMargins(0, px(8), px(6), px(8)) })
        }
        val spec = if (specsOpen) DeviceSpecs.of(now.id) else null
        if (spec != null) {
            val col = LinearLayout(act)
            col.orientation = LinearLayout.VERTICAL
            col.setPadding(px(10), px(14), px(10), px(10))
            val make = now.name.substringBefore(' ')
            fun line(v: View, top: Int) = col.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = px(top); it.leftMargin = px(3) })
            line(words(make, 13, gold), 0)
            line(words(now.name.removePrefix("$make "), 21, Color.WHITE).also { it.typeface = Typeface.DEFAULT_BOLD }, 5)
            line(words(spec.out + " · Android " + spec.android, 11, 0x99FFFFFF.toInt()), 6)
            fun tile(label: String, value: String, note: String) = LinearLayout(act).also {
                it.orientation = LinearLayout.VERTICAL
                it.gravity = Gravity.CENTER_VERTICAL
                it.background = shape(0xFF272C38.toInt(), 11)
                it.setPadding(px(10), px(9), px(8), px(9))
                it.addView(words(label, 9, gold).also { t -> t.typeface = Typeface.DEFAULT_BOLD; t.letterSpacing = 0.1f })
                it.addView(words(value, if (value.length > 17) 15 else 17, Color.WHITE).also { t -> t.typeface = Typeface.DEFAULT_BOLD; t.setPadding(0, px(4), 0, 0) })
                it.addView(words(note, 11, 0x99FFFFFF.toInt()).also { t -> t.setPadding(0, px(3), 0, 0); t.setLineSpacing(px(2).toFloat(), 1f) })
            }
            fun row(vararg tiles: View) {
                val r = LinearLayout(act)
                r.isBaselineAligned = false
                tiles.forEachIndexed { i, t -> r.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).also { if (i > 0) it.leftMargin = px(7) }) }
                col.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).also { it.topMargin = px(if (col.childCount == 3) 14 else 7) })
            }
            val body = PhoneShape.ALL[now.id]?.let { it.high to it.wide } ?: TabletShape.ALL[now.id]?.let { it.high to it.wide } ?: (160.9f to 75f)
            fun mm(v: Float) = String.format(Locale.UK, "%.1f", v)
            row(tile("DISPLAY", spec.inches + "″ " + spec.panel, "${now.wide} × ${now.high} · ${now.ppi} ppi\n${spec.hz} Hz"))
            row(tile("RAM", spec.ram + " GB", "memory"), tile("STORAGE", spec.storage.substringBefore(' '), spec.storage.substringAfter(' ') + if (spec.card) " · microSD" else ""))
            row(tile("CHIP", spec.chip, spec.maker))
            row(tile("BATTERY", spec.battery, "mAh · " + spec.watts + " W"), tile("CAMERA", spec.rear + " MP", spec.front + " MP front"))
            row(tile("WEIGHT", spec.grams + " g", mm(body.first) + " × " + mm(body.second) + " mm"), tile("APP SEES", "${now.short} dp", "screen width"))
            val panel = ScrollView(act)
            panel.isFillViewport = true
            panel.background = shape(0xFF1B202B.toInt(), 14)
            panel.clipToOutline = true
            panel.isClickable = true
            panel.addView(col)
            panel.tag = "kd-rail-specs"
            panel.elevation = px(16).toFloat()
            extra.add(panel to FrameLayout.LayoutParams(px(216), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.END).also {
                it.setMargins(0, px(if (flat) 64 else 8), px(if (flat) 6 else 64), px(8))
            })
        }
        // added after the rail so it stays the first one looked at, and left flat so the open list covers it
        if (want == "phone") nameplate(act, holder, now, dark)?.let { extra.add(it) }
        holder.post {
            // whatever rail is there goes, so two changes in a row can't leave two of them
            (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-rail") == true }.forEach { holder.removeView(it) }
            holder.addView(all, lp)
            extra.forEach { holder.addView(it.first, it.second) }
        }
    }

    /**
     * The phone's name in the room left of it, where the list comes out, so the open list hides all of it.
     * Null when the phone leaves too little room.
     */
    private fun nameplate(act: Activity, holder: ViewGroup, m: Model, dark: Boolean): Pair<View, FrameLayout.LayoutParams>? {
        val d = Resources.getSystem().displayMetrics.density
        fun px(n: Int) = (n * d).toInt()
        val scale = scaleOf(act, "phone")
        val body = bodyOf(m)
        val across = if (body != null) (m.short + 2 * body.side) * scale else m.short * scale * FRAME_W / HOLE_W
        // the list starts past the rail, and this takes the same place
        val wide = min(px(216), ((holder.width - across) / 2f).toInt() - px(72))
        if (wide < px(110)) return null
        val gold = if (dark) 0xFFFFB224.toInt() else 0xFF8A5A00.toInt()
        val make = m.name.substringBefore(' ')
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.tag = "kd-rail-name"
        // tall letters such as d and l stand a little over their line
        col.clipChildren = false
        val room = (wide - px(12)).toFloat()
        val title = Lettering.Line(act, m.name.removePrefix("$make "), Lettering.NAME, 46 * d, if (dark) Color.WHITE else 0xFF1B202B.toInt(), 0f, room)
        val maker = Lettering.Line(act, make, Lettering.MAKE, 16 * d, gold, 0.37f, room)
        // measured from the letters themselves, so there is the same space above the rule as below it
        val gap = px(16)
        col.addView(title, LinearLayout.LayoutParams(wide, title.tall).also { it.topMargin = gap })
        col.addView(View(act).also { it.setBackgroundColor(gold) }, LinearLayout.LayoutParams(min(px(110), wide), px(2)).also { it.topMargin = maxOf(0, gap - title.tail) })
        col.addView(maker, LinearLayout.LayoutParams(wide, maker.tall).also { it.topMargin = gap })
        return col to FrameLayout.LayoutParams(wide, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).also { it.setMargins(px(64), px(40), 0, 0) }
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

    /**
     * Android puts the real screen's width back whenever it sets the app's screen anew. A window opened after that is made for the real
     * screen, so this is asked whenever the screen is touched and before a window is placed. It does nothing while the figures still hold.
     */
    fun keepLayout(act: Activity) {
        val want = layout(act)
        if (want.isEmpty()) return
        val dm = act.resources.displayMetrics
        val (wide, high) = forcedSize(act, want)
        val conf = act.resources.configuration
        val off = conf.orientation != lie(wide, high) || conf.screenWidthDp != wide * 160 / forcedDpi(act, want)
        if (off || dm.widthPixels != wide || dm.heightPixels != high || dm.densityDpi != forcedDpi(act, want)) applyLayout(act)
    }

    private fun lie(wide: Int, high: Int): Int = if (wide > high) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT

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
        conf.orientation = lie(wide, high)   // or an upright phone counts as lying on its side whenever the tablet does
        // as Android has it, a tablet's bars don't make it any narrower a tablet
        conf.smallestScreenWidthDp = if (want == "tablet") forcedShort(act, want) else min(conf.screenWidthDp, conf.screenHeightDp)
        val dm = res.displayMetrics
        dm.densityDpi = dpi
        dm.density = dpi / 160f
        dm.widthPixels = wide
        dm.heightPixels = high
        @Suppress("DEPRECATION") run {
            dm.scaledDensity = dm.density * conf.fontScale
            res.updateConfiguration(conf, dm)
        }
        // that call puts the real screen's width and height back by itself, so they are set again after it
        res.displayMetrics.let { it.widthPixels = wide; it.heightPixels = high }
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
    /** What the cover over a fresh start should say, or null on an ordinary one. */
    fun quickWords(c: Context): String? = if (!prefs(c).getBoolean("quickstart", false)) null else if (layout(c).isEmpty()) "Back to your screen" else "Changing screens"

    /** True once, for the page that opens after [restart], which goes straight in with no launch animation. */
    fun takeQuick(c: Context): Boolean {
        val on = prefs(c).getBoolean("quickstart", false)
        if (on) prefs(c).edit().remove("quickstart").commit()
        return on
    }

    fun restart(act: Activity) {
        prefs(act).edit().putBoolean("quickstart", true).commit()
        val launch = act.packageManager.getLaunchIntentForPackage(act.packageName) ?: return
        // the cover has a task of its own, so clearing the app's doesn't take it away and let the home screen through
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val cover = if (prefs(act).getBoolean("dark", true)) 0xFF262E3F.toInt() else 0xFFCFC9BB.toInt()
        // Android shows a plain window while the app starts again, which this gives the cover's colour
        if (Build.VERSION.SDK_INT >= 33) act.splashScreen.setSplashScreenTheme(if (prefs(act).getBoolean("dark", true)) R.style.KDCoverDark else R.style.KDCoverLight)
        act.startActivity(Intent(act, RelaunchActivity::class.java).putExtra("next", launch).putExtra("cover", cover)
            .putExtra("words", if (layout(act).isEmpty()) "Back to your screen" else "Changing screens")
            .putExtra("full", prefs(act).getBoolean("full", false)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        @Suppress("DEPRECATION") act.overridePendingTransition(0, 0)
        // the app stays put until the cover has drawn over it
        Handler(Looper.getMainLooper()).postDelayed({
            act.finishAffinity()
            Handler(Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 100)
        }, 600)
    }
}
