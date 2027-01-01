package app.flump.klickdock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView

/**
 * A tab's web view that knows when it is being pulled down from the top of the page.
 * The pull only counts when the page itself has nothing left to scroll (the engine reports the overscroll), so lists, maps
 * and boxes that scroll on their own, and pages that ask for no overscroll, keep the drag to themselves.
 */
@SuppressLint("ViewConstructor")
class PullWeb(context: Context) : WebView(context) {
    var onPull: ((Float) -> Unit)? = null        // how far along the pull is, 1 and over means letting go refreshes
    var onPullEnd: ((Boolean) -> Unit)? = null   // the finger lifted, true to refresh
    var onScrolled: ((Int, Int, Int) -> Unit)? = null   // where the page is, how far it just moved and how far it can scroll at all

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) pageWay = if (t > oldt) 1 else -1
        onScrolled?.invoke(t, t - oldt, computeVerticalScrollRange() - height)
    }

    /** How much of the page is below the bottom of the screen while the browser's bars show. */
    var below = 0
        set(v) { if (field != v) { field = v; tellBelow() } }

    // The engine takes a page that runs below the screen for one with a keyboard over it. It then lets the whole page slide up by that
    // much, leaving a blank strip, and only looks again every fifth of a second. The keyboard is told as that much lower, which evens
    // it out. The app uses the insets up before they get this far, so they are handed to the page here
    private var given: android.view.WindowInsets? = null
    private fun tellBelow() {
        if (android.os.Build.VERSION.SDK_INT >= 30 && isAttachedToWindow) super.dispatchApplyWindowInsets(evened(given ?: android.view.WindowInsets.Builder().build()))
    }

    @androidx.annotation.RequiresApi(30)
    private fun evened(insets: android.view.WindowInsets): android.view.WindowInsets {
        val type = android.view.WindowInsets.Type.ime()
        val keys = insets.getInsets(type)
        return android.view.WindowInsets.Builder(insets).setInsets(type, android.graphics.Insets.of(keys.left, keys.top, keys.right, keys.bottom - below)).build()
    }

    override fun dispatchApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        given = insets
        if (below == 0 || android.os.Build.VERSION.SDK_INT < 30) return super.dispatchApplyWindowInsets(insets)
        super.dispatchApplyWindowInsets(evened(insets))
        return insets
    }

    // both ask for a layout when set too, as Android otherwise goes by the size it remembers from the last time it was this wide
    /** Out of sight, the page keeps the size it has until this is let go. */
    var hold = false
        set(v) { if (field != v) { field = v; requestLayout() } }

    /** The same for the page on screen, while the browser gets a picture of it over the top. */
    var still = false
        set(v) { if (field != v) { field = v; requestLayout() } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if ((still || hold && visibility != VISIBLE) && width > 0) setMeasuredDimension(width, height) else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (below != 0) tellBelow()
    }

    /** How far the page can scroll. */
    fun room() = computeVerticalScrollRange() - height

    // The bars take the finger over from the page and hand it back, so the two never move at once. They only take it once the page
    // itself has scrolled, which leaves maps, links and boxes that scroll on their own alone.
    var onDragStart: ((Float, Float) -> Unit)? = null
    var canDrag: ((Boolean) -> Boolean)? = null   // would the bars move if the finger went up (true) or down
    var onDrag: ((Float) -> Float)? = null        // the finger moved up (more than 0) or down, gives back what the bars had no use for
    var onDragEnd: ((Float, Boolean) -> Unit)? = null   // the finger lifted: how fast it was going up, and whether the bars had it
    private var speed: android.view.VelocityTracker? = null
    private var held = false       // the bars have the finger
    private var pageWay = 0        // which way the page has scrolled (or tried to, at either end) during this touch, 1 being down the page
    val scrolled get() = pageWay
    private var run = 0f           // how far the finger has gone without turning round
    private var barX = 0f
    private var barY = 0f
    private var lastY = 0f
    private var axis = 0       // 0 not known yet, 1 up and down, 2 anything else

    /** How fast the finger is going, in pixels a millisecond. */
    fun pace(): Float { val s = speed ?: return 0f; s.computeCurrentVelocity(1); return Math.abs(s.yVelocity) }

    private var last: MotionEvent? = null   // the finger's last move, while the page has it
    private var lastAt = 0L
    /** The bars are sliding by themselves with a finger on the page. The page keeps up with the finger through its own moves, but one
     *  that is held still sends none, so the page is told where it is now. */
    fun keepUp() {
        val e = last ?: return
        val now = SystemClock.uptimeMillis()
        if (held || axis != 1 || now - lastAt < 32L) return
        val at = IntArray(2); getLocationOnScreen(at)
        lastAt = now
        pass(e, MotionEvent.ACTION_MOVE, e.rawY - at[1], now)
    }

    /** A touch made from a real one, for when the bars take the finger or give it back. */
    private fun pass(like: MotionEvent, action: Int, y: Float, time: Long) {
        val who = MotionEvent.PointerProperties().also { like.getPointerProperties(0, it) }
        val at = MotionEvent.PointerCoords().also { like.getPointerCoords(0, it); it.y = y }
        val e = MotionEvent.obtain(time, time, action, 1, arrayOf(who), arrayOf(at), like.metaState, like.buttonState, like.xPrecision, like.yPrecision, like.deviceId, like.edgeFlags, like.source, like.flags)
        super.onTouchEvent(e)
        e.recycle()
    }

    /** Gives the finger back to the page. What the bars left over is scrolled straight away, with the bit a page ignores at the start of a drag added on. */
    private fun giveBack(event: MotionEvent, y: Float, left: Float) {
        held = false; pageWay = 0; run = 0f
        val pull = if (left == 0f) 0f else left + if (left > 0) slop + 1f else -(slop + 1f)
        speed?.computeCurrentVelocity(1)   // pixels a millisecond
        val pace = Math.abs(speed?.yVelocity ?: 0f)
        val before = if (pull == 0f) 0L else if (pace > 0f) (Math.abs(pull) / pace).toLong().coerceIn(8L, 60L) else 60L
        pass(event, MotionEvent.ACTION_DOWN, y + pull, event.eventTime - before)
        downX = event.rawX; downY = event.rawY
        watching = scrollY <= 0; decided = false; atTop = false; amount = 0f
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val full = 128 * resources.displayMetrics.density   // finger travel needed
    private var downX = 0f
    private var downY = 0f
    private var watching = false   // the drag started at the top of the page and has not gone another way
    private var decided = false    // it has moved far enough to show it is a downward drag
    private var atTop = false      // the page had nothing left to scroll
    private var amount = 0f

    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
        if (clampedY) pageWay = if (scrollY <= 0) -1 else 1
        if (watching && clampedY && scrollY <= 0) atTop = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // the finger is read off the screen, as the page itself moves while the bars do
        val onScreen = MotionEvent.obtain(event)
        onScreen.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { speed?.recycle(); speed = android.view.VelocityTracker.obtain() }
        speed?.addMovement(onScreen)
        onScreen.recycle()
        last?.recycle()
        last = if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1) MotionEvent.obtain(event) else null
        lastAt = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                barX = event.rawX; barY = event.rawY; lastY = event.rawY; axis = 0; held = false; pageWay = 0; run = 0f
                onDragStart?.invoke(event.rawX, event.rawY)
            }
            MotionEvent.ACTION_MOVE -> {
                val d = lastY - event.rawY
                lastY = event.rawY
                if (axis == 0) {
                    val dx = Math.abs(event.rawX - barX); val dy = Math.abs(event.rawY - barY)
                    if (dx > slop || dy > slop) axis = if (dy > dx) 1 else 2
                }
                if (d != 0f) run = if ((d > 0) == (run > 0)) run + d else d
                if (!held && axis == 1 && event.pointerCount == 1 && amount == 0f && d != 0f && Math.abs(run) > slop && pageWay == (if (d > 0) 1 else -1) && canDrag?.invoke(d > 0) == true) {
                    held = true
                    watching = false
                    pass(event, MotionEvent.ACTION_CANCEL, event.y, event.eventTime)
                }
                if (held) {
                    val left = if (d == 0f) 0f else onDrag?.invoke(d) ?: d
                    if (left == 0f) return true
                    val y = event.y + d - left   // the page has slid since this touch was placed on it
                    giveBack(event, y, left)
                    pass(event, MotionEvent.ACTION_MOVE, y, event.eventTime)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> { axis = 2; if (held) giveBack(event, event.y, 0f) }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            speed?.computeCurrentVelocity(1000)
            val v = -(speed?.yVelocity ?: 0f)
            speed?.recycle(); speed = null
            val had = held
            held = false
            onDragEnd?.invoke(if (event.actionMasked == MotionEvent.ACTION_UP) v else 0f, had)
            if (had) return true   // the page was told the touch was over when the bars took it
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX; downY = event.rawY
                watching = scrollY <= 0; decided = false; atTop = false; amount = 0f
            }
            MotionEvent.ACTION_MOVE -> if (watching) {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!decided && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    decided = true
                    if (dy <= Math.abs(dx)) watching = false   // sideways or upwards
                }
                if (watching && decided && atTop) {
                    amount = ((dy - slop) / full).coerceAtLeast(0f)
                    onPull?.invoke(amount)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> stop(false)   // a pinch, not a pull
            MotionEvent.ACTION_UP -> stop(amount >= 1f)
            MotionEvent.ACTION_CANCEL -> stop(false)
        }
        return super.onTouchEvent(event)
    }

    private fun stop(refresh: Boolean) {
        val shown = amount > 0f
        watching = false; amount = 0f
        if (shown) onPullEnd?.invoke(refresh)
    }
}

