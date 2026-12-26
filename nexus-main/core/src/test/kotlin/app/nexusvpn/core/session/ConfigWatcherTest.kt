package app.nexusvpn.core.session

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.ConnectionState.CONNECTED
import app.nexusvpn.core.ConnectionState.CONNECTING
import app.nexusvpn.core.ConnectionState.ERROR
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfigWatcherTest {
    private class Rig {
        val revision = MutableStateFlow(0L)
        val state = MutableStateFlow(CONNECTED)
        var applied: String? = "a"
        var wanted = "a"
        var blocking = false
        var reads = 0
        var rebuilds = 0
        var retries = 0
    }

    private fun run(start: ConnectionState = CONNECTED, block: suspend Rig.() -> Unit) = runBlocking {
        val rig = Rig().apply { state.value = start }
        val job = launch {
            watchConfigDrift(
                rig.revision, rig.state, 60, { rig.applied }, { rig.reads++; rig.wanted },
                { rig.blocking }, { rig.rebuilds++ }, { rig.retries++ },
            )
        }
        rig.block()
        job.cancel()
    }

    private suspend fun settle() = delay(250)

    private fun Rig.edit(value: String) {
        wanted = value
        revision.value++
    }

    @Test
    fun idleSessionIsNotReadRepeatedly() = run {
        delay(500)
        assertEquals(1, reads)
        assertEquals(0, rebuilds)
    }

    @Test
    fun burstOfEditsRebuildsOnce() = run {
        settle()
        for (v in listOf("b", "c", "d")) {
            edit(v)
            delay(5)
        }
        settle()
        assertEquals(1, rebuilds)
    }

    @Test
    fun editWhileConnectingIsAppliedAfterConnecting() = run(CONNECTING) {
        edit("b")
        settle()
        assertEquals(0, rebuilds)
        state.value = CONNECTED
        settle()
        assertEquals(1, rebuilds)
    }

    @Test
    fun blockedSessionRetries() = run(ERROR) {
        blocking = true
        edit("b")
        settle()
        assertEquals(1, retries)
        assertEquals(0, rebuilds)
    }

    @Test
    fun nothingHappensWithoutAnAppliedConfiguration() = run {
        applied = null
        edit("b")
        settle()
        assertEquals(0, rebuilds + retries)
    }
}
