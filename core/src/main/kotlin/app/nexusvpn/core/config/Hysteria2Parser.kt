package app.nexusvpn.core.config

object Hysteria2Parser : LinkParser {
    override val schemes = listOf("hysteria2", "hy2")

    override fun parse(link: String): NexusProfile {
        val t = link
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The Hysteria2 link is malformed")
        val password = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(password.isNotEmpty()) { "The Hysteria2 link has no password" }
        val port = checkedPort(u.port ?: 443, "Hysteria2")
        val q = u.query
        val warnings = mutableListOf<String>()
        val tls = linkedMapOf<String, Any?>("enabled" to true)
        q["sni"]?.takeIf { it.isNotEmpty() }?.let { tls["server_name"] = it }
        val alpn = q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (!alpn.isNullOrEmpty()) tls["alpn"] = alpn
        if (q["insecure"] == "1" || q["insecure"] == "true") {
            tls["insecure"] = true
            warnings += "This link disables certificate verification (insecure)"
        }
        if (!q["pinSHA256"].isNullOrEmpty()) warnings += "Certificate pinning (pinSHA256) is not supported and was ignored"
        val out = linkedMapOf<String, Any?>(
            "type" to "hysteria2",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "password" to password,
            "tls" to tls,
        )
        val obfs = q["obfs"]
        if (!obfs.isNullOrEmpty() && obfs != "none") {
            require(obfs == "salamander") { "Hysteria2 obfuscation \"$obfs\" is not supported yet" }
            val obfsPassword = q["obfs-password"].orEmpty()
            require(obfsPassword.isNotEmpty()) { "The Hysteria2 link has no obfuscation password" }
            out["obfs"] = linkedMapOf<String, Any?>("type" to "salamander", "password" to obfsPassword)
        }
        warnIgnored(q, setOf("sni", "alpn", "insecure", "pinSHA256", "obfs", "obfs-password"), warnings)
        return ParsedLink("hysteria2", u.host, port, u.fragment, out, warnings)
    }
}
