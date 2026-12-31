package app.flump.klickdock

/**
 * Tells which addresses belong to the same site, from the official list of shared endings (web/js/00-sites.js).
 * The same rules are in web/js/06-vault.js (vSite and vNear), so change both together.
 */
object SiteNames {
    @Volatile private var ends: Set<String> = emptySet()

    val ready: Boolean get() = ends.isNotEmpty()

    /** Takes the text of 00-sites.js, where the list is the one quoted string. */
    fun read(js: String) { ends = HashSet(js.substringAfter('"', "").substringBefore('"').split(' ').filter { it.isNotEmpty() }) }

    /** The part that belongs to one owner. Empty when the address stands alone, null when the ending isn't on the list (home networks). */
    fun site(h: String): String? {
        if (h.isEmpty() || ':' in h || h.all { it in '0'..'9' || it == '.' }) return ""
        val p = h.split('.')
        for (i in p.indices) {
            val r = p.drop(i).joinToString(".")
            val up = p.drop(i + 1).joinToString(".")
            if ("!$r" in ends) return r
            if (r in ends || (up.isNotEmpty() && "*.$up" in ends)) return if (i > 0) p.drop(i - 1).joinToString(".") else ""
        }
        return null
    }

    /** How near a login saved for [h] is to page [p]: 0 the same address, 1 under it, 2 another address of the same site, FAR not the same site. */
    fun near(p: String, h: String, mode: String): Int {
        if (p.isEmpty() || h.isEmpty()) return FAR
        if (p == h) return 0
        if (mode == "host" || !ready) return FAR
        val under = p.endsWith(".$h")
        val s = site(p) ?: return if (under && '.' in h) 1 else FAR
        return if (s.isNotEmpty() && s == site(h)) { if (under) 1 else 2 } else FAR
    }

    const val FAR = 9
}
