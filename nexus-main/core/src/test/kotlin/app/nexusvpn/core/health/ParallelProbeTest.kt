package app.nexusvpn.core.health

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParallelProbeTest {
    @Test fun oneSuccessIsEnoughWithoutWaitingForTheOthers() {
        val release = CountDownLatch(1)
        val hanging = { release.await(30, TimeUnit.SECONDS); false }
        assertTrue(ParallelProbe.any(listOf(hanging, { true }), 10_000))
        release.countDown()
    }

    @Test fun allFailuresIncludingExceptions() =
        assertFalse(ParallelProbe.any(listOf({ false }, { error("boom") }), 10_000))

    @Test fun aHangingCheckIsGivenUpOn() {
        val release = CountDownLatch(1)
        assertFalse(ParallelProbe.any(listOf({ release.await(30, TimeUnit.SECONDS) }), 100))
        release.countDown()
    }
}
