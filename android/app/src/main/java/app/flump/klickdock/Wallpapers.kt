package app.flump.klickdock

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Wallpapers drawn on the spot, so they take next to no room and stay sharp on any screen. */
object Wallpapers {
    private const val SIDE = 1600f

    private fun rgb(hex: Int, alpha: Int = 255) = (alpha shl 24) or hex

    private class Tone(val deep: Int, val bright: Int, val rim: Int)

    private val TONES = listOf(
        Tone(0x783406, 0xFFC228, 0xFFD660), Tone(0x142C86, 0x4A7CFF, 0xA8C2FF), Tone(0x7A2408, 0xFF8A3D, 0xFFC08A),
        Tone(0x3A1670, 0x9C5CE8, 0xD4B0FF), Tone(0x0C5240, 0x4CD6A0, 0xB4FFDE), Tone(0x6E1424, 0xEF5B5B, 0xFFB0A8)
    )

    /** The canvas, a brush, and numbers that look random but come out the same every time for one wallpaper. */
    private class Art(val c: Canvas, seed: Int, val tone: Tone) {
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

    /** Bands of light round a corner, or straight across. */
    private fun bands(a: Art, straight: Boolean) {
        val t = a.tone
        var dx = 0f
        var dy = 0f
        val x0: Float
        val y0: Float
        if (straight) {
            val degrees = if (a.r(0f, 1f) < .5f) a.r(-60f, -30f) else a.r(-150f, -120f)
            val angle = degrees * PI.toFloat() / 180
            dx = cos(angle)
            dy = sin(angle)
            x0 = 800 - dx * 950
            y0 = 800 - dy * 950
        } else {
            val corner = listOf(1728f to 1808f, -120f to 1720f, 1760f to -160f)[a.r(0f, 3f).toInt()]
            x0 = corner.first
            y0 = corner.second
        }
        val edge = (if (straight) 950f else 1020f) + a.r(-80f, 80f)

        fun across(d: Float) = path(listOf(
            (x0 + dx * d - dy * 3000) to (y0 + dy * d + dx * 3000),
            (x0 + dx * d + dy * 3000) to (y0 + dy * d - dx * 3000)
        ), false)

        fun band(d: Float, w: Float, from: Int, to: Int) {
            val colours = intArrayOf(rgb(from), rgb(to))
            if (straight) {
                val shape = path(listOf(
                    (x0 + dx * d - dy * 3000) to (y0 + dy * d + dx * 3000),
                    (x0 + dx * (d + w) - dy * 3000) to (y0 + dy * (d + w) + dx * 3000),
                    (x0 + dx * (d + w) + dy * 3000) to (y0 + dy * (d + w) - dx * 3000),
                    (x0 + dx * d + dy * 3000) to (y0 + dy * d - dx * 3000)
                ))
                a.c.drawPath(shape, a.lin(x0 + dx * d, y0 + dy * d, x0 + dx * (d + w), y0 + dy * (d + w), colours))
            } else {
                val ring = Path()
                ring.addCircle(x0, y0, d + w, Path.Direction.CW)
                ring.addCircle(x0, y0, d, Path.Direction.CCW)
                a.c.drawPath(ring, a.rad(x0, y0, d + w, intArrayOf(rgb(from), rgb(from), rgb(to)), floatArrayOf(0f, d / (d + w), 1f)))
            }
        }

        fun rim(d: Float, colour: Int, width: Float) {
            if (straight) a.c.drawPath(across(d), a.line(colour, width)) else a.c.drawCircle(x0, y0, d, a.line(colour, width))
        }

        val d = edge - 500
        band(d - 260, 260f, 0x03070F, 0x0D1E32)
        rim(d, rgb(t.bright, 230), 4f)
        band(d, 270f, t.deep, t.bright)
        rim(d + 270, rgb(t.rim), 4f)
        rim(d + 40, rgb(t.bright, 180), 14f)
        band(d + 270, 230f, 0x040912, 0x10283E)
        rim(d + 455, rgb(t.bright, 210), 9f)
        band(d + 500, 260f, 0x071424, 0x18465C)
        rim(d + 760, rgb(0x4696AA, 200), 4f)
    }

