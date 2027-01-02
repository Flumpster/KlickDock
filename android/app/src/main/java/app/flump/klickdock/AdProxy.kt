package app.flump.klickdock

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * A tiny proxy that lives inside the app. WebView can't cancel a request, so blocked hosts are sent here and the connection is dropped.
 * The page then gets a real network error, like with uBlock Origin. Everything else is passed straight through, HTTPS stays end to end.
 * The ad blocker marks a host when it has decided the whole host is blocked. Opening a host as a page clears its mark.
 */
object AdProxy {
    private val marks = ConcurrentHashMap<String, Long>()
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var installed = false
    private const val HOLD = 5L * 60 * 1000

    /** The open connections for each host, so they can be closed when the host gets blocked. */
    private val live = ConcurrentHashMap<String, MutableSet<Socket>>()
    private fun drop(host: String) { live.remove(host)?.forEach { try { it.close() } catch (e: Throwable) { } } }
    fun dropWhere(blocked: (String) -> Boolean) { live.keys.toList().forEach { if (blocked(it)) drop(it) } }

    fun active() = installed
    fun port(): Int = server?.localPort ?: 0

    /** What the proxy last did to a host, kept for a minute so an error page can say if the proxy was involved. */
    private val notes = ConcurrentHashMap<String, Pair<Long, String>>()
    private fun note(host: String, what: String) { notes[host.lowercase()] = Pair(System.currentTimeMillis(), what) }
    fun noteFor(host: String): String {
        val n = notes[host.lowercase()] ?: return "Shield proxy: no problem seen for this site"
        return if (System.currentTimeMillis() - n.first < 60000) "Shield proxy: " + n.second else "Shield proxy: no problem seen for this site"
    }

    /** Hosts a tab has just opened as a page. The proxy never refuses these, so another tab's request can't block a page being opened. */
    private val pages = ConcurrentHashMap<String, Long>()
    private const val PAGE_HOLD = 3L * 60 * 1000
    private fun isPage(h: String): Boolean {
        val t = pages[h] ?: return false
        if (t < System.currentTimeMillis()) { pages.remove(h); return false }
        return true
    }
    fun page(host: String) { val h = host.lowercase(); pages[h] = System.currentTimeMillis() + PAGE_HOLD; marks.remove(h) }

    /** Hosts some page was just allowed to use. Dropping those would break that page, as the proxy can't tell one page from another. */
    private val passes = ConcurrentHashMap<String, Long>()
    private fun isPass(h: String) = (passes[h] ?: 0L) > System.currentTimeMillis()
    fun pass(host: String) {
        val h = host.lowercase(); val now = System.currentTimeMillis()
        if (passes.size > 1000) passes.entries.removeAll { it.value < now }
        passes[h] = now + 60000L; marks.remove(h)
    }

    /** Returns false when the host is being opened as a page or a page may use it, so the caller blocks the request another way. */
    fun mark(host: String): Boolean { val h = host.lowercase(); if (isPage(h) || isPass(h)) return false; marks[h] = System.currentTimeMillis() + HOLD; drop(h); return true }
    /** For a host the person blocked on purpose. */
    fun markHard(host: String) { val h = host.lowercase(); marks[h] = System.currentTimeMillis() + HOLD; pages.remove(h); passes.remove(h); drop(h) }
    fun unmark(host: String) { marks.remove(host.lowercase()) }
    fun clearMarks() { marks.clear(); passes.clear() }

    private fun refused(host: String): Boolean {
        val h = host.lowercase()
        if (isPage(h) || isPass(h)) return false
        val t = marks[h] ?: return false
        if (t < System.currentTimeMillis()) { marks.remove(h); return false }
        return true
    }

