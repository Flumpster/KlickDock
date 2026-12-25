package app.flump.klickdock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/** A dot under each finger and a short fading line behind it. It only draws, touches carry on to what's underneath. */
class TouchView(context: Context) : View(context) {
    private class Dot(val x: Float, val y: Float, val at: Long, val starts: Boolean)

    private val trails = HashMap<Int, ArrayList<Dot>>()
    private val done = ArrayList<ArrayList<Dot>>()
    private val down = HashSet<Int>()
    private val dp = resources.displayMetrics.density
    private val fade = 900L

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 5 * dp; color = 0xFFFF3D7F.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FF3D7F.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0xFFFFFFFF.toInt() }

    fun touch(ev: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        val at = IntArray(2).also { getLocationOnScreen(it) }
        // where the window sits on the screen, in case it doesn't start at the top corner
        val dx = ev.rawX - ev.x - at[0]
        val dy = ev.rawY - ev.y - at[1]
        fun add(i: Int, starts: Boolean) {
            val id = ev.getPointerId(i)
            if (starts) { trails.remove(id)?.let { done.add(it) }; down.add(id) }
            trails.getOrPut(id) { ArrayList() }.add(Dot(ev.getX(i) + dx, ev.getY(i) + dy, now, starts))
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> add(ev.actionIndex, true)
            MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) add(i, false)
            MotionEvent.ACTION_POINTER_UP -> down.remove(ev.getPointerId(ev.actionIndex))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> down.clear()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        var more = false
        fun trail(t: ArrayList<Dot>) {
            for (i in 1 until t.size) {
                val age = now - t[i].at
                if (age >= fade || t[i].starts) continue
                line.alpha = (220 * (fade - age) / fade).toInt()
                canvas.drawLine(t[i - 1].x, t[i - 1].y, t[i].x, t[i].y, line)
                more = true
            }
        }
        done.forEach { trail(it) }
        done.removeAll { it.isEmpty() || now - it.last().at >= fade }
        val old = ArrayList<Int>()
        for ((id, t) in trails) {
            trail(t)
            val last = t.lastOrNull() ?: continue
            if (id in down) {
                canvas.drawCircle(last.x, last.y, 22 * dp, fill)
                canvas.drawCircle(last.x, last.y, 22 * dp, ring)
                while (t.size > 1 && now - t[0].at >= fade) t.removeAt(0)
            } else if (now - last.at >= fade) old.add(id) else more = true
        }
        old.forEach { trails.remove(it) }
        if (more) postInvalidateOnAnimation()
    }
}