    private fun waves(a: Art) {
        val t = a.tone
        val base = a.r(650f, 800f)
        for (i in 0 until 6) {
            val y = base + i * 150
            val amp = a.r(70f, 150f)
            val phase = a.r(0f, 6.28f)
            val often = a.r(.0032f, .0052f)
            val points = (-20..1640 step 20).map { x -> x.toFloat() to y + amp * sin(phase + x * often) }
            val main = i == 2
            a.c.drawPath(
                path(points + listOf(1660f to 1700f, -60f to 1700f)),
                a.lin(0f, y - amp, 0f, y + 420,
                    intArrayOf(rgb(if (main) t.bright else 0x18465C), rgb(if (main) t.deep else 0x0A1C30), rgb(0x040A16)),
                    floatArrayOf(0f, if (main) .55f else .4f, 1f))
            )
            a.c.drawPath(path(points, false), a.line(rgb(if (main) t.rim else if (i == 4) t.bright else 0x4696AA, if (main) 235 else 150), if (main) 5f else 3f))
        }
        val x = a.r(560f, 1040f)
        val y = a.r(230f, 420f)
        a.glow(x, y, 300f, t.bright, 70)
    }

    private fun hexes(a: Art) {
        val t = a.tone
        val size = a.r(78f, 104f)
        val wide = size * sqrt(3f)
        val fx = a.r(550f, 1050f)
        val fy = a.r(850f, 1200f)
        for (row in 0 until (SIDE / (size * 1.5f)).toInt() + 2) {
            for (col in 0 until (SIDE / wide).toInt() + 2) {
                val x = col * wide + (row % 2) * wide / 2
                val y = row * size * 1.5f
                val near = max(0f, 1 - hypot(x - fx, y - fy) / 700)
                val pick = a.r(0f, 1f)
                val shape = path((0 until 6).map { k ->
                    val angle = (PI / 6 + k * PI / 3).toFloat()
                    (x + (size - 7) * cos(angle)) to (y + (size - 7) * sin(angle))
                })
                if (pick < near * .45f) {
                    a.c.drawPath(shape, a.lin(x, y - size, x, y + size, intArrayOf(rgb(t.bright), rgb(t.deep))))
                    a.c.drawPath(shape, a.line(rgb(t.rim, 230), 3f))
                } else {
                    a.c.drawPath(shape, a.fill(rgb(0x18465C, (20 + 70 * pick).toInt())))
                    a.c.drawPath(shape, a.line(rgb(t.bright, (20 + 120 * near).toInt()), 2f))
                }
            }
        }
    }

    private fun peaks(a: Art) {
        val t = a.tone
        val mx = a.r(580f, 1020f)
        val my = a.r(420f, 560f)
        a.glow(mx, my, 430f, t.bright, 110)
        a.c.drawCircle(mx, my, 115f, a.lin(mx, my - 120, mx, my + 120, intArrayOf(rgb(t.rim), rgb(t.bright))))
        val shades = listOf(0x1C4A66 to 0x0E2438, t.deep to 0x0A1626, 0x0B1C30 to 0x050C18, 0x060F1E to 0x02060D)
        shades.forEachIndexed { i, shade ->
            val y = 800f + i * 180
            val points = mutableListOf(-60f to y + a.r(-40f, 80f))
            var x = -60f
            var high = true
            while (x < 1660) {
                x += a.r(110f, 230f)
                points.add(x to if (high) y - a.r(80f, 230f) else y + a.r(0f, 70f))
                high = !high
            }
            a.c.drawPath(path(points + listOf(1700f to 1700f, -100f to 1700f)), a.lin(0f, y - 230, 0f, y + 380, intArrayOf(rgb(shade.first), rgb(shade.second))))
            a.c.drawPath(path(points, false), a.line(rgb(t.bright, 200 - i * 40), 4f))
        }
        for (n in 0 until 60) {
            val alpha = a.r(50f, 190f).toInt()
            val x = a.r(0f, 1600f)
            val y = a.r(0f, 700f)
            a.c.drawCircle(x, y, a.r(1.5f, 4f), a.fill(rgb(0xFFFFFF, alpha)))
        }
    }

