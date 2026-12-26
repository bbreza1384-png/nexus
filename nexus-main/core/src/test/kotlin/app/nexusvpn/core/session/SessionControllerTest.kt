package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionState.CONNECTED
import app.nexusvpn.core.ConnectionState.DISCONNECTED
import app.nexusvpn.core.ConnectionState.ERROR
import app.nexusvpn.core.ConnectionStateMachine
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import app.nexusvpn.core.engine.Attempt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private class FakeDriver : TunnelDriver {
    val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val states: MutableList<ConnectionState> = Collections.synchronizedList(mutableListOf())
    @Volatile var tunnel = false
    @Volatile var released = 0
    @Volatile var canHold = true
    @Volatile var online = NetworkStatus.AVAILABLE
    /** Server ids that carry traffic; null is the selected server. */
    @Volatile var working: Set<Long?> = setOf(null)
    @Volatile var failStart = false
    @Volatile var candidates = listOf(2L, 3L, 4L, 5L)
    @Volatile var startGate: CountDownLatch? = null
    @Volatile var running: Long? = null
    @Volatile var engine = false
    @Volatile var concurrentStarts = false

    override fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit) {
        val directDns = attempt.directDns
        if (engine) concurrentStarts = true
        log += "start:$serverId:$directDns"
        startGate?.await(5, TimeUnit.SECONDS)
        check(!failStart) { "engine refused" }
        engine = true
        running = serverId
        tunnel = true
        prepared()
    }

    override fun stopEngine() {
        engine = false
    }

    override fun holdTunnel(): Boolean {
        if (canHold) tunnel = true
        return tunnel
    }

    override fun releaseTunnel() {
        if (tunnel) released++
        tunnel = false
    }

    override fun probe(): Boolean = engine && running in working
    override fun network(): NetworkStatus = online
    override fun failoverCandidates(): List<Long> = candidates
}

private class Rig(val driver: FakeDriver = FakeDriver()) {
    val machine = ConnectionStateMachine()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile var ended = 0
    val failures: MutableList<Pair<SessionFailure, Boolean>> = Collections.synchronizedList(mutableListOf())
    val controller = SessionController(
        scope, machine, driver,
        object : SessionListener {
            override fun onStatus(status: SessionStatus) {
                if (driver.states.lastOrNull() != status.state) driver.states += status.state
            }

            override fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean) {
                failures += failure to blocking
            }

            override fun onEnded() {
                ended++
            }
        },
        pause = { delay(1) },
        blockedRetryMs = longArrayOf(30_000),
    )

    suspend fun until(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(2) }

    suspend fun connected() {
        controller.start(StartOrigin.USER)
        until { machine.state.value == CONNECTED }
    }

    fun close() = scope.cancel()
}

class SessionControllerTest {
    private fun rig(block: suspend Rig.() -> Unit) = runBlocking {
        val r = Rig()
        try {
            r.block()
        } finally {
            r.close()
        }
    }

    @Test fun connectsAndStopReleasesEverything() = rig {
        connected()
        controller.stop()
        until { ended == 1 }
        assertEquals(DISCONNECTED, machine.state.value)
        assertFalse(driver.tunnel)
        assertFalse(driver.engine)
    }

    @Test fun secondStartIsRejected() = rig {
        connected()
        assertFalse(controller.start(StartOrigin.USER))
        assertEquals(1, driver.log.size)
    }

    @Test fun firstUserConnectFailureDoesNotBlock() = rig {
        driver.failStart = true
        controller.start(StartOrigin.USER)
        until { ended == 1 }
        assertEquals(ERROR, machine.state.value)
        assertFalse(driver.tunnel)
        assertFalse(controller.blocking)
    }

    @Test fun systemStartFailureBlocks() = rig {
        driver.failStart = true
        controller.start(StartOrigin.SYSTEM)
        until { machine.state.value == ERROR }
        assertTrue(driver.tunnel)
        assertTrue(controller.blocking)
        assertEquals(0, driver.released)
        assertEquals(0, ended)
    }

    @Test fun lostConnectionReconnectsWithoutReleasingTheTunnel() = rig {
        connected()
        controller.connectionLost()
        until { driver.log.size >= 2 && machine.state.value == CONNECTED }
        assertEquals(0, driver.released)
        assertFalse(driver.concurrentStarts)
    }

