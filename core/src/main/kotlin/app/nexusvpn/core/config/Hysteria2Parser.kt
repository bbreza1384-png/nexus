package app.nexusvpn.core.config

object Hysteria2Parser : LinkParser {
    override val schemes = listOf("hysteria2", "hy2")

    override fun parse(link: String): NexusProfile {
        // Port hopping written in the address: host:443,5000-6000
        val hop = Regex(""":(\d{1,5})((?:[,-]\d{1,5})+)(?=[/?#]|$)""").find(link)
        val t = if (hop == null) link else link.replaceRange(hop.range, ":" + hop.groupValues[1])
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The Hysteria2 link is malformed")
        val password = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(password.isNotEmpty()) { "The Hysteria2 link has no password" }
        val port = checkedPort(u.port ?: 443, "Hysteria2")
        val q = u.query
        val warnings = mutableListOf<String>()
        val tls = quicTls(q, warnings, q.first("sni"))
        if (!q["pinSHA256"].isNullOrEmpty()) warnings += "Certificate pinning (pinSHA256) is not supported and was ignored"
        val out = linkedMapOf<String, Any?>(
            "type" to "hysteria2",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "password" to password,
            "tls" to tls,
        )
        (q.first("mport") ?: hop?.let { (it.groupValues[1] + it.groupValues[2]).trim(',') })?.let { out["server_ports"] = portRanges(it) }
        val obfs = q["obfs"]
        if (!obfs.isNullOrEmpty() && obfs != "none") {
            require(obfs == "salamander") { "Hysteria2 obfuscation \"$obfs\" is not supported yet" }
            val obfsPassword = q["obfs-password"].orEmpty()
            require(obfsPassword.isNotEmpty()) { "The Hysteria2 link has no obfuscation password" }
            out["obfs"] = linkedMapOf<String, Any?>("type" to "salamander", "password" to obfsPassword)
        }
        warnIgnored(q, QUIC_TLS_PARAMS + setOf("sni", "pinSHA256", "obfs", "obfs-password", "mport"), warnings)
        return ParsedLink("hysteria2", u.host, port, u.fragment, out, warnings)
    }
}
