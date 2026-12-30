package app.flump.klickdock

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Wallpapers drawn on the spot, so they take next to no room and stay sharp on any screen. */
object Wallpapers {
    private const val SIDE = 1600f

    private fun rgb(hex: Int, alpha: Int = 255) = (alpha shl 24) or hex

    private class Tone(val deep: Int, val bright: Int, val rim: Int)

    private val TONES = listOf(
        Tone(0x783406, 0xFFC228, 0xFFD660), Tone(0x142C86, 0x4A7CFF, 0xA8C2FF), Tone(0x7A2408, 0xFF8A3D, 0xFFC08A),
        Tone(0x3A1670, 0x9C5CE8, 0xD4B0FF), Tone(0x0C5240, 0x4CD6A0, 0xB4FFDE), Tone(0x6E1424, 0xEF5B5B, 0xFFB0A8)
    )

    /** A background: far corner, near corner, then the plain shapes, their shade and their edges. */
    private class Back(val low: Int, val high: Int, val mid: Int, val shade: Int, val edge: Int)

    private val BACKS = listOf(
        Back(0x040A16, 0x0E2C42, 0x18465C, 0x0A1C30, 0x4696AA), Back(0x031311, 0x0C3A3A, 0x17605A, 0x08231F, 0x46AAA0),
        Back(0x0D0818, 0x2A1748, 0x45287A, 0x170E2C, 0x8C6CC8), Back(0x140711, 0x3A1430, 0x642A55, 0x240C1E, 0xB46496),
        Back(0x06110A, 0x143522, 0x22603E, 0x0C2014, 0x5AAA78), Back(0x0A0D12, 0x232C3A, 0x3A4A60, 0x141A24, 0x7890B0),
        Back(0x070A1E, 0x182260, 0x2A3C90, 0x0E1436, 0x6478D0), Back(0x140A06, 0x38200F, 0x603A1E, 0x22120A, 0xB48250)
    )

    /** The canvas, a brush, and numbers that look random but come out the same every time for one wallpaper. */
    private class Art(val c: Canvas, seed: Int, val tone: Tone, val back: Back) {
        private var state = (seed * 7919 + 101) and 0x7fffffff
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

        fun r(lo: Float, hi: Float): Float {
            state = (state * 1103515245 + 12345) and 0x7fffffff
            return lo + (hi - lo) * ((state shr 8) % 10000) / 10000f
        }

        private fun flat(colour: Int): Paint = paint.also { it.shader = null; it.color = colour; it.style = Paint.Style.FILL }

        private fun shaded(s: Shader): Paint = paint.also { it.color = -1; it.shader = s; it.style = Paint.Style.FILL }

        fun line(colour: Int, width: Float): Paint = flat(colour).also { it.style = Paint.Style.STROKE; it.strokeWidth = width }

        fun lin(x0: Float, y0: Float, x1: Float, y1: Float, colours: IntArray, places: FloatArray? = null) =
            shaded(LinearGradient(x0, y0, x1, y1, colours, places, Shader.TileMode.CLAMP))

        fun rad(x: Float, y: Float, radius: Float, colours: IntArray, places: FloatArray? = null) =
            shaded(RadialGradient(x, y, radius, colours, places, Shader.TileMode.CLAMP))

        fun fill(colour: Int): Paint = flat(colour)

        fun glow(x: Float, y: Float, radius: Float, hex: Int, alpha: Int) =
            c.drawCircle(x, y, radius, rad(x, y, radius, intArrayOf(rgb(hex, alpha), rgb(hex, 0))))
    }

    private fun path(points: List<Pair<Float, Float>>, close: Boolean = true) = Path().also {
        points.forEachIndexed { i, p -> if (i == 0) it.moveTo(p.first, p.second) else it.lineTo(p.first, p.second) }
        if (close) it.close()
    }

    private fun at(x: Float, y: Float) = x to y

