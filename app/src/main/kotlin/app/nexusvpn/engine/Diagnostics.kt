package app.nexusvpn.engine

import android.content.Context
import android.os.Build
import app.nexusvpn.core.diagnostics.EventJournal
import app.nexusvpn.core.session.GuardStorage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileGuardStorage(context: Context) : GuardStorage {
    private val file = File(context.noBackupFilesDir, "engine_guard.txt")

    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(text: String) = file.writeAtomic(text)
}

/** The journal, kept across process death so that what led to a crash can still be read. */
fun persistentJournal(context: Context): EventJournal {
    val file = File(context.noBackupFilesDir, "events.log")
    val saved = runCatching { file.readLines() }.getOrDefault(emptyList())
    return EventJournal(saved, persist = { file.writeAtomic(it.joinToString("\n")) })
}

/** A report the user can share. It holds no server address, name, link or credential. */
fun diagnosticsReport(context: Context, bridge: EngineBridge, journal: EventJournal): String {
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    val protection = bridge.systemProtection.value
    val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    return buildString {
        appendLine("NEXUS $version, Android API ${Build.VERSION.SDK_INT}")
        appendLine("state=${bridge.machine.state.value} blocking=${bridge.blocking.value} waiting=${bridge.waiting.value}")
        appendLine("always_on=${protection?.alwaysOn ?: "unknown"} lockdown=${protection?.lockdown ?: "unknown"}")
        for (line in journal.lines()) {
            val at = line.substringBefore(' ').toLongOrNull()
            appendLine(if (at == null) line else time.format(Date(at)) + " " + line.substringAfter(' '))
        }
    }
}
