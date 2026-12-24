package app.nexusvpn.core.config

object TrojanParser : LinkParser {
    override val schemes = listOf("trojan")

    override fun parse(link: String): NexusProfile {
        val t = link
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The Trojan link is malformed")
        val password = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(password.isNotEmpty()) { "The Trojan link has no password" }
        val port = checkedPort(u.port, "Trojan")
        val q = u.query
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "trojan",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "password" to password,
        )
        tlsBlock(q, "tls", warnings)?.let { out["tls"] = it }
        transportBlock(q)?.let { out["transport"] = it }
        warnIgnored(q, TLS_TRANSPORT_PARAMS, warnings)
        return ParsedLink("trojan", u.host, port, u.fragment, out, warnings)
    }
}
