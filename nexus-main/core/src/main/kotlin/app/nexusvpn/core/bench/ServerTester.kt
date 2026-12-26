package app.nexusvpn.core.bench

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Opens a TCP connection and returns the connect time in milliseconds, or null on failure or timeout. */
fun interface Connector {
    suspend fun connect(host: String, port: Int, timeoutMs: Int): Long?
}

data class Target(val id: Long, val host: String, val port: Int)

data class ProbeResult(
    val id: Long,
    val medianMs: Long?,
    val attempts: Int,
    val failures: Int,
    val testedAt: Long,
)

/** Tests many servers with bounded parallelism. Cancelling the calling coroutine cancels every test. */
class ServerTester(
    private val connector: Connector,
    private val parallelism: Int = 8,
    private val attempts: Int = 3,
    private val timeoutMs: Int = 4000,
    private val gapMs: Long = 250,
) {
    suspend fun testAll(
        targets: List<Target>,
        now: () -> Long = { System.currentTimeMillis() },
        onResult: (ProbeResult) -> Unit = {},
    ): List<ProbeResult> = coroutineScope {
        val gate = Semaphore(parallelism)
        val all = this
        targets.map { t ->
            async {
                gate.withPermit {
                    // A permit freed by a cancelled sibling must not start a new probe.
                    all.ensureActive()
                    val r = probe(t, now)
                    onResult(r)
                    r
                }
            }
        }.awaitAll()
    }

    private suspend fun probe(t: Target, now: () -> Long): ProbeResult {
        val ok = ArrayList<Long>()
        for (i in 0 until attempts) {
            currentCoroutineContext().ensureActive()
            val ms = connector.connect(t.host, t.port, timeoutMs)
            if (ms != null) ok.add(ms)
            if (i < attempts - 1 && gapMs > 0) delay(gapMs)
        }
        val median = if (ok.isEmpty()) null else ok.sorted()[ok.size / 2]
        return ProbeResult(t.id, median, attempts, attempts - ok.size, now())
    }
}

object Ranking {
    /** Lower is better. Every failed attempt costs one second. Untested or unreachable servers rank last. */
    fun score(r: ProbeResult?): Long {
        val ms = r?.medianMs ?: return Long.MAX_VALUE
        return ms + r.failures * 1000L
    }

    fun fastest(results: Collection<ProbeResult>): ProbeResult? =
        results.filter { it.medianMs != null }.minByOrNull { score(it) }
}
