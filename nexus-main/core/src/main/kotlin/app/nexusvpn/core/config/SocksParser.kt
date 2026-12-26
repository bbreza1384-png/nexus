package app.nexusvpn.core.config

object SocksParser : LinkParser {
    override val schemes = listOf("socks", "socks5")

    override fun parse(link: String): NexusProfile {
        val t = link
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The SOCKS link is malformed")
        val port = checkedPort(u.port, "SOCKS")
        val out = linkedMapOf<String, Any?>(
            "type" to "socks",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "version" to "5",
        )
        val ui = u.userInfo
        if (!ui.isNullOrEmpty()) {
            val decoded = LinkUrlParser.percentDecode(ui)
            val creds = if (decoded.contains(':')) decoded else (Base64Lite.decodeToString(ui) ?: decoded)
            val c = creds.indexOf(':')
            if (c >= 0) {
                out["username"] = creds.substring(0, c)
                out["password"] = creds.substring(c + 1)
            } else {
                out["username"] = creds
            }
        }
        return ParsedLink("socks", u.host, port, u.fragment, out, emptyList())
    }
}
