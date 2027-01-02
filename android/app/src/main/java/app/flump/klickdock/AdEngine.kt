package app.flump.klickdock

// A small ad and tracker blocker that reads the same filter lists as uBlock Origin and EasyList.
// It handles the network rules (the part that stops ads and trackers loading) and the simple hiding rules.
// It also reads scriptlets, redirects, procedural hiding and the rules that rewrite addresses. This file has no Android code in it.
class AdEngine {
    companion object {
        const val T_SCRIPT = 1
        const val T_IMAGE = 2
        const val T_CSS = 4
        const val T_XHR = 8
        const val T_FRAME = 16
        const val T_FONT = 32
        const val T_MEDIA = 64
        const val T_OBJECT = 128
        const val T_OTHER = 256
        const val T_PING = 512
        const val T_WS = 1024
        private val REGEX_OPTS = Regex("/\\$(?=~?[a-z0-9])")
        const val T_ALL = 2047
        const val T_DOC = 4096   // the page itself, only for the rules that act on an address
        const val R_HIT = 1
        const val R_ALLOW = 2
        const val R_BLOCKED = 4
        const val T_POPUP = 2048   // only rules written with $popup, never part of T_ALL
        private const val HIDE = "{display:none!important}\n"

        const val F_HOST = 1      // ||
        const val F_START = 2     // |  at the start
        const val F_END = 4       // |  at the end
        const val F_3P = 8        // only third-party requests
        const val F_1P = 16       // only first-party requests
        const val F_IMPORTANT = 32

        // options whose value may itself hold "$" or commas, so where the options start can't be found by the last "$"
        private val VALUE_OPTS = Regex("\\$(?=(?:~?[\\w-]+(?:=[^,/]*)?,)*(?:replace|urlskip|removeparam|csp)=)")
        private val SECOND = setOf("co", "com", "org", "net", "gov", "ac", "edu", "or", "ne", "go")

        fun registrable(host: String): String {
            val p = host.split('.')
            if (p.size <= 2) return host
            val last = p[p.size - 1]
            val prev = p[p.size - 2]
            return if (last.length == 2 && prev in SECOND && p.size >= 3) p.subList(p.size - 3, p.size).joinToString(".")
            else p.subList(p.size - 2, p.size).joinToString(".")
        }

        fun hostOf(url: String): String {
            val i = url.indexOf("://")
            if (i < 0) return ""
            var s = i + 3
            var e = s
            while (e < url.length) { val c = url[e]; if (c == '/' || c == '?' || c == '#' || c == ':' ) break; e++ }
            // user info
            val at = url.substring(s, e).lastIndexOf('@')
            if (at >= 0) s += at + 1
            return url.substring(s, e).lowercase()
        }

        private fun isTok(c: Char) = (c in 'a'..'z') || (c in '0'..'9') || c == '%'
        private fun isSep(c: Char) = !((c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_' || c == '-' || c == '.' || c == '%')

        private val TYPE_NAMES = mapOf(
            "script" to T_SCRIPT, "image" to T_IMAGE, "stylesheet" to T_CSS, "css" to T_CSS,
            "xmlhttprequest" to T_XHR, "xhr" to T_XHR, "subdocument" to T_FRAME, "frame" to T_FRAME,
            "font" to T_FONT, "media" to T_MEDIA, "object" to T_OBJECT, "other" to T_OTHER,
            "ping" to T_PING, "websocket" to T_WS, "popup" to T_POPUP, "popunder" to T_POPUP
        )
    }

    class Rule(val pat: String, val flags: Int, val types: Int, val inc: Array<String>?, val exc: Array<String>?, val re: Regex? = null) {
        val parts: List<String> = pat.split('*')
        var to: Array<String>? = null   // "to=" and "denyallow=": which sites the request may or may not go to
        var notTo: Array<String>? = null
    }

    private val blockHost = HashMap<String, ArrayList<Rule>>()
    private val blockTok = HashMap<String, ArrayList<Rule>>()
    private val blockAny = ArrayList<Rule>()
    // plain "||host^" rules with no options (most of the big host lists), kept as bare names to save memory
    private val plainHost = HashSet<String>()
    private val blockRe = ArrayList<Rule>()
    private val allowRe = ArrayList<Rule>()
    private val procSpecific = HashMap<String, ArrayList<String>>()
    private val allowHost = HashMap<String, ArrayList<Rule>>()
    private val allowTok = HashMap<String, ArrayList<Rule>>()
    private val allowAny = ArrayList<Rule>()

    private val genericCss = StringBuilder()
    private var genericCount = 0
    private val specific = HashMap<String, ArrayList<String>>()
    private val specificOff = HashMap<String, HashSet<String>>()
    private val specificNot = HashMap<String, HashSet<String>>()   // the "~" part of a rule's own sites, which says nothing about other rules
    private val genericDrop = HashSet<String>()   // exceptions written for every site
    // scriptlets: "example.com##+js(name, arg, arg)" and the exceptions "example.com#@#+js(name, arg)". "" is every site.
    private val scr = HashMap<String, ArrayList<String>>()
    private val scrOff = HashMap<String, HashSet<String>>()
    var ruleCount = 0
        private set
    // "@@||site^$generichide" and "$elemhide" turn hiding off for a site
    // "redirect=" and "redirect-rule=": what to hand over instead of a blocked file, and the exceptions that stop it
    private val redirects = ArrayList<Redirect>()
    private val noRedirects = ArrayList<Redirect>()
    class Redirect(val rule: Rule, val name: String, val priority: Int)
    private val genericOff = HashSet<String>()
    // rules that act on an address or its answer rather than blocking a file: removeparam, urlskip, csp, replace and document
    class Side(val rule: Rule, val value: String)
    private val side = HashMap<String, ArrayList<Side>>()
    private val sideOff = HashMap<String, ArrayList<Side>>()
    private val procOff = HashMap<String, HashSet<String>>()
    private val hideOff = HashSet<String>()
    private val badFilters = HashSet<String>()
    // only uBlock Origin's own lists may use the scripts that can write any value or click things
    private var trusted = false

    fun isEmpty() = ruleCount == 0 && genericCount == 0 && specific.isEmpty() && scr.isEmpty()

    // ---------- reading lists ----------

    /** [bare] is for lists the person added themselves: lines that are just a domain name block that site. Hosts file lines ("0.0.0.0 example.com") work in every list. */
    fun addList(text: String, bare: Boolean = false, fromUbo: Boolean = false) {
        trusted = fromUbo
        var start = 0
        val n = text.length
        while (start < n) {
            var end = text.indexOf('\n', start)
            if (end < 0) end = n
            var line = text.substring(start, end)
            start = end + 1
            if (line.endsWith("\r")) line = line.substring(0, line.length - 1)
            line = line.trim()
            if (line.isEmpty()) continue
            val c0 = line[0]
            if (c0 == '!' || c0 == '[') continue
            if (c0 == '#' && (line == "#" || line.startsWith("# ") || (bare && !line.startsWith("##") && !line.startsWith("#@") && !line.startsWith("#?") && !line.startsWith("#$") && !line.startsWith("#%")))) continue
            if (badFilters.isNotEmpty() && line in badFilters) continue
            try { if (!addHostLine(line, bare)) addLine(line) } catch (e: Exception) { }
        }
    }

    /** "rule$badfilter" cancels "rule" in any list, so these are read from every list before the lists themselves. */
    fun addBadFilters(text: String) {
        var at = text.indexOf("badfilter")
        while (at >= 0) {
            val a = text.lastIndexOf('\n', at) + 1
            var b = text.indexOf('\n', at); if (b < 0) b = text.length
            val line = text.substring(a, b).trim()
            for (t in listOf(",badfilter", "\$badfilter,", "\$badfilter")) {
                val k = line.indexOf(t)
                if (k >= 0 && !line.startsWith("!")) { badFilters.add(if (t == "\$badfilter,") line.replace("badfilter,", "") else line.removeRange(k, k + t.length)); break }
            }
            at = text.indexOf("badfilter", b)
        }
    }

    private fun hostOk(h: String) = h.length in 4..253 && h.contains('.') && h.all { (it in 'a'..'z') || (it in '0'..'9') || it == '.' || it == '-' || it == '_' } && !h.startsWith(".") && !h.endsWith(".")

    /** Hosts file lines and (for the person's own lists) bare domain names. True when the line was one of those. */
    private fun addHostLine(line: String, bare: Boolean): Boolean {
        val l = line.substringBefore(" #").trim().lowercase()
        val parts = l.split(' ', '\t').filter { it.isNotEmpty() }
        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::" || parts[0] == "::1")) {
            for (i in 1 until parts.size) { val h = parts[i]; if (h != "localhost" && hostOk(h) && plainHost.add(h)) ruleCount++ }
            return true
        }
        if (bare && parts.size == 1 && hostOk(l)) { if (plainHost.add(l)) ruleCount++; return true }
        return false
    }

    private fun addLine(line: String) {
        // hiding rules. "#?#" marks one that needs a script, "#@#" and "#@?#" are exceptions.
        for ((mark, exception) in MARKS) {
            val k = line.indexOf(mark)
            if (k >= 0) { addCosmetic(line.substring(0, k), line.substring(k + mark.length).trim(), exception); return }
        }
        if (line.contains("#$#") || line.contains("#%#") || line.contains("#@$#") || line.contains("$$")) return
        addNetwork(line)
    }

    private fun addCosmetic(domains: String, sel: String, exception: Boolean) {
        if (sel.isEmpty()) return
        if (sel.startsWith("+js(") && sel.endsWith(")")) { addScriptlet(domains, sel.substring(4, sel.length - 1).trim(), exception); return }
        if (sel.startsWith("+js")) return
        // "^" rules cut something out of the page before it runs. Here a script is emptied, and anything else removed.
        if (sel.startsWith("^")) {
            val body = sel.substring(1)
            if (domains.isEmpty() || body.startsWith("responseheader")) return
            val script = HTML_SCRIPT.find(body)
            if (script != null && !script.groupValues[1].contains(":has-text(")) addScriptlet(domains, "rmnt, script, " + script.groupValues[1].replace(",", "\\,"), exception)
            else addProc(domains, "$body:remove()", exception)
            return
        }
        var s2 = sel
        s2 = s2.replace(":-abp-contains(", ":has-text(").replace(":contains(", ":has-text(").replace(":-abp-has(", ":has(").replace(":nth-ancestor(", ":upward(")
        if (s2.contains(":-abp-") || s2.contains(":matches-prop(") || s2.contains(":if(") || s2.contains(":if-not(")) return
        val act = REMOVE_OP.find(s2)
        if (act != null) {
            val base = s2.substring(0, act.range.first)
            val arg = act.groupValues[2].trim('"', '\'')
            if (domains.isEmpty() || base.isEmpty()) return
            if (!PROC.containsMatchIn(base) && !arg.startsWith("/"))
                addScriptlet(domains, "remove-" + act.groupValues[1] + ", " + arg + ", " + base.replace(",", "\\,"), exception)
            else addProc(domains, s2, exception)
            return
        }
        if (PROC.containsMatchIn(s2)) { if (!s2.contains(":style(")) addProc(domains, s2, exception); return }
        if (s2.contains("^") && !s2.contains("^=")) return
        if (sel.contains("\\")) return
        // a rule is kept ready to write out: "selector{...}"
        val k = sel.indexOf(":style(")
        val rule = if (k < 0) {
            if (sel.contains("{") || sel.contains("}")) return
            sel + HIDE
        } else {
            if (k == 0 || !sel.endsWith(")")) return
            val head = sel.substring(0, k)
            val style = sel.substring(k + 7, sel.length - 1)
            // a list may restyle, but not fetch anything or break out of its own block
            if (head.contains("{") || head.contains("}") || style.contains("{") || style.contains("}") || style.contains("/*") || style.contains("url(", true) || style.contains("image-set", true)) return
            "$head{$style}\n"
        }
        val all = domains.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val hosts = all.filter { !it.startsWith("~") }
        if (domains.isEmpty()) {
            if (exception) genericDrop.add(rule) else if (genericCount < 30000) { genericCss.append(rule); genericCount++ }
            return
        }
        if (hosts.isEmpty()) {   // everywhere but on these sites
            if (exception || genericCount >= 30000) return
            genericCss.append(rule); genericCount++
            for (h in all) specificOff.getOrPut(h.substring(1)) { HashSet() }.add(rule)
            return
        }
        for (h in hosts) {
            if (exception) specificOff.getOrPut(h) { HashSet() }.add(rule)
            else specific.getOrPut(h) { ArrayList() }.add(rule)
        }
        if (!exception) for (h in all) if (h.startsWith("~")) specificNot.getOrPut(h.substring(1)) { HashSet() }.add(rule)
    }

    private fun addProc(domains: String, sel: String, exception: Boolean) {
        if (domains.isEmpty()) return
        for (h in domains.split(',').map { it.trim().lowercase() }) {
            if (h.startsWith("~")) { if (!exception) procOff.getOrPut(h.substring(1)) { HashSet() }.add(sel); continue }
            if (h.isEmpty() || !domainOk(h)) continue
            if (exception) procOff.getOrPut(h) { HashSet() }.add(sel) else procSpecific.getOrPut(h) { ArrayList() }.add(sel)
        }
    }

    private fun addScriptlet(domains: String, body: String, exception: Boolean) {
        val name = body.substringBefore(',').trim().removeSuffix(".js")
        if (!exception && !trusted && (name.startsWith("trusted-") || name == "rpnt" || name == "replace-node-text")) return
        val hosts = if (domains.isEmpty()) listOf("") else domains.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (hosts.all { it.startsWith("~") }) return
        for (h in hosts) {
            if (h.startsWith("~")) { if (!exception && body.isNotEmpty()) scrOff.getOrPut(h.substring(1)) { HashSet() }.add(body); continue }
            if (!domainOk(h)) continue
            if (exception) scrOff.getOrPut(h) { HashSet() }.add(body.ifEmpty { "*" })
            else if (body.isNotEmpty()) scr.getOrPut(h) { ArrayList() }.add(body)
        }
    }

    private fun addNetwork(raw: String) {
        var line = raw
        var allow = false
        if (line.startsWith("@@")) { allow = true; line = line.substring(2) }
        var opts: String? = null
        // A regex rule's options start after its closing slash. They can end in a slash or hold a $ of their own (ipaddress=/...$/),
        // and reading the whole line as one regex turns every | in the options into "or", which blocks almost anything.
        val re0 = if (line.startsWith("/")) REGEX_OPTS.find(line) else null
        val v0 = if (re0 == null) VALUE_OPTS.find(line) else null
        val d = if (re0 != null) re0.range.first + 1 else v0?.range?.first ?: line.lastIndexOf('$')
        if (d >= 0 && (re0 != null || !(line.startsWith("/") && line.endsWith("/")))) {
            opts = line.substring(d + 1)
            line = line.substring(0, d)
        }
        val isRegex = line.startsWith("/") && line.endsWith("/") && line.length > 2
        var flags = 0
        var types = 0
        var neg = 0
        var inc: Array<String>? = null
        var exc: Array<String>? = null
        val sides = ArrayList<Pair<String, String>>()
        var redirect: String? = null
        var priority = 0
        var redirectOnly = false
        var to: Array<String>? = null
        var notTo: Array<String>? = null
        if (allow && opts != null && addHideOff(line, opts)) return
        if (opts != null) {
            for (o0 in splitOpts(opts)) {
                var o = o0.trim().lowercase()
                if (o.isEmpty()) continue
                val key = o.substringBefore('=')
                if (key == "removeparam" || key == "urlskip" || key == "csp" || key == "replace") {
                    // only uBlock Origin's own lists may rewrite what a site sends
                    if (key == "replace" && !allow && !trusted) return
                    sides.add(key to o0.trim().substringAfter('=', "")); continue
                }
                val no = o.startsWith("~")
                if (no) o = o.substring(1)
                when {
                    o == "third-party" || o == "3p" -> flags = flags or (if (no) F_1P else F_3P)
                    o == "first-party" || o == "1p" -> flags = flags or (if (no) F_3P else F_1P)
                    o == "important" -> flags = flags or F_IMPORTANT
                    o == "match-case" -> { }
                    o == "all" -> { if (!no) { types = T_ALL; sides.add("document" to "") } }
                    (o == "document" || o == "doc") && !no -> sides.add("document" to "")
                    o.startsWith("domain=") || o.startsWith("from=") -> {
                        val a = ArrayList<String>(); val b = ArrayList<String>()
                        for (x in o.substring(o.indexOf('=') + 1).split('|')) { if (x.startsWith("~")) b.add(x.substring(1)) else if (x.isNotEmpty()) a.add(x) }
                        if (a.isNotEmpty()) inc = a.toTypedArray()
                        if (b.isNotEmpty()) exc = b.toTypedArray()
                    }
                    o == "redirect" || o == "redirect-rule" || o.startsWith("redirect=") || o.startsWith("redirect-rule=") -> {
                        val v = o.substringAfter('=', "")
                        redirect = v.substringBefore(':')
                        priority = v.substringAfter(':', "").toIntOrNull() ?: 0
                        redirectOnly = o.startsWith("redirect-rule")
                        // an exception only ever cancels the stand-in, never the blocking
                        if (allow) redirectOnly = true
                    }
                    o.startsWith("to=") || o.startsWith("denyallow=") -> {
                        val a = ArrayList<String>(); val b = ArrayList<String>()
                        val deny = o.startsWith("d")
                        for (x in o.substring(o.indexOf('=') + 1).split('|')) { if (x.startsWith("~")) b.add(x.substring(1)) else if (x.isNotEmpty()) (if (deny) b else a).add(x) }
                        if (a.isNotEmpty()) to = a.toTypedArray()
                        if (b.isNotEmpty()) notTo = (notTo?.toList().orEmpty() + b).toTypedArray()
                    }
                    TYPE_NAMES.containsKey(o) -> { if (no) neg = neg or TYPE_NAMES[o]!! else types = types or TYPE_NAMES[o]!! }
                    else -> return // redirect, csp, removeparam, document and the rest are not handled
                }
            }
        }
        // "$doc" on its own blocks only the page, so it must not turn into a rule for every file
        val onlySide = types == 0 && neg == 0 && sides.isNotEmpty()
        // the same "doc" option blocks a page on its own, and otherwise only says where another rule applies
        val isDoc = sides.any { it.first == "document" }
        if (isDoc && sides.any { it.first != "document" }) sides.removeAll { it.first == "document" }
        val sideTypes = when { types == 0 && neg == 0 && !isDoc -> T_ALL or T_DOC; types == 0 && neg != 0 -> (T_ALL and neg.inv()) or T_DOC; else -> types or (if (isDoc) T_DOC else 0) }
        if (types == 0) types = T_ALL
        if (neg != 0) types = types and neg.inv()
        if (types == 0) return

        if (sides.isNotEmpty()) {
            var pat = line
            var f = flags
            var re: Regex? = null
            if (isRegex) re = try { Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE) } catch (e: Exception) { return }
            else {
                if (pat.startsWith("||")) { f = f or F_HOST; pat = pat.substring(2) }
                else if (pat.startsWith("|")) { f = f or F_START; pat = pat.substring(1) }
                if (pat.endsWith("|")) { f = f or F_END; pat = pat.dropLast(1) }
            }
            val r = Rule(if (re != null) "" else pat.lowercase(), f, sideTypes, inc, exc, re).also { it.to = to; it.notTo = notTo }
            for ((k, v) in sides) (if (allow) sideOff else side).getOrPut(k) { ArrayList() }.add(Side(r, v))
            // "$all" also blocks files, everything else here is done
            if (onlySide || sides.any { it.first != "document" }) return
        }

        // a stand-in rule is kept on the side. "redirect=" also blocks, "redirect-rule=" only answers for what is blocked anyway.
        fun standIn(r: Rule) { val name = redirect ?: return; (if (allow) noRedirects else redirects).add(Redirect(r, name, priority)) }
        if (isRegex) {
            val re = try { Regex(line.substring(1, line.length - 1), RegexOption.IGNORE_CASE) } catch (e: Exception) { return }
            val rr = Rule("", flags, types, inc, exc, re).also { it.to = to; it.notTo = notTo }
            standIn(rr)
            if (redirectOnly) return
            ruleCount++
            (if (allow) allowRe else blockRe).add(rr)
            return
        }
        var p = line
        if (p.startsWith("||")) { flags = flags or F_HOST; p = p.substring(2) }
        else if (p.startsWith("|")) { flags = flags or F_START; p = p.substring(1) }
        if (p.endsWith("|")) { flags = flags or F_END; p = p.substring(0, p.length - 1) }
        p = p.lowercase()
        if (p.isEmpty() || p == "*") { if (inc == null) return }
        if (!allow && opts == null && flags == F_HOST && inc == null && exc == null && to == null && notTo == null && p.length > 3 && p.endsWith("^")) {
            val hn = p.substring(0, p.length - 1)
            if (hn.all { isTok(it) || it == '.' || it == '-' || it == '_' } && hn.contains('.')) { plainHost.add(hn); ruleCount++; return }
        }
        val rule = Rule(p, flags, types, inc, exc).also { it.to = to; it.notTo = notTo }
        standIn(rule)
        if (redirectOnly) return
        ruleCount++

        val hostMap = if (allow) allowHost else blockHost
        val tokMap = if (allow) allowTok else blockTok
        val anyList = if (allow) allowAny else blockAny
        if (flags and F_HOST != 0) {
            var e = 0
            while (e < p.length && (isTok(p[e]) || p[e] == '.' || p[e] == '-' || p[e] == '_')) e++
            if (e > 0 && (e == p.length || p[e] == '^' || p[e] == '/' || p[e] == ':' || p[e] == '?')) {
                hostMap.getOrPut(p.substring(0, e)) { ArrayList(1) }.add(rule)
                return
            }
        }
        val tok = bestToken(p, flags)
        if (tok != null) tokMap.getOrPut(tok) { ArrayList(1) }.add(rule) else anyList.add(rule)
    }

