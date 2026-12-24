package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.MiniJson
import java.io.File

/**
 * Keeps the user's subscription links. A link usually carries a private access token,
 * so the whole file is encrypted with the Keystore-backed [SecretBox].
 */
class SubscriptionStore(context: Context) {
    data class Sub(
        val id: Long,
        val url: String,
        val title: String,
        val allowHttp: Boolean,
        val updatedAt: Long,
        val count: Int,
        val upload: Long?,
        val download: Long?,
        val total: Long?,
        val expireEpochSeconds: Long?,
        val lastError: String?,
    ) {
        val used: Long? get() = if (upload == null && download == null) null else (upload ?: 0L) + (download ?: 0L)
    }

    private val file = File(context.noBackupFilesDir, "subscriptions.bin")

    @Synchronized
    fun list(): List<Sub> {
        if (!file.exists()) return emptyList()
        return try {
            val rows = JsonReader.parse(SecretBox.decrypt(file.readBytes())) as? List<*> ?: return emptyList()
            rows.mapNotNull { row ->
                val m = row as? Map<*, *> ?: return@mapNotNull null
                Sub(
                    id = m["id"] as? Long ?: return@mapNotNull null,
                    url = m["url"] as? String ?: return@mapNotNull null,
                    title = m["title"] as? String ?: "",
                    allowHttp = m["allowHttp"] as? Boolean ?: false,
                    updatedAt = m["updatedAt"] as? Long ?: 0L,
                    count = (m["count"] as? Long)?.toInt() ?: 0,
                    upload = m["upload"] as? Long,
                    download = m["download"] as? Long,
                    total = m["total"] as? Long,
                    expireEpochSeconds = m["expire"] as? Long,
                    lastError = m["error"] as? String,
                )
            }
        } catch (e: Exception) {
            // Keep the unreadable file: the next write would otherwise destroy it.
            runCatching { file.copyTo(File(file.path + ".bak"), overwrite = true) }
            emptyList()
        }
    }

    @Synchronized
    fun upsert(sub: Sub) {
        val all = list().toMutableList()
        val i = all.indexOfFirst { it.id == sub.id }
        if (i >= 0) all[i] = sub else all += sub
        write(all)
    }

    @Synchronized
    fun delete(id: Long) {
        write(list().filter { it.id != id })
    }

    private fun write(all: List<Sub>) {
        val rows = all.map {
            linkedMapOf<String, Any?>(
                "id" to it.id,
                "url" to it.url,
                "title" to it.title,
                "allowHttp" to it.allowHttp,
                "updatedAt" to it.updatedAt,
                "count" to it.count,
                "upload" to it.upload,
                "download" to it.download,
                "total" to it.total,
                "expire" to it.expireEpochSeconds,
                "error" to it.lastError,
            )
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(SecretBox.encrypt(MiniJson.write(rows)))
        if (!tmp.renameTo(file)) throw java.io.IOException("Could not save subscriptions")
    }
}
