package app.flump.klickdock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// Keeps the filter lists on the device, loads the ones that are switched on into the blocker and refreshes them every few days.
// The person can switch lists off and add their own (adblock syntax, hosts files or plain domain lists).
object AdBlock {
    class Def(val id: String, val url: String, val title: String, val builtin: Boolean)
    class Info(val def: Def, val on: Boolean, val count: Int, val updated: Long, val failed: Boolean)

    private val BUILTIN = listOf(
        Def("ubo-filters", "https://ublockorigin.github.io/uAssets/filters/filters.min.txt", "uBlock Origin filters", true),
        Def("ubo-badware", "https://ublockorigin.github.io/uAssets/filters/badware.min.txt", "uBlock Origin badware", true),
        Def("ubo-privacy", "https://ublockorigin.github.io/uAssets/filters/privacy.min.txt", "uBlock Origin privacy", true),
        Def("ubo-unbreak", "https://ublockorigin.github.io/uAssets/filters/unbreak.min.txt", "uBlock Origin unbreak", true),
        Def("ubo-quick-fixes", "https://ublockorigin.github.io/uAssets/filters/quick-fixes.min.txt", "uBlock Origin quick fixes", true),
        Def("easylist", "https://easylist.to/easylist/easylist.txt", "EasyList", true),
        Def("easyprivacy", "https://easylist.to/easylist/easyprivacy.txt", "EasyPrivacy", true),
        Def("ubo-annoyances", "https://ublockorigin.github.io/uAssets/filters/annoyances-others.txt", "uBlock Origin annoyances", true),
        Def("ubo-cookies", "https://ublockorigin.github.io/uAssets/filters/annoyances-cookies.txt", "uBlock Origin cookie notices", true),
        Def("antiadblock", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", "Anti-adblock filters", true),
        Def("hagezi-pro", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt", "HaGeZi Pro", true),
        Def("hagezi-xiaomi", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.xiaomi.txt", "HaGeZi Xiaomi trackers", true),
        Def("hagezi-apple", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.apple.txt", "HaGeZi Apple trackers", true),
        Def("hagezi-oppo", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.oppo-realme.txt", "HaGeZi Oppo and Realme trackers", true),
        Def("hagezi-amazon", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.amazon.txt", "HaGeZi Amazon trackers", true),
        Def("hagezi-tiktok", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.tiktok.txt", "HaGeZi TikTok trackers", true),
        Def("hagezi-samsung", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.samsung.txt", "HaGeZi Samsung trackers", true),
        Def("hagezi-huawei", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.huawei.txt", "HaGeZi Huawei trackers", true),
        Def("hagezi-vivo", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.vivo.txt", "HaGeZi Vivo trackers", true),
        Def("hagezi-roku", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.roku.txt", "HaGeZi Roku trackers", true),
        Def("hagezi-lg", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.lgwebos.txt", "HaGeZi LG TV trackers", true),
        Def("hagezi-windows", "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.winoffice.txt", "HaGeZi Windows and Office trackers", true),
        Def("peterlowe", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext", "Peter Lowe's ad servers", true),
        Def("klickdock-lists", "app:klickdock-lists", "KlickDock", true),
        Def("klickdock-strict", "app:klickdock-strict", "KlickDock strict", true)
    )
    private const val OWN_ID = "klickdock-lists"
    private const val STRICT_ID = "klickdock-strict"
    /** Hand-picked ad, analytics, tracking and telemetry hosts that are safe to block (none of them serve content that sites need). It is a built-in list the person can switch off, and its file is rewritten whenever the app's copy changes. */
    private val OWN_HOSTS = listOf(
        "vid.connatix.com",
        "prd.jwpltx.com",
        "a.klaviyo.com",
        "static.klaviyo.com",
        "api.onesignal.com",
        "sdk.iad-01.braze.com",
        "cdn.dynamicyield.com",
        "tvinteractive.tv",
        "amoeba.web.roku.com",
        "telemetry.microsoft.com",
        "watson.telemetry.microsoft.com",
        "vortex-win.data.microsoft.com",
        "settings-win.data.microsoft.com",
        "ngfts.lge.com",
        "us.ibs.lgappstv.com",
        "ads.huawei.com",
        "ads.x.com",
        "analytics.twitter.com",
        "snap.licdn.com",
        "ads.snapchat.com",
        "mineralt.io",
        "rudderstack.com",
        "us.i.posthog.com",
        "eu.posthog.com",
        "app.posthog.com",
        "tagmanager.google.com",
        "pangleglobal.com",
        "ironsource.mobi",
        "metrika.yandex.ru"
    )
    /** Hosts that can stop videos, sign-ins or cookie banners working on some sites, so this list is off until the person switches it on. */
    private val STRICT_HOSTS = listOf(
        "2975c.v.fwmrm.net",
        "app.usercentrics.eu",
        "bea4.v.fwmrm.net",
        "bnc.lt",
        "cdn.cookielaw.org",
        "cdn.privacy-mgmt.com",
        "click.mailchimp.com",
        "clientstream.launchdarkly.com",
        "cmp.osano.com",
        "cmp.usercentrics.eu",
        "connect.facebook.net",
        "consent.cookiebot.com",
        "consent.trustarc.com",
        "consentcdn.cookiebot.com",
        "cookiebot.com",
        "dai.google.com",
        "geolocation.onetrust.com",
        "graph.facebook.com",
        "graph.instagram.com",
        "i.instagram.com",
        "list-manage.com",
        "privacyportal.onetrust.com",
        "redirector.googlevideo.com",
        "s.youtube.com",
        "sdk.privacy-center.org",
        "ssl.p.jwpcdn.com",
        "widget.intercom.io",
        "widgets.pinterest.com",
        // uBlock's lists cancel other lists' blocks on these so sites keep working
        "ads.tiktok.com",
        "cdn.onesignal.com",
        "cdn.optimizely.com",
        "cmp.inmobi.com",
        "inmobi.com",
        "quantcast.com",
        "sourcepoint.mgr.consensu.org",
        "st.dynamicyield.com"
    )
    /** Tracking pixels on sites that must keep working, so only the path is blocked. */
    private val OWN_PATHS = listOf("vk.com/rtrg")
    private fun ownText() = "! KlickDock lists: hosts that are safe to block\n" + OWN_HOSTS.joinToString("\n") { "||" + it + "^\$important" } + "\n" + OWN_PATHS.joinToString("\n") { "||" + it + "^\$important" } + "\n"

    private fun strictText() = "! KlickDock strict: hosts that can break some sites\n" + STRICT_HOSTS.joinToString("\n") { "||" + it + "^\$important" } + "\n"

    /** Writes the KlickDock lists' files when they are missing or the app's copy changed. */
    private fun seedOwn(app: Context) {
        for ((id, t) in listOf(OWN_ID to ownText(), STRICT_ID to strictText())) try {
            val f = File(dirOf(app), "$id.txt")
            if (!f.exists() || f.readText() != t) f.writeText(t)
        } catch (e: Throwable) { }
    }

    private const val MAX_AGE = 3L * 24 * 3600 * 1000

    @Volatile private var engine: AdEngine? = null
    @Volatile private var starting = false
    private val worker = Executors.newSingleThreadExecutor()
    private val counts = ConcurrentHashMap<String, Int>()
    private val failedIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var note = ""
    @Volatile private var updated = 0L

    fun ready() = engine != null

    /** True from start-up until the saved lists have been read in. */
    @Volatile private var building = false

    /** Holds a page's requests for a moment (never more than 20 seconds) while the saved lists are still being read in after start-up, so nothing slips through unblocked. Only waits when lists are already saved, a first run has nothing to wait for. */
    fun isLoading() = engine == null && building

    /** The lists load quietly in the background until a page needs them, then as fast as the device can. */
    @Volatile private var loader = 0
    @Volatile private var wanted = false
    fun hurry() { if (!building) return; wanted = true; val id = loader; if (id != 0) try { android.os.Process.setThreadPriority(id, android.os.Process.THREAD_PRIORITY_DEFAULT) } catch (e: Throwable) { } }

    fun awaitReady() {
        var n = 0
        if (engine == null && building) hurry()
        while (engine == null && building && n < 500) { try { Thread.sleep(40) } catch (e: InterruptedException) { return }; n++ }
    }

    fun rules(): Int = engine?.ruleCount ?: 0

    fun shouldBlock(url: String, pageHost: String, type: Int): Boolean {
        val e = engine ?: return false
        if (picked.isNotEmpty()) pickedFor(AdEngine.hostOf(url))?.let { return it }
        return try { e.shouldBlock(url, pageHost, type) } catch (x: Throwable) { false }
    }

    /** Hosts blocked or allowed by a tap, so the choice counts straight away instead of after the lists are rebuilt. */
    private val picked = ConcurrentHashMap<String, Boolean>()
    private fun pickedFor(host: String): Boolean? {
        var x = host.lowercase()
        while (x.contains('.')) { picked[x]?.let { return it }; x = x.substringAfter('.') }
        return null
    }

    /** Called after the person changes a list or a rule. */
    @Volatile var onChanged: (() -> Unit)? = null

    /** Connections already open to a host stay open however the rules change, so the ones now blocked are closed here. */
    private fun changed() {
        AdProxy.clearMarks()
        AdProxy.dropWhere { shouldBlock("https://$it/", "kd-check.invalid", AdEngine.T_ALL) }
        onChanged?.invoke()
    }

    /** True for a KlickDock path rule, which is also blocked when its address is opened as a page. */
    fun pagePathBlocked(ctx: Context, host: String, path: String): Boolean {
        if (OWN_ID in offSet(ctx.applicationContext) || pickedFor(host) == false) return false
        val h = host.lowercase()
        return OWN_PATHS.any {
            val ph = it.substringBefore('/')
            val pp = "/" + it.substringAfter('/')
            (h == ph || h.endsWith(".$ph")) && (path == pp || path.startsWith("$pp/"))
        }
    }

    fun js(host: String): String {
        val e = engine ?: return "[]"
        return try { e.scriptlets(host) } catch (x: Throwable) { "[]" }
    }

    fun proc(host: String): String {
        val e = engine ?: return "[]"
        return try { e.proc(host) } catch (x: Throwable) { "[]" }
    }

    fun redirect(url: String, pageHost: String, type: Int): String? {
        val e = engine ?: return null
        return try { e.redirect(url, pageHost, type) } catch (x: Throwable) { null }
    }

    fun docBlocked(url: String): Boolean = engine?.let { e -> try { e.docBlocked(url) } catch (x: Throwable) { false } } ?: false
    fun removeParams(url: String, pageHost: String, type: Int): String? = engine?.let { e -> try { e.removeParams(url, pageHost, type) } catch (x: Throwable) { null } }
    fun skip(url: String): String? = engine?.let { e -> try { e.skip(url) } catch (x: Throwable) { null } }
    fun csp(url: String): String = engine?.let { e -> try { e.csp(url) } catch (x: Throwable) { null } } ?: "[]"
    fun replacers(host: String): String = engine?.let { e -> try { e.replacers(host) } catch (x: Throwable) { null } } ?: "[]"

    fun css(host: String): String {
        val e = engine ?: return ""
        return try { e.css(host) } catch (x: Throwable) { "" }
    }

    // ---- which lists there are ----
    private fun cfg(ctx: Context) = ctx.applicationContext.getSharedPreferences("adlists_cfg", Context.MODE_PRIVATE)
    private fun dirOf(ctx: Context) = File(ctx.applicationContext.filesDir, "adlists").also { it.mkdirs() }

    private fun customDefs(ctx: Context): List<Def> {
        val out = ArrayList<Def>()
        try {
            val a = JSONArray(cfg(ctx).getString("custom", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (o.getString("id") == OWN_ID || o.getString("id") == STRICT_ID) continue; out.add(Def(o.getString("id"), o.getString("url"), o.getString("name"), false)) }
        } catch (e: Exception) { }
        return out
    }

    private fun saveCustom(ctx: Context, list: List<Def>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("url", it.url).put("name", it.title)) }
        cfg(ctx).edit().putString("custom", a.toString()).apply()
    }

    private fun offSet(ctx: Context): Set<String> {
        val out = HashSet<String>()
        try { val a = JSONArray(cfg(ctx).getString("off", "[]")); for (i in 0 until a.length()) out.add(a.getString(i)) } catch (e: Exception) { }
        if (!cfg(ctx).getBoolean("strict_chosen", false)) out.add(STRICT_ID)   // off until the person first switches it
        return out
    }

    private fun saveOff(ctx: Context, s: Set<String>) { cfg(ctx).edit().putString("off", JSONArray(s.toList()).toString()).apply() }

    private fun allDefs(ctx: Context): List<Def> = BUILTIN + customDefs(ctx)
    private fun enabledDefs(ctx: Context): List<Def> { val off = offSet(ctx); return allDefs(ctx).filter { it.id !in off } }
    private fun fileOf(ctx: Context, d: Def) = File(dirOf(ctx), d.id + ".txt")

    /** Everything the list manager shows. */
    fun infos(ctx: Context): List<Info> {
        val off = offSet(ctx)
        return allDefs(ctx).map { d ->
            val f = fileOf(ctx, d)
            Info(d, d.id !in off, counts[d.id] ?: 0, if (f.exists()) f.lastModified() else 0L, d.id in failedIds)
        }
    }

    /** A short plain line for the Shield panel, so a low score can be traced to the lists. */
    fun status(short: Boolean = false): String {
        val e = engine
        if (e != null) {
            if (short) return String.format("%,d", e.ruleCount) + " rules loaded"
            val age = if (updated > 0) ((System.currentTimeMillis() - updated) / 3600000L).let { if (it < 1) "just now" else if (it < 48) "${it}h ago" else "${it / 24}d ago" } else "unknown"
            return "Filter lists: " + String.format("%,d", e.ruleCount) + " rules loaded, updated " + age
        }
        return "Filter lists not loaded" + (if (note.isNotEmpty()) ": $note" else " yet")
    }

    // ---- loading and updating ----
    /** Loads what is saved, then fetches lists that are old or missing. */
    fun start(ctx: Context) {
        if (starting) return
        starting = true
        val app = ctx.applicationContext
        if (engine == null && (dirOf(app).listFiles()?.any { it.name.endsWith(".txt") } == true)) building = true
        worker.execute {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                loader = android.os.Process.myTid()
                if (wanted) hurry()
                seedOwn(app)
                refresh(app, false)
            } catch (e: Throwable) {
                note = e.javaClass.simpleName + (e.message?.let { " " + it.take(60) } ?: "")
            } finally { starting = false; building = false }
        }
    }

    /** Downloads the lists that are switched on when they are old (or when forced), or only the missing ones. Returns how many worked and how many didn't. */
    private fun refresh(app: Context, force: Boolean): Pair<Int, Int> {
        if (engine == null) build(app)
        // no page is waiting from here on
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (e: Throwable) { }
        val stamp = File(dirOf(app), "stamp")
        val last = try { stamp.readText().trim().toLong() } catch (e: Exception) { 0L }
        updated = last
        val defs = enabledDefs(app)
        val stale = force || System.currentTimeMillis() - last > MAX_AGE || engine == null
        val todo = if (stale) defs else defs.filter { !fileOf(app, it).exists() }
        if (todo.isEmpty()) return Pair(0, 0)
        note = "downloading"
        var got = 0; var bad = 0
        fresh = 0
        for (d in todo) { if (download(d.url, fileOf(app, d))) { got++; failedIds.remove(d.id) } else { bad++; failedIds.add(d.id) } }
        if (got > 0) {
            if (stale) { val now = System.currentTimeMillis(); stamp.writeText(now.toString()); updated = now }
            if (fresh > 0 || engine == null) build(app)   // when no list has changed, the one in use is already right
        } else note = "no list could be downloaded"
        return Pair(got, bad)
    }

    private fun countLines(t: String): Int {
        var n = 0
        var start = 0
        while (start < t.length) {
            var end = t.indexOf('\n', start)
            if (end < 0) end = t.length
            if (end > start) { val c = t[start]; if (c != '!' && c != '[' && c != '#' && c != '\r' && c != '\n') n++ else if (c == '#' && start + 1 < t.length && t[start + 1] == '#') n++ }
            start = end + 1
        }
        return n
    }

    private fun build(app: Context) {
        val e = AdEngine()
        val newCounts = HashMap<String, Int>()
        // rules that cancel others have to be known before any list goes in, so there are two rounds. The files are read once
        val lists = enabledDefs(app).mapNotNull { d -> try { fileOf(app, d).takeIf { it.exists() }?.readText()?.let { Pair(d, it) } } catch (x: Throwable) { null } }
        for ((_, t) in lists) try { e.addBadFilters(t) } catch (x: Throwable) { }
        try { val uf = userFile(app); if (uf.exists()) e.addBadFilters(uf.readText()) } catch (x: Throwable) { }
        for ((d, t) in lists) {
            try { e.addList(t, !d.builtin, d.builtin && d.id.startsWith("ubo-")); newCounts[d.id] = countLines(t) } catch (x: Throwable) { }
        }
        try { val uf = userFile(app); if (uf.exists()) { val ut = uf.readText(); e.addList(ut, true); newCounts["user"] = countLines(ut) } } catch (x: Throwable) { }
        counts.clear(); counts.putAll(newCounts); srcCache.clear()
        if (!e.isEmpty()) { engine = e; note = "" } else { engine = null; note = "no lists are switched on" }
        building = false
    }

    // ---- the list manager's actions, each done in the background and then calling [done] ----
    fun setOn(ctx: Context, id: String, on: Boolean, done: () -> Unit) {
        val app = ctx.applicationContext
        val s = HashSet(offSet(app))
        if (on) s.remove(id) else s.add(id)
        saveOff(app, s)
        if (id == STRICT_ID) cfg(app).edit().putBoolean("strict_chosen", true).apply()
        worker.execute {
            try {
                if (on) { val d = allDefs(app).firstOrNull { it.id == id }; if (d != null && !fileOf(app, d).exists()) { if (download(d.url, fileOf(app, d))) failedIds.remove(id) else failedIds.add(id) } }
                build(app)
                changed()
            } catch (e: Throwable) { }
            done()
        }
    }

    /** Adds a list of the person's own. [done] gets null when it worked, or a short reason. */
    fun add(ctx: Context, name: String, url: String, done: (String?) -> Unit) {
        val app = ctx.applicationContext
        val u = url.trim()
        if (!(u.startsWith("https://") || u.startsWith("http://")) || u.length < 10) { done("The address needs to start with https://"); return }
        val all = allDefs(app)
        if (all.any { it.url.equals(u, ignoreCase = true) }) { done("That list is already there"); return }
        val title = name.trim().ifEmpty { try { URL(u).host } catch (e: Exception) { "My list" } }.take(60)
        val d = Def("c" + System.currentTimeMillis(), u, title, false)
        worker.execute {
            try {
                if (!download(u, fileOf(app, d))) { done("Couldn’t download that list"); return@execute }
                saveCustom(app, customDefs(app) + d)
                build(app)
                changed()
                done(null)
            } catch (e: Throwable) { done("Couldn’t add that list") }
        }
    }

    /** Adds and removes lists picked from the catalogue in one go, with a single rebuild. [done] gets how many couldn't be downloaded. */
    fun applyCatalog(ctx: Context, add: List<AdCatalog.Cat>, removeIds: List<String>, done: (Int) -> Unit) {
        val app = ctx.applicationContext
        worker.execute {
            var bad = 0
            try {
                val cur = ArrayList(customDefs(app))
                val off = HashSet(offSet(app))
                for (id in removeIds) { cur.removeAll { it.id == id }; File(dirOf(app), "$id.txt").delete(); File(dirOf(app), "$id.txt.tag").delete(); failedIds.remove(id); off.remove(id) }
                for (c in add) {
                    if (cur.any { it.id == c.id }) continue
                    val d = Def(c.id, c.url, c.name, false)
                    if (download(c.url, fileOf(app, d))) cur.add(d) else bad++
                }
                saveCustom(app, cur)
                saveOff(app, off)
                build(app)
                changed()
            } catch (e: Throwable) { }
            done(bad)
        }
    }

    fun remove(ctx: Context, id: String, done: () -> Unit) {
        val app = ctx.applicationContext
        saveCustom(app, customDefs(app).filter { it.id != id })
        val s = HashSet(offSet(app)); if (s.remove(id)) saveOff(app, s)
        worker.execute {
            try { File(dirOf(app), "$id.txt").delete(); File(dirOf(app), "$id.txt.tag").delete(); failedIds.remove(id); build(app); changed() } catch (e: Throwable) { }
            done()
        }
    }

    // ---- backup ----
    fun export(ctx: Context): JSONObject {
        val lists = JSONArray()
        customDefs(ctx).forEach { lists.put(JSONObject().put("id", it.id).put("url", it.url).put("name", it.title)) }
        return JSONObject().put("rules", userRules(ctx)).put("lists", lists).put("off", JSONArray(offSet(ctx).toList()))
            .put("strictChosen", cfg(ctx).getBoolean("strict_chosen", false))
    }

    /** Puts a backup's rules and lists back. With [replace] they take the place of what is here, otherwise only what is missing is added. */
    fun restore(ctx: Context, o: JSONObject, replace: Boolean) {
        val app = ctx.applicationContext
        worker.execute {
            try {
                val cur = if (replace) ArrayList<Def>() else ArrayList(customDefs(app))
                val a = o.optJSONArray("lists") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val l = a.optJSONObject(i) ?: continue
                    val id = l.optString("id"); val url = l.optString("url")
                    // the id names a file on the device, so a backup can't be allowed to put anything odd in it
                    if (!Regex("[A-Za-z0-9_-]{1,60}").matches(id) || id == OWN_ID || id == STRICT_ID || id == "user") continue
                    if (!(url.startsWith("https://") || url.startsWith("http://"))) continue
                    if (cur.any { it.id == id || it.url.equals(url, true) } || BUILTIN.any { it.id == id }) continue
                    cur.add(Def(id, url, l.optString("name").take(60).ifBlank { "My list" }, false))
                }
                saveCustom(app, cur)
                val rules = o.optString("rules")
                if (replace) {
                    writeUserFile(app, rules)
                    val off = HashSet<String>()
                    val f = o.optJSONArray("off") ?: JSONArray()
                    for (i in 0 until f.length()) off.add(f.optString(i))
                    cfg(app).edit().putBoolean("strict_chosen", o.optBoolean("strictChosen", false)).apply()
                    saveOff(app, off)
                } else {
                    val lines = userRules(app).split('\n').filter { it.isNotBlank() }.toMutableList()
                    val have = lines.map { it.trim() }.toHashSet()
                    rules.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() && have.add(it.trim()) }.forEach { lines.add(it) }
                    writeUserFile(app, lines.joinToString("\n"))
                }
                picked.clear()
                refresh(app, false)   // fetches the lists that aren't on this device yet
                build(app)
                changed()
            } catch (e: Throwable) { }
        }
    }

    // ---- the person's own rules (a text box, like "Custom filtering rules" in AdGuard Home) ----
    private fun userFile(ctx: Context) = File(dirOf(ctx), "user.txt")

    fun userRules(ctx: Context): String = try { userFile(ctx).let { if (it.exists()) it.readText() else "" } } catch (e: Exception) { "" }

    /** Rebuilds the lists in the background. Taps that come while a rebuild is waiting share it, so tapping down a list quickly doesn't pile up rebuilds. */
    private val rebuildWaiting = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun rebuildLater(app: Context) {
        if (rebuildWaiting.compareAndSet(false, true)) worker.execute {
            rebuildWaiting.set(false)
            try { build(app); changed() } catch (e: Throwable) { }
        }
    }

    private fun writeUserFile(app: Context, text: String) {
        val f = userFile(app)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text.replace("\r\n", "\n").trimEnd() + "\n")
        tmp.renameTo(f)
    }

    fun setUserRules(ctx: Context, text: String, done: () -> Unit) {
        val app = ctx.applicationContext
        worker.execute {
            try { writeUserFile(app, text); picked.clear(); build(app); changed() } catch (e: Throwable) { }
            done()
        }
    }

    /** Blocks or unblocks a whole host with one line in the person's rules, and takes out the opposite line if it is there.
     *  The answer comes as soon as the file is saved, the lists rebuild afterwards. Reading and saving happen in order on the worker, so fast taps can't lose each other. */
    /** Block and Unblock taps are saved on their own thread, so they never wait behind a long list rebuild and can be tapped quickly one after another. */
    private val ruleWorker = Executors.newSingleThreadExecutor()
    fun userHost(ctx: Context, host: String, block: Boolean, done: () -> Unit) {
        val app = ctx.applicationContext
        val h = host.trim().lowercase()
        picked[h] = block
        if (block) AdProxy.markHard(h) else AdProxy.unmark(h)
        onChanged?.invoke()
        ruleWorker.execute {
            try {
                val rule = (if (block) "" else "@@") + "||" + h + "^\$important"
                val opposite = (if (block) "@@" else "") + "||" + h + "^\$important"
                val lines = userRules(app).split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() && it.trim() != opposite }.toMutableList()
                if (lines.none { it.trim() == rule }) lines.add(rule)
                writeUserFile(app, lines.joinToString("\n"))
            } catch (e: Throwable) { }
            done()
            rebuildLater(app)
        }
    }

    /** The first rule in a list's text that names the host or one of its parent domains, so the Check page can show what matched. Empty when it is a general pattern. */
    private fun ruleFor(text: String, host: String, allow: Boolean): String {
        val names = ArrayList<String>()
        var x = host
        while (x.contains('.')) { names.add(x); x = x.substringAfter('.') }
        for (n in names) {
            var from = 0
            while (true) {
                val at = text.indexOf(n, from, ignoreCase = true)
                if (at < 0) break
                val a = text.lastIndexOf('\n', at) + 1
                var b = text.indexOf('\n', at); if (b < 0) b = text.length
                val line = text.substring(a, b).trim()
                from = b + 1
                if (line.isEmpty() || line[0] == '!' || line[0] == '[' || line[0] == '#') continue
                if (line.startsWith("@@") != allow) continue
                return if (line.length > 90) line.take(90) + "\u2026" else line
            }
        }
        return ""
    }

    /** Tells which lists block a host name, like "Check the filtering" in AdGuard Home. [done] gets the answer in plain words. */
    fun check(ctx: Context, input: String, done: (String) -> Unit) {
        val app = ctx.applicationContext
        val typed = input.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('#')
        val h = typed.substringBefore('/').substringBefore('?').substringBefore(':')
        // the path is kept, some rules block one address on a site and not the whole site
        val rest = if (typed.indexOf('/') >= 0) typed.substring(typed.indexOf('/')) else "/"
        if (h.isEmpty() || !h.contains('.')) { done("Type a host name, like ads.example.com"); return }
        worker.execute {
            val e = engine
            if (e == null) { done("The filter lists are not loaded yet"); return@execute }
            val url = "https://$h$rest"
            // asked as a request from some other site, which is how ads and trackers are loaded
            val page = "kd-check.invalid"
            val r = try { e.inspect(url, page, AdEngine.T_ALL) } catch (x: Throwable) { 0 }
            val blockers = ArrayList<String>()
            val excepters = ArrayList<String>()
            fun test(name: String, text: String, bare: Boolean) {
                try {
                    val x = AdEngine(); x.addList(text, bare)
                    val v = x.inspect(url, page, AdEngine.T_ALL)
                    if (v and AdEngine.R_BLOCKED != 0) blockers.add(name + "\u0001" + ruleFor(text, h, false))
                    else if (v and AdEngine.R_ALLOW != 0) excepters.add(name + "\u0001" + ruleFor(text, h, true))
                } catch (x: Throwable) { }
            }
            try {
                val reg = AdEngine.registrable(h)
                val sources = ArrayList<Triple<String, String, Boolean>>()
                val uf = userFile(app)
                if (uf.exists()) sources.add(Triple("Your custom rules", uf.readText(), true))
                val off = offSet(app)
                for (d in allDefs(app)) {
                    if (d.id in off) continue
                    val f = fileOf(app, d)
                    if (f.exists()) sources.add(Triple(d.title, f.readText(), !d.builtin))
                }
                // a list that never mentions the domain can't have a rule for it, except for general patterns, so those are looked at only when nothing else explains it
                val mention = sources.filter { it.second.contains(reg, ignoreCase = true) }
                for (s in mention) test(s.first, s.second, s.third)
                if (blockers.isEmpty() && (r and AdEngine.R_BLOCKED != 0)) for (s in sources) if (s !in mention) test(s.first, s.second, s.third)
            } catch (x: Throwable) { }
            val sb = StringBuilder()
            if (r and AdEngine.R_BLOCKED != 0) {
                sb.append("Blocked")
                if (blockers.isNotEmpty()) sb.append("\nBlocked by:\n").append(blockers.joinToString("\n") { "\u2022 $it" })
            } else {
                sb.append("Not blocked")
                if (r and AdEngine.R_HIT != 0) sb.append(". A rule matches but an exception allows it")
                if (excepters.isNotEmpty()) sb.append("\nAllowed by:\n").append(excepters.joinToString("\n") { "\u2022 $it" })
            }
            done(sb.toString())
        }
    }

    private val srcCache = ConcurrentHashMap<String, String>()
    private val srcWorker = Executors.newSingleThreadExecutor()

    /** For blocked hosts, names the lists (and the person's own rules) that have a rule for the host or a parent domain. [done] gets host to names. */
    fun sourcesFor(ctx: Context, hosts: Collection<String>, done: (Map<String, String>) -> Unit) {
        val app = ctx.applicationContext
        val asked = hosts.toList()
        val need = asked.filter { !srcCache.containsKey(it) }.toSet()
        if (need.isEmpty()) { done(asked.mapNotNull { h -> srcCache[h]?.let { h to it } }.toMap()); return }
        srcWorker.execute {
            val out = HashMap<String, String>()
            try {
                val wanted = HashMap<String, MutableList<String>>()
                for (h in need) { var x = h; while (x.contains('.')) { wanted.getOrPut(x) { ArrayList() }.add(h); x = x.substringAfter('.') } }
                val found = HashMap<String, LinkedHashSet<String>>()
                fun scan(name: String, text: String, bare: Boolean) {
                    var start = 0
                    while (start < text.length) {
                        var end = text.indexOf('\n', start); if (end < 0) end = text.length
                        var d: String? = null
                        if (text.startsWith("||", start)) {
                            var i = start + 2
                            while (i < end) { val ch = text[i]; if (ch == '^' || ch == '$' || ch == '/' || ch == '*' || ch == '|' || ch == ':' || ch == '\r' || ch == ' ') break; i++ }
                            if (i > start + 2) d = text.substring(start + 2, i).lowercase()
                        } else if (bare && end > start) {
                            val c0 = text[start]
                            if (c0 != '!' && c0 != '#' && c0 != '[' && c0 != '@') {
                                val tok = text.substring(start, end).trim().substringAfterLast(' ').substringAfterLast('\t').lowercase()
                                if (tok.contains('.') && !tok.contains('/')) d = tok
                            }
                        }
                        if (d != null) { val hs = wanted[d]; if (hs != null) for (h in hs) found.getOrPut(h) { LinkedHashSet() }.add(name) }
                        start = end + 1
                    }
                }
                val uf = userFile(app)
                if (uf.exists()) scan("Your custom rules", uf.readText(), true)
                for (d in enabledDefs(app)) { val f = fileOf(app, d); if (f.exists()) scan(d.title, f.readText(), !d.builtin) }
                for (h in need) {
                    val n = found[h]?.toList() ?: emptyList()
                    srcCache[h] = if (n.isEmpty()) "a general filter rule" else if (n.size <= 2) n.joinToString(", ") else n.take(2).joinToString(", ") + " +" + (n.size - 2)
                }
            } catch (e: Throwable) { }
            for (h in asked) srcCache[h]?.let { out[h] = it }
            done(out)
        }
    }

    /** Downloads every list that is switched on again. [done] gets how many worked and how many didn't. */
    fun update(ctx: Context, done: (Int, Int) -> Unit) {
        val app = ctx.applicationContext
        worker.execute {
            val r = try { refresh(app, true) } catch (e: Throwable) { Pair(0, 1) }
            done(r.first, r.second)
        }
    }

    @Volatile private var fresh = 0   // lists that really changed in the last round of downloads
    private fun download(url: String, dest: File): Boolean {
        val mark = Away.mark()
        if (fetch(url, dest)) return true
        if (!Away.cutSince(mark)) return false
        Away.waitBack()   // leaving the app cut it off, so it gets one more go
        return fetch(url, dest)
    }

    private fun fetch(url: String, dest: File): Boolean {
        if (url.startsWith("app:")) return dest.exists()   // the KlickDock list lives in the app, there is nothing to fetch
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "KlickDock")
            // the list is only sent again when it has changed since the copy here
            val mark = File(dest.path + ".tag")
            val had = if (dest.length() > 20) try { mark.takeIf { it.exists() }?.readText()?.split('\n') } catch (e: Exception) { null } else null
            if (had != null && had.size == 3 && had[0] == url) {
                if (had[1].isNotEmpty()) c.setRequestProperty("If-None-Match", had[1])
                else if (had[2].isNotEmpty()) c.setRequestProperty("If-Modified-Since", had[2])
            }
            if (c.responseCode == 304) { c.disconnect(); dest.setLastModified(System.currentTimeMillis()); return true }
            if (c.responseCode != 200) { c.disconnect(); return false }
            val tag = url + "\n" + (c.getHeaderField("ETag") ?: "") + "\n" + (c.getHeaderField("Last-Modified") ?: "")
            val tmp = File(dest.path + ".tmp")
            var total = 0L
            c.inputStream.use { ins -> tmp.outputStream().use { out ->
                val buf = ByteArray(32768)
                while (true) { val n = ins.read(buf); if (n < 0) break; total += n; if (total > 25_000_000L) throw Exception("too big"); out.write(buf, 0, n) }
            } }
            c.disconnect()
            if (total < 20) { tmp.delete(); return false }
            // a web page instead of a list
            val head = tmp.inputStream().use { val b = ByteArray(200); val n = it.read(b); String(b, 0, maxOf(n, 0)).trimStart() }
            if (head.startsWith("<")) { tmp.delete(); return false }
            mark.delete()
            val ok = tmp.renameTo(dest)
            if (ok) { fresh++; try { mark.writeText(tag) } catch (e: Exception) { } }
            ok
        } catch (e: Exception) { false }
    }
}
