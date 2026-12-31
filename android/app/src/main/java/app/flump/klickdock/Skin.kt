package app.flump.klickdock

import android.content.Context
import org.json.JSONObject

/**
 * The theme chosen in Settings, for the browser and the phone's own bars. The library sends its colours over, so they are
 * only written down once, in style.css. There is none while the standard look is on, and private mode keeps its violet.
 */
class Skin(o: JSONObject) {
    private fun c(o: JSONObject, k: String): Int = android.graphics.Color.parseColor(o.getString(k).trim())

    val light = o.optBoolean("light")
    val bg = c(o, "bg")
    private val surface = c(o, "surface")
    private val step = c(o, "surface3")
    val ink = c(o, "ink")
    val muted = c(o, "muted")
    val accent = c(o, "accent")
    val onAccent = c(o, "accent-ink")
    val danger = c(o, "bad")
    private val hair = c(o, "line")
    private val rim = c(o, "edge")

    val bar = if (light) step else surface
    val chip = if (light) surface else c(o, "surface2")
    val sheet = if (light) mix(surface, bg, 0.35f) else surface
    val chipOn = if (light) mix(surface, bg, 0.65f) else mix(step, rim, 0.15f)
    val pill = if (light) chipOn else step
    val line = if (light) mix(hair, muted, 0.2f) else hair
    val edge = if (light) mix(hair, muted, 0.5f) else rim
    val split = if (light) line else mix(rim, muted, 0.2f)
    val field = if (light) mix(surface, bg, 0.3f) else mix(bg, surface, 0.3f)
    val lifted = if (light) surface else mix(step, ink, 0.07f)

    companion object {
        var now: Skin? = null
            private set
        private var sent = ""

        private fun mix(a: Int, b: Int, t: Float): Int {
            fun part(shift: Int): Int { val x = (a shr shift) and 255; val y = (b shr shift) and 255; return Math.round(x + (y - x) * t) shl shift }
            return (255 shl 24) or part(16) or part(8) or part(0)
        }

        private fun read(json: String): Skin? = try { if (json.isEmpty()) null else Skin(JSONObject(json)) } catch (e: Exception) { null }

        /** The theme from last time, so the app starts in it before the library has drawn. */
        fun load(ctx: Context) {
            sent = ctx.getSharedPreferences("kd_native", 0).getString("skin", "") ?: ""
            now = read(sent)
        }

        fun set(ctx: Context, json: String) {
            if (json == sent) return
            sent = json
            now = read(json)
            ctx.getSharedPreferences("kd_native", 0).edit().putString("skin", json).apply()
        }
    }
}
