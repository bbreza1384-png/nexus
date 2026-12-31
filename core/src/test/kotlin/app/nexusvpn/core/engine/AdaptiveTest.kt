package app.nexusvpn.core.engine

import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.ImportReader
import app.nexusvpn.core.config.StoredProfile
import app.nexusvpn.core.config.AppSettings
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdaptiveTest {
    private val sb = Attempt(EngineType.SING_BOX, "udp")
    private val x = Attempt(EngineType.XRAY, "https")
    private val now = 100_000_000L

    private fun order(vararg records: Pair<Attempt, WayRecord>) =
        EngineMemory.order(listOf(sb, x), now) { records.toMap()[it] ?: WayRecord() }

    @Test fun noHistoryKeepsThePlan() = assertEquals(listOf(sb, x), order())

    @Test fun successGoesFirst() = assertEquals(listOf(x, sb), order(x to EngineMemory.succeeded(now - 5)))

    @Test fun oneFailureDoesNotSwitchEngines() {
        val once = EngineMemory.failed(EngineMemory.succeeded(now - 50), now - 1)
        assertEquals(listOf(x, sb), order(x to once))
    }

    @Test fun repeatedFailuresGoLastUntilTheyExpire() {
        val twice = EngineMemory.failed(EngineMemory.failed(EngineMemory.succeeded(now - 50), now - 2), now - 1)
        assertEquals(listOf(sb, x), order(x to twice))
        val later = now + EngineMemory.FAILURE_TTL_MS
        assertEquals(listOf(x, sb), EngineMemory.order(listOf(sb, x), later) { if (it == x) twice else WayRecord() })
    }

    @Test fun anOutageThatFailsEveryWayKeepsTheLastWinnerFirst() {
        fun twice(r: WayRecord) = EngineMemory.failed(EngineMemory.failed(r, now - 2), now - 1)
        assertEquals(
            listOf(x, sb),
            order(x to twice(EngineMemory.succeeded(now - 50)), sb to twice(WayRecord())),
        )
    }

    @Test fun recordsSurviveStorage() {
        val record = WayRecord(5, 2, 9)
        assertEquals(record, WayRecord.decode(record.encode()))
        assertEquals(WayRecord(), WayRecord.decode("xray|https"))
    }

    @Test fun realityStartsWithXray() {
        val link = "vless://11111111-1111-1111-1111-111111111111@example.com:443" +
            "?security=reality&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=01&sni=example.com" +
            "&flow=xtls-rprx-vision"
        val payload = StoredProfile.encode((ImportReader.read(link).single() as ImportItem.Ok).link)
        val plan = EnginePlan.build(payload, AppSettings(), null, null, null, true)
        assertEquals(EngineType.XRAY, plan.first().engine)
        assertTrue(plan.any { it.engine == EngineType.SING_BOX })
    }

    private fun ip(text: String) = InetAddress.getByName(text)

    @Test fun bothFamiliesTakeTurnsAndUnusableAnswersAreDropped() {
        val answers = listOf("203.0.113.1", "203.0.113.2", "2001:db8::1", "10.0.0.1", "198.18.0.5", "fc00::1")
        assertEquals(
            listOf("203.0.113.1", "2001:db8:0:0:0:0:0:1", "203.0.113.2"),
            AddressPool.usable(answers.map(::ip), ipv6 = true),
        )
        assertEquals(listOf("203.0.113.1", "203.0.113.2"), AddressPool.usable(answers.map(::ip), ipv6 = false))
    }

    @Test fun aFailedAddressIsPassedOver() {
        var time = now
        val pool = AddressPool { time }
        val all = listOf("a", "b")
        pool.markBad("a")
        assertEquals("b", pool.pick(all))
        pool.markBad("b")
        assertEquals("a", pool.pick(all))
        pool.markBad("a")
        time += AddressPool.BAD_MS
        assertEquals("a", pool.pick(all))
    }

    @Test fun oldAnswersExpire() {
        var time = now
        val pool = AddressPool { time }
        val saved = pool.remember(listOf("a", "b"))
        assertEquals(listOf("a", "b"), pool.recall(saved))
        time += AddressPool.STALE_MS
        assertEquals(emptyList(), pool.recall(saved))
        assertEquals(emptyList(), pool.recall("203.0.113.1"))
    }

    @Test fun dialledByAddressKeepsSniAndHost() {
        val outbound = mapOf<String, Any?>(
            "server" to "edge.example",
            "tls" to mapOf("enabled" to true, "server_name" to "front.example"),
            "transport" to mapOf("type" to "ws", "path" to "/"),
        )
        fun host(engine: EngineType): Any? {
            val out = ServerDial.apply(outbound, "203.0.113.9", engine)
            assertEquals("203.0.113.9", out["server"])
            assertEquals("front.example", (out["tls"] as Map<*, *>)["server_name"])
            return ((out["transport"] as Map<*, *>)["headers"] as Map<*, *>)["Host"]
        }
        assertEquals("edge.example", host(EngineType.SING_BOX))
        assertEquals("front.example", host(EngineType.XRAY))
    }
}
