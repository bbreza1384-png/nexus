package app.nexusvpn.core.bench

/** What happened when a server was last really used. [delayMs] is null when no traffic got through. */
data class Worked(val delayMs: Long?, val at: Long)

/** Real traffic says more than a TCP connect time, so it decides first. */
object ConnectOrder {
    private const val PROVEN_MS = 24 * 60 * 60_000L
    /** Short, because a failure may have been the phone's own network. */
    private const val FAILED_MS = 30 * 60_000L

    fun isProven(w: Worked?, now: Long): Boolean = w?.delayMs != null && now - w.at < PROVEN_MS

    private fun failed(w: Worked?, now: Long): Boolean = w != null && w.delayMs == null && now - w.at < FAILED_MS

    /** Proven servers first (fastest first), recently failed ones last, the rest in the order given. */
    fun <T> apply(items: List<T>, history: Map<Long, Worked>, now: Long, id: (T) -> Long): List<T> {
        val proven = items.filter { isProven(history[id(it)], now) }.sortedBy { history[id(it)]?.delayMs }
        val bad = items.filter { failed(history[id(it)], now) }
        return proven + items.filter { it !in proven && it !in bad } + bad
    }
}
