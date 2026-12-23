package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.bench.ServerTester
import app.nexusvpn.core.bench.Target
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Connect to the fastest server" for real:
 * 1. measure every server (recent results are reused),
 * 2. connect to the best one,
 * 3. prove that traffic really passes through the tunnel,
 * 4. if it does not, disconnect and move on to the next best server.
 * A server that answers on TCP but carries no traffic is therefore skipped automatically.
 */
class AutoConnector(
    private val profiles: ProfileRepository,
    private val probes: ProbeStore,
    private val bridge: EngineBridge,
) {
    sealed interface Phase {
        data object Idle : Phase
        data class Checking(val index: Int, val total: Int) : Phase
        data object Testing : Phase
        data class Trying(val name: String, val index: Int, val total: Int) : Phase
        data object NoServers : Phase
        data object AllFailed : Phase
    }

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun begin(context: Context) {
        job?.cancel()
        val app = context.applicationContext
        job = scope.launch {
            try {
                run(app)
            } finally {
                if (isBusy(_phase.value)) _phase.value = Phase.Idle
            }
        }
    }

    private val _checks = MutableStateFlow<Map<Long, SpeedTester.Quick>>(emptyMap())
    /** Results of the last full check, by server id. A null delay means no traffic went through. */
    val checks: StateFlow<Map<Long, SpeedTester.Quick>> = _checks.asStateFlow()

    /** Connects to each server in turn and measures real traffic through it. Needs the VPN permission. */
    fun checkAll(context: Context, ids: List<Long>) {
        job?.cancel()
        val app = context.applicationContext
        job = scope.launch {
            val before = profiles.selectedId()
            try {
                _checks.value = emptyMap()
                stopIfRunning(app)
                for ((i, id) in ids.withIndex()) {
                    _phase.value = Phase.Checking(i + 1, ids.size)
                    profiles.select(id)
                    val result = if (connectAndVerify(app)) SpeedTester.quick() else SpeedTester.Quick(null, null)
                    _checks.value = _checks.value + (id to result)
                    hardStop(app)
                }
            } catch (e: CancellationException) {
                // Cancelling must not leave the phone connected to whichever server was being checked.
                runCatching { bridge.stop(app) }
                throw e
            } finally {
                before?.let { profiles.select(it) }
                if (isBusy(_phase.value)) _phase.value = Phase.Idle
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (isBusy(_phase.value)) _phase.value = Phase.Idle
    }

    private fun isBusy(p: Phase) = p is Phase.Testing || p is Phase.Trying || p is Phase.Checking

    private suspend fun run(context: Context) {
        val servers = profiles.list()
        if (servers.isEmpty()) {
            _phase.value = Phase.NoServers
            return
        }
        _phase.value = Phase.Testing
        // Measuring through an open tunnel would describe the current server, not the others.
        stopIfRunning(context)
        val before = profiles.selectedId()
        val candidates = rank(servers).take(MAX_TRIES)
        for ((i, s) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            _phase.value = Phase.Trying(s.name, i + 1, candidates.size)
            profiles.select(s.id)
            if (connectAndVerify(context)) {
                _phase.value = Phase.Idle
                return
            }
        }
        before?.let { profiles.select(it) }
        _phase.value = Phase.AllFailed
    }

    private suspend fun rank(servers: List<ProfileRepository.Item>): List<ProfileRepository.Item> {
        // Hysteria2 runs over UDP, so a TCP connect time says nothing about it. JSON profiles have no single address.
        val testable = servers.filter { it.protocol != "json" && it.protocol != "hysteria2" }
        val saved = probes.load()
        val now = System.currentTimeMillis()
        val results = HashMap<Long, ProbeResult>()
        for (s in testable) {
            val r = saved[s.id]
            if (r != null && now - r.testedAt < FRESH_MS) results[s.id] = r
        }
        val todo = testable.filter { it.id !in results }.map { Target(it.id, it.host, it.port) }
        if (todo.isNotEmpty()) {
            // Whatever has answered when the time budget ends is used; slow or dead servers never hold the connect up.
            withTimeoutOrNull(TEST_BUDGET_MS) {
                ServerTester(SocketConnector(), parallelism = 20, attempts = 2, timeoutMs = 2500, gapMs = 100)
                    .testAll(todo, onResult = { r -> synchronized(results) { results[r.id] = r } })
            }
            val snapshot = synchronized(results) { HashMap(results) }
            runCatching { probes.save((saved + snapshot).values.toList()) }
        }
        val snapshot = synchronized(results) { HashMap(results) }
        val good = testable
            .filter { snapshot[it.id]?.medianMs != null }
            .sortedBy { Ranking.score(snapshot[it.id]) }
        val udpOnly = servers.filter { it.protocol == "hysteria2" }
        val unanswered = testable.filter { snapshot[it.id] == null }
        // Keep a place among the first tries for UDP and JSON servers, which a TCP test cannot rank.
        val untestable = udpOnly + servers.filter { it.protocol == "json" }
        return good.take(MAX_TRIES - 2) + untestable + good.drop(MAX_TRIES - 2) + unanswered
    }

    private suspend fun connectAndVerify(context: Context): Boolean {
        runCatching { bridge.start(context) }
        val began = awaitState(setOf(ConnectionState.STARTING, ConnectionState.CONNECTING, ConnectionState.CONNECTED), 6_000L)
        if (began == null) {
            hardStop(context)
            return false
        }
        val ended = awaitState(setOf(ConnectionState.CONNECTED, ConnectionState.FAILED), CONNECT_TIMEOUT_MS)
        if (ended != ConnectionState.CONNECTED) {
            hardStop(context)
            return false
        }
        // The service reports CONNECTED only after it verified traffic through the tunnel.
        return true
    }

    private suspend fun stopIfRunning(context: Context) {
        val s = bridge.machine.state.value
        if (s != ConnectionState.STOPPED && s != ConnectionState.FAILED) hardStop(context)
    }

    private suspend fun hardStop(context: Context) {
        runCatching { bridge.stop(context) }
        awaitState(setOf(ConnectionState.STOPPED, ConnectionState.FAILED), 8_000L)
        delay(300L)
    }

    private suspend fun awaitState(wanted: Set<ConnectionState>, timeoutMs: Long): ConnectionState? =
        withTimeoutOrNull(timeoutMs) { bridge.machine.state.first { it in wanted } }

    private companion object {
        const val MAX_TRIES = 8
        const val FRESH_MS = 10L * 60L * 1000L
        const val TEST_BUDGET_MS = 8_000L
        const val CONNECT_TIMEOUT_MS = 40_000L
    }
}
