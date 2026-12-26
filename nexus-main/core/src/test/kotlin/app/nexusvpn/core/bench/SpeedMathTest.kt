package app.nexusvpn.core.bench

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpeedMathTest {
    @Test fun oneMegabytePerSecondIsEightMegabits() = assertEquals(8.0, SpeedMath.mbps(1_000_000, 1_000_000_000))

    @Test fun nothingMeasured() = assertNull(SpeedMath.mbps(0, 10))

    @Test fun latencyWithLoss() = assertEquals(LatencyStats(30, 15, 25), SpeedMath.latency(listOf(10L, null, 30L, 40L)))

    @Test fun allFailed() = assertEquals(LatencyStats(null, null, 100), SpeedMath.latency(listOf(null, null)))
}
