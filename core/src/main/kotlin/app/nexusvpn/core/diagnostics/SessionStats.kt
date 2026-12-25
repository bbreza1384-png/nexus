package app.nexusvpn.core.diagnostics

import app.nexusvpn.core.ConnectionState
import java.util.concurrent.atomic.AtomicInteger

object SessionStats {
    /**
     * How often an established connection was lost since the last full stop. [newestFirst] is the state
     * history; with a capped history the result is a lower bound.
     */
    fun reconnects(newestFirst: List<ConnectionState>): Int {
        val session = newestFirst.takeWhile { it != ConnectionState.DISCONNECTED }.asReversed()
        return session.zipWithNext().count { (before, after) ->
            before == ConnectionState.CONNECTED &&
                (after == ConnectionState.RECONNECTING || after == ConnectionState.FAILING_OVER)
        }
    }
}

/** Results of VpnService.protect for the current engine. Counts only, no addresses. */
object SocketProtection {
    private val ok = AtomicInteger()
    private val failed = AtomicInteger()

    fun record(success: Boolean): Boolean {
        (if (success) ok else failed).incrementAndGet()
        return success
    }

    fun reset() {
        ok.set(0)
        failed.set(0)
    }

    val succeeded: Int get() = ok.get()
    val failures: Int get() = failed.get()
}
