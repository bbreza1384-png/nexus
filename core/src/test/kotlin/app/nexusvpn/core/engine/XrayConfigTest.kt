package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.config.ParseResult
import app.nexusvpn.core.config.ProxyLinkParser
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.config.StoredProfile
import app.nexusvpn.core.security.ConfigFacts
import app.nexusvpn.core.security.ConfigInspector
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class XrayConfigTest {
    private val converter = XrayConfigConverter()
    private val uuid = "11111111-2222-3333-4444-555555555555"
    private val key = "jNXHt1yRo0vDuchQlIP6Z0ZvjT3KtzVI-T4E7RoLJS0"
    private val tls = """"tls":{"enabled":true,"server_name":"example.com"}"""

    private fun outbound(type: String, extra: String, server: String = "example.com") =
        """{"type":"$type","tag":"proxy","server":"$server","server_port":443,$extra}"""

    private fun convert(payload: String, protocol: String = "vless", settings: AppSettings = AppSettings()) =
        converter.convert(ConversionInput(protocol, StoredEngineConfig("sing-box", 1, payload), settings, "udp")).content

    private fun rejected(payload: String) = assertFailsWith<EngineError.Unsupported> { convert(payload) }.message.orEmpty()

    /** Every supported shape. CI feeds the files to the real Xray core (`xray run -test`). */
    private val supported: Map<String, String> = linkedMapOf(
        "vless-tls" to outbound("vless", """"uuid":"$uuid","packet_encoding":"xudp",$tls"""),
        "vless-vision-reality" to outbound(
            "vless",
            """"uuid":"$uuid","flow":"xtls-rprx-vision","tls":{"enabled":true,"server_name":"example.com",
               "utls":{"enabled":true,"fingerprint":"chrome"},
               "reality":{"enabled":true,"public_key":"$key","short_id":"0123abcd"}}""",
        ),
        "vless-reality-grpc" to outbound(
            "vless",
            """"uuid":"$uuid","transport":{"type":"grpc","service_name":"svc"},"tls":{"enabled":true,
               "server_name":"example.com","reality":{"enabled":true,"public_key":"$key","short_id":""}}""",
        ),
        "vmess-ws" to outbound(
            "vmess",
            """"uuid":"$uuid","security":"auto","alter_id":0,
               "transport":{"type":"ws","path":"/p?ed=2048","headers":{"Host":"cdn.example.com"}}""",
        ),
        "vmess-httpupgrade-tls" to outbound(
            "vmess",
            """"uuid":"$uuid","transport":{"type":"httpupgrade","path":"/u","host":"cdn.example.com"},$tls""",
        ),
        "trojan-tls" to outbound("trojan", """"password":"secret-pass",$tls"""),
        "shadowsocks" to outbound("shadowsocks", """"method":"aes-256-gcm","password":"secret-pass""""),
        "socks" to outbound("socks", """"version":"5","username":"u","password":"p"""", server = "192.0.2.1"),
        "https-proxy" to outbound("http", """"username":"u","password":"p",$tls"""),
    )

    @Test fun supportedShapesAreGenerated() {
        val dir = System.getenv("NEXUS_XRAY_FIXTURES")?.let { File(it).apply { mkdirs() } }
        val settingsVariants = listOf(
            AppSettings(),
            AppSettings(ipv6 = false, blockDomains = "ads.example", directDomains = "local.example"),
            AppSettings(dnsPreset = "custom", customDns = "2606:4700:4700::1111"),
        )
        for ((name, payload) in supported) {
            settingsVariants.forEachIndexed { index, settings ->
                val json = convert(payload, settings = settings)
                assertTrue(JsonReader.parse(json) is Map<*, *>, name)
                dir?.let { File(it, "$name-$index.json").writeText(json) }
            }
        }
    }

    @Test fun theProxyIsTheDefaultOutboundAndTunIsTheOnlyInbound() {
        val config = JsonReader.parse(convert(supported.getValue("vless-tls"))) as Map<*, *>
        val outbounds = config["outbounds"] as List<*>
        assertEquals("proxy", (outbounds.first() as Map<*, *>)["tag"])
        val inbounds = config["inbounds"] as List<*>
        assertEquals("tun", (inbounds.single() as Map<*, *>)["protocol"])
    }

    @Test fun aServerNameIsResolvedEncryptedAndNeverByTheSystem() {
        val byName = convert(supported.getValue("vless-tls"))
        assertTrue("https+local://1.1.1.1/dns-query" in byName)
        assertTrue("https+local://8.8.8.8/dns-query" in byName)
        assertTrue("full:example.com" in byName)
        assertTrue("ForceIP" in byName)
        val byAddress = convert(supported.getValue("socks"))
        assertFalse("https+local" in byAddress)
        assertFalse("ForceIP" in byAddress)
    }

    @Test fun insecureTlsIsRefused() {
        val message = rejected(outbound("trojan", """"password":"p","tls":{"enabled":true,"insecure":true}"""))
        assertTrue("allowInsecure" in message)
    }

    @Test fun unencryptedProtocolsNeedAPrivateServer() {
        rejected(outbound("vless", """"uuid":"$uuid""""))
        rejected(outbound("trojan", """"password":"p""""))
        convert(outbound("vless", """"uuid":"$uuid"""", server = "192.168.1.5"))
    }

    @Test fun nothingIsSilentlyDropped() {
        assertTrue("future_field" in rejected(outbound("vless", """"uuid":"$uuid","future_field":1,$tls""")))
        assertTrue("plugin" in rejected(outbound("shadowsocks", """"method":"aes-256-gcm","password":"p","plugin":"obfs-local"""")))
        assertTrue("tls.disable_sni" in rejected(outbound("vless", """"uuid":"$uuid","tls":{"enabled":true,"disable_sni":true}""")))
    }

    @Test fun unsupportedCombinationsAreRefused() {
        rejected(outbound("vmess", """"uuid":"$uuid","alter_id":4"""))
        rejected(outbound("vmess", """"uuid":"$uuid","transport":{"type":"http"}"""))
        rejected(outbound("shadowsocks", """"method":"rc4-md5","password":"p""""))
        rejected(outbound("vless", """"uuid":"$uuid","flow":"xtls-rprx-vision","transport":{"type":"ws"},$tls"""))
        rejected(outbound("hysteria2", """"password":"p""""))
    }

    @Test fun errorsDoNotQuoteCredentials() {
        val secret = "very-secret-value"
        val message = rejected(outbound("trojan", """"password":"$secret","multiplex":{},$tls"""))
        assertFalse(secret in message)
    }

    @Test fun otherFormatsAreNotReinterpreted() {
        assertFailsWith<EngineError.Unsupported> { convert("{}", protocol = "json") }
        assertFailsWith<EngineError.InvalidConfiguration> { convert("not json") }
    }

    /** Guards against the importer and the translator drifting apart. */
    @Test fun importedLinksTranslate() {
        val links = listOf(
            "vless://$uuid@example.com:443?security=reality&pbk=$key&sid=01&sni=example.com&flow=xtls-rprx-vision",
            "vless://$uuid@example.com:443?security=tls&type=ws&path=%2Fp&host=cdn.example.com",
            "vmess://$uuid@example.com:443?security=tls&type=grpc&serviceName=svc",
            "trojan://secret@example.com:443?sni=example.com",
            "ss://aes-256-gcm:secret@example.com:8388",
            "socks://user:pass@192.0.2.1:1080",
            "http://user:pass@192.0.2.1:8080#p",
        )
        val dir = System.getenv("NEXUS_XRAY_FIXTURES")?.let { File(it).apply { mkdirs() } }
        links.forEachIndexed { index, link ->
            val profile = (ProxyLinkParser.parse(link) as ParseResult.Ok).link
            val json = convert(StoredProfile.encode(profile), profile.protocol)
            dir?.let { File(it, "link-$index.json").writeText(json) }
        }
    }

    @Test fun splitTunnelIsAppliedToTheInterface() {
        val spec = XrayTun.spec(AppSettings(splitMode = SplitMode.EXCLUDE, splitPackages = setOf("b", "a")))
        assertEquals(listOf("a", "b"), spec.excludedPackages)
        assertTrue(spec.includedPackages.isEmpty())
        assertEquals(2, spec.effectiveRoutes.size)
    }

    @Test fun theSecurityScreenUnderstandsAnXrayConfiguration() {
        val facts = ConfigInspector.inspect(convert(supported.getValue("vless-tls")), generated = true)
        assertEquals(ConfigFacts(dnsProtected = true, ipv6Protected = true, fullTunnel = true), facts)
        val direct = convert(supported.getValue("vless-tls"), settings = AppSettings(directDomains = "local.example"))
        assertEquals(false, ConfigInspector.inspect(direct, generated = true).fullTunnel)
    }

    @Test fun capabilitiesDoNotClaimUdpOnlyProtocols() {
        val requirements = EngineRequirements.forProfile("hysteria2", AppSettings())
        assertTrue(XrayCapabilities.value.missing(requirements) != null)
    }
}
