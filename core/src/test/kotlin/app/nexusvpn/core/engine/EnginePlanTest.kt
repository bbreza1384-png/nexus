package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.ImportReader
import app.nexusvpn.core.config.StoredProfile
import kotlin.test.Test
import kotlin.test.assertEquals

class EnginePlanTest {
    private fun payload(link: String) =
        StoredProfile.encode((ImportReader.read(link).single() as ImportItem.Ok).link)

    private val trojan = payload("trojan://pass@example.com:443?security=tls&sni=example.com#t")
    private val hysteria = payload("hysteria2://pass@example.com:443?sni=example.com#h")
    private val xhttp = payload(
        "vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls&type=xhttp&path=%2Fx#x",
    )

    private fun plan(
        payload: String?,
        server: EngineType? = null,
        app: EngineType? = null,
        lastGood: String? = null,
        xray: Boolean = true,
    ) = EnginePlan.build(payload, AppSettings(), server, app, lastGood, xray).map { it.id }

    private val sb = listOf("sing-box|udp", "sing-box|https")
    private val x = listOf("xray|https")

    @Test fun automaticTriesSingBoxThenXray() = assertEquals(sb + "xray|https", plan(trojan))

    @Test fun whatWorkedLastGoesFirst() =
        assertEquals(listOf("xray|https") + sb, plan(trojan, lastGood = "xray|https"))

    @Test fun staleMemoryIsIgnored() = assertEquals(sb, plan(hysteria, lastGood = "xray|https"))

    @Test fun xrayMissingFromBuild() = assertEquals(sb, plan(trojan, xray = false))

    @Test fun xhttpAlwaysNeedsXray() = assertEquals(x, plan(xhttp, server = EngineType.SING_BOX))

    @Test fun appWideXrayDoesNotBreakOtherProtocols() = assertEquals(sb, plan(hysteria, app = EngineType.XRAY))

    @Test fun explicitChoicesAreKept() {
        assertEquals(x, plan(trojan, app = EngineType.XRAY))
        assertEquals(sb, plan(trojan, app = EngineType.SING_BOX))
        assertEquals(x, plan(trojan, server = EngineType.XRAY, app = EngineType.SING_BOX))
    }

    @Test fun ipAddressServerHasOneSingBoxWay() = assertEquals(
        listOf("sing-box|udp", "xray|https"),
        plan(payload("trojan://pass@203.0.113.7:443?security=tls&sni=example.com#t")),
    )

    @Test fun jsonRunsOnSingBox() = assertEquals(sb, plan(null, app = EngineType.XRAY))
}
