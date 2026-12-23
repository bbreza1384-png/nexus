package app.nexusvpn.core.bench

/** Bytes moved during one clock hour. [hour] is epoch milliseconds divided by 3 600 000. */
data class HourUsage(val hour: Long, val received: Long, val sent: Long)

/** Turns hourly traffic records into the points of a usage chart. */
object TrafficSeries {
    /** The records of the last [hours] hours, the current one included. */
    fun window(records: List<HourUsage>, nowHour: Long, hours: Int): List<HourUsage> =
        records.filter { it.hour > nowHour - hours && it.hour <= nowHour }

    /** Splits the last [hours] hours into [points] equal buckets (oldest first) holding total bytes. */
    fun buckets(records: List<HourUsage>, nowHour: Long, hours: Int, points: Int): List<Long> {
        require(hours > 0 && points > 0)
        val out = LongArray(points)
        val first = nowHour - hours + 1
        for (r in window(records, nowHour, hours)) {
            val i = ((r.hour - first) * points / hours).toInt().coerceIn(0, points - 1)
            out[i] += r.received + r.sent
        }
        return out.toList()
    }
}