    private fun addHideOff(pattern: String, opts: String): Boolean {
        val o = opts.lowercase().split(',')
        val all = o.any { it == "elemhide" || it == "ehide" }
        if (!all && o.none { it == "generichide" || it == "ghide" }) return false
        val set = if (all) hideOff else genericOff
        val p = pattern.lowercase()
        // only whole sites: "||site^", "||site/", or "*" with a list of domains. Rules for one path are left out.
        if (p.startsWith("||")) {
            val h = p.substring(2).removeSuffix("/").removeSuffix("^")
            if (h.isNotEmpty() && h.all { isTok(it) || it == '.' || it == '-' || it == '*' } && domainOk(h)) set.add(h)
        } else if (p.isEmpty() || p == "*") {
            for (x in o) if (x.startsWith("domain=")) for (d in x.substring(7).split('|')) if (!d.startsWith("~") && d.isNotEmpty() && domainOk(d)) set.add(d)
        }
        return true
    }

    // the longest run of letters and digits that can't be cut off by a wildcard
    private fun bestToken(p: String, flags: Int): String? {
        var best: String? = null
        var i = 0
        val n = p.length
        while (i < n) {
            if (!isTok(p[i])) { i++; continue }
            var j = i
            while (j < n && isTok(p[j])) j++
            val leftOk = i > 0 && p[i - 1] != '*' || (i == 0 && flags and (F_START or F_HOST) != 0)
            val rightOk = j < n && p[j] != '*' || (j == n && flags and F_END != 0)
            if (leftOk && rightOk && j - i >= 3 && (best == null || j - i > best.length)) best = p.substring(i, j)
            i = j
        }
        return best
    }

