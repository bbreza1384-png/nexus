package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class JsonReaderTest {
    @Test
    fun parsesObjectsListsAndNumbers() {
        val v = JsonReader.parse("""{"a":1,"b":[true,null,"x\n"],"c":{"d":2.5}}""") as Map<*, *>
        assertEquals(1L, v["a"])
        assertEquals(listOf(true, null, "x\n"), v["b"])
        assertEquals(2.5, (v["c"] as Map<*, *>)["d"])
    }

    @Test
    fun roundTripsWithWriter() {
        val src = linkedMapOf<String, Any?>("n" to 443L, "s" to "q\"uote", "l" to listOf("a", "b"))
        assertEquals(src, JsonReader.parse(MiniJson.write(src)))
    }

    @Test
    fun rejectsGarbage() {
        var failed = false
        try {
            JsonReader.parse("{\"a\":")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }
}

class VmessSocksTest {
    private fun ok(text: String): ParsedLink {
        val r = ProxyLinkParser.parse(text)
        assertTrue(r is ParseResult.Ok, "expected Ok but got $r")
        return (r as ParseResult.Ok).link
    }

    @Test
    fun vmessWebSocketTls() {
        val l = ok("vmess://eyJ2IjoiMiIsInBzIjoiVGVzdCBWTSIsImFkZCI6InZtLmV4YW1wbGUuY29tIiwicG9ydCI6IjQ0MyIsImlkIjoiMTExMTExMTEtMjIyMi0zMzMzLTQ0NDQtNTU1NTU1NTU1NTU1IiwiYWlkIjoiMCIsInNjeSI6ImF1dG8iLCJuZXQiOiJ3cyIsInR5cGUiOiJub25lIiwiaG9zdCI6ImNkbi5leGFtcGxlIiwicGF0aCI6Ii93cyIsInRscyI6InRscyIsInNuaSI6ImNkbi5leGFtcGxlIn0=")
        assertEquals("vmess", l.protocol)
        assertEquals("vm.example.com", l.server)
        assertEquals(443, l.port)
        assertEquals("Test VM", l.name)
        assertEquals("auto", l.outbound["security"])
        val transport = l.outbound["transport"] as Map<*, *>
        assertEquals("ws", transport["type"])
        assertEquals("/ws", transport["path"])
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals("cdn.example", tls["server_name"])
    }

    @Test
    fun vmessTcpHttpHeaderIsReportedNotDropped() {
        val r = ProxyLinkParser.parse("vmess://eyJ2IjoiMiIsInBzIjoiVGVzdCBWTSIsImFkZCI6InZtLmV4YW1wbGUuY29tIiwicG9ydCI6IjQ0MyIsImlkIjoiMTExMTExMTEtMjIyMi0zMzMzLTQ0NDQtNTU1NTU1NTU1NTU1IiwiYWlkIjoiMCIsInNjeSI6ImF1dG8iLCJuZXQiOiJ0Y3AiLCJ0eXBlIjoiaHR0cCIsImhvc3QiOiJjZG4uZXhhbXBsZSIsInBhdGgiOiIvd3MiLCJ0bHMiOiJ0bHMiLCJzbmkiOiJjZG4uZXhhbXBsZSJ9")
        assertTrue(r is ParseResult.Error, "expected Error but got $r")
    }

    @Test
    fun socksWithCredentials() {
        val l = ok("socks5://user:p%40ss@203.0.113.9:1080#S")
        assertEquals("socks", l.protocol)
        assertEquals("user", l.outbound["username"])
        assertEquals("p@ss", l.outbound["password"])
        assertEquals(1080, l.port)
    }
}

class LinkImportTest {
    private val a = "vless://11111111-2222-3333-4444-555555555555@a.example.com:443?security=tls&sni=a.example.com#A"
    private val aRenamed = "vless://11111111-2222-3333-4444-555555555555@a.example.com:443?security=tls&sni=a.example.com#Renamed"

    @Test
    fun multipleLinesWithOneFailure() {
        val items = LinkImport.parseMany("$a\n\ntrojan://pw@b.example.com:443\nnot a link")
        assertEquals(3, items.size)
        assertEquals(2, items.filterIsInstance<ImportItem.Ok>().size)
        assertEquals(1, items.filterIsInstance<ImportItem.Failed>().size)
    }

    @Test
    fun sameServerDifferentNameHasSameFingerprint() {
        val x = (LinkImport.parseMany(a)[0] as ImportItem.Ok).fingerprint
        val y = (LinkImport.parseMany(aRenamed)[0] as ImportItem.Ok).fingerprint
        assertEquals(x, y)
        val z = (LinkImport.parseMany("trojan://pw@b.example.com:443")[0] as ImportItem.Ok).fingerprint
        assertNotEquals(x, z)
    }

    @Test
    fun base64SubscriptionBodyIsExpanded() {
        val blob = "dmxlc3M6Ly8xMTExMTExMS0yMjIyLTMzMzMtNDQ0NC01NTU1NTU1NTU1NTVAYS5leGFtcGxlLmNvbTo0NDM/c2VjdXJpdHk9dGxzJnNuaT1hLmV4YW1wbGUuY29tI0EKdHJvamFuOi8vcHdAYi5leGFtcGxlLmNvbTo0NDM="
        val items = LinkImport.parseMany(blob)
        assertEquals(2, items.filterIsInstance<ImportItem.Ok>().size)
    }

    @Test
    fun linkLinesSkipsHeaderAndStatusLines() {
        val body = "STATUS=ok\n$a\ntrojan://pw@b.example.com:443\nREMARKS=test"
        assertEquals(2, LinkImport.linkLines(body).size)
    }
    @Test
    fun subscriptionLinesDropPlaceholderServers() {
        val body = "vless://u@127.0.0.1:1?security=none#fake\nvless://u@example.com:443?security=none#real"
        assertEquals(1, LinkImport.subscriptionLines(body).size)
    }
}

class SubscriptionInfoTest {
    @Test
    fun parsesUsageAndExpiry() {
        val i = SubscriptionInfo.parse("upload=100; download=300; total=1000; expire=1893456000")!!
        assertEquals(400L, i.used)
        assertEquals(1000L, i.total)
        assertEquals(1893456000L, i.expireEpochSeconds)
    }

    @Test
    fun zeroExpireMeansNoExpiry() {
        val i = SubscriptionInfo.parse("upload=1;download=2;total=0;expire=0")!!
        assertEquals(null, i.total)
        assertEquals(null, i.expireEpochSeconds)
    }

    @Test
    fun emptyOrGarbageHeaderGivesNull() {
        assertEquals(null, SubscriptionInfo.parse(null))
        assertEquals(null, SubscriptionInfo.parse("hello"))
    }
}