    private fun orbs(a: Art) {
        val t = a.tone
        for (n in 0 until 7) {
            val x = a.r(350f, 1250f)
            val y = a.r(150f, 1450f)
            val radius = a.r(260f, 520f)
            a.glow(x, y, radius, if (n % 2 == 0) t.bright else t.deep, a.r(80f, 150f).toInt())
        }
        for (n in 0 until 26) {
            val x = a.r(400f, 1200f)
            val y = a.r(100f, 1500f)
            val size = a.r(16f, 110f)
            val alpha = a.r(30f, 120f).toInt()
            a.c.drawCircle(x, y, size, a.rad(x, y, size, intArrayOf(rgb(t.bright, alpha / 3), rgb(t.bright, alpha / 2), rgb(t.rim, alpha)), floatArrayOf(0f, .8f, 1f)))
            a.c.drawCircle(x, y, size, a.line(rgb(t.rim, alpha), 2f))
        }
    }

    private fun rays(a: Art) {
        val t = a.tone
        val ox = a.r(500f, 1100f)
        val oy = a.r(1150f, 1420f)
        val count = 28
        val turn = a.r(0f, 6.28f)
        for (k in 0 until count) {
            val from = turn + k * 2 * PI.toFloat() / count
            val to = from + PI.toFloat() / count
            val strong = k % 4 == 0
            a.c.drawPath(
                path(listOf(ox to oy, (ox + 2300 * cos(from)) to (oy + 2300 * sin(from)), (ox + 2300 * cos(to)) to (oy + 2300 * sin(to)))),
                a.rad(ox, oy, 1500f, intArrayOf(rgb(t.bright, if (strong) 200 else 90), rgb(t.deep, if (strong) 150 else 70), rgb(t.deep, 0)), floatArrayOf(0f, .45f, 1f))
            )
        }
        listOf(190f, 250f, 330f).forEachIndexed { k, radius -> a.c.drawCircle(ox, oy, radius, a.line(rgb(t.rim, 230 - k * 70), 8f - k * 2)) }
        a.c.drawCircle(ox, oy, 170f, a.rad(ox, oy, 190f, intArrayOf(rgb(t.rim), rgb(t.bright), rgb(t.deep)), floatArrayOf(0f, .6f, 1f)))
    }

    private fun dots(a: Art) {
        val t = a.tone
        val gap = 52f
        val one = a.r(.004f, .007f)
        val two = a.r(.003f, .006f)
        val phase = a.r(0f, 6.28f)
        val middle = a.r(850f, 1100f)
        val amp = a.r(130f, 230f)
        a.glow(800f, middle, 800f, t.deep, 160)
        for (i in 0 until 33) {
            for (j in 0 until 33) {
                val x = i * gap + (j % 2) * gap / 2
                val y = j * gap
                val off = kotlin.math.abs(y - (middle + amp * sin(phase + x * one) + 60 * sin(x * two * 2.3f)))
                val near = max(0f, 1 - off / 520)
                val hex = if (near > .86f) t.rim else if (near > .45f) t.bright else 0x4696AA
                a.c.drawCircle(x, y, 3 + 17 * near * near, a.fill(rgb(hex, (70 + 185 * near).toInt())))
            }
        }
    }

    private fun chevrons(a: Art) {
        val t = a.tone
        val step = a.r(200f, 250f)
        val drop = a.r(260f, 420f)
        val up = if (a.r(0f, 1f) < .5f) 1 else -1
        val main = a.r(3f, 5f).toInt()
        for (i in -2 until 11) {
            val y = i * step + a.r(-15f, 15f)
            val points = listOf(-20f to y, 800f to y + drop * up, 1620f to y)
            val low = points.reversed().map { it.first to it.second + step * .62f }
            val hot = i == main
            a.c.drawPath(
                path(points + low),
                a.lin(0f, y - drop / 2, 0f, y + drop, intArrayOf(
                    rgb(if (hot) t.bright else 0x16405A, if (hot) 255 else 150),
                    rgb(if (hot) t.deep else 0x061222, if (hot) 255 else 40)
                ))
            )
            val edge = if (hot) t.rim else if (i == main - 2 || i == main + 3) t.bright else 0x4696AA
            a.c.drawPath(path(points, false), a.line(rgb(edge, if (hot) 240 else 120), if (hot) 5f else 3f))
        }
    }