/** The round arrow that comes down from the top of the page while it is pulled, and spins while it loads again. */
class PullSpinner(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = RectF()
    private var amount = 0f
    private var spinning = false
    private var fill = 0
    private var edge = 0
    private var ink = 0
    private val giveUp = Runnable { hide() }

    val size = (40 * d).toInt()

    init { visibility = GONE; elevation = 6 * d; outlineProvider = null }

    fun colours(fill: Int, edge: Int, ink: Int) { this.fill = fill; this.edge = edge; this.ink = ink }

    fun pull(a: Float) {
        removeCallbacks(giveUp)
        animate().cancel()
        spinning = false
        amount = a
        visibility = VISIBLE
        alpha = a.coerceAtMost(1f)
        // it follows the finger, then drags more and more once it is far enough
        translationY = -size + (size + 24 * d) * a.coerceAtMost(1f) + 12 * d * (a - 1f).coerceIn(0f, 1f)
        invalidate()
    }

    fun spin() {
        spinning = true
        alpha = 1f
        animate().translationY(24 * d).setDuration(120).start()
        postDelayed(giveUp, 8000)   // a page that never finishes doesn't keep it on screen
        invalidate()
    }

    fun loaded() { if (spinning) hide() }

    fun hide() {
        removeCallbacks(giveUp)
        spinning = false
        if (visibility != VISIBLE) return
        animate().alpha(0f).setDuration(160).withEndAction { visibility = GONE }.start()
    }

    override fun onDraw(c: Canvas) {
        val mid = size / 2f
        paint.style = Paint.Style.FILL; paint.color = fill
        c.drawCircle(mid, mid, mid - d, paint)
        paint.style = Paint.Style.STROKE; paint.color = edge; paint.strokeWidth = 1.5f * d
        c.drawCircle(mid, mid, mid - d, paint)
        paint.color = ink; paint.strokeWidth = 2.5f * d; paint.strokeCap = Paint.Cap.ROUND
        paint.alpha = if (spinning || amount >= 1f) 255 else 130
        val r = 9 * d
        arc.set(mid - r, mid - r, mid + r, mid + r)
        val start = if (spinning) (SystemClock.uptimeMillis() % 800) * 0.45f else -90f + 180f * amount
        val sweep = if (spinning) 270f else 300f * amount.coerceAtMost(1f)
        c.drawArc(arc, start, sweep, false, paint)
        if (spinning) postInvalidateOnAnimation()
    }
}
