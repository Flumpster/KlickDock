package app.flump.klickdock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * A dot under each finger, with a line following it that stays for the whole drag and fades once the finger lifts.
 * A finger held still gets a ring that fills up, and a tap lingers for a moment. It only draws, touches carry on underneath.
 */
class TouchView(context: Context) : View(context) {
    private class Trail {
        val path = Path()
        var x = 0f
        var y = 0f
        var restX = 0f
        var restY = 0f
        var restAt = 0L
        var liftedAt = 0L
    }

    private val down = HashMap<Int, Trail>()
    private val done = ArrayList<Trail>()
    private val dp = resources.displayMetrics.density
    private val fade = 900L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val hold = ViewConfiguration.getLongPressTimeout().toLong()
    private val box = RectF()

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 5 * dp; color = 0xFFFF3D7F.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FF3D7F.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0xFFFFFFFF.toInt() }

    private fun lift(id: Int) {
        val t = down.remove(id) ?: return
        t.liftedAt = SystemClock.uptimeMillis()
        done.add(t)
    }

    fun touch(ev: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        val at = IntArray(2).also { getLocationOnScreen(it) }
        // where the window sits on the screen, in case it doesn't start at the top corner
        val dx = ev.rawX - ev.x - at[0]
        val dy = ev.rawY - ev.y - at[1]
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                val id = ev.getPointerId(i)
                lift(id)
                down[id] = Trail().apply {
                    x = ev.getX(i) + dx
                    y = ev.getY(i) + dy
                    restX = x
                    restY = y
                    restAt = now
                    path.moveTo(x, y)
                }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) {
                val t = down[ev.getPointerId(i)] ?: continue
                t.x = ev.getX(i) + dx
                t.y = ev.getY(i) + dy
                t.path.lineTo(t.x, t.y)
                if (kotlin.math.hypot(t.x - t.restX, t.y - t.restY) > slop) {
                    t.restX = t.x
                    t.restY = t.y
                    t.restAt = now
                }
            }
            MotionEvent.ACTION_POINTER_UP -> lift(ev.getPointerId(ev.actionIndex))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> down.keys.toList().forEach { lift(it) }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var more = false
        done.removeAll { now - it.liftedAt >= fade }
        for (t in done) {
            val left = 1f - (now - t.liftedAt).toFloat() / fade
            line.alpha = (220 * left).toInt()
            canvas.drawPath(t.path, line)
            canvas.drawCircle(t.x, t.y, (22 + 14 * (1f - left)) * dp, line)
            more = true
        }
        for (t in down.values) {
            line.alpha = 220
            canvas.drawPath(t.path, line)
            canvas.drawCircle(t.x, t.y, 22 * dp, fill)
            canvas.drawCircle(t.x, t.y, 22 * dp, ring)
            val part = ((now - t.restAt).toFloat() / hold).coerceIn(0f, 1f)
            if (part > 0.25f) {   // not for an ordinary tap or a moving finger
                val r = 31 * dp
                box.set(t.x - r, t.y - r, t.x + r, t.y + r)
                canvas.drawArc(box, -90f, 360 * part, false, line)
            }
            if (part < 1f) more = true
        }
        if (more) postInvalidateOnAnimation()
    }
}