    private fun facets(a: Art) {
        val t = a.tone
        val n = 8
        val step = SIDE / n
        val points = List(n + 1) { j ->
            List(n + 1) { i ->
                val x = i * step + if (i in 1 until n) a.r(-70f, 70f) else 0f
                val y = j * step + if (j in 1 until n) a.r(-70f, 70f) else 0f
                x to y
            }
        }
        val hx = a.r(550f, 1050f)
        val hy = a.r(900f, 1300f)
        for (j in 0 until n) {
            for (i in 0 until n) {
                val q = listOf(points[j][i], points[j][i + 1], points[j + 1][i + 1], points[j + 1][i])
                for (tri in listOf(listOf(q[0], q[1], q[2]), listOf(q[0], q[2], q[3]))) {
                    val cx = tri.sumOf { it.first.toDouble() }.toFloat() / 3
                    val cy = tri.sumOf { it.second.toDouble() }.toFloat() / 3
                    val near = max(0f, 1 - hypot(cx - hx, cy - hy) / 750)
                    val k = a.r(0f, 1f)
                    val shape = path(tri)
                    a.c.drawPath(shape, a.fill(rgb(0x18465C, (15 + 110 * k).toInt())))
                    a.c.drawPath(shape, a.fill(rgb(if (k > .45f) t.bright else t.deep, (235 * near * near).toInt())))
                    a.c.drawPath(shape, a.line(rgb(t.rim, (25 + 90 * near).toInt()), 2f))
                }
            }
        }
    }

    private fun ribbons(a: Art) {
        val t = a.tone
        for (i in 0 until 4) {
            val y0 = a.r(350f, 1500f)
            val y1 = a.r(200f, 1400f)
            val one = a.r(-200f, 1700f)
            val two = a.r(-200f, 1700f)
            val thick = a.r(110f, 240f)
            val hot = i == 1 || i == 3
            val top = Path().also { it.moveTo(-60f, y0); it.cubicTo(500f, one, 1100f, two, 1660f, y1) }
            val whole = Path(top).also {
                it.lineTo(1660f, y1 + thick * .4f)
                it.cubicTo(1100f, two + thick * 1.5f, 500f, one + thick, -60f, y0 + thick)
                it.close()
            }
            val ends = rgb(if (hot) t.deep else 0x0A2238, 230)
            a.c.drawPath(whole, a.lin(0f, 0f, 1600f, 0f, intArrayOf(ends, rgb(if (hot) t.bright else 0x1E5A74, 220), ends), floatArrayOf(0f, .5f, 1f)))
            a.c.drawPath(top, a.line(rgb(if (hot) t.rim else 0x4696AA, 230), 4f))
        }
    }

    private val STYLES: List<(Art) -> Unit> = listOf(
        { bands(it, false) }, ::waves, ::hexes, ::peaks, ::orbs, { bands(it, true) }, ::rays, ::dots, ::chevrons, ::facets, ::ribbons
    )

    /**
     * Fills [w] by [h] with wallpaper [which], each number its own style and colour. The patch within [quiet] of
     * [iconX], [iconY] is calmed down so the icon there stands out.
     */
    fun draw(c: Canvas, w: Float, h: Float, which: Int, iconX: Float, iconY: Float, quiet: Float) {
        val art = Art(c, which, TONES[which.mod(TONES.size)])
        val grow = max(w, h) / SIDE
        c.save()
        c.translate((w - SIDE * grow) / 2, (h - SIDE * grow) / 2)
        c.scale(grow, grow)
        c.drawPaint(art.lin(0f, SIDE, SIDE, 0f, intArrayOf(rgb(0x040A16), rgb(0x0E2C42))))
        STYLES[which.mod(STYLES.size)](art)
        c.restore()
        c.drawPaint(art.rad(iconX, iconY, min(quiet, max(w, h)), intArrayOf(rgb(0x081626), rgb(0x081626, 250), rgb(0x081626, 170), rgb(0x081626, 0)), floatArrayOf(0f, .34f, .62f, 1f)))
    }
}
