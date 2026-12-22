package app.nexusvpn.core.config

/** Builds a complete sing-box (1.14 format) client configuration around one proxy outbound. */
object SingBoxConfigBuilder {

    fun build(proxyOutbound: Map<String, Any?>, settings: AppSettings = AppSettings()): String {
        val proxy = LinkedHashMap<String, Any?>(proxyOutbound)
        proxy["tag"] = "proxy"
        val dns = settings.dnsServer()
        // Names are resolved through the proxy over TCP (DNS over HTTPS, or plain TCP for a custom server).
        // Plain UDP DNS only works when the proxy server relays UDP, and many servers do not,
        // which leaves only apps with fixed IP addresses (such as Telegram) working.
        val remoteDnsType = if (settings.dnsPreset == "custom") "tcp" else "https"

        // The tunnel always carries IPv6 so that IPv6 traffic can never leak around it.
        // Turning IPv6 off only stops the resolver from handing out IPv6 addresses.
        val tun = linkedMapOf<String, Any?>(
            "type" to "tun",
            "tag" to "tun-in",
            "address" to listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126"),
            "auto_route" to true,
            "stack" to "system",
        )
        if (settings.splitPackages.isNotEmpty()) {
            when (settings.splitMode) {
                SplitMode.EXCLUDE -> tun["exclude_package"] = settings.splitPackages.sorted()
                SplitMode.INCLUDE -> tun["include_package"] = settings.splitPackages.sorted()
                SplitMode.OFF -> {}
            }
        }

        val config = linkedMapOf<String, Any?>(
            "log" to linkedMapOf<String, Any?>("level" to "info", "timestamp" to true),
            "dns" to linkedMapOf<String, Any?>(
                "servers" to listOf(
                    linkedMapOf<String, Any?>("type" to remoteDnsType, "tag" to "dns-remote", "server" to dns, "detour" to "proxy"),
                    linkedMapOf<String, Any?>("type" to "udp", "tag" to "dns-direct", "server" to dns),
                ),
                "final" to "dns-remote",
                "strategy" to (if (settings.ipv6) "prefer_ipv4" else "ipv4_only"),
            ),
            "inbounds" to listOf(tun),
            "outbounds" to listOf(
                proxy,
                linkedMapOf<String, Any?>("type" to "direct", "tag" to "direct"),
            ),
            "route" to linkedMapOf<String, Any?>(
                "auto_detect_interface" to true,
                "default_domain_resolver" to "dns-direct",
                "rules" to listOfNotNull(
                    linkedMapOf<String, Any?>("action" to "sniff"),
                    linkedMapOf<String, Any?>("protocol" to "dns", "action" to "hijack-dns"),
                    // QUIC (HTTP/3) needs UDP. If the server cannot relay it, apps wait for a timeout before falling back to TCP.
                    // Rejecting it makes them switch to TCP immediately.
                    linkedMapOf<String, Any?>("network" to "udp", "port" to listOf(443), "action" to "reject"),
                    linkedMapOf<String, Any?>("ip_is_private" to true, "outbound" to "direct"),
                    AppSettings.domains(settings.blockDomains).takeIf { it.isNotEmpty() }
                        ?.let { linkedMapOf<String, Any?>("domain_suffix" to it, "action" to "reject") },
                    AppSettings.domains(settings.directDomains).takeIf { it.isNotEmpty() }
                        ?.let { linkedMapOf<String, Any?>("domain_suffix" to it, "outbound" to "direct") },
                ),
                "final" to "proxy",
            ),
        )
        return MiniJson.write(config)
    }
}