    // ---------- blocking ----------

    fun shouldBlock(url: String, pageHost: String, type: Int): Boolean = eval(url, pageHost, type, false) and R_BLOCKED != 0

    /** For the "check the filtering" tool: [R_HIT] a blocking rule matches, [R_ALLOW] an exception rule matches, [R_BLOCKED] the request ends up blocked. */
    fun inspect(url: String, pageHost: String, type: Int): Int = eval(url, pageHost, type, true)

    private fun eval(url: String, pageHost: String, type: Int, full: Boolean): Int {
        if (ruleCount == 0) return 0
        val u = url.lowercase()
        val host = hostOf(u)
        if (host.isEmpty()) return 0
        val third = pageHost.isNotEmpty() && registrable(host) != registrable(pageHost)
        val toks = tokens(u)
        var important = false
        var hit = false
        // blocking rules
        run {
            var h = host
            while (true) {
                if (type and T_ALL != 0 && plainHost.contains(h)) hit = true   // a plain rule is about files, a pop-up needs one that says so
                val l = blockHost[h]
                if (l != null) for (r in l) if (matches(r, u, host, pageHost, third, type)) { hit = true; if (r.flags and F_IMPORTANT != 0) important = true }
                val dot = h.indexOf('.')
                if (dot < 0) break
                h = h.substring(dot + 1)
            }
            for (t in toks) { val l = blockTok[t]; if (l != null) for (r in l) if (matches(r, u, host, pageHost, third, type)) { hit = true; if (r.flags and F_IMPORTANT != 0) important = true } }
            for (r in blockAny) if (matches(r, u, host, pageHost, third, type)) { hit = true; if (r.flags and F_IMPORTANT != 0) important = true }
            for (r in blockRe) if (matches(r, u, host, pageHost, third, type)) { hit = true; if (r.flags and F_IMPORTANT != 0) important = true }
        }
        if (!hit && !full) return 0
        // exceptions. An exception written with $important also wins over blocking rules written with $important.
        var allowed = false
        var allowedImp = false
        run {
            var h = host
            while (true) {
                val l = allowHost[h]
                if (l != null) for (r in l) if (matches(r, u, host, pageHost, third, type)) { allowed = true; if (r.flags and F_IMPORTANT != 0) allowedImp = true }
                val dot = h.indexOf('.')
                if (dot < 0) break
                h = h.substring(dot + 1)
            }
            for (t in toks) { val l = allowTok[t]; if (l != null) for (r in l) if (matches(r, u, host, pageHost, third, type)) { allowed = true; if (r.flags and F_IMPORTANT != 0) allowedImp = true } }
            for (r in allowAny) if (matches(r, u, host, pageHost, third, type)) { allowed = true; if (r.flags and F_IMPORTANT != 0) allowedImp = true }
            for (r in allowRe) if (matches(r, u, host, pageHost, third, type)) { allowed = true; if (r.flags and F_IMPORTANT != 0) allowedImp = true }
        }
        var res = 0
        if (hit) res = res or R_HIT
        if (allowed) res = res or R_ALLOW
        if (hit && (if (important) !allowedImp else !allowed)) res = res or R_BLOCKED
        return res
    }

