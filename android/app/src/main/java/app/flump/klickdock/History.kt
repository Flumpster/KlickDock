package app.flump.klickdock

import org.json.JSONArray
import org.json.JSONObject

/** Pages visited in the normal (not private) tabs, newest first. Kept on the device only. */
class History {
    class Entry(val url: String, var title: String, var time: Long)

    private val list = ArrayList<Entry>()
    private val MAX = 2000

    /** A snapshot that can be written out on another thread while the original carries on changing. */
    fun copyFrom(other: History) { list.clear(); other.list.forEach { list.add(Entry(it.url, it.title, it.time)) } }

    fun load(json: String) {
        try {
            val a = JSONArray(json)
            list.clear()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                list.add(Entry(o.getString("u"), o.optString("t", ""), o.optLong("w", 0L)))
            }
        } catch (e: Exception) { }
    }

    fun json(): String {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("u", e.url).put("t", e.title).put("w", e.time))
        return a.toString()
    }

    /** A page seen again straight away (a reload, a redirect back) moves its time up instead of being listed twice. */
    fun add(url: String, title: String) {
        val now = System.currentTimeMillis()
        val top = list.firstOrNull()
        if (top != null && top.url == url) { top.time = now; if (title.isNotBlank()) top.title = title.take(160); return }
        list.add(0, Entry(url, title.take(160), now))
        while (list.size > MAX) list.removeAt(list.size - 1)
    }

    /** The title usually arrives after the address. */
    fun retitle(url: String, title: String) {
        list.take(10).firstOrNull { it.url == url }?.title = title.take(160)
    }

    fun all(): List<Entry> = list
    fun remove(e: Entry) { list.remove(e) }
    fun clear() { list.clear() }
}
