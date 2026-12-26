package app.nexusvpn.core.session

import java.io.Closeable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class Fd : Closeable {
    var closes = 0
    override fun close() {
        closes++
    }
}

class TunnelSlotTest {
    private val slot = TunnelSlot<Fd>()

    @Test fun replacingClosesOnlyTheOldInterface() {
        val token = slot.newSession()
        val first = slot.replace(token) { Fd() }
        val second = slot.replace(token) { Fd() }
        assertEquals(1, first.closes)
        assertEquals(0, second.closes)
    }

    @Test fun staleEngineCannotOpenAnInterface() {
        val old = slot.newSession()
        slot.newSession()
        var opened = false
        assertFailsWith<IllegalStateException> { slot.replace(old) { opened = true; Fd() } }
        assertFalse(opened)
    }

    @Test fun releaseClosesOnce() {
        val fd = slot.replace(slot.newSession()) { Fd() }
        slot.release()
        slot.release()
        assertEquals(1, fd.closes)
        assertFalse(slot.isOpen)
    }

    @Test fun holdKeepsAnExistingInterface() {
        val fd = slot.replace(slot.newSession()) { Fd() }
        slot.endSession()
        assertTrue(slot.hold { error("must not open") })
        assertEquals(0, fd.closes)
    }

    @Test fun holdReportsFailure() {
        assertFalse(slot.hold { null })
        assertFalse(slot.hold { throw SecurityException("revoked") })
    }

    @Test fun sealedSlotNeverOpensAgain() {
        val token = slot.newSession()
        val fd = slot.replace(token) { Fd() }
        slot.seal()
        assertEquals(1, fd.closes)
        assertFalse(slot.hold { Fd() })
        assertFailsWith<IllegalStateException> { slot.replace(slot.newSession()) { Fd() } }
    }
}
