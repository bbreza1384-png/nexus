package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.Worked
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.MiniJson
import java.io.File

/** Keeps the most recent test result of every server, with its timestamp, in app-private storage. */
class ProbeStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "probe_results.json")

    private val used = context.getSharedPreferences("server_history", Context.MODE_PRIVATE)

    /** Real results by server id, stored as "delay,time"; an empty delay is a failure. */
    fun history(): Map<Long, Worked> = used.all.mapNotNull { (key, value) ->
        val id = key.toLongOrNull() ?: return@mapNotNull null
        val parts = (value as? String)?.split(',') ?: return@mapNotNull null
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        id to Worked(parts[0].toLongOrNull(), at)
    }.toMap()

    fun remember(id: Long, delayMs: Long?) {
        used.edit().putString(id.toString(), "${delayMs ?: ""},${System.currentTimeMillis()}").apply()
    }

    fun load(): Map<Long, ProbeResult> {
        if (!file.exists()) return emptyMap()
        return try {
            val list = JsonReader.parse(file.readText()) as? List<*> ?: return emptyMap()
            val out = LinkedHashMap<Long, ProbeResult>()
            for (e in list) {
                val m = e as? Map<*, *> ?: continue
                val id = m["id"] as? Long ?: continue
                val at = m["at"] as? Long ?: continue
                out[id] = ProbeResult(
                    id = id,
                    medianMs = m["median"] as? Long,
                    attempts = (m["attempts"] as? Long)?.toInt() ?: 0,
                    failures = (m["failures"] as? Long)?.toInt() ?: 0,
                    testedAt = at,
                )
            }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun save(results: Collection<ProbeResult>) {
        val rows = results.map {
            linkedMapOf<String, Any?>(
                "id" to it.id,
                "median" to it.medianMs,
                "attempts" to it.attempts,
                "failures" to it.failures,
                "at" to it.testedAt,
            )
        }
        file.writeAtomic(MiniJson.write(rows))
    }
}
