package app.flump.klickdock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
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
    fun setLayout(c: Context, v: String) {
        val kind = if (v == "phone" || v == "tablet") v else ""
        val edit = prefs(c).edit().putString("forcelayout", kind)
        if (kind.isNotEmpty()) edit.putString("lastlayout", kind)
        edit.commit()
    }

    /** What the one button in Settings opens: the kind looked at last. A phone only has room to try a tablet's layout. */
    fun previewKind(c: Context): String = if (!onTablet()) "tablet" else prefs(c).getString("lastlayout", "phone") ?: "phone"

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

    /** Full screen is on, which on a forced phone is the phone's to answer and not the tablet's. */
    var full = false

    /** The app is being tried as a phone on a tablet. */
    fun fakePhone(c: Context): Boolean = layout(c) == "phone" && onTablet()

    private fun framed(c: Context, want: String): Boolean = want.isNotEmpty() && onTablet()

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
        val bars = if (m.phone && !full) PHONE_TOP + PHONE_FOOT else 0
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
            val screen = PhoneBars(act, scale, dark)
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
                (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }.forEach { holder.removeView(it) }
                holder.addView(screen, 0, FrameLayout.LayoutParams(sw.toInt(), sh.toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = inside })
                if (over != null) holder.addView(over, FrameLayout.LayoutParams(wide, high, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = top })
            }
        }
        return inside + if (full) 0 else (PHONE_TOP * scale).toInt()
    }

    /** The fake phone's screen with its own status bar and buttons, seen whenever the app isn't covering them. */
    private class PhoneBars(c: Context, private val dp: Float, dark: Boolean) : View(c) {
        private val ink = if (dark) 0xFFE9EAEE.toInt() else 0xFF2B2E36.toInt()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())

        private fun solid() { paint.style = Paint.Style.FILL; paint.color = ink }

        /** The Back triangle is the one button that does anything. */
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION", "ClickableViewAccessibility")
        override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
            val back = 292f * (width / dp) / 411f * dp
            val onBack = kotlin.math.abs(ev.x - back) <= 40 * dp && ev.y >= height - 47 * dp
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP && onBack) (context as? Activity)?.onBackPressed()
            return onBack || ev.actionMasked == android.view.MotionEvent.ACTION_UP
        }

        override fun onDraw(c: Canvas) {
            val w = width / dp
            status(c, w)
            buttons(c, w)
            // keeps the time right
            postInvalidateDelayed(10_000)
        }

        /** Everything here is measured in the phone's own dp. */
        private fun status(c: Canvas, w: Float) {
            c.save()
            c.scale(dp, dp)
            c.translate(0f, 19f)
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
        private fun buttons(c: Canvas, w: Float) {
            val y = height / dp - 23f
            // spread as they are on a screen 411 wide
            val step = w / 411f
            c.save()
            c.scale(dp, dp)
            solid()
            var x = 118f * step
            c.drawRoundRect(RectF(x - 7f, y - 7f, x + 7f, y + 7f), 1.5f, 1.5f, paint)
            x = 205.5f * step
            c.drawCircle(x, y, 5.5f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            c.drawCircle(x, y, 8.7f, paint)
            x = 292f * step
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeJoin = Paint.Join.ROUND
            path.reset()
            path.moveTo(x - 6f, y); path.lineTo(x + 6f, y - 7.5f); path.lineTo(x + 6f, y + 7.5f); path.close()
            c.drawPath(path, paint)
            x = 357f * step
            paint.style = Paint.Style.FILL
            c.drawCircle(x, y - 6f, 3f, paint)
            path.reset()
            path.moveTo(x - 9f, y - 2f); path.lineTo(x - 3.5f, y - 0.5f); path.lineTo(x + 3.5f, y - 0.5f); path.lineTo(x + 9f, y - 2f)
            path.lineTo(x + 8f, y + 1.5f); path.lineTo(x + 3f, y + 2.5f); path.lineTo(x, y + 9f); path.lineTo(x - 3f, y + 2.5f); path.lineTo(x - 8f, y + 1.5f); path.close()
            c.drawPath(path, paint)
            c.restore()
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

    /** Keeps the screen inside the box on a soft backdrop. It sits in the middle, and the pop-up windows are lifted to meet its bottom edge. */
    fun box(act: Activity, root: View) {
        val (wide, high) = boxOf(act, layout(act)) ?: return
        val holder = root.parent as? ViewGroup ?: return
        if (holder.width == 0) return
        holder.setBackgroundColor(if (prefs(act).getBoolean("dark", true)) 0xFF262E3F.toInt() else 0xFFCFC9BB.toInt())
        val want = layout(act)
        val phone = want == "phone"
        val frame = framed(act, want)
        // a frame covers the screen's corners itself
        if (frame) { root.clipToOutline = false; root.elevation = 0f }
        val w = min(holder.width, wide)
        var top = 0
        if (phone) top = surround(act, holder, want)
        // shorter than the box, as with the keyboard up, it takes what there is
        val h = if (phone) min(high, holder.height - top) else if (holder.height > high) high else ViewGroup.LayoutParams.MATCH_PARENT
        // a tablet held wide has the rail along the top, so it is centred in what is left under that
        val real = Resources.getSystem().displayMetrics
        val tablet = if (phone) null else tabletFrame(act, holder, w, h)
        val outside = tablet?.second ?: h
        if (want == "tablet" && real.widthPixels > real.heightPixels && h > 0) top = min(railRoom(), maxOf(0, holder.height - outside)) / 2
        if (!phone) place(act, holder, tablet, top)
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val g = (if (phone) Gravity.TOP else Gravity.CENTER_VERTICAL) or Gravity.CENTER_HORIZONTAL
        if (lp.width != w || lp.height != h || lp.gravity != g || lp.topMargin != top) {
            lp.width = w; lp.height = h; lp.gravity = g; lp.topMargin = top
            root.post { root.layoutParams = lp }
        }
        rail(act, holder)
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
    private fun place(act: Activity, holder: ViewGroup, size: Pair<Int, Int>?, top: Int) {
        val m = model(act, layout(act))
        val tag = if (size == null) "" else "kd-frame ${m.id} ${size.first} ${size.second} $top"
        val old = (0 until holder.childCount).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }
        if (old.size == (if (size == null) 0 else 1) && old.all { it.tag == tag }) return
        val r = rim(m)
        val shape = TabletShape.ALL[m.id]
        val scale = scaleOf(act, layout(act))
        holder.post {
            (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-frame") == true }.forEach { holder.removeView(it) }
            if (size != null && r != null && shape != null) {
                val over = TabletFrame(act, shape, r.first * scale, r.second * scale, r.third * scale)
                over.tag = tag
                holder.addView(over, FrameLayout.LayoutParams(size.first, size.second, Gravity.CENTER).also { it.topMargin = top })
            }
        }
    }

    /** A thin rail with a button for phones and one for tablets, down the left, or along the top for a tablet held wide. Their list comes out from it. */
    private fun rail(act: Activity, holder: ViewGroup) {
        val real = Resources.getSystem().displayMetrics
        val tag = "kd-rail ${holder.width} ${holder.height} $listOpen"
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
        val back = words("✕", 18, Color.WHITE)
        back.gravity = Gravity.CENTER
        back.contentDescription = "Real screen"
        back.setOnClickListener { listOpen = ""; setLayout(act, ""); restart(act) }
        bar.addView(back, slot())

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
        holder.post {
            // whatever rail is there goes, so two changes in a row can't leave two of them
            (holder.childCount - 1 downTo 0).map { holder.getChildAt(it) }.filter { (it.tag as? String)?.startsWith("kd-rail") == true }.forEach { holder.removeView(it) }
            holder.addView(all, lp)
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
    /** True once, for the page that opens after [restart], which goes straight in with no launch animation. */
    fun takeQuick(c: Context): Boolean {
        val on = prefs(c).getBoolean("quickstart", false)
        if (on) prefs(c).edit().remove("quickstart").commit()
        return on
    }

    fun restart(act: Activity) {
        prefs(act).edit().putBoolean("quickstart", true).commit()
        val launch = act.packageManager.getLaunchIntentForPackage(act.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        act.startActivity(Intent(act, RelaunchActivity::class.java).putExtra("next", launch))
        act.finishAffinity()
        Handler(Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
    }
}
