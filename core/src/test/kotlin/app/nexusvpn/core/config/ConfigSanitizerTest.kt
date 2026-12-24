package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ConfigSanitizerTest {
    private fun clean(json: String) = JsonReader.parse(ConfigSanitizer.sanitize(json)) as Map<*, *>

    @Test fun onlyTunInboundsSurvive() {
        val inbounds = clean("""{"inbounds":[{"type":"mixed","listen":"0.0.0.0"},{"type":"tun"}]}""")["inbounds"] as List<*>
        assertEquals(listOf<Any?>(mapOf("type" to "tun")), inbounds)
    }

    @Test fun apisServicesAndLogFileAreRemoved() {
        val out = clean(
            """{"log":{"level":"info","output":"x.log"},"services":[],"experimental":{"clash_api":{}}}""",
        )
        assertEquals(mapOf<Any?, Any?>("log" to mapOf("level" to "info")), out)
    }

    @Test fun cacheFileKeepsNoPath() {
        val out = clean("""{"experimental":{"cache_file":{"enabled":true,"path":"nexus.db"},"clash_api":{}}}""")
        assertEquals(mapOf<Any?, Any?>("cache_file" to mapOf("enabled" to true)), out["experimental"])
    }

    @Test fun deepNestingIsRejected() {
        assertFailsWith<IllegalArgumentException> { JsonReader.parse("[".repeat(100_000)) }
    }
}