    /** A wide ring of light round one of the bottom corners. */
    private fun arcs(a: Art) {
        val t = a.tone
        val b = a.back
        val left = a.r(0f, 2f).toInt() == 1
        val x0 = if (left) -120f else 1728f
        val y0 = if (left) 1720f else 1808f
        val d = 1020f + a.r(-80f, 80f) - 500

        fun band(from: Float, width: Float, inside: Int, outside: Int) {
            val ring = Path()
            ring.addCircle(x0, y0, from + width, Path.Direction.CW)
            ring.addCircle(x0, y0, from, Path.Direction.CCW)
            a.c.drawPath(ring, a.rad(x0, y0, from + width, intArrayOf(rgb(inside), rgb(inside), rgb(outside)), floatArrayOf(0f, from / (from + width), 1f)))
        }

        fun rim(radius: Float, colour: Int, width: Float) = a.c.drawCircle(x0, y0, radius, a.line(colour, width))

        band(d - 260, 260f, 0x03070F, b.shade)
        rim(d, rgb(t.bright, 230), 4f)
        band(d, 270f, t.deep, t.bright)
        rim(d + 270, rgb(t.rim), 4f)
        rim(d + 40, rgb(t.bright, 180), 14f)
        band(d + 270, 230f, 0x040912, b.shade)
        rim(d + 455, rgb(t.bright, 210), 9f)
        band(d + 500, 260f, 0x071424, b.mid)
        rim(d + 760, rgb(b.edge, 200), 4f)
    }

    /** Rounded shapes drifting up from the bottom. */
    private fun blobs(a: Art) {
        val t = a.tone
        val b = a.back
        class Blob(val x: Float, val y: Float, val size: Float, val from: Int, val to: Int)
        val blobs = listOf(
            Blob(a.r(1050f, 1200f), a.r(850f, 980f), a.r(300f, 360f), b.mid, b.shade),
            Blob(a.r(520f, 680f), a.r(1400f, 1520f), a.r(330f, 400f), t.deep, b.shade),
            Blob(a.r(900f, 1050f), a.r(1230f, 1350f), a.r(250f, 300f), t.bright, t.deep)
        )
        for (blob in blobs) {
            val points = List(7) { k ->
                val angle = k * 2 * PI.toFloat() / 7
                val reach = blob.size * a.r(.65f, 1.3f)
                at(blob.x + reach * cos(angle), blob.y + reach * sin(angle))
            }
            // curves through the middles of the edges, so there are no corners
            val shape = Path()
            shape.moveTo((points[6].first + points[0].first) / 2, (points[6].second + points[0].second) / 2)
            points.forEachIndexed { i, p ->
                val next = points[(i + 1) % points.size]
                shape.quadTo(p.first, p.second, (p.first + next.first) / 2, (p.second + next.second) / 2)
            }
            shape.close()
            a.c.drawPath(shape, a.lin(blob.x - blob.size, blob.y - blob.size, blob.x + blob.size * .6f, blob.y + blob.size, intArrayOf(rgb(blob.from, 240), rgb(blob.to, 240))))
            a.c.drawPath(shape, a.line(rgb(if (blob.from == t.bright) t.rim else b.edge, 190), 4f))
        }
    }

    private fun waves(a: Art) {
        val t = a.tone
        val b = a.back
        val base = a.r(850f, 980f)
        for (i in 0 until 6) {
            val y = base + i * 150
            val amp = a.r(70f, 150f)
            val phase = a.r(0f, 6.28f)
            val often = a.r(.0032f, .0052f)
            val points = (-20..1640 step 20).map { x -> at(x.toFloat(), y + amp * sin(phase + x * often)) }
            val main = i == 2
            a.c.drawPath(
                path(points + listOf(at(1660f, 1700f), at(-60f, 1700f))),
                a.lin(0f, y - amp, 0f, y + 420,
                    intArrayOf(rgb(if (main) t.bright else b.mid), rgb(if (main) t.deep else b.shade), rgb(b.low)),
                    floatArrayOf(0f, if (main) .55f else .4f, 1f))
            )
            a.c.drawPath(path(points, false), a.line(rgb(if (main) t.rim else if (i == 4) t.bright else b.edge, if (main) 235 else 150), if (main) 5f else 3f))
        }
    }

