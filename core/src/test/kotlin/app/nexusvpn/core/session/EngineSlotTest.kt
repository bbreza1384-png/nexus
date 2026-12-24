package app.nexusvpn.core.session

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineSlotTest {
    private val closed: MutableList<Int> = Collections.synchronizedList(mutableListOf())
    private val slot = EngineSlot<Int>({ closed += it }, busyWaitMs = 200)

    private fun await(latch: CountDownLatch) = assertTrue(latch.await(5, TimeUnit.SECONDS))

    @Test fun stopClosesExactlyOnce() {
        slot.start({ 1 }) {}
        slot.stop()
        slot.stop()
        assertEquals(listOf(1), closed)
        assertEquals(0, slot.liveEngines)
    }

    @Test fun startingAgainClosesThePreviousEngineFirst() {
        slot.start({ 1 }) {}
        slot.start({ assertEquals(listOf(1), closed); 2 }) {}
        assertEquals(1, slot.liveEngines)
    }

    @Test fun stopDuringAHungStartClosesOnceTheCallReturns() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val starter = thread { slot.start({ 1 }) { entered.countDown(); release.await(5, TimeUnit.SECONDS) } }
        await(entered)
        slot.stop()
        assertTrue(closed.isEmpty())
        // While the old engine is stuck, no second one is created.
        assertFailsWith<EngineBusyException> { slot.start({ error("must not be created") }) {} }
        release.countDown()
        starter.join(5_000)
        assertEquals(listOf(1), closed)
        assertEquals(0, slot.liveEngines)
    }

    @Test fun stopWhileTheEngineIsBeingCreatedAbortsTheStart() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var failure: Throwable? = null
        val starter = thread {
            failure = runCatching {
                slot.start({ entered.countDown(); release.await(5, TimeUnit.SECONDS); 1 }) { error("must not run") }
            }.exceptionOrNull()
        }
        await(entered)
        slot.stop()
        release.countDown()
        starter.join(5_000)
        assertTrue(failure is EngineStartAbortedException)
        assertEquals(listOf(1), closed)
        assertNull(slot.current())
    }

    @Test fun aStopDuringPreparationCancelsTheStart() {
        val ticket = slot.ticket()
        slot.stop()
        assertFailsWith<EngineStartAbortedException> { slot.start({ error("must not be created") }, ticket, {}) }
        assertEquals(0, slot.liveEngines)
    }

    @Test fun aFailedCreateOrRunLeaksNothing() {
        assertFailsWith<IllegalStateException> { slot.start({ error("boom") }) {} }
        assertEquals(0, slot.liveEngines)
        assertFailsWith<IllegalStateException> { slot.start({ 2 }) { error("boom") } }
        slot.stop()
        assertEquals(listOf(2), closed)
        assertEquals(0, slot.liveEngines)
    }

    @Test fun aCrashingCloseDoesNotBlockTheNextStart() {
        val bad = EngineSlot<Int>({ error("native close failed") }, busyWaitMs = 200)
        bad.start({ 1 }) {}
        bad.stop()
        bad.start({ 2 }) {}
        assertEquals(1, bad.liveEngines)
    }

    @Test fun concurrentStartAndStopNeverLeaveTwoEngines() {
        val live = AtomicInteger()
        val peak = AtomicInteger()
        val stress = EngineSlot<Int>({ live.decrementAndGet() }, busyWaitMs = 5_000)
        val threads = (1..8).map { n ->
            thread {
                repeat(200) { i ->
                    if ((n + i) % 3 == 0) {
                        stress.stop(async = i % 2 == 0)
                    } else {
                        runCatching { stress.start({ peak.accumulateAndGet(live.incrementAndGet(), ::maxOf) }) {} }
                    }
                }
            }
        }
        threads.forEach { it.join(20_000) }
        stress.stop()
        assertEquals(1, peak.get())
        assertEquals(0, live.get())
        assertEquals(0, stress.liveEngines)
    }
}
