package app.nexusvpn.core.session

/** Where [CrashLoopGuard] keeps its one line of state. It must survive process death. */
interface GuardStorage {
    fun read(): String?
    fun write(text: String)
}

/**
 * A native engine crash kills the whole process, and Android then restarts the sticky service. This notices that
 * an engine was running when the process died, and says when it happened too often to start the engine again.
 */
class CrashLoopGuard(
    private val storage: GuardStorage,
    private val clock: () -> Long = System::currentTimeMillis,
    private val limit: Int = 3,
    private val windowMs: Long = 10 * 60_000L,
) {
    data class SystemStart(val previousEngineLost: Boolean, val crashLoop: Boolean)

    private data class State(val running: Boolean, val deaths: List<Long>)

    @Synchronized
    fun engineStarting() = save(load().copy(running = true))

    /** The session ended in an orderly way. */
    @Synchronized
    fun engineStopped() = save(load().copy(running = false))

    /** The user asked for a connection: earlier crashes no longer hold the engine back. */
    @Synchronized
    fun reset() = save(State(false, emptyList()))

    /** Call once for each start requested by Android (restart of a killed service, Always-on). */
    @Synchronized
    fun onSystemStart(): SystemStart {
        val state = load()
        val now = clock()
        val recent = state.deaths.filter { now - it in 0..windowMs }
        val deaths = if (state.running) recent + now else recent
        save(State(false, deaths.takeLast(limit)))
        return SystemStart(state.running, deaths.size >= limit)
    }

    private fun load(): State {
        val parts = runCatching { storage.read() }.getOrNull()?.trim()?.split('|') ?: return State(false, emptyList())
        return State(parts[0] == "1", parts.getOrNull(1).orEmpty().split(',').mapNotNull { it.toLongOrNull() })
    }

    /** A failure to save only weakens crash-loop detection; it must never break the connection. */
    private fun save(state: State) {
        runCatching { storage.write((if (state.running) "1" else "0") + "|" + state.deaths.joinToString(",")) }
    }
}
