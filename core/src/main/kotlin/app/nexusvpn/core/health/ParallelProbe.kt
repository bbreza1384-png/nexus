package app.nexusvpn.core.health

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs blocking checks side by side and answers as soon as one of them succeeds. */
object ParallelProbe {
    /**
     * True at the first success; false when every check failed or [timeoutMs] passed. The limit also covers
     * what socket timeouts do not, such as a hanging name lookup. Slower checks finish on their own threads.
     */
    fun any(checks: List<() -> Boolean>, timeoutMs: Long): Boolean {
        val results = LinkedBlockingQueue<Boolean>()
        for (check in checks) {
            thread(isDaemon = true, name = "nexus-probe") {
                results.put(runCatching(check).getOrDefault(false))
            }
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        repeat(checks.size) {
            val ok = results.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return false
            if (ok) return true
        }
        return false
    }
}
