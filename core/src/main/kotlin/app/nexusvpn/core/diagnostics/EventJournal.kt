package app.nexusvpn.core.diagnostics

import app.nexusvpn.core.Redactor

/**
 * The last connection and recovery events. Every detail is redacted and has host names masked before it is kept,
 * so the report can be shared.
 */
class EventJournal(
    initial: List<String> = emptyList(),
    private val persist: (List<String>) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val capacity: Int = 150,
) {
    private val lines = ArrayDeque(initial.takeLast(capacity))

    @Synchronized
    fun record(event: String, detail: String? = null) {
        val clean = detail?.let {
            // Cut after redacting, so a cut can never leave half of a secret that no pattern matches.
            Redactor.maskHosts(Redactor.redact(it)).replace('\n', ' ').replace('\r', ' ').take(MAX_DETAIL)
        }
        lines.addLast("${clock()} $event" + if (clean.isNullOrBlank()) "" else " $clean")
        while (lines.size > capacity) lines.removeFirst()
        runCatching { persist(lines.toList()) }
    }

    @Synchronized
    fun lines(): List<String> = lines.toList()

    private companion object {
        const val MAX_DETAIL = 200
    }
}
