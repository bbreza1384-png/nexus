package app.nexusvpn.engine

import android.content.Context
import java.io.File

/**
 * Early versions kept the pasted configuration, credentials included, as plain text. It is imported into the
 * encrypted database and the file is removed only when nothing in it failed, so no data is lost.
 */
fun migrateLegacyInput(context: Context, profiles: ProfileRepository) {
    val file = File(context.noBackupFilesDir, "active_input.txt")
    if (!file.exists()) return
    runCatching {
        val text = file.readText()
        if (text.isBlank()) {
            file.delete()
        } else {
            val report = profiles.importText(text)
            if (report.failed.isEmpty() && report.added + report.duplicates > 0) file.delete()
        }
    }
}
