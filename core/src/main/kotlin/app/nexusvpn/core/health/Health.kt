package app.nexusvpn.core.health

/** Counts consecutive failed health checks and says when it is time to reconnect. */
class HealthTracker(private val threshold: Int = 3) {
    var consecutiveFailures: Int = 0
        private set

    /** Records one check. Returns true when the failure threshold is reached (and the counter restarts). */
    fun record(ok: Boolean): Boolean {
        if (ok) {
            consecutiveFailures = 0
            return false
        }
        consecutiveFailures++
        if (consecutiveFailures >= threshold) {
            consecutiveFailures = 0
            return true
        }
        return false
    }
}

object Backoff {
    /** Waits (ms) before each reconnect attempt. The first attempt starts immediately. */
    val reconnectDelaysMs: LongArray = longArrayOf(0, 2_000, 5_000, 10_000, 20_000)
}
