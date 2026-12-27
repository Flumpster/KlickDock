package app.flump.klickdock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * The outline of a phone, drawn round the screen being tried. Each one is worked out from the phone's body size
 * in millimetres, so the bezels and chin come out as they are on the real thing.
 */
class PhoneShape(
    val high: Float, val wide: Float,   // the body
    val corner: Float,                  // how round the screen's corners are
    val drop: Boolean,                  // a teardrop notch, otherwise a punch hole
    val even: Boolean = false,          // the same bezel above and below, otherwise the rest goes into the chin
    val keys: Int = VOLUME_FIRST,
    val frame: Int = GRAPHITE            // the colour of the sides and buttons
) {
    companion object {
        const val VOLUME_FIRST = 0
        const val POWER_FIRST = 1
        /** Samsung's buttons on a raised part of the side. */
        const val ISLAND = 2
        /** How far the side buttons stick out, in millimetres. */
        const val PROUD = 0.7f
        const val GRAPHITE = 0xFF6A6F79.toInt()

        val ALL = mapOf(
            "a15" to PhoneShape(160.1f, 76.8f, 5f, true, keys = ISLAND, frame = 0xFF7F90B0.toInt()),
            "a16" to PhoneShape(164.4f, 77.9f, 5f, true, keys = ISLAND, frame = 0xFF8C9097.toInt()),
            "a07" to PhoneShape(167.4f, 77.4f, 4.5f, true, keys = ISLAND, frame = 0xFF47666A.toInt()),
            "r13c" to PhoneShape(168f, 78f, 5f, true, frame = 0xFF39486E.toInt()),
            "r14c" to PhoneShape(171.9f, 77.8f, 5.5f, true, frame = 0xFF4A6494.toInt()),
            "rn13" to PhoneShape(161.1f, 75f, 6f, false, frame = 0xFF5A5E68.toInt()),
            "t4x" to PhoneShape(165.7f, 76.3f, 6f, false, frame = 0xFF46668C.toInt()),
            "a3p" to PhoneShape(165.8f, 76.1f, 6f, false, frame = 0xFF766894.toInt()),
            "ce4" to PhoneShape(162.5f, 75.3f, 6f, false, frame = 0xFF6E8F7E.toInt()),
            "n6" to PhoneShape(162.5f, 77.5f, 8f, false, even = true, frame = 0xFFA2A4A9.toInt()),
            "e60" to PhoneShape(161.2f, 73f, 8f, false, frame = 0xFF55657A.toInt()),
            "s24u" to PhoneShape(162.3f, 79f, 1.5f, false, even = true, frame = 0xFF95918B.toInt()),
            "s26u" to PhoneShape(163.6f, 78.1f, 6f, false, even = true, frame = 0xFF807A99.toInt()),
            "p10" to PhoneShape(152.8f, 72f, 7.5f, false, even = true, keys = POWER_FIRST, frame = 0xFF5E6AAE.toInt())
        )
    }
}

/** A phone body with a clear middle. [unit] is pixels for each millimetre, the rest are pixels. */
class PhoneFrame(
    c: Context, private val shape: PhoneShape, private val unit: Float,
    private val screenW: Float, private val screenH: Float, private val above: Float, private val below: Float
) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val side = (width - screenW) / 2f
        val proud = PhoneShape.PROUD * unit
        val body = RectF(proud, 0f, width - proud, above + screenH + below)
        val screen = RectF(side, above, side + screenW, above + screenH)
        val inner = shape.corner * unit
        val outer = inner + (side - proud)

        // the buttons go on first so the body covers their inner half
        paint.style = Paint.Style.FILL
        paint.color = shape.frame
        fun key(from: Float, to: Float, out: Float) =
            c.drawRoundRect(RectF(body.right - proud, body.height() * from, body.right + out, body.height() * to), out, out, paint)
        when (shape.keys) {
            PhoneShape.POWER_FIRST -> { key(0.22f, 0.29f, proud); key(0.33f, 0.46f, proud) }
            PhoneShape.ISLAND -> { key(0.125f, 0.47f, proud * 0.5f); key(0.165f, 0.29f, proud); key(0.34f, 0.43f, proud) }
            else -> { key(0.21f, 0.34f, proud); key(0.38f, 0.45f, proud) }
        }

        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRoundRect(body, outer, outer, Path.Direction.CW)
        path.addRoundRect(screen, inner, inner, Path.Direction.CW)
        paint.color = BODY
        c.drawPath(path, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.7f * unit
        paint.color = shape.frame
        val edge = paint.strokeWidth / 2f
        c.drawRoundRect(RectF(body.left + edge, body.top + edge, body.right - edge, body.bottom - edge), outer - edge, outer - edge, paint)

        // the front camera
        paint.style = Paint.Style.FILL
        paint.color = BLACK
        val mid = width / 2f
        if (shape.drop) {
            val half = 2.6f * unit
            val deep = 4.6f * unit
            val flare = 1.3f * unit
            path.reset()
            path.fillType = Path.FillType.WINDING
            path.moveTo(mid - half - flare, screen.top - 1f)
            path.quadTo(mid - half, screen.top, mid - half, screen.top + flare)
            path.cubicTo(mid - half, screen.top + deep * 1.25f, mid + half, screen.top + deep * 1.25f, mid + half, screen.top + flare)
            path.quadTo(mid + half, screen.top, mid + half + flare, screen.top - 1f)
            path.close()
            c.drawPath(path, paint)
        }
        val at = screen.top + if (shape.drop) 2.4f * unit else 3.5f * unit
        if (!shape.drop) c.drawCircle(mid, at, 1.9f * unit, paint)
        paint.color = LENS
        c.drawCircle(mid, at, 0.8f * unit, paint)
        // a real lens is all but black, with a small glint off its coating
        paint.color = GLINT
        c.drawCircle(mid - 0.25f * unit, at - 0.25f * unit, 0.2f * unit, paint)
    }

    private companion object {
        const val BODY = 0xFF0B0C0E.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val LENS = 0xFF08090D.toInt()
        const val GLINT = 0x66505C8C
    }
}
