package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppSettingsTest {
    @Test
    fun roundTripsThroughJson() {
        val s = AppSettings("custom", "9.9.9.10", false, SplitMode.EXCLUDE, setOf("b.app", "a.app"))
        assertEquals(s, AppSettings.fromJson(s.toJson()))
    }

    @Test
    fun badOrMissingJsonGivesDefaults() {
        assertEquals(AppSettings(), AppSettings.fromJson(null))
        assertEquals(AppSettings(), AppSettings.fromJson("not json"))
        assertEquals(AppSettings(), AppSettings.fromJson("""{"splitMode":"NOPE"}"""))
    }

    @Test
    fun dnsValidationAndFallback() {
        assertTrue(AppSettings.isValidDns("1.1.1.1"))
        assertTrue(AppSettings.isValidDns("2606:4700:4700::1111"))
        assertFalse(AppSettings.isValidDns("dns.google"))
        assertFalse(AppSettings.isValidDns("999.1.1.1"))
        assertEquals("1.1.1.1", AppSettings(dnsPreset = "custom", customDns = "bad").dnsServer())
        assertEquals("8.8.8.8", AppSettings(dnsPreset = "google").dnsServer())
        assertEquals("9.9.9.9", AppSettings(dnsPreset = "quad9").dnsServer())
    }
}

class SettingsInConfigTest {
    private val outbound = (ProxyLinkParser.parse("trojan://pw@example.com:443") as ParseResult.Ok).link.outbound

    @Test
    fun customDnsIsUsed() {
        val json = SingBoxConfigBuilder.build(outbound, AppSettings(dnsPreset = "custom", customDns = "9.9.9.10"))
        assertTrue(json.contains("\"server\":\"9.9.9.10\""))
    }

    @Test
    fun ipv6OffOnlyChangesResolverStrategy() {
        val json = SingBoxConfigBuilder.build(outbound, AppSettings(ipv6 = false))
        assertTrue(json.contains("\"strategy\":\"ipv4_only\""))
        assertTrue(json.contains("fdfe:dcba:9876::1/126"))
    }

    @Test
    fun excludeAndIncludePackages() {
        val ex = SingBoxConfigBuilder.build(outbound, AppSettings(splitMode = SplitMode.EXCLUDE, splitPackages = setOf("org.x", "com.bank")))
        assertTrue(ex.contains("\"exclude_package\":[\"com.bank\",\"org.x\"]"))
        val inc = SingBoxConfigBuilder.build(outbound, AppSettings(splitMode = SplitMode.INCLUDE, splitPackages = setOf("org.x")))
        assertTrue(inc.contains("\"include_package\":[\"org.x\"]"))
    }

    @Test
    fun emptyPackageListAddsNoSplitFields() {
        val json = SingBoxConfigBuilder.build(outbound, AppSettings(splitMode = SplitMode.INCLUDE))
        assertFalse(json.contains("include_package"))
        assertFalse(json.contains("exclude_package"))
    }

    @Test
    fun remoteDnsRunsOverTcpAndQuicIsRejected() {
        val json = SingBoxConfigBuilder.build(outbound, AppSettings())
        assertTrue(json.contains("\"type\":\"https\",\"tag\":\"dns-remote\""))
        assertTrue(json.contains("\"network\":\"udp\",\"port\":[443],\"action\":\"reject\""))
        val custom = SingBoxConfigBuilder.build(outbound, AppSettings(dnsPreset = "custom", customDns = "9.9.9.10"))
        assertTrue(custom.contains("\"type\":\"tcp\",\"tag\":\"dns-remote\""))
    }

    @Test
    fun autoFastestDefaultsToOnAndSurvivesRoundTrip() {
        assertTrue(AppSettings().autoFastest)
        assertTrue(AppSettings.fromJson("{}").autoFastest)
        assertFalse(AppSettings.fromJson(AppSettings(autoFastest = false).toJson()).autoFastest)
    }
}
