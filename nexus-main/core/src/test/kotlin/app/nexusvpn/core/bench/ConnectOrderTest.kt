package app.nexusvpn.core.bench

import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectOrderTest {
    private val now = 100_000_000L
    private fun order(history: Map<Long, Worked>) = ConnectOrder.apply(listOf(1L, 2L, 3L, 4L), history, now) { it }

    @Test fun provenFirstAndFailedLast() = assertEquals(
        listOf(4L, 3L, 2L, 1L),
        order(mapOf(1L to Worked(null, now), 3L to Worked(300, now), 4L to Worked(80, now))),
    )

    @Test fun oldHistoryIsForgotten() = assertEquals(
        listOf(1L, 2L, 3L, 4L),
        order(mapOf(1L to Worked(null, now - 31 * 60_000L), 3L to Worked(50, now - 25 * 3_600_000L))),
    )
}
