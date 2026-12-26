package app.nexusvpn.core.config

/** anytls://password@host:port?sni=..&insecure=1 */
object AnyTlsParser : LinkParser {
    override val schemes = listOf("anytls")

    override fun parse(link: String): NexusProfile {
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The AnyTLS link is malformed")
        val password = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(password.isNotEmpty()) { "The AnyTLS link has no password" }
        val port = checkedPort(u.port ?: 443, "AnyTLS")
        val q = u.query
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "anytls",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "password" to password,
        )
        out["tls"] = tlsBlock(q, "tls", warnings) ?: throw IllegalArgumentException("AnyTLS cannot be used without TLS")
        warnIgnored(q, TLS_TRANSPORT_PARAMS - setOf("type", "host", "path", "serviceName", "headerType"), warnings)
        return NexusProfile("anytls", u.host, port, u.fragment, out, warnings)
    }
}
