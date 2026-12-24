package app.flump.klickdock

import android.content.SharedPreferences
import androidx.webkit.WebViewCompat
import java.net.HttpURLConnection
import java.net.URL

/** Tells whether the web engine that draws pages has fallen behind, since that is where most browser security fixes arrive. */
object EngineCheck {
    class Old(val pkg: String)

    private const val LATEST = "https://versionhistory.googleapis.com/v1/chrome/platforms/android/channels/stable/versions?pageSize=1&orderBy=version%20desc"
    private const val DAY = 24L * 60 * 60 * 1000
    private const val BEHIND = 3   // Google's own roll-out takes a while, so one or two versions back is normal

    /** Call off the main thread. Null when the engine is new enough, can't be judged, or was already mentioned this week. */
    fun check(ctx: android.content.Context, prefs: SharedPreferences): Old? {
        try {
            val info = WebViewCompat.getCurrentWebViewPackage(ctx) ?: return null
            // only Google's stable engine shares Chrome's version numbers
            if (info.packageName != "com.google.android.webview" && info.packageName != "com.android.chrome") return null
            val mine = info.versionName?.substringBefore('.')?.toIntOrNull() ?: return null
            val now = System.currentTimeMillis()
            var latest = prefs.getInt("engLatest", 0)
            if (now - prefs.getLong("engAt", 0L) > DAY) {
                val c = URL(LATEST).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val body = try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
                latest = org.json.JSONObject(body).getJSONArray("versions").getJSONObject(0).getString("version").substringBefore('.').toInt()
                prefs.edit().putInt("engLatest", latest).putLong("engAt", now).apply()
            }
            if (latest - mine < BEHIND || now - prefs.getLong("engWarn", 0L) < 7 * DAY) return null
            prefs.edit().putLong("engWarn", now).apply()
            return Old(info.packageName)
        } catch (e: Throwable) { return null }
    }
}
