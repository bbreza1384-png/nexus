package app.nexusvpn.core.engine

import app.nexusvpn.core.Redactor
import app.nexusvpn.core.session.EngineSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class EnginePhase { STOPPED, STARTING, RUNNING, FAILED }

data class EngineStatus(val phase: EnginePhase, val type: EngineType? = null, val error: String? = null)

/** A selected and validated engine start. Creating one has not touched the running engine. */
class PreparedEngine<H : EngineHost> internal constructor(
    val type: EngineType,
    val configuration: EngineConfiguration,
    internal val factory: VpnEngineFactory<H>,
)

/**
 * The only creator of engines. One instance serves the whole process, and at most one engine of any type exists
 * at a time. It never touches the VPN interface: that stays with the platform, so traffic is held while one
 * engine replaces another. Recovery, rollback and blocking are decided by SessionController.
 */
class EngineManager<H : EngineHost>(
    private val registry: EngineRegistry<H>,
    private val selector: EngineSelector<H>,
    busyWaitMs: Long = 8_000,
) {
    private class Instance(val engine: VpnEngine)

    private val slot = EngineSlot<Instance>(close = { it.engine.close() }, busyWaitMs = busyWaitMs)

    private val statusLock = Any()
    private val _status = MutableStateFlow(EngineStatus(EnginePhase.STOPPED))
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    val liveEngines: Int get() = slot.liveEngines

    /** Take before preparing, so that a [stop] made meanwhile also cancels the start. */
    fun ticket(): Long = slot.ticket()

    /** Selects an engine and validates the configuration [configure] builds for it. Throws on any problem. */
    fun prepare(
        requirements: EngineRequirements,
        preference: EnginePreference = EnginePreference(),
        configure: (EngineType) -> EngineConfiguration,
    ): PreparedEngine<H> {
        val type = when (val selection = selector.select(requirements, preference)) {
            is EngineSelection.Selected -> selection.type
            is EngineSelection.Rejected -> throw selection.error
        }
        val factory = registry.resolve(type)
        val configuration = configure(type)
        if (configuration.engine != type || configuration.format !in factory.descriptor.capabilities.formats) {
            throw EngineError.Unsupported(type, "the configuration was made for a different engine")
        }
        try {
            factory.initialize()
        } catch (t: Throwable) {
            throw EngineError.InitializationFailed(type, t)
        }
        factory.validate(configuration)
        return PreparedEngine(type, configuration, factory)
    }

    /**
     * Replaces any running engine. After a failure the caller must call [stop], which closes a partially
     * started engine.
     */
    fun start(prepared: PreparedEngine<H>, requested: Long, host: () -> H, onPrepared: () -> Unit) {
        publish(requested, EngineStatus(EnginePhase.STARTING, prepared.type))
        try {
            slot.start(
                create = { Instance(prepared.factory.create(host())) },
                requested = requested,
                run = { it.engine.start(prepared.configuration, onPrepared) },
            )
        } catch (t: Throwable) {
            val message = Redactor.redact(t.message ?: t.javaClass.simpleName)
            publish(requested, EngineStatus(EnginePhase.FAILED, prepared.type, message))
            throw t
        }
        publish(requested, EngineStatus(EnginePhase.RUNNING, prepared.type))
    }

    /** [async] closes on a new thread, for callers that must not block. */
    fun stop(async: Boolean = false) {
        slot.stop(async)
        synchronized<Unit>(statusLock) { _status.value = EngineStatus(EnginePhase.STOPPED) }
    }

    /** The running engine reported that it stopped working. */
    fun engineFailed(reason: String) {
        synchronized<Unit>(statusLock) {
            val now = _status.value
            if (now.phase == EnginePhase.RUNNING) _status.value = now.copy(phase = EnginePhase.FAILED, error = reason)
        }
    }

    fun onTunnelOpened() {
        slot.current()?.engine?.onTunnelOpened()
    }

    fun trafficStats(): TrafficSnapshot? = slot.current()?.engine?.trafficStats()

    /** Ignored when a stop arrived after [ticket]: an overtaken start must not change the status. */
    private fun publish(ticket: Long, status: EngineStatus) {
        synchronized<Unit>(statusLock) {
            if (slot.ticket() == ticket) _status.value = status
        }
    }
}