    @Test fun failoverUsesNextWorkingServer() = rig {
        connected()
        driver.working = setOf(3L)
        controller.connectionLost()
        until { machine.state.value == CONNECTED && driver.running == 3L }
        assertTrue(ConnectionState.FAILING_OVER in driver.states)
        assertEquals(0, driver.released)
    }

    @Test fun exhaustedRecoveryKeepsTheTunnelBlocked() = rig {
        connected()
        driver.working = emptySet()
        controller.connectionLost()
        until { machine.state.value == ERROR }
        assertTrue(controller.blocking)
        assertTrue(driver.tunnel)
        assertEquals(0, driver.released)
        assertEquals(SessionFailure.RECOVERY_FAILED to true, failures.last())
        // Only three failover servers are tried.
        assertFalse(driver.log.any { it.startsWith("start:5") })
    }

    @Test fun blockedSessionRecoversOnRetry() = rig {
        connected()
        driver.working = emptySet()
        controller.connectionLost()
        until { machine.state.value == ERROR }
        driver.working = setOf(null)
        until {
            controller.retry()
            machine.state.value == CONNECTED
        }
        assertFalse(controller.blocking)
        assertEquals(0, driver.released)
    }

    @Test fun stopLiftsTheBlock() = rig {
        connected()
        driver.working = emptySet()
        controller.connectionLost()
        until { machine.state.value == ERROR }
        controller.stop()
        until { ended == 1 }
        assertEquals(DISCONNECTED, machine.state.value)
        assertFalse(driver.tunnel)
        assertFalse(controller.blocking)
    }

    @Test fun failedUserStartFromBlockedStateStaysBlocked() = rig {
        connected()
        driver.working = emptySet()
        controller.connectionLost()
        until { machine.state.value == ERROR }
        driver.failStart = true
        val before = failures.size
        controller.start(StartOrigin.USER)
        until { failures.size > before && machine.state.value == ERROR }
        assertTrue(driver.tunnel)
        assertEquals(0, driver.released)
    }

    @Test fun offlineWaitsWithoutSpendingAttempts() = rig {
        connected()
        driver.online = NetworkStatus.NONE
        controller.connectionLost()
        delay(150)
        assertEquals(ConnectionState.RECONNECTING, machine.state.value)
        assertEquals(1, driver.log.size)
        assertTrue(driver.tunnel)
        driver.online = NetworkStatus.AVAILABLE
        until { machine.state.value == CONNECTED }
    }

    @Test fun captivePortalIsNotUsedForAttempts() = rig {
        connected()
        driver.online = NetworkStatus.CAPTIVE_PORTAL
        controller.connectionLost()
        delay(100)
        assertEquals(1, driver.log.size)
        assertTrue(driver.tunnel)
    }

    @Test fun stopDuringAHangingStartLeavesNothingBehind() = rig {
        val gate = CountDownLatch(1)
        driver.startGate = gate
        controller.start(StartOrigin.USER)
        until { driver.log.size == 1 }
        controller.stop()
        gate.countDown()
        until { ended == 1 }
        assertEquals(DISCONNECTED, machine.state.value)
        assertFalse(driver.tunnel)
        assertFalse(driver.engine)
    }

    @Test fun startWhileStoppingRunsAfterTheStop() = rig {
        val gate = CountDownLatch(1)
        driver.startGate = gate
        controller.start(StartOrigin.USER)
        until { driver.log.size == 1 }
        controller.stop()
        assertFalse(controller.start(StartOrigin.USER))
        driver.startGate = null
        gate.countDown()
        until { machine.state.value == CONNECTED }
        assertEquals(0, ended)
        assertFalse(driver.concurrentStarts)
    }

    @Test fun lostPermissionEndsTheSessionWithoutClaimingToBlock() = rig {
        connected()
        // A revoked permission: neither the engine nor a blocking interface can be opened.
        driver.failStart = true
        driver.canHold = false
        driver.tunnel = false
        controller.connectionLost()
        until { ended == 1 }
        assertEquals(SessionFailure.RECOVERY_FAILED to false, failures.last())
        assertFalse(controller.blocking)
    }

    @Test fun destroyReleasesAndIgnoresLaterRequests() = rig {
        connected()
        controller.destroy()
        assertFalse(driver.tunnel)
        assertEquals(DISCONNECTED, machine.state.value)
        assertFalse(controller.start(StartOrigin.USER))
    }
}
