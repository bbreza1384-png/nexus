package app.nexusvpn.core

import app.nexusvpn.core.ConnectionState.*
import app.nexusvpn.core.diagnostics.SessionStats
import app.nexusvpn.core.diagnostics.SocketProtection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SessionStatsTest {
    private fun count(vararg oldestFirst: ConnectionState) = SessionStats.reconnects(oldestFirst.reversed())

    @Test
    fun countsEachLossOnce() = assertEquals(
        2, count(CONNECTING, CONNECTED, RECONNECTING, FAILING_OVER, CONNECTED, RECONNECTING),
    )

    @Test
    fun aFullStopStartsOver() = assertEquals(0, count(CONNECTED, RECONNECTING, DISCONNECTED, CONNECTING, CONNECTED))

    @Test
    fun socketResultsAreCountedAndPassedThrough() {
        SocketProtection.reset()
        SocketProtection.record(true)
        assertFalse(SocketProtection.record(false))
        assertEquals(1 to 1, SocketProtection.succeeded to SocketProtection.failures)
        SocketProtection.reset()
    }
}