    /** The name of the stand-in for a request that is being blocked, or null when it should just fail. */
    fun redirect(url: String, pageHost: String, type: Int): String? {
        val u = url.lowercase()
        val host = hostOf(u)
        if (host.isEmpty()) return null
        val third = pageHost.isNotEmpty() && registrable(host) != registrable(pageHost)
        var best: Redirect? = null
        for (r in redirects) if ((best == null || r.priority > best.priority) && matches(r.rule, u, host, pageHost, third, type)) {
            if (noRedirects.none { (it.name.isEmpty() || it.name == r.name) && matches(it.rule, u, host, pageHost, third, type) }) best = r
        }
        return best?.name?.takeIf { it.isNotEmpty() && it != "none" }
    }

    private fun tokens(u: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        val n = u.length
        while (i < n) {
            if (!isTok(u[i])) { i++; continue }
            var j = i
            while (j < n && isTok(u[j])) j++
            if (j - i >= 3) out.add(u.substring(i, j))
            i = j
        }
        return out
    }

    private fun domainIn(host: String, list: Array<String>): Boolean {
        for (d in list) if (if (d.endsWith(".*")) d in hostKeys(host) else host == d || host.endsWith(".$d")) return true
        return false
    }

    /** A rule's domain is an address, or "name.*" for that site on any ending. */
    private fun domainOk(d: String) = !d.contains('*') || (d.endsWith(".*") && d.indexOf('*') == d.length - 1)

