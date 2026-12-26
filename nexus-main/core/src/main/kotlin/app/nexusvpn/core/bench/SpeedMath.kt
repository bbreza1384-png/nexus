package app.nexusvpn.core.bench

import kotlin.math.abs

data class LatencyStats(val medianMs: Long?, val jitterMs: Long?, val lossPercent: Int)

object SpeedMath {
    /** Megabits per second, or null when nothing was measured. */
    fun mbps(bytes: Long, nanos: Long): Double? =
        if (bytes <= 0 || nanos <= 0) null else bytes * 8.0 * 1000.0 / nanos

    /** [samples] holds one entry per request, null for a failed one. Jitter is the mean change between successive replies. */
    fun latency(samples: List<Long?>): LatencyStats {
        val ok = samples.filterNotNull()
        val loss = if (samples.isEmpty()) 0 else (samples.size - ok.size) * 100 / samples.size
        val median = if (ok.isEmpty()) null else ok.sorted()[ok.size / 2]
        val jitter = if (ok.size < 2) null else ok.zipWithNext { a, b -> abs(b - a) }.sum() / (ok.size - 1)
        return LatencyStats(median, jitter, loss)
    }
}
