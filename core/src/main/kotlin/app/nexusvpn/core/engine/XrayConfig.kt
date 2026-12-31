package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.MiniJson
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.config.StoredProfile

/** What an Xray adapter will be able to do. Declaring it does not register an engine. */
object XrayCapabilities {
    val value = EngineCapabilities(
        formats = setOf(ConfigFormat.GENERATED),
        features = setOf(
            EngineFeature.TUN, EngineFeature.IPV6_CAPTURE, EngineFeature.ENCRYPTED_DNS,
            EngineFeature.SPLIT_TUNNEL, EngineFeature.DOMAIN_RULES,
        ),
        protocols = setOf("vless", "vmess", "trojan", "shadowsocks", "socks", "http"),
    )
}

/**
 * The VPN interface for Xray. Its tun inbound only reads a descriptor, so the app (not the engine) decides
 * addresses, routes and split tunneling. Values match the sing-box configuration.
 */
object XrayTun {
    const val MTU = 1500

    fun spec(settings: AppSettings): TunSpec {
        val packages = settings.splitPackages.sorted()
        return TunSpec(
            mtu = MTU,
            autoRoute = true,
            addresses4 = listOf(IpRange("172.19.0.1", 30)),
            // Always captured, so IPv6 cannot leak around the tunnel.
            addresses6 = listOf(IpRange("fdfe:dcba:9876::1", 126)),
            dnsServers = listOf("172.19.0.2"),
            includedPackages = if (settings.splitMode == SplitMode.INCLUDE) packages else emptyList(),
            excludedPackages = if (settings.splitMode == SplitMode.EXCLUDE) packages else emptyList(),
        )
    }
}

/** Builds a complete Xray-core (26.12.22) client configuration around one outbound. */
object XrayConfigBuilder {
    private val PRIVATE_RANGES = listOf(
        "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16",
        "224.0.0.0/4", "255.255.255.255/32", "::1/128", "fc00::/7", "fe80::/10", "ff00::/8",
    )

    private val TUNNEL_RANGES = listOf("172.19.0.0/30", "fdfe:dcba:9876::/126")

