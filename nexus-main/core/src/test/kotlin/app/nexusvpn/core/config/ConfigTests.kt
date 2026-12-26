package app.nexusvpn.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Base64LiteTest {
    @Test
    fun decodesUrlSafeWithoutPadding() {
        assertEquals("method:pass", Base64Lite.decodeToString("bWV0aG9kOnBhc3M"))
    }

    @Test
    fun rejectsInvalidCharacters() {
        assertEquals(null, Base64Lite.decode("ab$%"))
    }
}

class MiniJsonTest {
    @Test
    fun writesNestedStructures() {
        val json = MiniJson.write(linkedMapOf("a" to 1, "b" to listOf("x", true, null), "c" to linkedMapOf("d" to "q\"uote")))
        assertEquals("""{"a":1,"b":["x",true,null],"c":{"d":"q\"uote"}}""", json)
    }
}

class ProxyLinkParserTest {
    private fun ok(text: String): ParsedLink {
        val r = ProxyLinkParser.parse(text)
        assertTrue(r is ParseResult.Ok, "expected Ok but got $r")
        return (r as ParseResult.Ok).link
    }

    private fun err(text: String): String {
        val r = ProxyLinkParser.parse(text)
        assertTrue(r is ParseResult.Error, "expected Error but got $r")
        return (r as ParseResult.Error).message
    }

    @Test
    fun vlessReality() {
        val l = ok("vless://11111111-2222-3333-4444-555555555555@example.com:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.example.org&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=ab12&type=tcp#My%20Server")
        assertEquals("vless", l.protocol)
        assertEquals("example.com", l.server)
        assertEquals(443, l.port)
        assertEquals("My Server", l.name)
        assertEquals("xtls-rprx-vision", l.outbound["flow"])
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals("www.example.org", tls["server_name"])
        val reality = tls["reality"] as Map<*, *>
        assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", reality["public_key"])
        assertEquals("ab12", reality["short_id"])
        assertEquals(null, l.outbound["transport"])
    }

    @Test
    fun vlessWebSocketTls() {
        val l = ok("vless://11111111-2222-3333-4444-555555555555@host.example:8443?security=tls&sni=cdn.example&type=ws&path=%2Fws&host=cdn.example&alpn=h2,http/1.1")
        val transport = l.outbound["transport"] as Map<*, *>
        assertEquals("ws", transport["type"])
        assertEquals("/ws", transport["path"])
        assertEquals(mapOf("Host" to "cdn.example"), transport["headers"])
        val tls = l.outbound["tls"] as Map<*, *>
        // WebSocket only works over HTTP/1.1, so h2 is removed from the offered ALPN list.
        assertEquals(listOf("http/1.1"), tls["alpn"])
    }

    @Test
    fun vlessIpv6Host() {
        val l = ok("vless://11111111-2222-3333-4444-555555555555@[2001:db8::1]:443?security=none")
        assertEquals("2001:db8::1", l.server)
        assertEquals(443, l.port)
    }

    @Test
    fun realityWithoutKeyIsRejected() {
        assertTrue(err("vless://11111111-2222-3333-4444-555555555555@example.com:443?security=reality").contains("pbk"))
    }

    @Test
    fun trojanDefaultsToTls() {
        val l = ok("trojan://pa%24%24word@example.com:443?sni=example.com#t")
        assertEquals("pa\$\$word", l.outbound["password"])
        assertTrue(l.outbound["tls"] is Map<*, *>)
    }

    @Test
    fun shadowsocksSip002() {
        val l = ok("ss://YWVzLTEyOC1nY206cGFzc3dvcmQ@example.com:8388#Name")
        assertEquals("aes-128-gcm", l.outbound["method"])
        assertEquals("password", l.outbound["password"])
        assertEquals("example.com", l.server)
        assertEquals(8388, l.port)
    }

    @Test
    fun shadowsocksLegacy() {
        val l = ok("ss://YWVzLTI1Ni1nY206c2VjcmV0QDIwMy4wLjExMy41OjgzODg#legacy")
        assertEquals("aes-256-gcm", l.outbound["method"])
        assertEquals("secret", l.outbound["password"])
        assertEquals("203.0.113.5", l.server)
        assertEquals(8388, l.port)
    }

