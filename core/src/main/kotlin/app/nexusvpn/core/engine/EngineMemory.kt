package app.nexusvpn.core.engine

/** How one way has fared for one server on one kind of network. */
data class WayRecord(val succeededAt: Long = 0, val failures: Int = 0, val failedAt: Long = 0) {
    fun encode(): String = "$succeededAt:$failures:$failedAt"

    companion object {
        /** A damaged or older value counts as no history. */
        fun decode(text: String?): WayRecord {
            val parts = text?.split(':') ?: return WayRecord()
            if (parts.size != 3) return WayRecord()
            return WayRecord(
                parts[0].toLongOrNull() ?: return WayRecord(),
                parts[1].toIntOrNull() ?: return WayRecord(),
                parts[2].toLongOrNull() ?: return WayRecord(),
            )
        }
    }
}

/**
 * Orders the planned ways by what really happened. It never adds or removes a way, so an explicit engine
 * choice stays as it was planned. One failure moves nothing: a way is only put last after repeated failures,
 * and only for a while, so a short outage does not make the app switch engines.
 */
object EngineMemory {
    const val DEMOTE_AFTER = 2
    const val FAILURE_TTL_MS = 6 * 60 * 60_000L

    fun succeeded(now: Long): WayRecord = WayRecord(succeededAt = now)

    fun failed(old: WayRecord, now: Long): WayRecord {
        val before = if (now - old.failedAt < FAILURE_TTL_MS) old.failures else 0
        return old.copy(failures = before + 1, failedAt = now)
    }

    fun order(plan: List<Attempt>, now: Long, record: (Attempt) -> WayRecord): List<Attempt> {
        val records = plan.associateWith(record)
        fun demoted(a: Attempt): Boolean = records.getValue(a).let {
            it.failures >= DEMOTE_AFTER && now - it.failedAt < FAILURE_TTL_MS
        }
        // Stable: ways without history keep the planned order.
        return plan.sortedWith(
            compareBy<Attempt> { demoted(it) }
                .thenByDescending { records.getValue(it).succeededAt },
        )
    }
}