    /** Every domain a rule could be written under for this page: the address and each parent of it, then the same without the ending, as "name.*". */
    private fun hostKeys(host: String): ArrayList<String> {
        val keys = ArrayList<String>()
        var h = host
        while (true) { keys.add(h); val dot = h.indexOf('.'); if (dot < 0) break; h = h.substring(dot + 1) }
        val p = host.split('.')
        // co.uk, com.au and the like are one ending
        val end = if (p.size >= 3 && p[p.size - 1].length == 2 && p[p.size - 2] in SECOND_LEVEL) 2 else 1
        for (i in 0 until p.size - end) keys.add(p.subList(i, p.size - end).joinToString(".") + ".*")
        return keys
    }
    private val MARKS = listOf("#@?#" to true, "#?#" to false, "#@#" to true, "##" to false)
    private val PROC = Regex(":(has-text|upward|remove|xpath|matches-attr|matches-path|matches-media|matches-css|matches-css-before|matches-css-after|others|watch-attr|min-text-length)\\(")
    private val HTML_SCRIPT = Regex("^script:has-text\\((.*)\\)$")
    private val REMOVE_OP = Regex(":remove-(attr|class)\\(([^)]*)\\)$")
    private val SECOND_LEVEL = setOf("co", "com", "net", "org", "gov", "edu", "ac", "or", "ne")

