package app.nexusvpn.core.config

/** hysteria://host:port?auth=..&upmbps=..&downmbps=.. (Hysteria 1, which has no user info part). */
object HysteriaParser : LinkParser {
    override val schemes = listOf("hysteria")

    override fun parse(link: String): NexusProfile {
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The Hysteria link is malformed")
        val port = checkedPort(u.port, "Hysteria")
        val q = u.query
        val protocol = q.first("protocol") ?: "udp"
        require(protocol == "udp") { "Hysteria protocol \"$protocol\" is not supported by sing-box (only udp)" }
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "hysteria",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
        )
        q.first("mport")?.let { out["server_ports"] = portRanges(it) }
        // sing-box refuses to start Hysteria without both speeds, and guessing them would misconfigure congestion control.
        out["up_mbps"] = speed(q.first("upmbps"), "upload (upmbps)")
        out["down_mbps"] = speed(q.first("downmbps"), "download (downmbps)")
        q.first("auth", "auth_str")?.let { out["auth_str"] = it }
        q.first("obfs")?.takeIf { it != "none" }?.let {
            require(it == "xplus") { "Hysteria obfuscation \"$it\" is not supported" }
            out["obfs"] = q.first("obfsParam") ?: throw IllegalArgumentException("The Hysteria link has no obfuscation password (obfsParam)")
        }
        out["tls"] = quicTls(q, warnings, q.first("peer", "sni"))
        warnIgnored(
            q,
            QUIC_TLS_PARAMS + setOf("peer", "sni", "protocol", "mport", "upmbps", "downmbps", "auth", "auth_str", "obfs", "obfsParam"),
            warnings,
        )
        return NexusProfile("hysteria", u.host, port, u.fragment, out, warnings)
    }

    private fun speed(value: String?, label: String): Int {
        val n = value?.toIntOrNull()
        require(n != null && n > 0) { "The Hysteria link has no $label speed" }
        return n
    }

    /** "20000-30000,443" becomes sing-box's ["20000:30000", "443:443"]. */
    private fun portRanges(value: String): List<String> = value.split(',').map { part ->
        val ends = part.trim().split('-').map { it.toIntOrNull() }
        val from = ends.first()
        val to = ends.last()
        require(ends.size <= 2 && from != null && to != null && from in 1..65535 && to in from..65535) {
            "The Hysteria link has an invalid port range (mport)"
        }
        "$from:$to"
    }
}
