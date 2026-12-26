package app.nexusvpn.core.session

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** A previous engine is still starting or closing, so a second one must not be created. */
class EngineBusyException : IllegalStateException("The previous VPN engine has not finished yet")

/** The start was overtaken by a stop request. */
class EngineStartAbortedException : IllegalStateException("The VPN engine start was cancelled")

/**
 * Allows at most one native engine at a time. One instance is shared by the whole process, so a new service
 * instance cannot start an engine while the previous one is still closing.
 *
 * [stop] may be called from any thread, including while [start] is blocked in native code. The engine is then
 * closed by the starting thread as soon as its call returns, and it is closed exactly once.
 */
class EngineSlot<E : Any>(
    private val close: (E) -> Unit,
    private val busyWaitMs: Long = 8_000,
) {
    private class Holder<E>(val engine: E) {
        var starting = true
        var retired = false
    }

    private val lock = ReentrantLock()
    private val idle = lock.newCondition()
    private var current: Holder<E>? = null

    /** Engines that exist: being created, running or not yet fully closed. */
    private var alive = 0
    private var stops = 0L

    val liveEngines: Int get() = lock.withLock { alive }

    /** Taken before slow preparation, so that a [stop] made during it also cancels the start. */
    fun ticket(): Long = lock.withLock { stops }

    /**
     * Replaces any running engine with a new one. A failure in [run] leaves the engine installed, so the
     * following [stop] closes it.
     */
    fun start(create: () -> E, requested: Long = ticket(), run: (E) -> Unit) {
        // A start that is already cancelled must not close the engine of a newer one.
        if (ticket() != requested) throw EngineStartAbortedException()
        retire(async = false)
        lock.withLock {
            var left = TimeUnit.MILLISECONDS.toNanos(busyWaitMs)
            while (alive > 0) {
                if (left <= 0) throw EngineBusyException()
                left = idle.awaitNanos(left)
            }
            if (stops != requested) throw EngineStartAbortedException()
            alive++
        }
        val holder = try {
            Holder(create())
        } catch (t: Throwable) {
            gone()
            throw t
        }
        val aborted = lock.withLock {
            (stops != requested).also { if (!it) current = holder }
        }
        if (aborted) {
            destroy(holder.engine)
            throw EngineStartAbortedException()
        }
        try {
            run(holder.engine)
        } finally {
            val abandoned = lock.withLock {
                holder.starting = false
                holder.retired
            }
            if (abandoned) destroy(holder.engine)
        }
    }

    /** [async] closes on a new thread, for callers that must not block (the main thread). */
    fun stop(async: Boolean = false) {
        lock.withLock { stops++ }
        retire(async)
    }

    fun current(): E? = lock.withLock { current?.engine }

    private fun retire(async: Boolean) {
        val ready = lock.withLock {
            val holder = current ?: return
            current = null
            holder.retired = true
            holder.takeUnless { it.starting }
        } ?: return
        if (async) thread(name = "engine-close") { destroy(ready.engine) } else destroy(ready.engine)
    }

    private fun destroy(engine: E) {
        try {
            runCatching { close(engine) }
        } finally {
            gone()
        }
    }

    private fun gone() = lock.withLock {
        alive--
        idle.signalAll()
    }
}