    @Synchronized
    fun start(ctx: Context) {
        if (server != null) return
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
            val ss = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            server = ss
            val t = Thread {
                try {
                    while (true) {
                        val c = ss.accept()
                        pool.execute { handle(c) }
                    }
                } catch (e: Throwable) {
                    // the proxy is gone, so WebView must not keep pointing at it. One that has been replaced by now has no say any more
                    lost(ss)
                }
            }
            t.isDaemon = true
            t.start()
            val cfg = ProxyConfig.Builder().addProxyRule("127.0.0.1:" + ss.localPort).build()
            ProxyController.getInstance().setProxyOverride(cfg, Executor { r -> r.run() }, Runnable { installed = true })
        } catch (e: Throwable) {
            stopInternal()
        }
    }

    @Synchronized
    fun stop() { stopInternal() }

    @Synchronized
    private fun lost(ss: ServerSocket) { if (server === ss) stopInternal() }

    private fun stopInternal() {
        installed = false
        try { if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) ProxyController.getInstance().clearProxyOverride(Executor { r -> r.run() }, Runnable { }) } catch (e: Throwable) { }
        try { server?.close() } catch (e: Throwable) { }
        server = null
        marks.clear()
        live.clear()
    }

    /** Why the proxy couldn't reach a site. The page only sees the connection to the proxy close, which looks as if the site hung up. */
    private val fails = ConcurrentHashMap<String, Pair<Long, String>>()
    fun failure(host: String): String? = fails[host.lowercase()]?.takeIf { System.currentTimeMillis() - it.first < 30000 }?.second
    private fun failed(host: String, e: Throwable?) {
        fails[host.lowercase()] = Pair(System.currentTimeMillis(), when (e) {
            is java.net.UnknownHostException -> "net::ERR_NAME_NOT_RESOLVED"
            is java.net.SocketTimeoutException -> "net::ERR_CONNECTION_TIMED_OUT"
            is java.net.NoRouteToHostException -> "net::ERR_ADDRESS_UNREACHABLE"
            is java.net.ConnectException -> if (e.message?.contains("ETIMEDOUT") == true) "net::ERR_CONNECTION_TIMED_OUT" else if (e.message?.contains("UNREACH") == true) "net::ERR_ADDRESS_UNREACHABLE" else "net::ERR_CONNECTION_REFUSED"
            else -> return
        })
    }

    /** Tries every address a site has, IPv4 first, a few seconds each. A VPN often has no IPv6 route or drops one address of a busy site, and a single try would fail the whole page. */
    private fun openUpstream(host: String, port: Int): Socket {
        val all = try { InetAddress.getAllByName(host).toList() } catch (e: Throwable) { note(host, "could not look the site up (" + e.javaClass.simpleName + ")"); failed(host, e); throw e }
        val list = all.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }
        var last: Throwable? = null
        for ((i, a) in list.withIndex()) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(a, port), if (i == list.lastIndex) 12000 else 4000)
                fails.remove(host.lowercase())
                return s
            } catch (e: Throwable) { last = e; try { s.close() } catch (x: Throwable) { } }
        }
        note(host, "could not connect (" + (last?.javaClass?.simpleName ?: "unknown") + ")")
        failed(host, last)
        throw last ?: java.io.IOException("no address")
    }

    private fun readHead(ins: InputStream): String? {
        val sb = StringBuilder()
        var last4 = 0
        while (sb.length < 65536) {
            val b = ins.read()
            if (b < 0) return null
            sb.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return sb.toString()
        }
        return null
    }

    private fun handle(c: Socket) {
        var up: Socket? = null
        var at = ""
        try {
            c.soTimeout = 0
            c.tcpNoDelay = true
            val cin = c.getInputStream()
            val cout = c.getOutputStream()
            val head = readHead(cin) ?: run { c.close(); return }
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 3) { c.close(); return }
            val method = parts[0]
            val target = parts[1]
            val ver = parts[2]
            val host: String
            val port: Int
            var path = ""
            val tunnel = method.equals("CONNECT", ignoreCase = true)
            if (tunnel) {
                val i = target.lastIndexOf(':')
                host = if (i > 0) target.substring(0, i) else target
                port = if (i > 0) (target.substring(i + 1).toIntOrNull() ?: 443) else 443
            } else {
                // taken apart by hand, as Java's own URI turns down addresses every browser sends, such as one with a | in it
                val from = target.indexOf("://") + 3
                if (from < 3) { c.close(); return }
                val end = target.indexOfAny(charArrayOf('/', '?'), from).let { if (it < 0) target.length else it }
                val name = target.substring(from, end).substringAfterLast('@')
                val colon = name.lastIndexOf(':').let { if (it > name.lastIndexOf(']')) it else -1 }
                host = (if (colon >= 0) name.substring(0, colon) else name).ifEmpty { c.close(); return }
                port = if (colon >= 0) name.substring(colon + 1).toIntOrNull() ?: 80 else 80
                path = target.substring(end).let { if (it.startsWith("/")) it else "/$it" }
            }
            if (refused(host)) {
                note(host, "refused the connection (blocked host)")
                // blocked: for a tunnel say yes and drop it so the connection fails, for plain http just drop it
                if (tunnel) { cout.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray()); cout.flush() }
                c.close()
                return
            }
            at = host.lowercase()
            live.getOrPut(at) { ConcurrentHashMap.newKeySet() }.add(c)
            val s = openUpstream(host, port)
            up = s
            val uin = s.getInputStream()
            val uout = s.getOutputStream()
            if (tunnel) {
                cout.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                cout.flush()
            } else {
                val sb = StringBuilder()
                sb.append(method).append(' ').append(path).append(' ').append(ver).append("\r\n")
                for (k in 1 until lines.size) {
                    val l = lines[k]
                    if (l.isEmpty()) continue
                    val low = l.lowercase()
                    if (low.startsWith("proxy-connection:") || low.startsWith("connection:") || low.startsWith("proxy-authorization:")) continue
                    sb.append(l).append("\r\n")
                }
                sb.append("Connection: close\r\n\r\n")
                uout.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                uout.flush()
            }
            val upSock = s
            pool.execute {
                try { pipe(cin, uout) } catch (e: Throwable) { } finally { try { upSock.close() } catch (e: Throwable) { }; try { c.close() } catch (e: Throwable) { } }
            }
            try { pipe(uin, cout) } catch (e: Throwable) { } finally { try { s.close() } catch (e: Throwable) { }; try { c.close() } catch (e: Throwable) { }; live[host.lowercase()]?.remove(c) }
        } catch (e: Throwable) {
            live[at]?.remove(c)
            try { up?.close() } catch (x: Throwable) { }
            try { c.close() } catch (x: Throwable) { }
        }
    }

    private fun pipe(from: InputStream, to: java.io.OutputStream) {
        val buf = ByteArray(16384)
        while (true) {
            val n = from.read(buf)
            if (n < 0) break
            to.write(buf, 0, n)
            to.flush()
        }
    }
}
