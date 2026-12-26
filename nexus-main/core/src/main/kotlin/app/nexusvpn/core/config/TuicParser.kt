package app.nexusvpn.core.config

/** tuic://uuid:password@host:port?... (TUIC v5). */
object TuicParser : LinkParser {
    override val schemes = listOf("tuic")

    private val CONGESTION = setOf("cubic", "new_reno", "bbr")
    private val RELAY = setOf("native", "quic")
    private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    override fun parse(link: String): NexusProfile {
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The TUIC link is malformed")
        val userInfo = LinkUrlParser.percentDecode(u.userInfo ?: "")
        val uuid = userInfo.substringBefore(':')
        val password = userInfo.substringAfter(':', "")
        require(UUID.matches(uuid)) { "The TUIC link has no valid UUID (TUIC v4 token links are not supported)" }
        require(password.isNotEmpty()) { "The TUIC link has no password" }
        val port = checkedPort(u.port, "TUIC")
        val q = u.query
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "tuic",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "uuid" to uuid,
            "password" to password,
        )
        q.first("congestion_control", "congestion")?.let {
            require(it in CONGESTION) { "TUIC congestion control \"$it\" is not supported" }
            out["congestion_control"] = it
        }
        q.first("udp_relay_mode")?.let {
            require(it in RELAY) { "TUIC UDP relay mode \"$it\" is not supported" }
            out["udp_relay_mode"] = it
        }
        if (q.flag("reduce_rtt", "zero_rtt_handshake")) out["zero_rtt_handshake"] = true
        out["tls"] = quicTls(q, warnings, q.first("sni"))
        warnIgnored(
            q,
            QUIC_TLS_PARAMS + setOf("sni", "congestion_control", "congestion", "udp_relay_mode", "reduce_rtt", "zero_rtt_handshake"),
            warnings,
        )
        return NexusProfile("tuic", u.host, port, u.fragment, out, warnings)
    }
}
