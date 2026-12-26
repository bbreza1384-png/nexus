package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ShareLinkTest {
    private fun roundTrip(link: String) {
        val first = (ProxyLinkParser.parse(link) as ParseResult.Ok).link
        val shared = assertNotNull(ShareLink.of(first.name ?: "x", first.outbound))
        val second = (ProxyLinkParser.parse(shared) as ParseResult.Ok).link
        assertEquals(MiniJson.write(first.outbound), MiniJson.write(second.outbound), shared)
    }

    private val id = "11111111-2222-3333-4444-555555555555"

    @Test fun vlessReality() = roundTrip("vless://$id@example.com:443?security=reality&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=ab&sni=a.com&flow=xtls-rprx-vision#My%20server")

    @Test fun vlessWs() = roundTrip("vless://$id@example.com:443?security=tls&type=ws&path=%2Fp%3Fed%3D1&host=h.com&fp=chrome")

    @Test fun trojanGrpc() = roundTrip("trojan://p%40ss@[2001:db8::1]:443?type=grpc&serviceName=svc")

    @Test fun trojanPlain() = roundTrip("trojan://pw@example.com:80?security=none")

    @Test fun shadowsocks() = roundTrip("ss://YWVzLTI1Ni1nY206cGFzcw==@example.com:8388#ss")

    @Test fun hysteria2() = roundTrip("hysteria2://pw@example.com:443?sni=a.com&obfs=salamander&obfs-password=o&insecure=1")

    @Test fun socks() = roundTrip("socks://user:pass@example.com:1080")

    @Test fun socksUserOnly() = roundTrip("socks://user@example.com:1080")

    @Test fun vmess() {
        val json = """{"v":"2","ps":"n","add":"example.com","port":"443","id":"$id","aid":"0","net":"ws","host":"h.com","path":"/x","tls":"tls"}"""
        roundTrip("vmess://" + java.util.Base64.getEncoder().encodeToString(json.toByteArray()))
    }

    private fun sameAfterExport(link: String) {
        val first = (ProxyLinkParser.parse(link) as ParseResult.Ok).link
        val exported = ShareLink.of("n", StoredProfile.decode(StoredProfile.encode(first))!!)!!
        val again = (ProxyLinkParser.parse(exported) as ParseResult.Ok).link
        assertEquals(first.outbound, again.outbound)
    }

    @Test fun vlessEncryptionAndXhttpSettingsSurviveExport() = sameAfterExport(
        "vless://11111111-1111-1111-1111-111111111111@a.com:80?security=none&type=xhttp&path=%2Fa&host=h.com" +
            "&mode=stream-up&extra=%7B%22xPaddingBytes%22%3A%22100-1000%22%7D&encryption=mlkem768x25519plus.native.0rtt.AAAA",
    )

    @Test fun vmessXhttpModeSurvivesExport() = sameAfterExport(
        "vmess://11111111-1111-1111-1111-111111111111@a.com:443?security=tls&type=xhttp&mode=stream-up&path=%2Fa",
    )

    @Test fun xrayJsonKeepsXhttpSettings() {
        val json = """{"outbounds":[{"protocol":"vless","settings":{"address":"a.com","port":443,"id":"11111111-1111-1111-1111-111111111111","encryption":"none"},
            "streamSettings":{"network":"xhttp","security":"tls","xhttpSettings":{"path":"/a","host":"h.com","mode":"stream-up"}}}]}"""
        val link = (ImportReader.read(json).single() as ImportItem.Ok).link
        assertEquals(mapOf("type" to "xhttp", "path" to "/a", "host" to "h.com", "mode" to "stream-up"), link.outbound["transport"])
    }

    @Test fun clashKeepsXhttpSettings() {
        val json = """{"proxies":[{"name":"n","type":"vless","server":"a.com","port":443,"uuid":"11111111-1111-1111-1111-111111111111",
            "tls":true,"network":"xhttp","xhttp-opts":{"path":"/a","host":"h.com","mode":"stream-up"}}]}"""
        val link = (ImportReader.read(json).single() as ImportItem.Ok).link
        assertEquals(mapOf("type" to "xhttp", "path" to "/a", "host" to "h.com", "mode" to "stream-up"), link.outbound["transport"])
    }
}
