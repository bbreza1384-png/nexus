package app.nexusvpn.core.health

import kotlin.test.Test
import kotlin.test.assertEquals

class HealthScheduleTest {
    @Test fun failuresAreRecheckedQuicklyEvenWithTheScreenOff() =
        assertEquals(3_000L, HealthSchedule.delayMs(1, screenOn = false))

    @Test fun healthyTunnelIsCheckedRarelyWithTheScreenOff() =
        assertEquals(120_000L, HealthSchedule.delayMs(0, screenOn = false))
}
