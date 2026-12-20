package app.nexusvpn.core.bench

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerTesterTest {
    @Test
    fun medianAndFailuresAreReported() = runBlocking {
        val calls = AtomicInteger(0)
        val connector = Connector { _, _, _ ->
            when (calls.getAndIncrement()) {
                0 -> 30L
                1 -> null
                else -> 10L
            }
        }
        val r = ServerTester(connector, attempts = 3, gapMs = 0).testAll(listOf(Target(1, "h", 1)), now = { 123L })
        assertEquals(1, r.size)
        assertEquals(30L, r[0].medianMs)
        assertEquals(1, r[0].failures)
        assertEquals(3, r[0].attempts)
        assertEquals(123L, r[0].testedAt)
    }

    @Test
    fun allFailuresGiveNullMedian() = runBlocking {
        val r = ServerTester(Connector { _, _, _ -> null }, attempts = 2, gapMs = 0).testAll(listOf(Target(7, "h", 1)))
        assertNull(r[0].medianMs)
        assertEquals(2, r[0].failures)
    }

    @Test
    fun parallelismIsBounded() = runBlocking {
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val connector = Connector { _, _, _ ->
            val now = running.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            delay(30)
            running.decrementAndGet()
            5L
        }
        val targets = (1L..12L).map { Target(it, "h", 1) }
        val r = ServerTester(connector, parallelism = 3, attempts = 1, gapMs = 0).testAll(targets)
        assertEquals(12, r.size)
        assertTrue(peak.get() <= 3, "peak was ${peak.get()}")
    }

    @Test
    fun cancellationStopsTesting() = runBlocking {
        val started = AtomicInteger(0)
        val connector = Connector { _, _, _ ->
            started.incrementAndGet()
            delay(10_000)
            1L
        }
        val targets = (1L..20L).map { Target(it, "h", 1) }
        val finished = withTimeoutOrNull(200) {
            ServerTester(connector, parallelism = 4, attempts = 1, gapMs = 0).testAll(targets)
        }
        assertNull(finished)
        assertTrue(started.get() <= 4, "started ${started.get()}")
    }
}

class RankingTest {
    private fun r(id: Long, ms: Long?, failures: Int = 0) = ProbeResult(id, ms, 3, failures, 0L)

    @Test
    fun fastestPrefersLowLatencyAndPenalisesFailures() {
        val results = listOf(r(1, 100), r(2, 40, failures = 1), r(3, null, failures = 3), r(4, 90))
        assertEquals(4L, Ranking.fastest(results)?.id)
    }

    @Test
    fun untestedRanksLast() {
        assertEquals(Long.MAX_VALUE, Ranking.score(null))
        assertEquals(Long.MAX_VALUE, Ranking.score(r(1, null, 3)))
        assertTrue(Ranking.score(r(1, 500)) < Ranking.score(null))
    }

    @Test
    fun fastestOfNothingIsNull() {
        assertNull(Ranking.fastest(emptyList()))
        assertNull(Ranking.fastest(listOf(r(1, null, 3))))
    }
}
