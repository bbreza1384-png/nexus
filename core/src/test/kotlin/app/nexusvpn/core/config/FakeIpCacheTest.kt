package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals

class FakeIpCacheTest {
    @Test fun standInAddressesSurviveARestart() {
        val outbound = (ProxyLinkParser.parse("trojan://pw@example.com:443") as ParseResult.Ok).link.outbound
        val json = SingBoxConfigBuilder.build(outbound)
        val experimental = (JsonReader.parse(json) as Map<*, *>)["experimental"]
        assertEquals(mapOf("cache_file" to mapOf("enabled" to true, "store_fakeip" to true)), experimental)
    }
}
