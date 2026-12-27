package app.flump.klickdock

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.view.View

/**
 * Lives in its own process, so it outlasts the app's main process. "Reset everything" starts it, closes the app, and this opens the app again.
 * Starting it while the app is still on screen is what lets Android allow the new start.
 */
class RelaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val next = intent.getParcelableExtra<Intent>("next")
        // a change of screen being tried hides the gap behind a plain colour, so the home screen never shows
        val cover = intent.getIntExtra("cover", 0)
        if (cover != 0) cover(cover, intent.getBooleanExtra("full", false), intent.getStringExtra("words") ?: "")
        Handler(Looper.getMainLooper()).postDelayed({
            try { if (next != null) startActivity(next) } catch (e: Exception) { }
            // a cover stays under the app until it has had time to draw
            Handler(Looper.getMainLooper()).postDelayed({
                finish()
                Handler(Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 600)
            }, if (cover != 0) 2000L else 0L)
        }, if (cover != 0) 1300L else 700L)   // long enough for the main process to be gone first
    }

    @Suppress("DEPRECATION")
    private fun cover(colour: Int, full: Boolean, words: String) {
        overridePendingTransition(0, 0)
        window.setBackgroundDrawable(ColorDrawable(colour))
        window.statusBarColor = colour
        window.navigationBarColor = colour
        if (full) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION

        // the logo, the name and what is happening, in the middle
        val d = resources.displayMetrics.density
        fun px(n: Int) = (n * d).toInt()
        val dark = Color.luminance(colour) < 0.5f
        val ink = if (dark) Color.WHITE else 0xFF1B202B.toInt()
        val gold = if (dark) 0xFFFFB224.toInt() else 0xFF8A5A00.toInt()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        fun add(v: View, w: Int, h: Int, top: Int) = col.addView(v, LinearLayout.LayoutParams(w, h).also { it.topMargin = px(top) })
        val tile = ImageView(this)
        tile.setImageResource(R.drawable.ic_brand)
        tile.background = GradientDrawable().also { it.setColor(Color.WHITE); it.cornerRadius = px(24).toFloat() }
        add(tile, px(96), px(96), 0)
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val name = TextView(this)
        name.text = SpannableString("KlickDock").also { it.setSpan(ForegroundColorSpan(gold), 5, 9, 0) }
        name.setTextColor(ink)
        name.textSize = 30f
        name.typeface = Typeface.DEFAULT_BOLD
        add(name, wrap, wrap, 16)
        val line = TextView(this)
        line.text = words
        line.setTextColor(ink)
        line.alpha = 0.65f
        line.textSize = 15f
        add(line, wrap, wrap, 6)
        val spin = ProgressBar(this)
        spin.indeterminateTintList = ColorStateList.valueOf(gold)
        add(spin, px(30), px(30), 24)
        setContentView(col)
    }
}
