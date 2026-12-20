package app.nexusvpn.core.config

/** Builds a complete sing-box (1.14 format) client configuration around one proxy outbound. */
object SingBoxConfigBuilder {

    fun build(
        proxyOutbound: Map<String, Any?>,
        dnsRemote: String = "1.1.1.1",
        dnsDirect: String = "1.1.1.1",
    ): String {
        val proxy = LinkedHashMap<String, Any?>(proxyOutbound)
        proxy["tag"] = "proxy"
        val config = linkedMapOf<String, Any?>(
            "log" to linkedMapOf<String, Any?>("level" to "info", "timestamp" to true),
            "dns" to linkedMapOf<String, Any?>(
                "servers" to listOf(
                    linkedMapOf<String, Any?>("type" to "udp", "tag" to "dns-remote", "server" to dnsRemote, "detour" to "proxy"),
                    linkedMapOf<String, Any?>("type" to "udp", "tag" to "dns-direct", "server" to dnsDirect),
                ),
                "final" to "dns-remote",
                "strategy" to "prefer_ipv4",
            ),
            "inbounds" to listOf(
                linkedMapOf<String, Any?>(
                    "type" to "tun",
                    "tag" to "tun-in",
                    "address" to listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126"),
                    "auto_route" to true,
                    "stack" to "system",
                ),
            ),
            "outbounds" to listOf(
                proxy,
                linkedMapOf<String, Any?>("type" to "direct", "tag" to "direct"),
            ),
            "route" to linkedMapOf<String, Any?>(
                "auto_detect_interface" to true,
                "default_domain_resolver" to "dns-direct",
                "rules" to listOf(
                    linkedMapOf<String, Any?>("action" to "sniff"),
                    linkedMapOf<String, Any?>("protocol" to "dns", "action" to "hijack-dns"),
                    linkedMapOf<String, Any?>("ip_is_private" to true, "outbound" to "direct"),
                ),
                "final" to "proxy",
            ),
        )
        return MiniJson.write(config)
    }
}
