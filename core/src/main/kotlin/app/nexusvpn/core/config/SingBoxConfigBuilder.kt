package app.nexusvpn.core.config

/** Builds a complete sing-box (1.14 format) client configuration around one proxy outbound. */
object SingBoxConfigBuilder {

    fun build(
        proxyOutbound: Map<String, Any?>,
        settings: AppSettings = AppSettings(),
        detours: List<Map<String, Any?>> = emptyList(),
        isEndpoint: Boolean = false,
        directDns: String = "udp",
    ): String {
        val proxy = LinkedHashMap<String, Any?>(proxyOutbound)
        proxy["tag"] = "proxy"
        applyEarlyData(proxy)
        // WebSocket is HTTP/1.1: offering h2 makes the server pick it and the upgrade fails.
        val transportType = (proxy["transport"] as? Map<*, *>)?.get("type")
        val tlsBlock = proxy["tls"] as? Map<*, *>
        if (tlsBlock != null && (transportType == "ws" || transportType == "httpupgrade")) {
            proxy["tls"] = LinkedHashMap<Any?, Any?>(tlsBlock).also { it.remove("alpn") }
        }
        val dns = settings.dnsServer()
        // Names are resolved through the proxy over TCP (DNS over HTTPS, or plain TCP for a custom server).
        // Plain UDP DNS only works when the proxy server relays UDP, and many servers do not,
        // which leaves only apps with fixed IP addresses (such as Telegram) working.
        val remoteDnsType = if (settings.dnsPreset == "custom") "tcp" else "https"

        // The tunnel always carries IPv6 so that IPv6 traffic can never leak around it.
        // Turning IPv6 off only stops the resolver from handing out IPv6 addresses.
        // The server's own name is resolved outside the tunnel, so it is never sent as plain DNS.
        // The session alternates its two attempts: DoH first, then DoT to a different resolver on the retry,
        // so one blocked resolver does not make the server's name unresolvable.
        val secureDirect = if (directDns == "udp") "https" else "tls"
        val primary = if (settings.dnsPreset == "custom") "1.1.1.1" else dns
        val directServer = if (directDns == "udp") primary else AppSettings.fallbackDns(primary)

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
                "servers" to listOfNotNull(
                    linkedMapOf<String, Any?>("type" to remoteDnsType, "tag" to "dns-remote", "server" to dns, "detour" to "proxy"),
                    linkedMapOf<String, Any?>("type" to secureDirect, "tag" to "dns-direct", "server" to directServer),
                    // Apps get a stand-in address at once and the server resolves the real name itself, so
                    // sites still open when the lookup through the proxy is slow or blocked.
                    linkedMapOf<String, Any?>("type" to "fakeip", "tag" to "dns-fake", "inet4_range" to "198.18.0.0/15")
                        .also { if (settings.ipv6) it["inet6_range"] = "fc00::/18" },
                ),
                "rules" to listOf(
                    linkedMapOf<String, Any?>("query_type" to listOf("HTTPS", "SVCB"), "action" to "reject"),
                    linkedMapOf<String, Any?>("query_type" to listOf("A", "AAAA"), "server" to "dns-fake"),
                ),
                "final" to "dns-remote",
                "strategy" to (if (settings.ipv6) "prefer_ipv4" else "ipv4_only"),
            ),
            // Apps keep stand-in addresses across a restart of the engine; without the saved table they would
            // point nowhere. No path: the file stays in the engine's own working directory.
            "experimental" to linkedMapOf<String, Any?>(
                "cache_file" to linkedMapOf<String, Any?>("enabled" to true, "store_fakeip" to true),
            ),
            "inbounds" to listOf(tun),
            "outbounds" to (if (isEndpoint) emptyList() else listOf(proxy)) + detours +
                linkedMapOf<String, Any?>("type" to "direct", "tag" to "direct"),
            "route" to linkedMapOf<String, Any?>(
                "auto_detect_interface" to true,
                "default_domain_resolver" to "dns-direct",
                "rules" to listOfNotNull(
                    linkedMapOf<String, Any?>("action" to "sniff"),
                    linkedMapOf<String, Any?>("protocol" to "dns", "action" to "hijack-dns"),
                    linkedMapOf<String, Any?>("port" to listOf(53), "action" to "hijack-dns"),
                    // QUIC (HTTP/3) needs UDP. If the server cannot relay it, apps wait for a timeout before falling back to TCP.
                    // Rejecting it makes them switch to TCP immediately.
                    linkedMapOf<String, Any?>("network" to "udp", "port" to listOf(443), "action" to "reject")
                        .takeUnless { Protocols.isUdp(proxy["type"].toString()) },
                    // Android may try DoT on the VPN's own DNS address. It exists only inside the tunnel, and
                    // sending it "direct" would let a LAN device with that address receive the queries.
                    linkedMapOf<String, Any?>(
                        "ip_cidr" to listOf("172.19.0.0/30", "fdfe:dcba:9876::/126"), "action" to "reject",
                    ),
                    linkedMapOf<String, Any?>("ip_is_private" to true, "outbound" to "direct"),
                    // IPv6 off: still captured by the tunnel, then refused, so apps fall back to IPv4 at once.
                    linkedMapOf<String, Any?>("ip_version" to 6, "action" to "reject").takeUnless { settings.ipv6 },
                    AppSettings.domains(settings.blockDomains).takeIf { it.isNotEmpty() }
                        ?.let { linkedMapOf<String, Any?>("domain_suffix" to it, "action" to "reject") },
                    AppSettings.domains(settings.directDomains).takeIf { it.isNotEmpty() }
                        ?.let { linkedMapOf<String, Any?>("domain_suffix" to it, "outbound" to "direct") },
                ),
                "final" to "proxy",
            ),
        )
        if (isEndpoint) config["endpoints"] = listOf(proxy)
        return MiniJson.write(config)
    }

    /**
     * Xray links put WebSocket early data into the path ("/path?ed=2048"). sing-box would send that literally and
     * many servers then refuse the connection, so it is turned into sing-box's own settings.
     */
    private fun applyEarlyData(proxy: MutableMap<String, Any?>) {
        val transport = proxy["transport"] as? Map<*, *> ?: return
        val type = transport["type"]
        if (type != "ws" && type != "httpupgrade") return
        val path = transport["path"] as? String ?: return
        val params = path.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        val early = params.firstOrNull { it.startsWith("ed=") } ?: return
        val rest = params.filterNot { it.startsWith("ed=") }
        val copy = LinkedHashMap<String, Any?>()
        transport.forEach { (k, v) -> copy[k.toString()] = v }
        copy["path"] = path.substringBefore('?') + if (rest.isEmpty()) "" else "?" + rest.joinToString("&")
        val size = early.removePrefix("ed=").toIntOrNull()
        if (type == "ws" && size != null && size > 0) {
            copy["max_early_data"] = size
            copy["early_data_header_name"] = "Sec-WebSocket-Protocol"
        }
        proxy["transport"] = copy
    }
}