    private fun matches(r: Rule, u: String, host: String, pageHost: String, third: Boolean, type: Int): Boolean {
        if (r.types and type == 0) return false
        if (r.flags and F_3P != 0 && !third) return false
        if (r.flags and F_1P != 0 && third) return false
        if (r.inc != null && !domainIn(pageHost, r.inc)) return false
        if (r.exc != null && domainIn(pageHost, r.exc)) return false
        r.to?.let { if (!domainIn(host, it)) return false }
        r.notTo?.let { if (domainIn(host, it)) return false }
        val re = r.re
        if (re != null) return re.containsMatchIn(u)
        return matchPattern(r, u)
    }

    private fun matchPattern(r: Rule, u: String): Boolean {
        val parts = r.parts
        val f = r.flags
        val first = parts[0]
        // where the first piece may begin
        if (f and F_HOST != 0) {
            val hs = u.indexOf("://") + 3
            var he = hs
            while (he < u.length && u[he] != '/' && u[he] != '?' && u[he] != '#' && u[he] != ':') he++
            var pos = hs
            while (pos <= he) {
                val e = matchHere(u, first, pos, parts.size == 1, r.flags and F_END != 0)
                if (e >= 0 && matchRest(parts, 1, u, e, f)) return true
                // the next label start
                val dot = u.indexOf('.', pos)
                if (dot < 0 || dot >= he) break
                pos = dot + 1
            }
            return false
        }
        if (f and F_START != 0) {
            val e = matchHere(u, first, 0, parts.size == 1, f and F_END != 0)
            return e >= 0 && matchRest(parts, 1, u, e, f)
        }
        var pos = 0
        while (pos <= u.length) {
            val e = matchHere(u, first, pos, parts.size == 1, f and F_END != 0)
            if (e >= 0 && matchRest(parts, 1, u, e, f)) return true
            pos++
        }
        return false
    }

    private fun matchRest(parts: List<String>, idx: Int, u: String, from: Int, f: Int): Boolean {
        if (idx >= parts.size) return true
        val last = idx == parts.size - 1
        val part = parts[idx]
        if (part.isEmpty()) return if (last) true else matchRest(parts, idx + 1, u, from, f)
        var pos = from
        while (pos <= u.length) {
            val e = matchHere(u, part, pos, last, f and F_END != 0)
            if (e >= 0 && matchRest(parts, idx + 1, u, e, f)) return true
            pos++
        }
        return false
    }

    // does the piece match at pos? returns where it ends, or -1. A piece has no wildcards but may have ^
    private fun matchHere(u: String, part: String, pos: Int, last: Boolean, endAnchor: Boolean): Int {
        var i = pos
        for (c in part) {
            if (c == '^') {
                if (i == u.length) continue
                if (!isSep(u[i])) return -1
                i++
            } else {
                if (i >= u.length || u[i] != c) return -1
                i++
            }
        }
        if (last && endAnchor && i != u.length) return -1
        return i
    }

    // ---------- hiding ----------

    private var genericBuilt: String? = null