    fun build(source: Map<String, Any?>, settings: AppSettings): String {
        val proxy = XrayOutbound.translate(source)
        val strategy = if (settings.ipv6) "UseIP" else "UseIPv4"
        val dns = settings.dnsServer()
        val dnsHost = if (':' in dns) "[$dns]" else dns
        // The same choice as for sing-box: DoH for the presets, plain TCP (through the proxy) for a custom server.
        val remoteDns = if (settings.dnsPreset == "custom") "tcp://$dnsHost" else "https://$dnsHost/dns-query"

        val servers = mutableListOf<Any?>()
        if (!AppSettings.isValidDns(proxy.server)) {
            // The server's own name is resolved outside the tunnel, encrypted, and only that name.
            val direct = if (settings.dnsPreset == "custom") "1.1.1.1" else dnsHost
            // Tried in order: the second one answers when the first is blocked.
            for (resolver in listOf(direct, AppSettings.fallbackDns(direct))) {
                val host = if (':' in resolver && !resolver.startsWith("[")) "[$resolver]" else resolver
                servers += linkedMapOf<String, Any?>(
                    "address" to "https+local://$host/dns-query",
                    "domains" to listOf("full:" + proxy.server),
                    "skipFallback" to true,
                    "timeoutMs" to 2000,
                )
            }
            @Suppress("UNCHECKED_CAST")
            val stream = proxy.outbound["streamSettings"] as MutableMap<String, Any?>
            // Force, not Use: never fall back to the system's plain resolver.
            // With several addresses (CDN), they are raced instead of one being picked at random.
            stream["sockopt"] = linkedMapOf<String, Any?>(
                "domainStrategy" to if (settings.ipv6) "ForceIP" else "ForceIPv4",
                "happyEyeballs" to linkedMapOf<String, Any?>("tryDelayMs" to 250),
            )
        }
        // Plain TCP through the proxy first: many servers cannot reach the DoH address, and then nothing opens.
        if (settings.dnsPreset != "custom") servers += "tcp://8.8.8.8"
        servers += remoteDns

        val rules = listOfNotNull(
            rule("inboundTag" to listOf("dns-module"), "outboundTag" to "proxy"),
            rule("inboundTag" to listOf("tun-in"), "port" to "53", "outboundTag" to "dns-out"),
            // QUIC is refused so apps switch to TCP at once, as with sing-box.
            rule("network" to "udp", "port" to "443", "outboundTag" to "block"),
            // Nothing but DNS lives on the tunnel's own addresses; "direct" would leak it to the local network.
            rule("inboundTag" to listOf("tun-in"), "ip" to TUNNEL_RANGES, "outboundTag" to "block"),
            rule("ip" to PRIVATE_RANGES, "outboundTag" to "direct"),
            // IPv6 off: still captured, then refused.
            if (settings.ipv6) null else rule("ip" to listOf("::/0"), "outboundTag" to "block"),
            domainRule(settings.blockDomains, "block"),
            domainRule(settings.directDomains, "direct"),
        )

        val config = linkedMapOf<String, Any?>(
            "log" to linkedMapOf<String, Any?>("loglevel" to "warning", "access" to "none"),
            "dns" to linkedMapOf<String, Any?>("tag" to "dns-module", "queryStrategy" to strategy, "servers" to servers),
            "inbounds" to listOf(
                linkedMapOf<String, Any?>(
                    "tag" to "tun-in",
                    "protocol" to "tun",
                    "settings" to linkedMapOf<String, Any?>("name" to "xray0", "MTU" to XrayTun.MTU),
                    "sniffing" to linkedMapOf<String, Any?>(
                        "enabled" to true,
                        "destOverride" to listOf("http", "tls", "quic"),
                        // The server gets the site's name, not the address the phone looked up, and resolves it itself.
                        "routeOnly" to false,
                    ),
                ),
            ),
            // The first outbound is the default one, so unmatched traffic never goes out directly.
            "outbounds" to listOf(
                proxy.outbound,
                linkedMapOf<String, Any?>(
                    "tag" to "direct",
                    "protocol" to "freedom",
                    "streamSettings" to linkedMapOf<String, Any?>(
                        "sockopt" to linkedMapOf<String, Any?>("domainStrategy" to strategy),
                    ),
                ),
                linkedMapOf<String, Any?>("tag" to "block", "protocol" to "blackhole"),
                linkedMapOf<String, Any?>("tag" to "dns-out", "protocol" to "dns"),
            ),
            "routing" to linkedMapOf<String, Any?>("domainStrategy" to "AsIs", "rules" to rules),
            "stats" to emptyMap<String, Any?>(),
            "policy" to linkedMapOf<String, Any?>(
                "system" to linkedMapOf<String, Any?>("statsOutboundUplink" to true, "statsOutboundDownlink" to true),
            ),
        )
        return MiniJson.write(config)
    }

    private fun rule(vararg fields: Pair<String, Any?>): Map<String, Any?> = linkedMapOf(*fields)

    private fun domainRule(text: String, outbound: String): Map<String, Any?>? =
        AppSettings.domains(text).takeIf { it.isNotEmpty() }
            ?.let { list -> rule("domain" to list.map { "domain:$it" }, "outboundTag" to outbound) }
}

/** Reads servers stored in the sing-box dialect. A full sing-box JSON is never handed to Xray. */
class XrayConfigConverter : ConfigConverter {
    override val target = EngineType.XRAY

    override fun convert(input: ConversionInput): EngineConfiguration {
        val stored = input.stored
        if (stored.engine != EngineType.SING_BOX.id) {
            throw EngineError.Unsupported(target, "the server was saved in a format this version cannot translate")
        }
        if (stored.version != SingBoxConfigConverter.VERSION) {
            throw EngineError.InvalidConfiguration("This server was saved in a configuration format this version cannot read.")
        }
        if (input.protocol == "json") {
            throw EngineError.Unsupported(target, "a sing-box JSON configuration only runs on sing-box")
        }
        val profile = StoredProfile.decode(stored.payload)
            ?: throw EngineError.InvalidConfiguration("The saved server is damaged. Remove it and import it again.")
        if (!profile.isSimple) {
            throw EngineError.Unsupported(target, "chained servers (ShadowTLS, WireGuard) are not supported")
        }
        val json = XrayConfigBuilder.build(profile.outbound, input.settings)
        return EngineConfiguration(target, ConfigFormat.GENERATED, json, XrayTun.spec(input.settings))
    }
}
