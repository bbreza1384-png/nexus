package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigValidatorTest {
    private val tun = """{"type":"tun","auto_route":true}"""
    private val proxy = """{"type":"vless","tag":"proxy"}"""
    private val direct = """{"type":"direct","tag":"direct"}"""

    private fun config(inbounds: String = tun, outbounds: String = "$proxy,$direct", route: String = "{}") =
        """{"inbounds":[$inbounds],"outbounds":[$outbounds],"route":$route}"""

    @Test fun generatedConfigurationsPass() {
        val outbound = mapOf<String, Any?>("type" to "vless", "server" to "example.com", "server_port" to 443L)
        for (settings in listOf(AppSettings(), AppSettings(ipv6 = false, directDomains = "a.com", blockDomains = "b.com"))) {
            assertNull(ConfigValidator.problem(SingBoxConfigBuilder.build(outbound, settings)))
        }
        val wireGuard = mapOf<String, Any?>("type" to "wireguard")
        assertNull(ConfigValidator.problem(SingBoxConfigBuilder.build(wireGuard, isEndpoint = true)))
    }

    @Test fun invalidConfigurationsAreRejected() {
        assertNotNull(ConfigValidator.problem("not json"))
        assertNotNull(ConfigValidator.problem("[1]"))
        assertNotNull(ConfigValidator.problem("x".repeat(2_000_000)))
        assertNotNull(ConfigValidator.problem(config(inbounds = "")))
        assertNotNull(ConfigValidator.problem(config(inbounds = """{"type":"tun"}""")))
        assertNotNull(ConfigValidator.problem(config(outbounds = direct)))
        assertNotNull(ConfigValidator.problem(config(outbounds = "$proxy,$proxy")))
        assertNotNull(ConfigValidator.problem(config(route = """{"final":"missing"}""")))
        assertNotNull(ConfigValidator.problem(config(outbounds = """{"type":"vless","tag":"p","detour":"gone"}""")))
    }

    @Test fun aConfigurationThatOnlyGoesDirectIsRejected() {
        assertNotNull(ConfigValidator.problem(config(route = """{"final":"direct"}""")))
        assertNotNull(ConfigValidator.problem(config(outbounds = "$direct,$proxy")))
        val split = """{"final":"direct","rules":[{"domain_suffix":["a.com"],"outbound":"proxy"}]}"""
        assertNull(ConfigValidator.problem(config(route = split)))
    }

    @Test fun theHealthCheckCannotBeRoutedAroundTheTunnel() {
        val json = """{"inbounds":[{"type":"tun","exclude_package":["me","other"],"platform":{"http_proxy":{}}},
            {"type":"mixed","listen_port":1080}],"endpoints":[{"type":"wireguard","listen_port":5}]}"""
        val safe = JsonReader.parse(ConfigSanitizer.sanitize(json, "me")) as Map<*, *>
        val tunOut = (safe["inbounds"] as List<*>).single() as Map<*, *>
        assertEquals(listOf("other"), tunOut["exclude_package"])
        assertFalse("platform" in tunOut)
        assertFalse("listen_port" in (safe["endpoints"] as List<*>).single() as Map<*, *>)
        val include = ConfigSanitizer.sanitize("""{"inbounds":[{"type":"tun","include_package":"other"}]}""", "me")
        assertTrue("[\"other\",\"me\"]" in include)
    }
}
