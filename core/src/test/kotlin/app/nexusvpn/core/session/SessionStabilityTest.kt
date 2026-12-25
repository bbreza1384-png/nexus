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

private class Driver : TunnelDriver {
    val starts: MutableList<Long?> = Collections.synchronizedList(mutableListOf())
    @Volatile var tunnel = false
    @Volatile var released = 0
    @Volatile var engine = false
    @Volatile var running: Long? = null
    @Volatile var working: Set<Long?> = setOf(null)
    @Volatile var gate: CountDownLatch? = null
    @Volatile var online = NetworkStatus.AVAILABLE
    @Volatile var selected = 1L
    @Volatile var candidatesFail = false

    override fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit) {
        val directDns = attempt.directDns
        starts.add(serverId)
        gate?.await(5, TimeUnit.SECONDS)
        engine = true
        running = serverId
        tunnel = true
        prepared()
    }

    override fun stopEngine() {
        engine = false
    }

    override fun holdTunnel(): Boolean {
        tunnel = true
        return true
    }

    override fun releaseTunnel() {
        if (tunnel) released++
        tunnel = false
    }

    override fun probe() = engine && running in working
    override fun network() = online
    override fun selection() = selected
    override fun failoverCandidates(): List<Long> = if (candidatesFail) error("database") else listOf(2L, 3L)
}

private class Harness(startTimeoutMs: Long = 30_000, stopWaitMs: Long = 5_000) {
    val driver = Driver()
    val machine = ConnectionStateMachine()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val failures: MutableList<String?> = Collections.synchronizedList(mutableListOf())
    val flaps: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    val controller = SessionController(
        scope, machine, driver,
        object : SessionListener {
            override fun onStatus(status: SessionStatus) {}
            override fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean) {
                failures.add(cause?.message)
            }
            override fun onFlapping(delayMs: Long) {
                flaps.add(delayMs)
            }
            override fun onEnded() {}
        },
        pause = { delay(1) },
        blockedRetryMs = longArrayOf(30_000),
        startTimeoutMs = startTimeoutMs,
        stopWaitMs = stopWaitMs,
    )

    suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(2) }
    suspend fun state(s: ConnectionState) = until { machine.state.value == s }

    suspend fun connected() {
        assertTrue(controller.start(StartOrigin.USER))
        state(CONNECTED)
    }
}

class SessionStabilityTest {
    private fun harness(h: Harness = Harness(), block: suspend Harness.() -> Unit) = runBlocking {
        try {
            h.block()
        } finally {
            h.driver.gate?.countDown()
            h.scope.cancel()
        }
    }

    @Test fun anEngineThatCarriesNoTrafficIsNeverReportedConnected() = harness {
        driver.working = emptySet()
        controller.start(StartOrigin.USER)
        state(ERROR)
        assertFalse(driver.engine)
        assertFalse(driver.tunnel)
        assertFalse(controller.blocking)
    }

    @Test fun unexpectedEngineStopRecoversBehindTheTunnel() = harness {
        connected()
        driver.engine = false
        controller.connectionLost()
        until { driver.engine && machine.state.value == CONNECTED }
        assertEquals(0, driver.released)
    }

    @Test fun aHungStartTimesOutAndStaysBlocked() = harness(Harness(startTimeoutMs = 50)) {
        driver.gate = CountDownLatch(1)
        controller.start(StartOrigin.SYSTEM)
        state(ERROR)
        assertTrue(controller.blocking)
        assertTrue(failures.single()!!.contains("did not start in time"))
    }

    @Test fun stopDoesNotWaitForAHungNativeCall() = harness(Harness(stopWaitMs = 50)) {
        driver.gate = CountDownLatch(1)
        controller.start(StartOrigin.USER)
        until { driver.starts.size == 1 }
        controller.stop()
        state(DISCONNECTED)
        assertFalse(driver.tunnel)
    }

    @Test fun concurrentRequestsEndInAConsistentState() = harness {
        val jobs = (1..6).map { n ->
            Thread {
                repeat(100) { i ->
                    when ((n + i) % 4) {
                        0 -> controller.stop()
                        1 -> controller.connectionLost()
                        2 -> controller.retry()
                        else -> controller.start(StartOrigin.USER)
                    }
                }
            }.apply { start() }
        }
        jobs.forEach { it.join(10_000) }
        controller.stop()
        state(DISCONNECTED)
        until { !driver.engine && !driver.tunnel }
    }

    @Test fun repeatedDropsAreDamped() = harness {
        connected()
        repeat(4) {
            controller.connectionLost()
            state(CONNECTED)
        }
        assertEquals(listOf(5_000L, 10_000L), flaps.toList())
    }

    @Test fun rebuildsForNewSettingsAreNotCountedAsDrops() = harness {
        connected()
        repeat(5) {
            controller.connectionLost(rebuild = true)
            state(CONNECTED)
        }
        assertTrue(flaps.isEmpty())
    }

    @Test fun aWorkingFailoverServerIsTriedFirstNextTime() = harness {
        connected()
        driver.working = setOf(3L)
        controller.connectionLost()
        until { machine.state.value == CONNECTED && driver.running == 3L }
        driver.starts.clear()
        controller.connectionLost()
        until { machine.state.value == CONNECTED && driver.starts.isNotEmpty() }
        assertEquals(listOf<Long?>(3L), driver.starts.toList())
    }

    @Test fun aNewSelectionOverridesTheFailoverServer() = harness {
        connected()
        driver.working = setOf(3L)
        controller.connectionLost()
        until { machine.state.value == CONNECTED && driver.running == 3L }
        driver.starts.clear()
        driver.selected = 9L
        driver.working = setOf(null)
        controller.connectionLost(rebuild = true)
        until { machine.state.value == CONNECTED && driver.starts.isNotEmpty() }
        assertEquals(listOf<Long?>(null), driver.starts.toList())
    }

    @Test fun anErrorWhileFailingOverStaysBlocked() = harness {
        connected()
        driver.working = emptySet()
        driver.candidatesFail = true
        controller.connectionLost()
        state(ERROR)
        assertTrue(controller.blocking)
        assertTrue(driver.tunnel)
        assertEquals(0, driver.released)
    }

    @Test fun afterACrashLoopOnlyTheUserStartsTheEngineAgain() = harness {
        controller.start(StartOrigin.SYSTEM, holdOnly = true)
        state(ERROR)
        assertTrue(controller.blocking)
        controller.retry(byUser = false) // a network change
        delay(50)
        assertTrue(driver.starts.isEmpty())
        controller.retry()
        state(CONNECTED)
    }

    @Test fun switchingNetworksWaitsAndThenReconnects() = harness {
        connected()
        driver.online = NetworkStatus.NONE
        driver.starts.clear()
        controller.connectionLost()
        delay(30)
        assertTrue(driver.starts.isEmpty())
        assertTrue(driver.tunnel)
        driver.online = NetworkStatus.AVAILABLE
        state(CONNECTED)
    }

    @Test fun destroyDuringAHungStartReleasesTheTunnel() = harness {
        driver.gate = CountDownLatch(1)
        controller.start(StartOrigin.SYSTEM)
        until { driver.starts.size == 1 }
        controller.destroy()
        assertFalse(driver.tunnel)
        assertEquals(DISCONNECTED, machine.state.value)
    }
}
