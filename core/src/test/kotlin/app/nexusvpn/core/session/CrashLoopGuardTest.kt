package app.nexusvpn.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashLoopGuardTest {
    private class Disk(var text: String? = null) : GuardStorage {
        override fun read() = text
        override fun write(text: String) {
            this.text = text
        }
    }

    private var now = 1_000_000L
    private val disk = Disk()

    /** A new instance, as after the process was recreated. */
    private fun process() = CrashLoopGuard(disk, { now })

    @Test fun aLostEngineIsNoticedAfterProcessRecreation() {
        process().engineStarting()
        val start = process().onSystemStart()
        assertTrue(start.previousEngineLost)
        assertFalse(start.crashLoop)
    }

    @Test fun anOrderlyStopIsNotACrash() {
        process().apply { engineStarting(); engineStopped() }
        assertFalse(process().onSystemStart().previousEngineLost)
    }

    @Test fun threeCrashesInTheWindowAreALoop() {
        val results = (1..3).map {
            process().engineStarting()
            now += 1_000
            process().onSystemStart().crashLoop
        }
        assertEquals(listOf(false, false, true), results)
        // Restarting the held service again, without an engine, keeps holding it back.
        assertTrue(process().onSystemStart().crashLoop)
        now += 11 * 60_000
        assertFalse(process().onSystemStart().crashLoop)
    }

    @Test fun aUserStartClearsTheHistory() {
        repeat(3) { process().engineStarting(); process().onSystemStart() }
        process().reset()
        assertFalse(process().onSystemStart().crashLoop)
    }

    @Test fun damagedOrFailingStorageIsHarmless() {
        disk.text = "garbage|x,y"
        assertFalse(process().onSystemStart().crashLoop)
        val broken = CrashLoopGuard(object : GuardStorage {
            override fun read(): String = error("disk")
            override fun write(text: String): Unit = error("disk")
        })
        broken.engineStarting()
        assertFalse(broken.onSystemStart().previousEngineLost)
    }
}
