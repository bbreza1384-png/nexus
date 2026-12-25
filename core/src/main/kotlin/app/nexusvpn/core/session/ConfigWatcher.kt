package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/** Bumped by every write that can change what the tunnel is built from. */
object ConfigRevision {
    private val revision = MutableStateFlow(0L)
    val value: StateFlow<Long> = revision.asStateFlow()
    fun bump() = revision.update { it + 1 }
}

/**
 * Applies edited settings to a live session without polling. It looks again after every edit and every
 * state change (an edit made while connecting is seen once connected), after [settleMs] without either.
 */
suspend fun <T : Any> watchConfigDrift(
    revision: Flow<Long>,
    state: Flow<ConnectionState>,
    settleMs: Long,
    applied: () -> T?,
    wanted: () -> T?,
    blocking: () -> Boolean,
    rebuild: () -> Unit,
    retry: () -> Unit,
) {
    combine(revision, state) { r, s -> r to s }.collectLatest { (_, current) ->
        delay(settleMs)
        val running = applied() ?: return@collectLatest
        // A failed read (storage) must not end the watcher.
        val next = runCatching(wanted).getOrNull() ?: return@collectLatest
        if (next == running) return@collectLatest
        if (current == ConnectionState.CONNECTED) rebuild() else if (blocking()) retry()
    }
}