    private fun spheres(a: Art) {
        val t = a.tone
        class Ball(val x: Float, val y: Float, val size: Float, val colour: Int, val shade: Int)
        val balls = listOf(
            Ball(a.r(1080f, 1180f), a.r(720f, 860f), a.r(150f, 190f), a.back.mid, 0x081626),
            Ball(a.r(830f, 960f), a.r(1180f, 1300f), a.r(300f, 360f), t.bright, t.deep),
            Ball(a.r(500f, 600f), a.r(1330f, 1460f), a.r(130f, 170f), t.deep, 0x081626)
        )
        for (ball in balls) {
            val s = ball.size
            a.glow(ball.x, ball.y, s * 1.8f, ball.colour, 70)
            val shine = if (ball.colour == t.bright) t.rim else a.back.edge
            a.c.drawCircle(ball.x, ball.y, s, a.rad(ball.x - s * .35f, ball.y - s * .4f, s * 1.5f, intArrayOf(rgb(shine), rgb(ball.colour), rgb(ball.shade)), floatArrayOf(0f, .25f, 1f)))
        }
    }

    /** Great sweeping crescents from the bottom corner up to the far side. */
    private fun swoosh(a: Art) {
        val t = a.tone
        val b = a.back
        val base = a.r(820f, 960f)
        class Sweep(val from: Int, val to: Int, val off: Float, val thick: Float)
        listOf(Sweep(b.mid, b.shade, 0f, 210f), Sweep(t.bright, t.deep, 200f, 170f), Sweep(t.deep, b.shade, 390f, 240f)).forEachIndexed { i, s ->
            val y0 = 1500 + s.off * .5f
            val y1 = base + s.off
            val bend = y0 + a.r(-40f, 60f)
            val reach = a.r(850f, 1000f)
            val dip = y1 + a.r(150f, 300f)
            val shape = Path()
            shape.moveTo(-60f, y0)
            shape.cubicTo(520f, bend, reach, dip, 1660f, y1 - 260)
            shape.lineTo(1660f, y1 - 260 + s.thick)
            shape.cubicTo(1100f, y1 + 330 + s.thick * .5f, 600f, y0 + s.thick * 1.4f, -60f, y0 + s.thick * .5f)
            shape.close()
            a.c.drawPath(shape, a.lin(200f, y0, 1400f, y1, intArrayOf(rgb(s.to), rgb(s.from))))
            val edge = Path().also { it.moveTo(-60f, y0); it.cubicTo(520f, y0 + 10, 930f, y1 + 220, 1660f, y1 - 260) }
            a.c.drawPath(edge, a.line(rgb(if (i == 1) t.rim else b.edge, if (i == 1) 220 else 130), 4f))
        }
    }

    private fun swirl(a: Art) {
        val t = a.tone
        val b = a.back
        val ox = a.r(950f, 1060f)
        val oy = a.r(1180f, 1300f)
        val turn = a.r(0f, 6.28f)
        val hand = if (a.r(0f, 1f) < .5f) 1 else -1
        a.glow(ox, oy, 500f, t.deep, 150)
        listOf(t.bright to t.deep, b.mid to 0x0E2C42, t.deep to b.shade).forEachIndexed { arm, colours ->
            val outer = mutableListOf<Pair<Float, Float>>()
            val inner = mutableListOf<Pair<Float, Float>>()
            for (i in 0..60) {
                val along = i / 60f
                val angle = turn + arm * 2 * PI.toFloat() / 3 + hand * along * 3.6f
                val out = 30 + 560 * along
                val wide = 150 * max(0f, sin(PI.toFloat() * along)).pow(.8f)
                outer.add(at(ox + (out + wide / 2) * cos(angle), oy + (out + wide / 2) * sin(angle)))
                inner.add(at(ox + (out - wide / 2) * cos(angle), oy + (out - wide / 2) * sin(angle)))
            }
            a.c.drawPath(path(outer + inner.asReversed()), a.rad(ox, oy, 620f, intArrayOf(rgb(colours.first), rgb(colours.second, 200))))
            a.c.drawPath(path(outer, false), a.line(rgb(if (arm == 0) t.rim else b.edge, if (arm == 0) 210 else 120), 3f))
        }
    }

