package app.nexusvpn.core.security

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.Redactor
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SingBoxConfigBuilder
import app.nexusvpn.core.config.SplitMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SecurityTest {
    private val proxy = mapOf<String, Any?>("type" to "vless", "server" to "a.example", "server_port" to 443)

    private fun build(s: AppSettings = AppSettings(), attempt: String = "udp") =
        SingBoxConfigBuilder.build(proxy, s, directDns = attempt)

    private fun input(state: ConnectionState, facts: ConfigFacts?) =
        SecurityInput(state, false, facts, false, false, true, true, true)

    @Test fun noPlainDnsInAnyAttemptOrPreset() {
        for (preset in listOf("cloudflare", "google", "quad9", "custom")) for (attempt in listOf("udp", "https")) {
            val json = build(AppSettings(dnsPreset = preset, customDns = "10.0.0.1"), attempt)
            assertFalse("\"type\":\"udp\"" in json)
            assertEquals(true, ConfigInspector.inspect(json, true).dnsProtected)
        }
    }

    @Test fun ipv6OffStillCapturesAndRejects() {
        val json = build(AppSettings(ipv6 = false))
        assertTrue("\"ip_version\":6" in json)
        assertEquals(true, ConfigInspector.inspect(json, true).ipv6Protected)
    }

    @Test fun splitTunnelAndCustomJsonAreNeverClaimed() {
        val split = build(AppSettings(splitMode = SplitMode.EXCLUDE, splitPackages = setOf("x.y")))
        assertEquals(false, ConfigInspector.inspect(split, true).dnsProtected)
        assertEquals(ConfigFacts(null, null, null), ConfigInspector.inspect(build(), false))
    }

    @Test fun unknownIsNeverSecure() {
        val r = SecurityEvaluator.evaluate(input(ConnectionState.CONNECTED, null))
        assertEquals(SecurityState.UNKNOWN, r.dns)
        assertNotEquals(SecurityState.SECURE, r.overall)
    }

    @Test fun statesFollowTheConnection() {
        val facts = ConfigInspector.inspect(build(), true)
        assertEquals(SecurityState.SECURE, SecurityEvaluator.evaluate(input(ConnectionState.CONNECTED, facts)).overall)
        assertEquals(SecurityState.CHECKING, SecurityEvaluator.evaluate(input(ConnectionState.RECONNECTING, facts)).dns)
        assertEquals(SecurityState.INSECURE, SecurityEvaluator.evaluate(input(ConnectionState.DISCONNECTED, null)).vpn)
        val v4only = input(ConnectionState.DISCONNECTED, null).copy(deviceHasIpv6 = false)
        assertEquals(SecurityState.NOT_APPLICABLE, SecurityEvaluator.evaluate(v4only).ipv6)
    }

    @Test fun redactsTokensAndSecrets() {
        val out = Redactor.redact("""GET https://p.example/sub/abc123?token=zz failed {"password":"hunter2"}""")
        assertFalse("abc123" in out || "hunter2" in out || "zz" in out)
    }
}
