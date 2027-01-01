package app.flump.klickdock

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Reminders on notes. The library page hands over the list whenever it changes, and from then on Android rings by itself, also while
 * KlickDock is closed and after the device was restarted. Only one alarm is ever set, for whichever reminder is next.
 */
object NoteAlarms {
    const val OPEN = "app.flump.klickdock.NOTE"
    const val TAG = "note"
    private const val RING = "app.flump.klickdock.RING"
    private const val LATER = "app.flump.klickdock.LATER"
    private const val HOUR = 3_600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("kd_notes", 0)
    private fun list(s: String?): JSONArray = try { JSONArray(s ?: "[]") } catch (e: Exception) { JSONArray() }
    private fun each(a: JSONArray, fn: (JSONObject) -> Unit) { for (i in 0 until a.length()) a.optJSONObject(i)?.let(fn) }

    /** [kind] is "pub" or "priv". The private list only comes while that folder is open, so each is kept until it is sent again. */
    @Synchronized
    fun set(ctx: Context, kind: String, json: String) {
        if (kind != "pub" && kind != "priv") return
        ring(ctx)   // what was due a moment ago still rings, and the new list only counts from now on
        val p = prefs(ctx); val ids = HashSet<String>()
        val fresh = list(json)
        each(fresh) { ids.add(it.optString("id")) }
        // one put off for an hour goes when its note, or the reminder on it, has gone. One that has rung for the last time isn't in the list any more
        val gone = HashSet<String>(); each(list(p.getString(kind, null))) { if (it.optString("id") !in ids && next(it, System.currentTimeMillis()) > 0) gone.add(it.optString("id")) }
        val late = JSONArray(); each(list(p.getString("late", null))) { if (it.optString("id") !in gone) late.put(it) }
        p.edit().putString(kind, fresh.toString()).putString("late", late.toString()).commit()
        plan(ctx)
    }

    /** The first time after [from] that this one goes off, or 0. The same sum as ntNext in the page. */
    private fun next(o: JSONObject, from: Long): Long {
        val at = o.optLong("at"); val rep = o.optString("rep")
        if (at <= 0) return 0
        if (at > from) return at
        if (rep.isEmpty()) return 0
        val a = Calendar.getInstance().apply { timeInMillis = at }
        val step = when (rep) { "day" -> 86_400_000L; "week" -> 604_800_000L; "month" -> 2_678_400_000L; "year" -> 31_622_400_000L; else -> return 0 }
        var k = maxOf(0L, (from - at) / step - 1).toInt()
        while (true) {
            val d = a.clone() as Calendar
            when (rep) {
                "day" -> d.add(Calendar.DAY_OF_YEAR, k)
                "week" -> d.add(Calendar.DAY_OF_YEAR, 7 * k)
                else -> {
                    val day = a.get(Calendar.DAY_OF_MONTH)
                    d.set(Calendar.DAY_OF_MONTH, 1); d.add(Calendar.MONTH, if (rep == "month") k else 12 * k)
                    d.set(Calendar.DAY_OF_MONTH, minOf(day, d.getActualMaximum(Calendar.DAY_OF_MONTH)))
                }
            }
            if (d.timeInMillis > from) return d.timeInMillis
            k++
        }
    }

    /** Shows everything that has come due since the last look. One missed while the device was off shows once, however often it came round. */
    @Synchronized
    fun ring(ctx: Context) {
        val p = prefs(ctx); val now = System.currentTimeMillis()
        val seen = minOf(p.getLong("seen", now), now)
        for (kind in arrayOf("pub", "priv")) each(list(p.getString(kind, null))) { if (next(it, seen) in 1..now) show(ctx, it) }
        val late = JSONArray(); each(list(p.getString("late", null))) { if (it.optLong("at") <= now) show(ctx, it) else late.put(it) }
        p.edit().putLong("seen", now).putString("late", late.toString()).commit()
    }

    @Synchronized
    fun plan(ctx: Context) {
        val p = prefs(ctx); val now = System.currentTimeMillis(); var first = 0L
        val look = { o: JSONObject -> val t = next(o, now); if (t > 0 && (first == 0L || t < first)) first = t }
        for (kind in arrayOf("pub", "priv", "late")) each(list(p.getString(kind, null)), look)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(ctx, 4243, Intent(ctx, NoteReceiver::class.java).setAction(RING), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (first == 0L) { am.cancel(pi); return }
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first, pi)
        } catch (e: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, first, pi) } catch (e2: Exception) { }
        }
    }

    private fun show(ctx: Context, o: JSONObject) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val id = o.optString("id"); val n = id.hashCode(); val title = o.optString("title").ifEmpty { "Note" }; val text = o.optString("text")
            val open = Intent(ctx, MainActivity::class.java).setAction(OPEN).putExtra("note", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val b = if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH))
                Notification.Builder(ctx, "reminders")
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            }
            b.setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle(title).setAutoCancel(true).setShowWhen(true).setWhen(System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(PendingIntent.getActivity(ctx, n, open, flags))
            if (text.isNotEmpty()) b.setContentText(text.lineSequence().first()).setStyle(Notification.BigTextStyle().bigText(text))
            // put off without opening the app
            arrayOf("In an hour" to 1, "Tomorrow" to 24).forEachIndexed { i, (name, h) ->
                val later = Intent(ctx, NoteReceiver::class.java).setAction(LATER).putExtra("o", o.toString()).putExtra("h", h)
                @Suppress("DEPRECATION")
                b.addAction(Notification.Action.Builder(0, name, PendingIntent.getBroadcast(ctx, n * 2 + i, later, flags)).build())
            }
            nm.notify(TAG, n, b.build())
        } catch (e: Exception) { }
    }

    @Synchronized
    fun got(ctx: Context, i: Intent?) {
        if (i?.action == LATER) {
            try {
                val o = JSONObject(i.getStringExtra("o") ?: return); val id = o.optString("id")
                o.put("at", System.currentTimeMillis() + i.getIntExtra("h", 1) * HOUR).put("rep", "")
                val p = prefs(ctx); val late = JSONArray(); each(list(p.getString("late", null))) { if (it.optString("id") != id) late.put(it) }
                p.edit().putString("late", late.put(o).toString()).commit()
                (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(TAG, id.hashCode())
            } catch (e: Exception) { }
        }
        ring(ctx); plan(ctx)
    }
}

/** The alarm itself, the buttons on a reminder, and a restart, an update or a changed clock, after which the alarm has to be set again. */
class NoteReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) { NoteAlarms.got(ctx, intent) }
}
