package app.nexusvpn.core.config

/** Builds a complete sing-box (1.14 format) client configuration around one proxy outbound. */
object SingBoxConfigBuilder {

    fun build(proxyOutbound: Map<String, Any?>, settings: AppSettings = AppSettings()): String {
        val proxy = LinkedHashMap<String, Any?>(proxyOutbound)
        proxy["tag"] = "proxy"
        (proxy["transport"] as? Map<*, *>)?.let { proxy["transport"] = earlyData(it) }
        http1Tls(proxy)?.let { proxy["tls"] = it }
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
                    // Port 53 is caught even when sniffing fails, before the private-address rule could send it out directly.
                    linkedMapOf<String, Any?>("port" to listOf(53), "action" to "hijack-dns"),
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

    /**
     * WebSocket and HTTP upgrade need HTTP/1.1. A browser fingerprint (uTLS) offers h2 by itself, the server
     * picks it and no data flows. So when the link names no usable ALPN, plain TLS offering http/1.1 is used.
     */
    private fun http1Tls(outbound: Map<String, Any?>): Map<Any?, Any?>? {
        val type = (outbound["transport"] as? Map<*, *>)?.get("type")
        if (type != "ws" && type != "httpupgrade") return null
        val tls = outbound["tls"] as? Map<*, *> ?: return null
        if (tls["reality"] != null || tls["utls"] == null || tls["alpn"] != null) return null
        val out = LinkedHashMap<Any?, Any?>(tls)
        out.remove("utls")
        out["alpn"] = listOf("http/1.1")
        return out
    }

    /**
     * Xray writes WebSocket early data as "?ed=2048" inside the path. sing-box needs it as separate fields.
     * Done here rather than at import, so servers that are already saved benefit and keep their fingerprint.
     */
    private fun earlyData(transport: Map<*, *>): Map<*, *> {
        val path = transport["path"] as? String
        if (transport["type"] != "ws" || path == null || '?' !in path) return transport
        val params = path.substringAfter('?').split('&')
        val size = params.firstOrNull { it.startsWith("ed=") }?.removePrefix("ed=")?.toIntOrNull() ?: return transport
        val rest = params.filterNot { it.startsWith("ed=") }.joinToString("&")
        val out = LinkedHashMap<Any?, Any?>(transport)
        out["path"] = path.substringBefore('?') + if (rest.isEmpty()) "" else "?$rest"
        out["max_early_data"] = size
        out["early_data_header_name"] = "Sec-WebSocket-Protocol"
        return out
    }
}
