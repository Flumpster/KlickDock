package app.flump.klickdock

/** Android cuts the network to an app that is out of sight. This lets a job tell it was cut off, and wait to carry on. */
object Away {
    @Volatile var away = false
        private set
    @Volatile private var times = 0

    fun left() { times++; away = true }
    fun back() { away = false }

    /** -1 while the app is out of sight, otherwise how many times it has been left. */
    fun mark(): Int = if (away) -1 else times

    /** True when the app is away now, or has been since [mark] was taken. */
    fun cutSince(mark: Int): Boolean = away || mark != times

    /** Holds a background thread until the app is back and the network has had a moment to return. */
    fun waitBack(stop: () -> Boolean = { false }) {
        while (away && !stop()) Thread.sleep(500)
        if (!stop()) Thread.sleep(1500)
    }
}