    @Test
    fun shadowsocksUnknownPluginIsReportedNotDropped() {
        assertTrue(err("ss://YWVzLTEyOC1nY206cGFzc3dvcmQ@example.com:8388?plugin=kcptun").contains("plugin"))
    }

    @Test
    fun shadowsocksObfsPluginIsKeptWithItsOptions() {
        val l = ok("ss://YWVzLTEyOC1nY206cGFzc3dvcmQ@example.com:8388/?plugin=obfs-local%3Bobfs%3Dhttp%3Bobfs-host%3Dcdn.example#P")
        assertEquals("obfs-local", l.outbound["plugin"])
        assertEquals("obfs=http;obfs-host=cdn.example", l.outbound["plugin_opts"])
        assertEquals("example.com", l.server)
        assertEquals(8388, l.port)
    }

    @Test
    fun shadowsocksPercentEncodedBase64Padding() {
        val l = ok("ss://YWVzLTEyOC1nY206cGFzc3dvcmQ%3D@example.com:8388#Name")
        assertEquals("aes-128-gcm", l.outbound["method"])
        assertEquals("password", l.outbound["password"])
    }

    @Test
    fun hysteria2WithObfs() {
        val l = ok("hysteria2://secret@h.example.com:8443/?sni=h.example.com&obfs=salamander&obfs-password=pw&insecure=1#H")
        assertEquals("hysteria2", l.protocol)
        assertEquals(8443, l.port)
        assertEquals("secret", l.outbound["password"])
        val obfs = l.outbound["obfs"] as Map<*, *>
        assertEquals("salamander", obfs["type"])
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals("h.example.com", tls["server_name"])
        assertEquals(true, tls["insecure"])
        assertTrue(l.warnings.isNotEmpty())
    }

    @Test
    fun hysteria2DefaultsToPort443() {
        val l = ok("hy2://secret@h.example.com")
        assertEquals(443, l.port)
    }

    @Test
    fun vmessAndGarbageAreErrors() {
        assertTrue(err("vmess://abc").contains("VMess"))
        assertTrue(err("hello world").contains("Unrecognised"))
    }
    @Test
    fun websocketTlsDropsH2FromAlpn() {
        val l = ok("vless://11111111-1111-1111-1111-111111111111@example.com:443?type=ws&security=tls&host=cdn.example.com&path=%2Fws&alpn=h2%2Chttp%2F1.1#N")
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals(listOf("http/1.1"), tls["alpn"])
    }

    @Test
    fun missingSniFallsBackToHostForWebsocket() {
        val l = ok("vless://11111111-1111-1111-1111-111111111111@example.com:443?type=ws&security=tls&host=cdn.example.com#N")
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals("cdn.example.com", tls["server_name"])
    }

    @Test
    fun htmlEscapedAmpersandsAreUnderstood() {
        val l = ok("vless://11111111-1111-1111-1111-111111111111@example.com:443?security=tls&amp;sni=a.example&amp;type=ws#N")
        val tls = l.outbound["tls"] as Map<*, *>
        assertEquals("a.example", tls["server_name"])
        val transport = l.outbound["transport"] as Map<*, *>
        assertEquals("ws", transport["type"])
    }
}

class SingBoxConfigBuilderTest {
    @Test
    fun configContainsTunProxyAndDnsHijack() {
        val link = (ProxyLinkParser.parse("trojan://pw@example.com:443") as ParseResult.Ok).link
        val json = SingBoxConfigBuilder.build(link.outbound)
        assertTrue(json.contains("\"type\":\"tun\""))
        assertTrue(json.contains("\"tag\":\"proxy\""))
        assertTrue(json.contains("hijack-dns"))
        assertTrue(json.contains("\"default_domain_resolver\":\"dns-direct\""))
    }

    @Test
    fun rawJsonPassesThrough() {
        val r = ConfigInput.resolve("""{"log":{}}""")
        assertTrue(r is Resolution.Ok)
        assertEquals("""{"log":{}}""", (r as Resolution.Ok).configJson)
    }
}
