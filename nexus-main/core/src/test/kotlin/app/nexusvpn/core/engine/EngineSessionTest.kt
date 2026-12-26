package app.nexusvpn.core.engine

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.session.NetworkStatus
import app.nexusvpn.core.session.SessionController
import app.nexusvpn.core.session.SessionFailure
import app.nexusvpn.core.session.SessionListener
import app.nexusvpn.core.session.SessionStatus
import app.nexusvpn.core.session.StartOrigin
import app.nexusvpn.core.session.TunnelDriver
import app.nexusvpn.core.session.TunnelSlot
import java.io.Closeable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The real controller, manager and tunnel slot together; only the engine and the interface are fake. */
class EngineSessionTest {
    @Volatile private var broken = false
    private val tunnel = TunnelSlot<Closeable>()

    private val factory = object : VpnEngineFactory<EngineHost> {
        override val descriptor = EngineDescriptor(EngineType.SING_BOX, SingBoxCapabilities.value)
        override fun availability(): EngineAvailability = EngineAvailability.Available
        override fun validate(configuration: EngineConfiguration) {}
        override fun create(host: EngineHost): VpnEngine = object : VpnEngine {
            override fun start(configuration: EngineConfiguration, prepared: () -> Unit) {
                check(!broken) { "engine refused" }
                prepared()
                host.openTun(TunSpec(mtu = 1500, autoRoute = true))
            }

            override fun close() {}
        }
    }

    private val registry = EngineRegistry<EngineHost>().also { it.register(factory) }
    private val engines = EngineManager(registry, EngineSelector(registry))

    private val driver = object : TunnelDriver {
        override fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit) {
        val directDns = attempt.directDns
            val ticket = engines.ticket()
            val requirements = EngineRequirements(ConfigFormat.GENERATED, "vless", setOf(EngineFeature.TUN))
            val plan = engines.prepare(requirements) { EngineConfiguration(it, requirements.format, "{}") }
            engines.start(plan, ticket, { host(tunnel.newSession()) }, prepared)
        }

        override fun stopEngine() {
            tunnel.endSession()
            engines.stop()
        }

        override fun holdTunnel(): Boolean = tunnel.hold { Closeable {} }
        override fun releaseTunnel() = tunnel.release()
        override fun probe(): Boolean = engines.status.value.phase == EnginePhase.RUNNING
        override fun network(): NetworkStatus = NetworkStatus.AVAILABLE
        override fun failoverCandidates(): List<Long> = emptyList()
    }

    private fun host(token: Long) = object : EngineHost {
        override fun openTun(spec: TunSpec): Int {
            tunnel.replace(token) { Closeable {} }
            return 1
        }

        override fun onReloadRequested() {}
        override fun onEngineStopped() {}
        override fun onNetworkChanged() {}
    }

    @Test fun aFailedReplacementKeepsTheInterfaceUntilTheUserStops() = runBlocking {
        val machine = ConnectionStateMachine()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val listener = object : SessionListener {
            override fun onStatus(status: SessionStatus) {}
            override fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean) {}
            override fun onEnded() {}
        }
        val controller = SessionController(
            scope, machine, driver, listener,
            pause = {}, reconnectDelaysMs = longArrayOf(0, 0), blockedRetryMs = longArrayOf(60_000),
        )
        suspend fun until(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(10) }

        controller.start(StartOrigin.USER)
        until { machine.state.value == ConnectionState.CONNECTED }
        assertEquals(1, engines.liveEngines)

        broken = true
        controller.connectionLost(rebuild = true)
        until { machine.state.value == ConnectionState.ERROR && controller.blocking }
        assertTrue(tunnel.isOpen)
        assertEquals(0, engines.liveEngines)

        controller.stop()
        until { machine.state.value == ConnectionState.DISCONNECTED }
        assertTrue(!tunnel.isOpen)
        scope.cancel()
    }
}
