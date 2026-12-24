package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.ConfigInput
import app.nexusvpn.core.config.Resolution
import java.io.File

/**
 * Keeps the one active configuration the user pasted, in app-private storage that is excluded from backups.
 * Phase 7 replaces this with Android Keystore encryption.
 */
class ConfigRepository(context: Context) {
    private val file = File(context.noBackupFilesDir, "active_input.txt")

    fun save(text: String) {
        file.writeAtomic(text.trim())
    }

    fun load(): String? = if (file.exists()) file.readText().takeIf { it.isNotBlank() } else null

    fun clear() {
        file.delete()
    }

    fun resolved(): Resolution? = load()?.let { ConfigInput.resolve(it) }
}
