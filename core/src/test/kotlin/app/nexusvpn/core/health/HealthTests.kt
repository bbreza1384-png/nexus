package app.nexusvpn.core.health

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HealthTrackerTest {
    @Test
    fun triggersOnThirdConsecutiveFailure() {
        val t = HealthTracker(3)
        assertFalse(t.record(false))
        assertFalse(t.record(false))
        assertTrue(t.record(false))
        assertEquals(0, t.consecutiveFailures)
    }

    @Test
    fun successResetsTheCounter() {
        val t = HealthTracker(3)
        t.record(false)
        t.record(false)
        assertFalse(t.record(true))
        assertEquals(0, t.consecutiveFailures)
        assertFalse(t.record(false))
        assertFalse(t.record(false))
        assertTrue(t.record(false))
    }

    @Test
    fun backoffStartsImmediatelyAndGrows() {
        val d = Backoff.reconnectDelaysMs
        assertEquals(0L, d[0])
        assertTrue(d.toList().zipWithNext().all { (a, b) -> b > a })
    }
}
