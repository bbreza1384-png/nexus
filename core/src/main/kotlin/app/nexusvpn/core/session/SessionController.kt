package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionEvent
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.engine.Attempt
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.health.Backoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Who asked for the tunnel. SYSTEM covers Always-on VPN and Android restarting a killed service. */
enum class StartOrigin { USER, SYSTEM }

enum class SessionFailure { START_FAILED, RECOVERY_FAILED }

data class SessionStatus(
    val state: ConnectionState,
    /** The VPN interface is up but no engine carries traffic, so traffic of tunneled apps is dropped. */
    val blocking: Boolean,
    /** Set while recovery waits for a usable network. */
    val waiting: NetworkStatus?,
)

private class EngineHungException : IllegalStateException("The VPN engine did not start in time")

/** The platform side of one VPN session. Calls are never made concurrently, except during [SessionController.destroy]. */
interface TunnelDriver {
    /**
     * Starts the engine, which opens the VPN interface. [prepared] is called once the engine process is up.
     * A failure must leave an already open interface in place.
     */
    fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit)

    /** The ways to try this server, best first. Never empty. */
    fun attempts(serverId: Long?): List<Attempt> =
        listOf(Attempt(EngineType.SING_BOX, "udp"), Attempt(EngineType.SING_BOX, "https"))

    /** [attempt] carried real traffic for this server. */
    fun succeeded(serverId: Long?, attempt: Attempt) {}

    /** [attempt] failed although there was a usable network. */
    fun failed(serverId: Long?, attempt: Attempt) {}

    /** Stops the engine only. Never closes the VPN interface. Safe to call when nothing runs. */
    fun stopEngine()

    /** Makes sure a VPN interface exists, opening one that drops all packets if needed. */
    fun holdTunnel(): Boolean

    fun releaseTunnel()

    /** True when a real request got through the tunnel. */
    fun probe(): Boolean

    fun network(): NetworkStatus

    /** Other servers to try, best first. */
    fun failoverCandidates(): List<Long>

    /** The server the user has chosen. A failover target is only reused while this stays the same. */
    fun selection(): Long? = null
}

interface SessionListener {
    fun onStatus(status: SessionStatus)

    /** Called before the state becomes ERROR. [blocking] says whether traffic is being held. */
    fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean)

    fun onAttemptFailed(cause: Throwable) {}

    /** [delayMs] is waited before reconnecting because the connection keeps dropping. */
    fun onFlapping(delayMs: Long) {}

    /**
     * The session is over and holds no resources; the service may stop. A newer start may already be on its way,
     * so the implementation must check the state again on the thread that accepts start requests.
     */
    fun onEnded()
}

/**
 * Owns the life of a VPN session: connect, recover, fail over, block and stop.
 *
 * Fail-closed rule: once a session was protected (it reached CONNECTED, or the system started it), the VPN
 * interface is only released by [stop] or [destroy]. A first connection the user started themselves is the
 * exception: the device was not protected before it, so a failure releases the interface and reports the error.
 *
 * Only one operation runs at a time. A new one cancels the previous one and waits for it to return. A stop does
 * not wait longer than [stopWaitMs], so a hung native call cannot keep the user from disconnecting.
 */