    /** The scriptlet calls for a page, as JSON: [["set-constant","a.b","true"], ...]. "[]" when there are none. */
    @Synchronized
    fun scriptlets(host0: String): String {
        if (scr.isEmpty()) return "[]"
        val host = host0.lowercase()
        val keys = hostKeys(host)
        keys.add("")
        val off = HashSet<String>()
        for (k in keys) scrOff[k]?.let { off.addAll(it) }
        if ("*" in off) return "[]"
        val seen = HashSet<String>()
        val sb = StringBuilder("[")
        for (k in keys) {
            val list = scr[k] ?: continue
            for (body in list) {
                if (body in off || !seen.add(body)) continue
                if (sb.length > 1) sb.append(',')
                sb.append('[')
                var first = true
                for (a in splitArgs(body)) { if (!first) sb.append(','); first = false; sb.append(jsonStr(a)) }
                sb.append(']')
            }
        }
        return sb.append(']').toString()
    }

    private fun splitArgs(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] == ',') { sb.append(','); i += 2; continue }
            if (c == ',') { out.add(unquote(sb.toString().trim())); sb.setLength(0) } else sb.append(c)
            i++
        }
        out.add(unquote(sb.toString().trim()))
        return out
    }

    private fun unquote(s: String): String =
        if (s.length >= 2 && (s[0] == '\'' || s[0] == '"') && s[s.length - 1] == s[0]) s.substring(1, s.length - 1) else s

    private fun jsonStr(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when {
            c == '\\' -> sb.append("\\\\")
            c == '"' -> sb.append("\\\"")
            c < ' ' -> sb.append(String.format("\\u%04x", c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    @Synchronized
    fun css(host0: String): String {
        val host = host0.lowercase()
        val sb = StringBuilder()
        val keys = hostKeys(host)
        if (keys.any { it in hideOff }) return ""
        var g = genericBuilt
        if (g == null) {
            g = if (genericDrop.isEmpty()) genericCss.toString() else genericCss.lineSequence().filter { it.isNotEmpty() && "$it\n" !in genericDrop }.joinToString("") { "$it\n" }
            genericBuilt = g
        }
        val off = HashSet<String>()
        for (k in keys) specificOff[k]?.let { off.addAll(it) }
        if (keys.none { it in genericOff }) appendWithout(sb, g, off)
        for (k in keys) specificNot[k]?.let { off.addAll(it) }
        val sel = LinkedHashSet<String>()
        for (k in keys) specific[k]?.let { for (s in it) if (s !in off) sel.add(s) }
        for (x in sel) sb.append(x)
        return sb.toString()
    }

    /** The rules for every site, less the ones this site has an exception for. Each rule is a line of its own. */
    private fun appendWithout(sb: StringBuilder, g: String, off: Set<String>) {
        val cuts = ArrayList<IntRange>()
        for (r in off) {
            var i = g.indexOf(r)
            while (i >= 0) { if (i == 0 || g[i - 1] == '\n') cuts.add(i until i + r.length); i = g.indexOf(r, i + r.length) }
        }
        var at = 0
        for (c in cuts.sortedBy { it.first }) { sb.append(g, at, c.first); at = c.last + 1 }
        sb.append(g, at, g.length)
    }

    /** The procedural hiding rules for a page, as a JSON list of strings. */
    @Synchronized
    fun proc(host0: String): String {
        val keys = hostKeys(host0.lowercase())
        val off = HashSet<String>()
        for (k in keys) procOff[k]?.let { off.addAll(it) }
        val sb = StringBuilder("[")
        var n = 0
        for (k in keys) procSpecific[k]?.let { for (s in it) { if (s in off) continue; if (n++ > 0) sb.append(','); sb.append(jsonStr(s)) } }
        return sb.append(']').toString()
    }

    // ---------- rules that act on an address or its answer ----------

    private fun splitOpts(s: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        var start = 0
        while (i < s.length) {
            // "replace=/a,b/c/g": the commas between the slashes are part of the value
            val slashes = if (s.startsWith("replace=/", i)) 3 else if (s.startsWith("removeparam=/", i)) 2 else 0
            if (slashes > 0) {
                var n = 0
                var j = s.indexOf('/', i)
                while (j < s.length) { if (s[j] == '\\') { j += 2; continue }; if (s[j] == '/' && ++n == slashes) break; j++ }
                i = j + 1; continue
            }
            if (s[i] == '\\') { i += 2; continue }
            if (s[i] == ',') { out.add(s.substring(start, i)); start = i + 1 }
            i++
        }
        if (start < s.length) out.add(s.substring(start))
        return out
    }

    /** The side rules of one kind that apply to an address, with the excepted ones taken away. */
    private fun sideFor(kind: String, url: String, pageHost: String, type: Int): List<Side> {
        val all = side[kind] ?: return emptyList()
        val u = url.lowercase()
        val host = hostOf(u)
        if (host.isEmpty()) return emptyList()
        val page = pageHost.ifEmpty { host }
        val third = registrable(host) != registrable(page)
        val hit = all.filter { matches(it.rule, u, host, page, third, type) }
        if (hit.isEmpty()) return hit
        val off = sideOff[kind]?.filter { matches(it.rule, u, host, page, third, type) } ?: return hit
        return hit.filter { h -> off.none { it.value.isEmpty() || it.value == h.value } }
    }

    /** True for a page that a "$document" rule says should not be opened at all. */
    fun docBlocked(url: String): Boolean = sideFor("document", url, "", T_DOC).isNotEmpty()

    /** [url] with the query parts that "removeparam" rules name taken out, or null when nothing changes. */
    fun removeParams(url: String, pageHost: String, type: Int): String? {
        val q = url.indexOf('?')
        if (q < 0) return null
        val rules = sideFor("removeparam", url, pageHost, type)
        if (rules.isEmpty()) return null
        val hash = url.indexOf('#', q).let { if (it < 0) url.length else it }
        val before = url.substring(q + 1, hash).split('&')
        var parts = before
        for (r in rules) {
            var v = r.value
            val not = v.startsWith("~")
            if (not) v = v.substring(1)
            val re = if (v.length > 2 && v.startsWith("/")) try {
                Regex(v.substring(1, v.lastIndexOf('/')), if (v.endsWith("i")) setOf(RegexOption.IGNORE_CASE) else emptySet())
            } catch (e: Exception) { continue } else null
            parts = parts.filter { p ->
                val named = when { v.isEmpty() -> true; re != null -> re.containsMatchIn(p); else -> p.substringBefore('=') == v }
                named == not
            }
        }
        if (parts.size == before.size) return null
        return url.substring(0, q) + (if (parts.isEmpty()) "" else "?" + parts.joinToString("&")) + url.substring(hash)
    }

    /** Where a redirecting link is really going, for "urlskip" rules, or null. */
    fun skip(url: String): String? {
        for (r in sideFor("urlskip", url, "", T_DOC)) {
            var v: String? = url
            for (step in r.value.split(' ').filter { it.isNotEmpty() }) v = v?.let { skipStep(it, step) }
            val out = v ?: continue
            if (out != url && (out.startsWith("http://") || out.startsWith("https://")) && hostOf(out).contains('.') && out.none { it <= ' ' }) return out
        }
        return null
    }

    private fun decode(s: String): String? = try { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { null }

    private fun skipStep(v: String, step: String): String? {
        val query = v.substringAfter('?', "").substringBefore('#')
        return when {
            step.startsWith("?") -> query.split('&').firstOrNull { it.substringBefore('=') == step.substring(1) }?.substringAfter('=', "")?.let { decode(it) }
            step.startsWith("&") -> step.substring(1).toIntOrNull()?.let { n -> query.split('&').getOrNull(n - 1)?.substringBefore('=') }?.let { decode(it) }
            step.length > 2 && step.startsWith("/") && step.endsWith("/") -> try {
                Regex(step.substring(1, step.length - 1)).find(v)?.let { it.groupValues.getOrNull(1) ?: it.value }
            } catch (e: Exception) { null }
            step == "+https" -> if (v.contains("://")) v else "https://$v"
            step == "-base64" || step == "-safebase64" -> base64(v)
            step == "-uricomponent" -> decode(v)
            else -> null
        }
    }

    private fun base64(s: String): String? {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = java.io.ByteArrayOutputStream()
        var bits = 0
        var n = 0
        for (c0 in s.trimEnd('=')) {
            val c = if (c0 == '-') '+' else if (c0 == '_') '/' else c0
            val k = abc.indexOf(c)
            if (k < 0) return null
            bits = (bits shl 6) or k
            n += 6
            if (n >= 8) { n -= 8; out.write((bits shr n) and 255) }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** The content security policies to put on a page. */
    fun csp(url: String): String {
        val v = sideFor("csp", url, "", T_DOC).map { it.value }.filter { it.isNotEmpty() }.distinct()
        return v.joinToString(",", "[", "]") { jsonStr(it) }
    }

    /** The "replace" rules that could apply on a page, as [address regex, search regex, flags, replacement]. */
    fun replacers(pageHost: String): String {
        val off = sideOff["replace"].orEmpty()
        val out = ArrayList<String>()
        for (r in side["replace"].orEmpty()) {
            val rule = r.rule
            if (rule.types and T_XHR == 0) continue
            if (rule.inc != null && !domainIn(pageHost, rule.inc)) continue
            if (rule.exc != null && domainIn(pageHost, rule.exc)) continue
            if (off.any { (it.value.isEmpty() || it.value == r.value) && (it.rule.inc == null || domainIn(pageHost, it.rule.inc)) && it.rule.pat == rule.pat }) continue
            val v = r.value
            if (!v.startsWith("/")) continue
            val cut = ArrayList<Int>()
            var i = 0
            while (i < v.length) { if (v[i] == '\\') { i += 2; continue }; if (v[i] == '/') cut.add(i); i++ }
            if (cut.size < 3) continue
            fun plain(x: String) = x.replace("\\,", ",").replace("\\/", "/")
            val search = plain(v.substring(1, cut[1]))
            val put = plain(v.substring(cut[1] + 1, cut[2])).replace("\\$", "$")
            out.add(listOf(addressRegex(rule), search, v.substring(cut[2] + 1).filter { it in "gimsu" }, put).joinToString(",", "[", "]") { jsonStr(it) })
        }
        return out.joinToString(",", "[", "]")
    }

    private fun addressRegex(r: Rule): String {
        r.re?.let { return it.pattern }
        val sb = StringBuilder()
        if (r.flags and F_HOST != 0) sb.append("^[a-z-]+://([^/?#]*\\.)?") else if (r.flags and F_START != 0) sb.append('^')
        for (c in r.pat) when {
            c == '*' -> sb.append(".*")
            c == '^' -> sb.append("(?:[^a-zA-Z0-9_.%-]|$)")
            c in "\\.+?()[]{}|$" -> sb.append('\\').append(c)
            else -> sb.append(c)
        }
        if (r.flags and F_END != 0) sb.append('$')
        return sb.toString()
    }
}
