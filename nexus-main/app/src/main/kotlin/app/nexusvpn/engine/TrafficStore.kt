package app.nexusvpn.engine

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.bench.HourUsage
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.MiniJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

/**
 * Hourly traffic history for the Statistics screen. While the tunnel is up it samples the app's own
 * network counters (that is where the engine's connection to the server is counted). Kept for 90 days.
 */
class TrafficStore(machine: ConnectionStateMachine, context: Context) {
    private val file = File(context.noBackupFilesDir, "traffic_hours.json")
    private val hours: MutableMap<Long, HourUsage> = load()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            machine.state.collectLatest { state ->
                if (state != ConnectionState.CONNECTED) return@collectLatest
                var last = counters() ?: return@collectLatest
                var ticks = 0
                try {
                    while (true) {
                        delay(SAMPLE_MS)
                        val now = counters() ?: continue
                        add(now.first - last.first, now.second - last.second)
                        last = now
                        if (++ticks % 6 == 0) save()
                    }
                } finally {
                    counters()?.let { add(it.first - last.first, it.second - last.second) }
                    save()
                }
            }
        }
    }

    @Synchronized
    fun records(): List<HourUsage> = hours.values.sortedBy { it.hour }

    @Synchronized
    private fun add(received: Long, sent: Long) {
        if (received <= 0L && sent <= 0L) return
        val hour = System.currentTimeMillis() / 3_600_000L
        val old = hours[hour] ?: HourUsage(hour, 0L, 0L)
        hours[hour] = HourUsage(hour, old.received + received.coerceAtLeast(0L), old.sent + sent.coerceAtLeast(0L))
    }

    @Synchronized
    private fun save() {
        val cutoff = System.currentTimeMillis() / 3_600_000L - KEEP_HOURS
        hours.keys.removeAll { it < cutoff }
        val rows = hours.values.map { linkedMapOf<String, Any?>("h" to it.hour, "r" to it.received, "s" to it.sent) }
        runCatching { file.writeAtomic(MiniJson.write(rows)) }
    }

    private fun load(): MutableMap<Long, HourUsage> {
        val out = HashMap<Long, HourUsage>()
        runCatching {
            for (e in JsonReader.parse(file.readText()) as List<*>) {
                val m = e as? Map<*, *> ?: continue
                val hour = (m["h"] as? Number)?.toLong() ?: continue
                out[hour] = HourUsage(hour, (m["r"] as? Number)?.toLong() ?: 0L, (m["s"] as? Number)?.toLong() ?: 0L)
            }
        }
        return out
    }

    private fun counters(): Pair<Long, Long>? {
        val rx = TrafficStats.getUidRxBytes(Process.myUid())
        val tx = TrafficStats.getUidTxBytes(Process.myUid())
        val unsupported = TrafficStats.UNSUPPORTED.toLong()
        return if (rx == unsupported || tx == unsupported) null else rx to tx
    }

    private companion object {
        const val SAMPLE_MS = 5_000L
        const val KEEP_HOURS = 24L * 90
    }
}
