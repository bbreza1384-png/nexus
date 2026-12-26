package app.nexusvpn.core.config

/**
 * HTTP and HTTPS proxies: http://user:password@host:port#name, https://...?sni=..
 *
 * A subscription address is also an http(s) URL, so [looksLikeProxy] decides which one a URL is.
 */
object HttpProxyParser : LinkParser {
    override val schemes = listOf("http", "https")

    private val PARAMS = setOf("sni", "peer", "alpn", "fp", "insecure", "allowInsecure")

    /** A proxy has an explicit port, no path, and either credentials or a name. Anything else is a web address. */
    fun looksLikeProxy(link: String): Boolean {
        val t = link.trim()
        val scheme = t.substringBefore("://", "").lowercase()
        if (scheme !in schemes || t.any { it == '\n' || it == '\r' }) return false
        val beforeQuery = t.substringAfter("://").substringBefore('#').substringBefore('?')
        val authority = beforeQuery.substringBefore('/')
        if (beforeQuery.removePrefix(authority).let { it != "" && it != "/" }) return false
        val u = LinkUrlParser.parse(t) ?: return false
        return u.port != null && u.query.keys.all { it in PARAMS } && (u.userInfo != null || u.fragment != null)
    }

    override fun parse(link: String): NexusProfile {
        require(looksLikeProxy(link)) {
            "This is a web address, not an HTTP proxy. A proxy link looks like http://user:password@host:port#name"
        }
        val u = LinkUrlParser.parse(link) ?: throw IllegalArgumentException("The HTTP proxy link is malformed")
        val port = checkedPort(u.port, "HTTP proxy")
        val warnings = mutableListOf("An HTTP proxy carries TCP only, so UDP traffic will not work")
        val out = linkedMapOf<String, Any?>(
            "type" to "http",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
        )
        val userInfo = u.userInfo
        if (!userInfo.isNullOrEmpty()) {
            out["username"] = LinkUrlParser.percentDecode(userInfo.substringBefore(':'))
            if (':' in userInfo) out["password"] = LinkUrlParser.percentDecode(userInfo.substringAfter(':'))
        }
        if (u.scheme == "https") {
            tlsBlock(u.query, "tls", warnings)?.let { out["tls"] = it }
        }
        return NexusProfile("http", u.host, port, u.fragment?.takeIf { it.isNotEmpty() }, out, warnings)
    }
}
