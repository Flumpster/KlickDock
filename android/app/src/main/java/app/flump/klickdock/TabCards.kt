package app.flump.klickdock

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/** A picture of a page, as wide as the view and from the top of the page down. */
@SuppressLint("ViewConstructor")
class TopPic(ctx: Context, private val blank: Int) : View(ctx) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val to = RectF()
    /** What is shown in the middle while there is no picture. */
    var empty: Drawable? = null
        set(v) { field = v; invalidate() }
    var pic: Bitmap? = null
        set(v) { field = v; invalidate() }

    override fun onDraw(c: Canvas) {
        c.drawColor(blank)
        val p = pic
        if (p != null && p.width > 0) {
            to.set(0f, 0f, width.toFloat(), p.height * (width.toFloat() / p.width))
            c.drawBitmap(p, null, to, paint)
            return
        }
        val size = (40 * resources.displayMetrics.density).toInt()
        empty?.let { it.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2); it.draw(c) }
    }
}

/**
 * The open tabs as cards, each with a picture of its page. For phones, where a row of tabs has room for barely two of them.
 * It only draws and reports what was done. The tabs themselves stay with the browser, which hands over a fresh list after every change.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class TabCards(ctx: Context, private val look: Look, private val host: Host) : FrameLayout(ctx) {

    class Look(val bar: Int, val back: Int, val card: Int, val cardOn: Int, val edge: Int, val ink: Int, val muted: Int,
               val accent: Int, val onAccent: Int, val light: Boolean, val topGap: Int, val priv: Boolean, val privOk: Boolean)

    class Item(val key: Any, val title: String, val on: Boolean, val iconKey: String, val icon: () -> Drawable)

    interface Host {
        fun pick(key: Any)
        fun close(key: Any)
        fun move(from: Int, to: Int)
        fun newTab()
        fun mode(priv: Boolean)
        fun menu(from: View)
        /** Answers on the screen's thread, or not at all when there is no picture. */
        fun picture(key: Any, done: (Bitmap) -> Unit)
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * d).toInt()
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    /** Everything but the picture that flies between its card and the page. */
    private val front = FrameLayout(ctx)
    /** The part under the bar, for the scroll handle. */
    val box = FrameLayout(ctx)
    private val grid = Grid(ctx)
    val scroll = object : ScrollView(ctx) {
        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) { super.onScrollChanged(l, t, oldl, oldt); askPictures(); lifted?.let { follow(it) } }
    }
    private val tabsPill: TextView
    private val cards = ArrayList<Card>()   // in the order of the tabs
    private var lifted: Card? = null
    private var waiting: List<Item>? = null   // a change that came while a card was being dragged
    /** On its way in or out, when taps do nothing. */
    var busy = false
        private set
    /** Grown to the whole page, and only still up until that page has drawn. */
    var landed = false
        private set
    private var land: (() -> Unit)? = null
    private var pageTop = 0

    /** A tab that hasn't been on screen yet: the page's own colour, and [wait] calls back when the page has drawn. */
    class Fresh(val colour: Int, val wait: (() -> Unit) -> Unit)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (landed && e.y < pageTop) { land?.invoke(); return false }   // the browser's bar can be used already
        return super.onTouchEvent(e)
    }

    init {
        isClickable = true   // nothing falls through to the page behind
        addView(front, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        front.setBackgroundColor(look.back)
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        front.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(ctx)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(look.bar)
        bar.setPadding(dp(10), dp(4) + look.topGap, dp(4), dp(4))
        tabsPill = pill(!look.priv) { host.mode(false) }
        bar.addView(tabsPill, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)))
        if (look.privOk || look.priv) {
            val p = pill(look.priv) { host.mode(true) }
            p.text = "Private"
            bar.addView(p, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)).also { it.leftMargin = dp(8) })
        }
        bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val more = ImageButton(ctx)
        more.setImageResource(R.drawable.ic_more)
        more.setColorFilter(look.ink)
        more.contentDescription = "Tabs menu"
        more.setPadding(dp(10), dp(10), dp(10), dp(10))
        more.background = press(ColorDrawable(Color.TRANSPARENT), 12)
        more.setOnClickListener { if (!busy) host.menu(more) }
        bar.addView(more, LinearLayout.LayoutParams(dp(44), dp(44)))
        col.addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(52) + look.topGap))

        scroll.isVerticalScrollBarEnabled = false
        scroll.clipToPadding = false
        scroll.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        box.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        col.addView(box, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val add = TextView(ctx)
        add.text = "New tab"
        add.textSize = 15.5f
        add.setTypeface(null, Typeface.BOLD)
        add.setTextColor(look.onAccent)
        add.gravity = Gravity.CENTER_VERTICAL
        add.setPadding(dp(14), 0, dp(20), 0)
        ctx.getDrawable(R.drawable.ic_plus)?.mutate()?.let { p -> p.setTint(look.onAccent); p.setBounds(0, 0, dp(22), dp(22)); add.setCompoundDrawables(p, null, null, null) }
        add.compoundDrawablePadding = dp(6)
        add.background = press(round(look.accent, 24f), 24)
        add.elevation = dp(4).toFloat()
        add.setOnClickListener { if (!busy) host.newTab() }
        front.addView(add, LayoutParams(LayoutParams.WRAP_CONTENT, dp(48), Gravity.BOTTOM or Gravity.END).also { it.setMargins(0, 0, dp(16), dp(16)) })
    }

    private fun round(fill: Int, r: Float, line: Int = 0, wide: Int = 0) = GradientDrawable().also {
        it.cornerRadius = r * d; it.setColor(fill); if (wide > 0) it.setStroke(wide, line)
    }

    private fun press(under: Drawable, r: Int) = RippleDrawable(ColorStateList.valueOf(if (look.light) 0x22000000 else 0x33FFFFFF), under, round(Color.BLACK, r.toFloat()))

    private fun pill(on: Boolean, tap: () -> Unit): TextView {
        val v = TextView(context)
        v.textSize = 14.5f
        v.setTypeface(null, Typeface.BOLD)
        v.gravity = Gravity.CENTER
        v.maxLines = 1
        v.setPadding(dp(17), 0, dp(17), 0)
        v.setTextColor(if (on) look.ink else look.muted)
        v.background = press(if (on) round(look.cardOn, 20f, look.accent, dp(2)) else round(look.card, 20f, look.edge, dp(1)), 20)
        v.isSelected = on
        v.setOnClickListener { if (!busy && !on) tap() }
        return v
    }

    // ---------- the cards ----------

    private inner class Card(val key: Any) : LinearLayout(context) {
        val icon = View(context)
        val name = TextView(context)
        val pic = TopPic(context, look.back)
        var iconKey = ""
        var asked = false
        var on: Boolean? = null

        init {
            orientation = VERTICAL
            val line = dp(2)
            setPadding(line, line, line, line)
            val head = LinearLayout(context)
            head.gravity = Gravity.CENTER_VERTICAL
            head.setPadding(dp(8), 0, 0, 0)
            head.addView(icon, LayoutParams(dp(20), dp(20)))
            name.textSize = 13.5f
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.setTextColor(look.ink)
            head.addView(name, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).also { it.leftMargin = dp(8) })
            val x = ImageButton(context)
            x.setImageResource(R.drawable.ic_close)
            x.setColorFilter(look.muted)
            x.scaleType = ImageView.ScaleType.FIT_CENTER
            x.setPadding(dp(11), dp(11), dp(11), dp(11))
            x.background = press(ColorDrawable(Color.TRANSPARENT), 19)
            x.contentDescription = "Close tab"
            x.setOnClickListener { if (!busy && lifted == null) host.close(key) }
            head.addView(x, LayoutParams(dp(38), dp(38)))
            addView(head, LayoutParams(LayoutParams.MATCH_PARENT, dp(HEAD)))
            pic.clipToOutline = true
            pic.outlineProvider = object : ViewOutlineProvider() {   // round at the foot only
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, -dp(12), v.width, v.height, dp(12).toFloat()) }
            }
            addView(pic, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            setOnClickListener { if (!busy && lifted == null) host.pick(key) }
            setOnTouchListener(Finger(this))
        }

        fun show(it: Item) {
            if (on != it.on) {
                on = it.on
                background = if (it.on) round(look.cardOn, 14f, look.accent, dp(2)) else round(look.card, 14f, look.edge, dp(1))
            }
            if (name.text.toString() != it.title) name.text = it.title
            contentDescription = it.title + if (it.on) ", open now" else ""
            if (iconKey != it.iconKey) { iconKey = it.iconKey; icon.background = it.icon(); pic.empty = it.icon() }
        }
    }

    /** Two cards across on an upright phone, more when it is turned. Cards that change places glide there. */
    private inner class Grid(ctx: Context) : ViewGroup(ctx) {
        private val pad = dp(12)
        private val gap = dp(12)
        private var across = 2
        var wide = 0; private set
        var tall = 0; private set
        private var from: HashMap<View, Pair<Float, Float>>? = null

        fun slotX(i: Int) = pad + (i % across) * (wide + gap)
        fun slotY(i: Int) = pad + (i / across) * (tall + gap)

        override fun onMeasure(w: Int, h: Int) {
            val full = MeasureSpec.getSize(w)
            across = (full / dp(190)).coerceIn(2, 6)
            wide = (full - pad * 2 - gap * (across - 1)) / across
            tall = dp(HEAD) + (wide * if (across == 2) 1.15f else 0.7f).toInt()
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY))
            val rows = (cards.size + across - 1) / across
            setMeasuredDimension(full, pad + rows * (tall + gap) + dp(72))   // the last row can be scrolled clear of the New tab button
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            cards.forEachIndexed { i, c -> c.layout(slotX(i), slotY(i), slotX(i) + wide, slotY(i) + tall) }
            val was = from
            from = null
            if (was != null) for (c in cards) {
                if (c === lifted) continue
                val (x, y) = was[c] ?: continue
                if (x == c.left.toFloat() && y == c.top.toFloat()) continue
                c.animate().cancel()
                c.translationX = x - c.left; c.translationY = y - c.top
                c.animate().translationX(0f).translationY(0f).setDuration(200).setInterpolator(DecelerateInterpolator(1.5f)).start()
            }
            lifted?.let { follow(it) }
            post { askPictures() }
        }

        /** Remembers where every card is seen now, so after the change they set off from there. */
        fun glide() {
            val m = HashMap<View, Pair<Float, Float>>()
            for (c in cards) m[c] = Pair(c.x, c.y)
            from = m
            requestLayout()
        }
    }

    /** The tabs as they are now. Cards that went fade out and the rest close up. */
    fun update(items: List<Item>, count: String) {
        if (tabsPill.text.toString() != count) tabsPill.text = count
        if (lifted != null) { waiting = items; return }
        val have = cards.associateBy { it.key }
        val keys = items.map { it.key }
        if (cards.map { it.key } != keys) {
            val first = cards.isEmpty()
            val left = keys.toHashSet()
            if (!first) grid.glide()
            cards.filter { it.key !in left }.forEach { c ->
                c.isEnabled = false
                c.setOnTouchListener { _, _ -> true }
                c.animate().cancel()
                c.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(150).withEndAction { grid.removeView(c) }.start()
            }
            cards.clear()
            for (it in items) cards.add(have[it.key] ?: Card(it.key).also { c -> grid.addView(c) })
            grid.requestLayout()
        }
        items.forEachIndexed { i, it -> cards[i].show(it) }
    }

    /** Only the cards on screen and the ones just past it ask for their picture, so forty tabs aren't all read at once. */
    private fun askPictures() {
        val top = scroll.scrollY - scroll.height / 2
        val end = scroll.scrollY + scroll.height * 3 / 2
        if (scroll.height == 0) return
        for (c in cards) {
            if (c.asked || c.bottom < top || c.top > end || c.height == 0) continue
            c.asked = true
            host.picture(c.key) { c.pic.pic = it }
        }
    }

    // ---------- a finger on a card: tap opens it, a swipe to the side closes it, holding lifts it to move it ----------

    private var grabX = 0f; private var grabY = 0f   // where on the card the finger has it
    private var atX = 0f; private var atY = 0f       // the finger, on the screen

    private inner class Finger(private val c: Card) : OnTouchListener {
        private var x0 = 0f; private var y0 = 0f
        private var swiping = false
        private var off = false   // not a tap any more, and nothing else either
        private var speed: VelocityTracker? = null
        private val lift = Runnable { if (!busy && lifted == null && cards.size > 1 && c.isAttachedToWindow) pickUp(c) }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { speed?.recycle(); speed = VelocityTracker.obtain() }
            // the card moves with the finger, so its speed is taken from the screen
            speed?.let { s -> val m = MotionEvent.obtain(e); m.setLocation(e.rawX, e.rawY); s.addMovement(m); m.recycle() }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (busy || lifted != null) return false
                    x0 = e.rawX; y0 = e.rawY; swiping = false; off = false
                    atX = x0; atY = y0; grabX = e.x; grabY = e.y
                    c.isPressed = true
                    c.postDelayed(lift, 320L)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0; val dy = e.rawY - y0
                    if (lifted === c) { atX = e.rawX; atY = e.rawY; follow(c); edge() }
                    else if (swiping) slide(dx)
                    else if (!off && (abs(dx) > slop || abs(dy) > slop)) {
                        c.removeCallbacks(lift); c.isPressed = false
                        if (abs(dx) > abs(dy) * 1.5f) { swiping = true; x0 = e.rawX; c.parent.requestDisallowInterceptTouchEvent(true) } else off = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    c.removeCallbacks(lift); c.isPressed = false
                    if (lifted === c) putDown(c)
                    else if (swiping) {
                        val dx = e.rawX - x0
                        speed?.computeCurrentVelocity(1000)
                        val fast = speed?.xVelocity ?: 0f
                        if (abs(dx) > c.width * 0.45f || (abs(fast) > 900 * d && fast * dx > 0 && abs(dx) > dp(24))) away(dx) else back()
                    } else if (!off) c.performClick()
                    done()
                }
                MotionEvent.ACTION_CANCEL -> {
                    c.removeCallbacks(lift); c.isPressed = false
                    if (lifted === c) putDown(c) else if (swiping) back()
                    done()
                }
            }
            return true
        }

        private fun done() { swiping = false; speed?.recycle(); speed = null }
        private fun slide(dx: Float) { c.translationX = dx; c.alpha = (1f - abs(dx) / (c.width * 1.4f)).coerceIn(0.15f, 1f) }
        private fun back() { c.animate().translationX(0f).alpha(1f).setDuration(160).start() }
        private fun away(dx: Float) {
            val to = if (dx > 0) c.width * 1.2f else -c.width * 1.2f
            c.animate().translationX(to).alpha(0f).setDuration(130).withEndAction { if (busy) { c.translationX = 0f; c.alpha = 1f } else host.close(c.key) }.start()
        }
    }

    private var startAt = 0
    private fun pickUp(c: Card) {
        c.isPressed = false
        c.parent.requestDisallowInterceptTouchEvent(true)
        c.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        lifted = c
        startAt = cards.indexOf(c)
        c.animate().cancel()
        c.animate().scaleX(1.05f).scaleY(1.05f).setDuration(120).start()
        c.translationZ = dp(10).toFloat()
    }

    /** Keeps the lifted card under the finger, and gives it the place it is nearest to. */
    private fun follow(c: Card) {
        val at = IntArray(2)
        grid.getLocationOnScreen(at)
        val x = atX - at[0] - grabX; val y = atY - at[1] - grabY
        c.translationX = x - c.left; c.translationY = y - c.top
        val was = cards.indexOf(c)
        var best = was; var least = Float.MAX_VALUE
        for (i in cards.indices) {
            val a = x - grid.slotX(i); val b = y - grid.slotY(i)
            val far = a * a + b * b
            if (far < least) { least = far; best = i }
        }
        if (best == was || was < 0 || grid.isInLayout) return
        grid.glide()
        cards.removeAt(was); cards.add(best, c)
    }

    private var crawling = false
    /** The list moves along while a card is held near its top or end. */
    private fun edge() { if (!crawling) { crawling = true; postOnAnimation(crawl) } }
    private val crawl = object : Runnable {
        override fun run() {
            crawling = false
            if (lifted == null) return
            val at = IntArray(2); scroll.getLocationOnScreen(at)
            val room = dp(70)
            val up = at[1] + room - atY; val down = atY - (at[1] + scroll.height - room)
            val by = if (up > 0) -up else if (down > 0) down else return
            val was = scroll.scrollY
            scroll.scrollBy(0, (by / room * dp(11)).toInt().coerceIn(-dp(14), dp(14)))
            if (scroll.scrollY != was) { crawling = true; postOnAnimation(this) }
        }
    }

    private fun putDown(c: Card) {
        lifted = null
        val to = cards.indexOf(c)
        c.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(170).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction { c.translationZ = 0f }.start()
        val late = waiting
        waiting = null
        // a tab came or went meanwhile, so the places don't match any more and the order stays as it was
        if (late != null && late.map { it.key }.toSet() != cards.map { it.key }.toSet()) { update(late, tabsPill.text.toString()); return }
        if (to != startAt && to >= 0) host.move(startAt, to) else if (late != null) update(late, tabsPill.text.toString())
    }

    // ---------- in and out ----------

    /** With no picture it is the empty card that grows, with the site's icon in the middle, and turns into the page's colour. */
    private inner class Fly(private val pic: Bitmap?, private val mark: Drawable?, private val colour: Int) : View(context) {
        var grown = 0f
        val at = RectF()
        var bend = 0f
        private val path = Path()
        private val to = RectF()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(c: Canvas) {
            path.reset(); path.addRoundRect(at, bend, bend, Path.Direction.CW)
            c.clipPath(path)
            if (pic == null) {
                c.drawColor(blend(look.back, colour, grown))
                val half = d * (20 + 8 * grown)
                mark?.let { it.setBounds((at.centerX() - half).toInt(), (at.centerY() - half).toInt(), (at.centerX() + half).toInt(), (at.centerY() + half).toInt()); it.draw(c) }
                return
            }
            c.drawColor(look.back)
            to.set(at.left, at.top, at.right, at.top + pic.height * (at.width() / pic.width))
            c.drawBitmap(pic, null, to, paint)
        }
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        fun mid(x: Int, y: Int) = (x + (y - x) * f).toInt()
        return Color.rgb(mid(Color.red(a), Color.red(b)), mid(Color.green(a), Color.green(b)), mid(Color.blue(a), Color.blue(b)))
    }

    /** Where a card's picture is, or null when it is off the screen. */
    private fun place(key: Any): Rect? {
        val c = cards.firstOrNull { it.key == key } ?: return null
        if (c.width == 0) return null
        val own = IntArray(2); getLocationInWindow(own)
        val p = IntArray(2); c.pic.getLocationInWindow(p)
        val r = Rect(p[0] - own[0], p[1] - own[1], p[0] - own[0] + c.pic.width, p[1] - own[1] + c.pic.height)
        return if (r.bottom <= dp(52) || r.top >= height) null else r
    }

    private fun run(pic: Bitmap?, small: Rect?, page: Rect, opening: Boolean, mark: Drawable? = null, fresh: Fresh? = null, done: () -> Unit) {
        busy = true
        // the page that was open would show between the fading cards, and then jump to the new one
        val plain = if (fresh != null && !page.isEmpty) View(context).also {
            it.setBackgroundColor(look.back)
            addView(it, 0, LayoutParams(page.width(), page.height()).also { p -> p.leftMargin = page.left; p.topMargin = page.top })
        } else null
        val fly = if ((pic != null || !opening) && small != null && !page.isEmpty) Fly(pic, mark, fresh?.colour ?: look.back).also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) } else null
        fun put(f: Float) {   // 0 is the card, 1 the whole page
            front.alpha = if (opening) ((1f - f) * 1.6f).coerceAtMost(1f) else (1f - f).coerceIn(0f, 1f)
            if (fly == null || small == null) return
            fun mid(a: Int, b: Int) = a + (b - a) * f
            fly.at.set(mid(small.left, page.left), mid(small.top, page.top), mid(small.right, page.right), mid(small.bottom, page.bottom))
            fly.bend = dp(12) * (1f - f)
            fly.grown = f
            fly.invalidate()
        }
        put(if (opening) 1f else 0f)
        ValueAnimator.ofFloat(if (opening) 1f else 0f, if (opening) 0f else 1f).apply {
            duration = if (fly != null) 240L else 140L
            interpolator = PathInterpolator(0.3f, 0f, 0.2f, 1f)
            addUpdateListener { put(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    if (opening) { busy = false; fly?.let { removeView(it) }; done() }
                    else if (fresh != null) {
                        val top = fly ?: plain
                        if (fly != null) plain?.visibility = GONE
                        front.visibility = INVISIBLE
                        pageTop = page.top
                        landed = true
                        var gone = false
                        val go = { if (!gone) { gone = true; land = null; if (top == null) done() else top.animate().alpha(0f).setDuration(160).withEndAction { done() }.start() } }
                        land = go
                        fresh.wait(go)
                    }
                    else if (fly != null) fly.animate().alpha(0f).setDuration(110).withEndAction { done() }.start()   // the page is under it by now
                    else done()
                }
            })
            start()
        }
    }

    /** The page shrinks into its card. Called once, straight after the first [update]. */
    fun enter(pic: Bitmap?, page: Rect, key: Any?) {
        busy = true
        front.alpha = 0f
        viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
                bring(key)
                if (pic != null) cards.firstOrNull { it.key == key }?.let { it.asked = true; it.pic.pic = pic }
                run(pic, key?.let { place(it) }, page, true) { }
                return true
            }
        })
    }

    /** Shown again after a change of colours or of private mode, with no movement. */
    fun appear(key: Any?) {
        viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
                bring(key)
                return true
            }
        })
    }

    /** Scrolls so the tab that is open is in the middle. */
    private fun bring(key: Any?) {
        val c = cards.firstOrNull { it.key == key } ?: return
        scroll.scrollTo(0, (c.top - (scroll.height - c.height) / 2).coerceAtLeast(0))
    }

    /** The card grows into the page, and then [done] takes all this away. With [fresh] it stays until the page has drawn. */
    fun leave(page: Rect, key: Any?, fresh: Fresh?, done: () -> Unit) {
        val c = cards.firstOrNull { it.key == key }
        run(c?.pic?.pic, key?.let { place(it) }, page, false, c?.pic?.empty, fresh, done)
    }

    private companion object { const val HEAD = 40 }
}
