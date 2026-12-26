package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.MiniJson
import java.io.File

/** User-made server groups: server id to group name. Separate from the subscription that added a server. */
class GroupStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "groups.json")

    fun load(): Map<Long, String> = runCatching {
        (JsonReader.parse(file.readText()) as Map<*, *>).entries.mapNotNull { (k, v) ->
            val id = k.toString().toLongOrNull() ?: return@mapNotNull null
            id to v.toString()
        }.toMap()
    }.getOrDefault(emptyMap())

    /** A blank [name] removes the server from its group. */
    fun assign(id: Long, name: String): Map<Long, String> {
        val all = LinkedHashMap(load())
        if (name.isBlank()) all.remove(id) else all[id] = name.trim().take(30)
        file.writeAtomic(MiniJson.write(all.mapKeys { it.key.toString() }))
        return all
    }
}
