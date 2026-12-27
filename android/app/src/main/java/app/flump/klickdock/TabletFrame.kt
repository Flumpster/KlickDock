package app.flump.klickdock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** The outline of a tablet, from its body size in millimetres as it is held upright. */
class TabletShape(
    val high: Float, val wide: Float,
    val corner: Float,                  // how round the screen's corners are
    val camera: Int = LONG_SIDE,
    val keys: Int = TOGETHER,
    val frame: Int = GRAPHITE            // the colour of the sides and buttons
) {
    companion object {
        /** In the bezel along a long side, so it is at the top when the tablet lies wide. */
        const val LONG_SIDE = 0
        /** In the bezel at the top when held upright. */
        const val SHORT_SIDE = 1
        /** A small notch into the screen along a long side. */
        const val NOTCH = 2
        /** A hole in a corner of a folding phone's inner screen. */
        const val FOLD = 3
        /** How far the side buttons stick out, in millimetres. */
        const val PROUD = 0.8f
        const val GRAPHITE = 0xFF6A6F79.toInt()

        /** Power then volume, both down the right hand side, so both on top when lying wide. */
        const val TOGETHER = 0
        /** Power on the short top edge, volume down the right hand side. */
        const val SPLIT = 1

        val ALL = mapOf(
            "a9p" to TabletShape(257.1f, 168.7f, 5f, frame = 0xFF6D7076.toInt()),
            "a8" to TabletShape(246.8f, 161.9f, 5f, frame = 0xFFA9ACB2.toInt()),
            "s9fe" to TabletShape(254.3f, 165.8f, 6f, frame = 0xFF8F9A96.toInt()),
            "s9" to TabletShape(254.3f, 165.8f, 6f, frame = 0xFF55575C.toInt()),
            "s11u" to TabletShape(326.3f, 208.5f, 6f, NOTCH, frame = 0xFF62656B.toInt()),
            "fold" to TabletShape(155.2f, 150.4f, 7f, FOLD, frame = 0xFF7B8694.toInt()),
            "m10" to TabletShape(251.2f, 158.8f, 5f, keys = SPLIT, frame = 0xFF6F737C.toInt()),
            "air" to TabletShape(245.1f, 154.8f, 5f, keys = SPLIT, frame = 0xFF8B8E96.toInt()),
            "hp9" to TabletShape(278.3f, 180.1f, 6f, keys = SPLIT, frame = 0xFF7A7F88.toInt()),
            "op2" to TabletShape(268.7f, 195.1f, 7f, keys = SPLIT, frame = 0xFF81848A.toInt()),
            "mi6" to TabletShape(253.95f, 165.18f, 6f, keys = SPLIT, frame = 0xFF7D93A8.toInt()),
            "a9" to TabletShape(211f, 124.7f, 4f, SHORT_SIDE, frame = 0xFF6D7076.toInt())
        )
    }
}

/**
 * A tablet body with a clear middle, turned with the screen. [unit] is pixels for each millimetre,
 * [side] and [end] the bezels in pixels beside and above the screen as held upright.
 */
class TabletFrame(c: Context, private val shape: TabletShape, private val unit: Float, private val side: Float, private val end: Float) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        c.save()
        // everything is drawn upright, and turned so the right hand side comes to the top when lying wide
        val lying = width > height
        if (lying) { c.translate(0f, height.toFloat()); c.rotate(-90f) }
        val w = (if (lying) height else width).toFloat()
        val h = (if (lying) width else height).toFloat()
        val proud = TabletShape.PROUD * unit
        val body = RectF(proud, proud, w - proud, h - proud)
        val screen = RectF(proud + side, proud + end, w - proud - side, h - proud - end)
        val inner = shape.corner * unit
        val outer = inner + min(side, end)

        // power and volume, on the body first so it covers their inner half
        paint.style = Paint.Style.FILL
        paint.color = shape.frame
        fun key(from: Float, long: Float) =
            c.drawRoundRect(RectF(body.right - proud, body.top + from * unit, body.right + proud, body.top + (from + long) * unit), proud, proud, paint)
        if (shape.keys == TabletShape.SPLIT) {
            // as measured on the Xiaomi Pad 6
            key(29.5f, 20f)
            c.drawRoundRect(RectF(body.right - 23.5f * unit, body.top - proud, body.right - 13.5f * unit, body.top + proud), proud, proud, paint)
        } else {
            key(16f, 11f)
            key(31f, 20f)
        }

        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRoundRect(body, outer, outer, Path.Direction.CW)
        path.addRoundRect(screen, inner, inner, Path.Direction.CW)
        paint.color = BODY
        c.drawPath(path, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.9f * unit
        paint.color = shape.frame
        val edge = paint.strokeWidth / 2f
        c.drawRoundRect(RectF(body.left + edge, body.top + edge, body.right - edge, body.bottom - edge), outer - edge, outer - edge, paint)

        paint.style = Paint.Style.FILL
        var x = body.right - side / 2f
        var y = h / 2f
        when (shape.camera) {
            TabletShape.SHORT_SIDE -> { x = w / 2f; y = body.top + end / 2f }
            TabletShape.NOTCH -> {
                x = screen.right - 1.8f * unit
                paint.color = BODY
                c.drawRoundRect(RectF(screen.right - 4f * unit, y - 3.5f * unit, screen.right + 2f * unit, y + 3.5f * unit), 3f * unit, 3f * unit, paint)
            }
            TabletShape.FOLD -> {
                x = screen.right - 9f * unit
                y = screen.top + 6f * unit
                paint.color = BODY
                c.drawCircle(x, y, 2.2f * unit, paint)
            }
        }
        paint.color = LENS
        c.drawCircle(x, y, 1.1f * unit, paint)
        // a real lens is all but black, with a small glint off its coating
        paint.color = GLINT
        c.drawCircle(x - 0.35f * unit, y - 0.35f * unit, 0.25f * unit, paint)
        c.restore()
    }

    private fun min(a: Float, b: Float): Float = if (a < b) a else b

    private companion object {
        const val BODY = 0xFF0B0C0E.toInt()
        const val LENS = 0xFF08090D.toInt()
        const val GLINT = 0x66505C8C
    }
}
