package app.nexusvpn.engine

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.MiniJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File

/** The most recent speed test results, newest first. */
class LabStore(context: Context) {
    data class Entry(
        val at: Long,
        val vpn: Boolean,
        val pingMs: Long?,
        val jitterMs: Long?,
        val lossPercent: Int,
        val dnsMs: Long?,
        val downMbps: Double?,
        val upMbps: Double?,
    )

    private val file = File(context.noBackupFilesDir, "lab_history.json")

    fun load(): List<Entry> = runCatching {
        (JsonReader.parse(file.readText()) as List<*>).mapNotNull { e ->
            val m = e as? Map<*, *> ?: return@mapNotNull null
            Entry(
                at = (m["at"] as Number).toLong(),
                vpn = m["vpn"] == true,
                pingMs = (m["ping"] as? Number)?.toLong(),
                jitterMs = (m["jitter"] as? Number)?.toLong(),
                lossPercent = (m["loss"] as? Number)?.toInt() ?: 0,
                dnsMs = (m["dns"] as? Number)?.toLong(),
                downMbps = (m["down"] as? Number)?.toDouble(),
                upMbps = (m["up"] as? Number)?.toDouble(),
            )
        }
    }.getOrDefault(emptyList())

    fun add(entry: Entry): List<Entry> {
        val all = (listOf(entry) + load()).take(20)
        val rows = all.map {
            linkedMapOf<String, Any?>(
                "at" to it.at, "vpn" to it.vpn, "ping" to it.pingMs, "jitter" to it.jitterMs,
                "loss" to it.lossPercent, "dns" to it.dnsMs, "down" to it.downMbps, "up" to it.upMbps,
            )
        }
        file.writeAtomic(MiniJson.write(rows))
        return all
    }
}

/** Records every connection state change and the traffic counters at the moment the tunnel came up. */
class ConnectionHistory(machine: ConnectionStateMachine, context: Context) {
    data class Event(val at: Long, val state: ConnectionState)

    data class Traffic(val received: Long, val sent: Long)

    private val file = File(context.noBackupFilesDir, "connection_history.txt")
    private val _events = MutableStateFlow(load())
    val events: StateFlow<List<Event>> = _events.asStateFlow()

    @Volatile private var baseline: Traffic? = null

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // drop(1): the initial STOPPED state is not an event.
            machine.state.drop(1).collect { s ->
                if (s == ConnectionState.CONNECTED && baseline == null) baseline = counters()
                if (s == ConnectionState.STOPPED || s == ConnectionState.FAILED) baseline = null
                val all = (listOf(Event(System.currentTimeMillis(), s)) + _events.value).take(50)
                _events.value = all
                runCatching { file.writeAtomic(all.joinToString("\n") { "${it.at} ${it.state.name}" }) }
            }
        }
    }

    /**
     * Approximate traffic of the current session, or null when not connected. It is the app's own
     * network usage, which is where the engine's connections to the server are counted.
     */
    fun sessionTraffic(): Traffic? {
        val start = baseline ?: return null
        val now = counters() ?: return null
        return Traffic((now.received - start.received).coerceAtLeast(0), (now.sent - start.sent).coerceAtLeast(0))
    }

    private fun counters(): Traffic? {
        val rx = TrafficStats.getUidRxBytes(Process.myUid())
        val tx = TrafficStats.getUidTxBytes(Process.myUid())
        val unsupported = TrafficStats.UNSUPPORTED.toLong()
        return if (rx == unsupported || tx == unsupported) null else Traffic(rx, tx)
    }

    private fun load(): List<Event> = runCatching {
        file.readLines().mapNotNull { line ->
            val parts = line.split(' ')
            val at = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val state = ConnectionState.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: return@mapNotNull null
            Event(at, state)
        }
    }.getOrDefault(emptyList())
}