    private fun ribbons(a: Art) {
        val t = a.tone
        for (i in 0 until 4) {
            val y0 = a.r(1000f, 1500f)
            val y1 = a.r(850f, 1350f)
            val one = a.r(800f, 1600f)
            val two = a.r(700f, 1500f)
            val thick = a.r(100f, 200f)
            val hot = i == 1 || i == 3
            val top = Path().also { it.moveTo(-60f, y0); it.cubicTo(500f, one, 1100f, two, 1660f, y1) }
            val whole = Path(top).also {
                it.lineTo(1660f, y1 + thick * .4f)
                it.cubicTo(1100f, two + thick * 1.5f, 500f, one + thick, -60f, y0 + thick)
                it.close()
            }
            val ends = rgb(if (hot) t.deep else a.back.shade, 230)
            a.c.drawPath(whole, a.lin(0f, 0f, 1600f, 0f, intArrayOf(ends, rgb(if (hot) t.bright else a.back.mid, 220), ends), floatArrayOf(0f, .5f, 1f)))
            a.c.drawPath(top, a.line(rgb(if (hot) t.rim else a.back.edge, 230), 4f))
        }
    }

    /** Soft layers stacked into the bottom right corner. */
    private fun folds(a: Art) {
        val t = a.tone
        val b = a.back
        listOf(b.mid to b.shade, t.deep to b.shade, t.bright to t.deep, 0x0E2C42 to 0x050C18).forEachIndexed { i, colours ->
            val x = 330 + i * 190 + a.r(-60f, 60f)
            val y = 700 + i * 190 + a.r(-60f, 60f)
            val lean = x + a.r(0f, 200f)
            val reach = a.r(850f, 1050f)
            val dip = y + a.r(150f, 300f)
            val shape = Path()
            shape.moveTo(x - 200, 1700f)
            shape.cubicTo(lean, 1300f + i * 80, reach, dip, 1660f, y)
            shape.lineTo(1660f, 1700f)
            shape.close()
            a.c.drawPath(shape, a.lin(x, 1600f, 1600f, y, intArrayOf(rgb(colours.second), rgb(colours.first))))
            val edge = Path().also { it.moveTo(x - 200, 1700f); it.cubicTo(x + 100, 1300f + i * 80, 950f, y + 220, 1660f, y) }
            a.c.drawPath(edge, a.line(rgb(if (i == 2) t.rim else b.edge, if (i == 2) 200 else 110), 4f))
        }
    }

    private val STYLES: List<(Art) -> Unit> = listOf(::arcs, ::blobs, ::waves, ::spheres, ::swoosh, ::swirl, ::ribbons, ::folds)

    /** Fills [w] by [h] with wallpaper [which], each number its own shapes and colours, kept low and clear of the top left. */
    fun draw(c: Canvas, w: Float, h: Float, which: Int) {
        val back = BACKS[(which * 3 + which / 8).mod(BACKS.size)]
        val art = Art(c, which, TONES[which.mod(TONES.size)], back)
        val grow = max(w, h) / SIDE
        c.save()
        c.translate((w - SIDE * grow) / 2, (h - SIDE * grow) / 2)
        c.scale(grow, grow)
        c.drawPaint(art.lin(0f, SIDE, SIDE, 0f, intArrayOf(rgb(back.low), rgb(back.high))))
        STYLES[which.mod(STYLES.size)](art)
        c.restore()
    }
}
