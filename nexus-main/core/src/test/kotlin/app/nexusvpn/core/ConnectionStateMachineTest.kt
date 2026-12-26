package app.nexusvpn.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectionStateMachineTest {
    @Test
    fun happyPathReachesConnectedAndStopsCleanly() {
        val m = ConnectionStateMachine()
        assertTrue(m.dispatch(ConnectionEvent.StartRequested))
        assertTrue(m.dispatch(ConnectionEvent.EngineStarted))
        assertTrue(m.dispatch(ConnectionEvent.TunnelEstablished))
        assertEquals(ConnectionState.CONNECTED, m.state.value)
        assertTrue(m.dispatch(ConnectionEvent.StopRequested))
        assertTrue(m.dispatch(ConnectionEvent.EngineStopped))
        assertEquals(ConnectionState.DISCONNECTED, m.state.value)
    }

    @Test
    fun invalidEventIsRejectedAndStateUnchanged() {
        val m = ConnectionStateMachine()
        assertFalse(m.dispatch(ConnectionEvent.TunnelEstablished))
        assertEquals(ConnectionState.DISCONNECTED, m.state.value)
    }

    @Test
    fun connectionLossGoesThroughReconnecting() {
        val m = ConnectionStateMachine(ConnectionState.CONNECTED)
        assertTrue(m.dispatch(ConnectionEvent.ConnectionLost))
        assertEquals(ConnectionState.RECONNECTING, m.state.value)
        assertTrue(m.dispatch(ConnectionEvent.TunnelEstablished))
        assertEquals(ConnectionState.CONNECTED, m.state.value)
    }

    @Test
    fun failedCanRestart() {
        val m = ConnectionStateMachine(ConnectionState.PREPARING)
        assertTrue(m.dispatch(ConnectionEvent.ErrorOccurred))
        assertEquals(ConnectionState.ERROR, m.state.value)
        assertTrue(m.dispatch(ConnectionEvent.StartRequested))
        assertEquals(ConnectionState.PREPARING, m.state.value)
    }

    @Test
    fun blockedSessionCanRetryAndFailOver() {
        val m = ConnectionStateMachine(ConnectionState.ERROR)
        assertTrue(m.dispatch(ConnectionEvent.RetryRequested))
        assertTrue(m.dispatch(ConnectionEvent.FailoverStarted))
        assertEquals(ConnectionState.FAILING_OVER, m.state.value)
        assertTrue(m.dispatch(ConnectionEvent.TunnelEstablished))
    }

    @Test
    fun staleTunnelEventIsIgnoredWhileStopping() {
        val m = ConnectionStateMachine(ConnectionState.STOPPING)
        assertFalse(m.dispatch(ConnectionEvent.TunnelEstablished))
        assertFalse(m.dispatch(ConnectionEvent.StartRequested))
    }
}
