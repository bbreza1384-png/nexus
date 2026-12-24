package app.nexusvpn.core.bench

/** Non-linear speed scale for the gauge: the marks are evenly spaced, so slow links are still readable. */
object GaugeScale {
    val marks: List<Int> = listOf(0, 1, 5, 10, 25, 50, 100, 250, 500)

    /** Position of [mbps] on the dial, from 0 to 1. */
    fun fraction(mbps: Double): Float {
        if (mbps.isNaN() || mbps <= 0.0) return 0f
        for (i in 1 until marks.size) {
            if (mbps <= marks[i]) {
                val inside = (mbps - marks[i - 1]) / (marks[i] - marks[i - 1])
                return ((i - 1 + inside) / (marks.size - 1)).toFloat()
            }
        }
        return 1f
    }
}
