package app.nexusvpn.core.session

import java.io.Closeable

/**
 * The one place that owns the VPN interface descriptor.
 *
 * Every engine start gets a token. Only the holder of the newest token may replace the interface, so a late
 * callback from an engine that was already stopped cannot open a second tunnel. Closing is idempotent.
 */
class TunnelSlot<T : Closeable> {
    private var current: T? = null
    private var epoch = 0L
    private var sealed = false

    val isOpen: Boolean
        @Synchronized get() = current != null

    /** Changes whenever an engine session starts or ends; a health result is only valid within one. */
    val generation: Long
        @Synchronized get() = epoch

    /** Starts a new engine session and makes every older token stale. */
    @Synchronized
    fun newSession(): Long = ++epoch

    @Synchronized
    fun endSession() {
        epoch++
    }

    @Synchronized
    fun isCurrent(token: Long): Boolean = !sealed && token == epoch

    /** Installs the interface opened for the engine session [token], then closes the one it replaces. */
    @Synchronized
    fun replace(token: Long, open: () -> T): T {
        check(isCurrent(token)) { "A stopped engine asked for the VPN interface" }
        val next = open()
        val old = current
        current = next
        close(old)
        return next
    }

    /** Keeps the existing interface, or opens a blocking one. Returns false when no interface could be opened. */
    @Synchronized
    fun hold(open: () -> T?): Boolean {
        if (sealed) return false
        if (current != null) return true
        current = runCatching(open).getOrNull()
        return current != null
    }

    @Synchronized
    fun release() {
        close(current)
        current = null
    }

    /** Releases the interface for good; used when the owning service is destroyed. */
    @Synchronized
    fun seal() {
        sealed = true
        epoch++
        release()
    }

    private fun close(value: T?) {
        runCatching { value?.close() }
    }
}
