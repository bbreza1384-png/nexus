package app.nexusvpn.core.health

/** How long to wait before the next health check. With the screen off, a healthy tunnel is checked rarely. */
object HealthSchedule {
    fun delayMs(consecutiveFailures: Int, screenOn: Boolean): Long = when {
        consecutiveFailures > 0 -> 8_000L
        screenOn -> 20_000L
        else -> 120_000L
    }
}
