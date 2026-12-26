package app.nexusvpn.core

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SingBoxConfigBuilder
import app.nexusvpn.core.engine.XrayConfigBuilder
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecurityRegressionTest {
    private val server = linkedMapOf<String, Any?>(
        "type" to "trojan", "tag" to "proxy", "server" to "example.com", "server_port" to 443L,
        "password" to "p", "tls" to linkedMapOf<String, Any?>("enabled" to true),
    )

    @Test fun nativeErrorTextDoesNotKeepXraySecrets() {
        val text = Redactor.redact("""bad config {"pass":"hunter2","publicKey":"AbCdEf","shortId":"0123"}""")
        assertFalse("hunter2" in text)
        assertFalse("AbCdEf" in text)
        assertFalse("0123" in text)
    }

    @Test fun singBoxRejectsTheTunnelRangeBeforeAllowingPrivateAddresses() {
        val json = SingBoxConfigBuilder.build(server, AppSettings())
        val block = json.indexOf("172.19.0.0/30")
        assertTrue(block >= 0 && block < json.indexOf("ip_is_private"))
    }

    @Test fun xrayBlocksTheTunnelRangeBeforeAllowingPrivateAddresses() {
        val json = XrayConfigBuilder.build(server, AppSettings())
        val block = json.indexOf("172.19.0.0")
        assertTrue(block >= 0 && block < json.indexOf("10.0.0.0"))
    }
}
