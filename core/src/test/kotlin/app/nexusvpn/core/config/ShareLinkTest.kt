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
}
