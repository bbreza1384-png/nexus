package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditTests {
    private val id = "11111111-1111-1111-1111-111111111111"
    private fun ok(t: String) = (ProxyLinkParser.parse(t) as ParseResult.Ok).link
    private fun err(t: String) = (ProxyLinkParser.parse(t) as ParseResult.Error).message

    @Test
    fun rawTransportIsPlainTcp() {
        assertFalse(ok("vless://$id@a.com:443?type=raw&security=tls").outbound.containsKey("transport"))
    }

    @Test
    fun udp443FlowNameIsNormalised() {
        val l = ok("vless://$id@a.com:443?security=tls&flow=xtls-rprx-vision-udp443")
        assertEquals("xtls-rprx-vision", l.outbound["flow"])
    }

    @Test
    fun xrayOnlyFeaturesAreNamed() {
        assertTrue("XHTTP" in err("vless://$id@a.com:443?type=xhttp&security=tls"))
        assertTrue("ML-KEM" in err("vless://$id@a.com:443?encryption=mlkem768x25519plus.native.0rtt.abc"))
    }

    @Test
    fun slashInPasswordIsKept() {
        assertEquals("ab/cd", ok("trojan://ab/cd@a.com:443").outbound["password"])
    }

    @Test
    fun earlyDataBecomesSingBoxFields() {
        val l = ok("vless://$id@a.com:443?security=tls&type=ws&path=%2Fp%3Fed%3D2048")
        val json = SingBoxConfigBuilder.build(l.outbound)
        assertTrue("\"path\":\"/p\"" in json)
        assertTrue("\"max_early_data\":2048" in json)
        assertTrue("Sec-WebSocket-Protocol" in json)
    }

    @Test
    fun obsoleteServersAreRemovedSharedOnesMoveFavoritesStay() {
        val owned = listOf(
            SubscriptionSync.Owned(1, "kept", false),
            SubscriptionSync.Owned(2, "gone", false),
            SubscriptionSync.Owned(3, "shared", false),
            SubscriptionSync.Owned(4, "fav", true),
        )
        val plan = SubscriptionSync.plan(owned, setOf("kept"), mapOf("sub:9" to setOf("shared")))
        assertEquals(
            listOf(
                SubscriptionSync.Action.Delete(2),
                SubscriptionSync.Action.Transfer(3, "sub:9"),
                SubscriptionSync.Action.Detach(4),
            ),
            plan,
        )
    }

    @Test
    fun emptyDownloadRemovesNothing() {
        assertTrue(SubscriptionSync.plan(listOf(SubscriptionSync.Owned(1, "a", false)), emptySet(), emptyMap()).isEmpty())
    }

    @Test
    fun bodyMetadataIsRead() {
        val m = SubscriptionMeta.parse("#profile-title: My Plan\n#subscription-userinfo: upload=1; download=2; total=10\nvless://x")
        assertEquals("My Plan", m["profile-title"])
        assertEquals(3L, SubscriptionInfo.parse(m["subscription-userinfo"])?.used)
    }

    @Test
    fun millisecondExpiryIsConverted() {
        assertEquals(1_800_000_000L, SubscriptionInfo.parse("expire=1800000000000")?.expireEpochSeconds)
    }

    @Test
    fun directDomainsAreNotUsedAsProof() {
        assertEquals(3, ProbeTargets.urls("ir").size)
        assertFalse(ProbeTargets.urls("gstatic.com").any { "gstatic" in it })
    }

    @Test
    fun providerNoticesAreKeptAndFailuresAreNamed() {
        val body = "vless://$id@127.0.0.1:1?security=none#Used%205GB\nvless://$id@a.com:443?type=xhttp#UK%201"
        assertEquals(listOf("Used 5GB"), LinkImport.subscriptionNotices(body))
        val failed = LinkImport.parseMany(LinkImport.subscriptionLines(body).joinToString("\n")).single()
        assertEquals("UK 1", (failed as ImportItem.Failed).label)
    }

    @Test
    fun webSocketWithH2OnlyAlpnOffersHttp1() {
        val l = ok("vless://$id@a.com:2082?security=tls&type=ws&alpn=h2&fp=chrome&sni=a.com")
        val json = SingBoxConfigBuilder.build(l.outbound)
        assertFalse("utls" in json)
        assertTrue("\"alpn\":[\"http/1.1\"]" in json)
    }
}