class SessionController(
    private val scope: CoroutineScope,
    private val machine: ConnectionStateMachine,
    private val driver: TunnelDriver,
    private val listener: SessionListener,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val reconnectDelaysMs: LongArray = Backoff.reconnectDelaysMs,
    private val blockedRetryMs: LongArray = longArrayOf(10_000, 30_000, 60_000, 120_000, 300_000),
    private val startTimeoutMs: Long = 15_000,
    private val stopWaitMs: Long = 5_000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var operation: Job? = null
    private var pendingStart: StartOrigin? = null
    @Volatile private var destroyed = false
    @Volatile private var userRetry = false

    /** Times of recent connection losses, for flap damping. */
    private val losses = ArrayDeque<Long>()

    /** The server a failover settled on, and the user's selection at that moment. */
    @Volatile private var failedOverTo: Pair<Long, Long?>? = null

    @Volatile var blocking = false
        private set

    @Volatile private var protectedSession = false
    @Volatile private var waiting: NetworkStatus? = null

    // ---- requests (any thread) ----------------------------------------------------------------

    /** Returns false when a session is already running or stopping. */
    @Synchronized
    fun start(origin: StartOrigin, holdOnly: Boolean = false): Boolean {
        if (destroyed) return false
        userRetry = false
        if (origin == StartOrigin.SYSTEM) protectedSession = true
        if (machine.state.value == ConnectionState.STOPPING) {
            pendingStart = origin
            publish()
            return false
        }
        if (!machine.dispatch(ConnectionEvent.StartRequested)) {
            publish()
            return false
        }
        launchOperation { if (holdOnly) holdAfterCrashes() else connect() }
        return true
    }

    /** The only request that lifts the block. */
    @Synchronized
    fun stop() {
        if (destroyed) return
        pendingStart = null
        if (machine.state.value == ConnectionState.STOPPING) return
        machine.dispatch(ConnectionEvent.StopRequested)
        publish()
        launchOperation(waitForPreviousMs = stopWaitMs) { shutDown() }
    }

    /**
     * The running engine stopped working or, with [rebuild], must be rebuilt for new settings. Ignored unless
     * CONNECTED.
     */
    @Synchronized
    fun connectionLost(rebuild: Boolean = false) {
        if (destroyed || !machine.dispatch(ConnectionEvent.ConnectionLost)) return
        val delayMs = if (rebuild) 0 else flapDelay()
        launchOperation { recover(delayMs) }
    }

    /**
     * Ends the wait of a blocked session early. [byUser] is false for automatic signals such as a network
     * change, which must not restart an engine that is held back after repeated crashes.
     */
    fun retry(byUser: Boolean = true) {
        if (byUser) userRetry = true
        wake.trySend(Unit)
    }

    private fun flapDelay(): Long {
        val now = clock()
        losses.addLast(now)
        while (losses.isNotEmpty() && now - losses.first() > FLAP_WINDOW_MS) losses.removeFirst()
        val extra = losses.size - FLAP_FREE
        return if (extra < 0) 0 else minOf(FLAP_MAX_MS, FLAP_STEP_MS shl minOf(extra, 4))
    }

    @Synchronized
    fun destroy() {
        if (destroyed) return
        destroyed = true
        operation?.cancel()
        val wasBlocking = blocking
        runCatching { driver.stopEngine() }
        runCatching { driver.releaseTunnel() }
        blocking = false
        // A plain failure stays visible; anything that was still running or blocking is now over.
        if (wasBlocking || machine.state.value != ConnectionState.ERROR) {
            machine.dispatch(ConnectionEvent.StopRequested)
            machine.dispatch(ConnectionEvent.EngineStopped)
        }
        listener.onStatus(SessionStatus(machine.state.value, false, null))
    }

    // ---- operations ---------------------------------------------------------------------------

    @OptIn(DelicateCoroutinesApi::class)
    private fun launchOperation(waitForPreviousMs: Long? = null, block: suspend () -> Unit) {
        val previous = operation
        previous?.cancel()
        // ATOMIC: even an operation that is cancelled at once waits for its predecessor, keeping them in line.
        operation = scope.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) {
                if (waitForPreviousMs == null) previous?.join()
                else withTimeoutOrNull(waitForPreviousMs) { previous?.join() }
            }
            ensureActive()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                ensureActive()
                unexpected(t)
            }
        }
    }

    /** An error outside the engine calls (storage, system services). Fail closed instead of crashing. */
    private suspend fun unexpected(cause: Throwable) {
        if (protectedSession) {
            enterBlocked(SessionFailure.RECOVERY_FAILED, cause)
            keepRecovering()
        } else {
            abandon(cause)
        }
    }

    private fun abandon(cause: Throwable) {
        runCatching { driver.stopEngine() }
        runCatching { driver.releaseTunnel() }
        blocking = false
        listener.onFailure(SessionFailure.START_FAILED, cause, false)
        machine.dispatch(ConnectionEvent.ErrorOccurred)
        publish()
        listener.onEnded()
    }

    private suspend fun connect() {
        waiting = null
        failedOverTo = null
        synchronized(this) { losses.clear() }
        if (protectedSession) blocking = driver.holdTunnel()
        publish()
        try {
            connectSelected()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            if (protectedSession) {
                enterBlocked(SessionFailure.START_FAILED, t)
                keepRecovering()
            } else {
                abandon(t)
            }
        }
    }

    /**
     * Tries every planned way for the selected server. An engine that cannot even start moves on to the next
     * way, the same as one that starts but carries no traffic.
     */
    private suspend fun connectSelected() {
        val plan = driver.attempts(null)
        for ((i, attempt) in plan.withIndex()) {
            val last = i == plan.lastIndex
            try {
                startAttempt(null, attempt)
                if (last) requireProbe() else check(probe()) { "no connectivity through the server" }
                established()
                driver.succeeded(null, attempt)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                currentCoroutineContext().ensureActive()
                if (driver.network() == NetworkStatus.AVAILABLE) driver.failed(null, attempt)
                // A hung native call still occupies the engine slot: another engine cannot start beside it.
                if (last || t is EngineHungException) throw t
                listener.onAttemptFailed(t)
            }
        }
    }

    /** The engine keeps killing the process: block without starting it until the user asks. */
    private suspend fun holdAfterCrashes() {
        enterBlocked(SessionFailure.START_FAILED, IllegalStateException("Engine crash loop"))
        if (!blocking) return
        while (!userRetry) wake.receive()
        keepRecovering(retryNow = true)
    }

    private suspend fun recover(flapDelayMs: Long) {
        blocking = driver.holdTunnel()
        publish()
        if (flapDelayMs > 0) {
            listener.onFlapping(flapDelayMs)
            pause(flapDelayMs)
        }
        val preferred = failedOverTo?.takeIf { it.second == driver.selection() }?.first
        val tried = HashSet<Pair<Long?, Attempt>>()
        var i = 0
        while (i < reconnectDelaysMs.size) {
            if (reconnectDelaysMs[i] > 0) pause(reconnectDelaysMs[i])
            awaitNetwork()
            // A failover target that worked is tried first; the last two attempts go back to the user's choice.
            val target = preferred?.takeIf { i < reconnectDelaysMs.size - 2 }
            if (tryServer(target, tried)) return
            // An attempt that failed because the network vanished again does not count.
            if (driver.network() == NetworkStatus.AVAILABLE) i++
        }
        if (failover()) return
        enterBlocked(SessionFailure.RECOVERY_FAILED, null)
        keepRecovering()
    }

    /** While blocked, tries again from time to time so a server that comes back is used. */
    private suspend fun keepRecovering(retryNow: Boolean = false) {
        val tried = HashSet<Pair<Long?, Attempt>>()
        var round = 0
        var now = retryNow
        while (blocking) {
            if (!now) {
                wake.tryReceive() // drop a signal that is older than this wait
                withTimeoutOrNull(blockedRetryMs[minOf(round, blockedRetryMs.lastIndex)]) { wake.receive() }
            }
            now = false
            awaitNetwork()
            if (!machine.dispatch(ConnectionEvent.RetryRequested)) return
            publish()
            if (tryServer(null, tried)) return
            if (failover()) return
            enterBlocked(SessionFailure.RECOVERY_FAILED, null)
            round++
        }
    }

    private suspend fun failover(): Boolean {
        if (!machine.dispatch(ConnectionEvent.FailoverStarted)) return false
        publish()
        val chosen = driver.selection()
        for (id in driver.failoverCandidates().take(3)) {
            val ways = runCatching { driver.attempts(id).size }.getOrDefault(1)
            val tried = HashSet<Pair<Long?, Attempt>>()
            repeat(ways) {
                awaitNetwork()
                if (tryServer(id, tried)) {
                    failedOverTo = id to chosen
                    return true
                }
            }
        }
        return false
    }

    /**
     * One try, with the best way not yet in [tried]; once all were tried they start over. The plan can be
     * reordered between tries, so ways are remembered themselves and not by their position.
     */
    private suspend fun tryServer(serverId: Long?, tried: MutableSet<Pair<Long?, Attempt>>): Boolean {
        var current: Attempt? = null
        return try {
            val plan = driver.attempts(serverId)
            val attempt = plan.firstOrNull { (serverId to it) !in tried }
                ?: plan.first().also { tried.removeAll { entry -> entry.first == serverId } }
            tried += serverId to attempt
            current = attempt
            startAttempt(serverId, attempt)
            requireProbe()
            established()
            driver.succeeded(serverId, attempt)
            if (serverId == null) failedOverTo = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            current?.let {
                // A try that failed because the network vanished says nothing about the way.
                if (driver.network() == NetworkStatus.AVAILABLE) driver.failed(serverId, it)
                else tried.remove(serverId to it)
            }
            listener.onAttemptFailed(t)
            false
        }
    }

    private suspend fun probe(): Boolean {
        val ok = driver.probe()
        // The probe blocks; this operation may have been replaced meanwhile.
        currentCoroutineContext().ensureActive()
        return ok
    }

    /** CONNECTED is only ever reported after a request really went through. */
    private suspend fun requireProbe() {
        if (probe()) return
        pause(1_500)
        check(probe()) { "no connectivity through the server" }
    }

    private suspend fun startAttempt(serverId: Long?, attempt: Attempt) {
        currentCoroutineContext().ensureActive()
        driver.stopEngine()
        // The native call cannot be interrupted, so it runs aside and is given up on after a time limit.
        val operation = currentCoroutineContext().job
        val call = scope.async {
            runCatching {
                // Replaced before this thread was scheduled: a stop must not be followed by a new engine.
                if (!operation.isActive) throw EngineStartAbortedException()
                driver.startEngine(serverId, attempt) { machine.dispatch(ConnectionEvent.EngineStarted) }
            }
        }
        val result = withContext(NonCancellable) { withTimeoutOrNull(startTimeoutMs) { call.await() } }
        if (result == null) {
            driver.stopEngine()
            throw EngineHungException()
        }
        currentCoroutineContext().ensureActive()
        result.getOrThrow()
    }

    private fun established() {
        if (!machine.dispatch(ConnectionEvent.TunnelEstablished)) return
        blocking = false
        protectedSession = true
        publish()
    }

    private fun enterBlocked(failure: SessionFailure, cause: Throwable?) {
        if (destroyed) return
        driver.stopEngine()
        blocking = driver.holdTunnel()
        listener.onFailure(failure, cause, blocking)
        machine.dispatch(ConnectionEvent.ErrorOccurred)
        publish()
        if (!blocking) {
            // No interface can be opened (permission revoked). Nothing is protected, and the UI must not say so.
            driver.releaseTunnel()
            listener.onEnded()
        }
    }

    private suspend fun awaitNetwork() {
        var status = driver.network()
        if (status == NetworkStatus.AVAILABLE) return
        var pollMs = 1_000L
        while (status != NetworkStatus.AVAILABLE) {
            if (waiting != status) {
                waiting = status
                publish()
            }
            pause(pollMs)
            // Long offline periods are polled less often, to save battery.
            pollMs = minOf(pollMs * 2, 5_000L)
            status = driver.network()
        }
        waiting = null
        publish()
        pause(2_000) // let the new network settle
    }

    private fun shutDown() {
        runCatching { driver.stopEngine() }
        runCatching { driver.releaseTunnel() }
        blocking = false
        protectedSession = false
        waiting = null
        machine.dispatch(ConnectionEvent.EngineStopped)
        publish()
        // Under one lock, so a stop() arriving now cannot be overridden by the queued start.
        val restarted = synchronized(this) {
            val next = pendingStart
            pendingStart = null
            if (next != null) start(next)
            next != null
        }
        if (!restarted) listener.onEnded()
    }

    private fun publish() {
        if (!destroyed) listener.onStatus(SessionStatus(machine.state.value, blocking, waiting))
    }

    private companion object {
        const val FLAP_WINDOW_MS = 5 * 60_000L
        const val FLAP_FREE = 3
        const val FLAP_STEP_MS = 5_000L
        const val FLAP_MAX_MS = 60_000L
    }
}
