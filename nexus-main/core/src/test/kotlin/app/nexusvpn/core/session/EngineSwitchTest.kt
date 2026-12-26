package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.engine.Attempt
import app.nexusvpn.core.engine.EngineType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class EngineSwitchTest {
    private val singBox = Attempt(EngineType.SING_BOX, "udp")
    private val xray = Attempt(EngineType.XRAY, "https")

    @Test fun engineThatCannotStartHandsOverToTheNext() = runBlocking {
        val started = mutableListOf<Attempt>()
        var won: Attempt? = null
        val driver = object : TunnelDriver {
            @Volatile var up = false
            override fun attempts(serverId: Long?) = listOf(singBox, xray)
            override fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit) {
                started += attempt
                check(attempt.engine == EngineType.XRAY) { "sing-box rejected the configuration" }
                up = true
                prepared()
            }
            override fun succeeded(serverId: Long?, attempt: Attempt) { won = attempt }
            override fun stopEngine() { up = false }
            override fun holdTunnel() = true
            override fun releaseTunnel() {}
            override fun probe() = up
            override fun network() = NetworkStatus.AVAILABLE
            override fun failoverCandidates() = emptyList<Long>()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val machine = ConnectionStateMachine()
        val controller = SessionController(scope, machine, driver, object : SessionListener {
            override fun onStatus(status: SessionStatus) {}
            override fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean) {}
            override fun onEnded() {}
        })
        controller.start(StartOrigin.USER)
        withTimeout(5_000) { while (won == null) delay(5) }
        assertEquals(ConnectionState.CONNECTED, machine.state.value)
        assertEquals(listOf(singBox, xray), started.toList())
        assertEquals(xray, won)
        scope.cancel()
    }
}
