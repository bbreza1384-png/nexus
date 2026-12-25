package app.nexusvpn.engine

import android.content.Context
import app.nexusvpn.core.config.Protocols
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.ConnectOrder
import app.nexusvpn.core.bench.ProbeResult
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.bench.ServerTester
import app.nexusvpn.core.bench.Target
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
import kotlinx.coroutines.isActive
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
        // A blocked session must not be torn down to try servers one by one: the service fails over itself.
        if (bridge.blocking.value) {
            bridge.start(app)
            return
        }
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
                for ((i, id) in ids.withIndex()) {
                    _phase.value = Phase.Checking(i + 1, ids.size)
                    profiles.select(id)
                    val result = if (connectAndVerify(app)) SpeedTester.quick() else SpeedTester.Quick(null, null)
                    _checks.value = _checks.value + (id to result)
                    hardStop(app)
                }
            } finally {
                if (!isActive) runCatching { bridge.stop(app) }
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
        // A server that recently carried traffic is tried at once. Only if it fails is everything tested,
        // so dead servers are still filtered out before the other tries.
        val history = probes.history()
        val now = System.currentTimeMillis()
        val known = ConnectOrder.apply(servers, history, now) { it.id }
            .firstOrNull { ConnectOrder.isProven(history[it.id], now) }
        if (known != null) {
            _phase.value = Phase.Trying(known.name, 1, 1)
            profiles.select(known.id)
            if (connectAndVerify(context)) {
                _phase.value = Phase.Idle
                return
            }
        }
        _phase.value = Phase.Testing
        val candidates = rank(servers).filter { it.id != known?.id }.take(MAX_TRIES)
        for ((i, s) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            _phase.value = Phase.Trying(s.name, i + 1, candidates.size)
            profiles.select(s.id)
            if (connectAndVerify(context)) {
                _phase.value = Phase.Idle
                return
            }
        }
        _phase.value = Phase.AllFailed
    }

    private suspend fun rank(servers: List<ProfileRepository.Item>): List<ProfileRepository.Item> {
        // Some protocols run over UDP, so a TCP connect time says nothing about it. JSON profiles have no single address.
        val testable = servers.filter { Protocols.canTcpTest(it.protocol) }
        val saved = probes.load()
        val now = System.currentTimeMillis()
        val results = HashMap<Long, ProbeResult>()
        val history = probes.history()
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
        val udpOnly = servers.filter { Protocols.isUdp(it.protocol) }
        val unanswered = testable.filter { snapshot[it.id] == null }
        val byTcp = good + udpOnly + unanswered + servers.filter { it.protocol == "json" }
        return ConnectOrder.apply(byTcp, history, now) { it.id }
    }

    private suspend fun connectAndVerify(context: Context): Boolean {
        val id = profiles.selectedId()
        runCatching { bridge.start(context) }
        val began = awaitState(setOf(ConnectionState.PREPARING, ConnectionState.CONNECTING, ConnectionState.CONNECTED), 6_000L)
        if (began == null) {
            hardStop(context)
            return false
        }
        val ended = awaitState(setOf(ConnectionState.CONNECTED, ConnectionState.ERROR), CONNECT_TIMEOUT_MS)
        if (ended != ConnectionState.CONNECTED) {
            id?.let { probes.remember(it, null) }
            hardStop(context)
            return false
        }
        delay(800L)
        for (attempt in 0 until 2) {
            if (IpCheck.fetch().error == null) {
                val delayMs = SpeedTester.ping() ?: UNKNOWN_DELAY_MS
                id?.let { probes.remember(it, delayMs) }
                return true
            }
            if (bridge.machine.state.value != ConnectionState.CONNECTED) break
            delay(500L)
        }
        id?.let { probes.remember(it, null) }
        hardStop(context)
        return false
    }

    private suspend fun hardStop(context: Context) {
        runCatching { bridge.stop(context) }
        awaitState(setOf(ConnectionState.DISCONNECTED, ConnectionState.ERROR), 8_000L)
        delay(300L)
    }

    private suspend fun awaitState(wanted: Set<ConnectionState>, timeoutMs: Long): ConnectionState? =
        withTimeoutOrNull(timeoutMs) { bridge.machine.state.first { it in wanted } }

    private companion object {
        const val MAX_TRIES = 5
        const val UNKNOWN_DELAY_MS = 9_999L
        const val FRESH_MS = 10L * 60L * 1000L
        const val TEST_BUDGET_MS = 8_000L
        /** Long enough for every engine the service may try for one server. */
        const val CONNECT_TIMEOUT_MS = 100_000L
    }
}
