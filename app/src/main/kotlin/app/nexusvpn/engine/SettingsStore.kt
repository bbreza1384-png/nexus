package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.session.ConfigRevision
import java.io.File

/** Persists user settings in app-private storage. */
class SettingsStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "settings.json")

    fun load(): AppSettings = AppSettings.fromJson(if (file.exists()) file.readText() else null)

    fun save(settings: AppSettings) {
        file.writeAtomic(settings.toJson())
        ConfigRevision.bump()
    }
}
