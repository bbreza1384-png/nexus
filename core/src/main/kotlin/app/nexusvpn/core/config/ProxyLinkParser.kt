package app.nexusvpn.core.config

data class ParsedLink(
    val protocol: String,
    val server: String,
    val port: Int,
    val name: String?,
    val outbound: Map<String, Any?>,
    val warnings: List<String>,
)

sealed interface ParseResult {
    data class Ok(val link: ParsedLink) : ParseResult
    data class Error(val message: String) : ParseResult
}

/** Converts share links into a sing-box outbound. Unsupported features are reported, never silently dropped. */
object ProxyLinkParser {

    fun parse(text: String): ParseResult = try {
        parseInternal(text.trim())
    } catch (e: IllegalArgumentException) {
        ParseResult.Error(e.message ?: "Invalid link")
    }

    private fun parseInternal(t: String): ParseResult {
        val lower = t.lowercase()
        return when {
            lower.startsWith("vless://") -> ParseResult.Ok(parseVless(t))
            lower.startsWith("trojan://") -> ParseResult.Ok(parseTrojan(t))
            lower.startsWith("ss://") -> ParseResult.Ok(parseShadowsocks(t))
            lower.startsWith("vmess://") -> ParseResult.Error("VMess links are not supported yet (planned for the next phase)")
            lower.startsWith("socks://") || lower.startsWith("socks5://") ->
                ParseResult.Error("SOCKS links are not supported yet (planned for the next phase)")
            else -> ParseResult.Error(
                "Unrecognised input. Paste a vless://, trojan:// or ss:// link, or a full sing-box JSON config."
            )
        }
    }

    private fun parseVless(t: String): ParsedLink {
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The VLESS link is malformed")
        val uuid = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(uuid.isNotBlank()) { "The VLESS link has no user id" }
        val port = checkedPort(u.port, "VLESS")
        val q = u.query
        val enc = q["encryption"]
        require(enc.isNullOrEmpty() || enc == "none") { "VLESS encryption \"$enc\" is not supported yet" }
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "vless",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "uuid" to uuid,
        )
        q["flow"]?.takeIf { it.isNotEmpty() }?.let { out["flow"] = it }
        out["packet_encoding"] = "xudp"
        tlsBlock(q, "none", warnings)?.let { out["tls"] = it }
        transportBlock(q)?.let { out["transport"] = it }
        return ParsedLink("vless", u.host, port, u.fragment, out, warnings)
    }

    private fun parseTrojan(t: String): ParsedLink {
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
        return ParsedLink("trojan", u.host, port, u.fragment, out, warnings)
    }

    private fun parseShadowsocks(t: String): ParsedLink {
        var rest = t.substring(5)
        var name: String? = null
        val hash = rest.indexOf('#')
        if (hash >= 0) {
            name = LinkUrlParser.percentDecode(rest.substring(hash + 1))
            rest = rest.substring(0, hash)
        }
        val qm = rest.indexOf('?')
        if (qm >= 0) {
            val query = rest.substring(qm + 1)
            rest = rest.substring(0, qm)
            require(query.split('&').none { it.startsWith("plugin=") }) {
                "Shadowsocks plugins are not supported yet"
            }
        }
        rest = rest.trimEnd('/')
        val creds: String
        val hostPort: String
        val at = rest.lastIndexOf('@')
        if (at >= 0) {
            val ui = rest.substring(0, at)
            hostPort = rest.substring(at + 1)
            val decoded = LinkUrlParser.percentDecode(ui)
            creds = if (decoded.contains(':')) {
                decoded
            } else {
                Base64Lite.decodeToString(ui) ?: throw IllegalArgumentException("The Shadowsocks link has invalid credentials")
            }
        } else {
            val all = Base64Lite.decodeToString(rest) ?: throw IllegalArgumentException("The Shadowsocks link is malformed")
            val at2 = all.lastIndexOf('@')
            require(at2 > 0) { "The Shadowsocks link is malformed" }
            creds = all.substring(0, at2)
            hostPort = all.substring(at2 + 1)
        }
        val colon = creds.indexOf(':')
        require(colon > 0) { "The Shadowsocks link has no cipher or password" }
        val method = creds.substring(0, colon)
        val password = creds.substring(colon + 1)
        val hp = LinkUrlParser.splitHostPort(hostPort) ?: throw IllegalArgumentException("The Shadowsocks link has an invalid server address")
        val port = checkedPort(hp.second, "Shadowsocks")
        val out = linkedMapOf<String, Any?>(
            "type" to "shadowsocks",
            "tag" to "proxy",
            "server" to hp.first,
            "server_port" to port,
            "method" to method,
            "password" to password,
        )
        return ParsedLink("shadowsocks", hp.first, port, name, out, emptyList())
    }

    private fun checkedPort(port: Int?, label: String): Int {
        val p = requireNotNull(port) { "The $label link has no port" }
        require(p in 1..65535) { "The $label link has an invalid port" }
        return p
    }

    private fun tlsBlock(q: Map<String, String>, defaultSecurity: String, warnings: MutableList<String>): Map<String, Any?>? {
        val security = (q["security"] ?: defaultSecurity).lowercase().ifEmpty { "none" }
        if (security == "none") return null
        require(security == "tls" || security == "reality") { "Security \"$security\" is not supported yet" }
        val tls = linkedMapOf<String, Any?>("enabled" to true)
        (q["sni"] ?: q["peer"])?.takeIf { it.isNotEmpty() }?.let { tls["server_name"] = it }
        val alpn = q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (!alpn.isNullOrEmpty()) tls["alpn"] = alpn
        val fp = q["fp"]?.takeIf { it.isNotEmpty() && it != "none" }
        if (security == "reality" || fp != null) {
            tls["utls"] = linkedMapOf<String, Any?>("enabled" to true, "fingerprint" to (fp ?: "chrome"))
        }
        val insecure = q["allowInsecure"] == "1" || q["allowInsecure"] == "true" || q["insecure"] == "1"
        if (insecure) {
            tls["insecure"] = true
            warnings += "This link disables certificate verification (allowInsecure)"
        }
        if (security == "reality") {
            val pbk = q["pbk"].orEmpty()
            require(pbk.isNotEmpty()) { "The Reality link has no public key (pbk)" }
            tls["reality"] = linkedMapOf<String, Any?>(
                "enabled" to true,
                "public_key" to pbk,
                "short_id" to (q["sid"] ?: ""),
            )
            if (!q["spx"].isNullOrEmpty()) warnings += "spiderX (spx) is not used by sing-box and was ignored"
        }
        return tls
    }

    private fun transportBlock(q: Map<String, String>): Map<String, Any?>? {
        val type = (q["type"] ?: "tcp").lowercase().ifEmpty { "tcp" }
        val host = q["host"]?.takeIf { it.isNotEmpty() }
        val path = q["path"]?.takeIf { it.isNotEmpty() } ?: "/"
        return when (type) {
            "tcp" -> {
                val header = q["headerType"]
                require(header.isNullOrEmpty() || header == "none") { "TCP HTTP header obfuscation is not supported yet" }
                null
            }
            "ws" -> linkedMapOf<String, Any?>("type" to "ws", "path" to path).also {
                if (host != null) it["headers"] = linkedMapOf<String, Any?>("Host" to host)
            }
            "grpc" -> linkedMapOf<String, Any?>("type" to "grpc", "service_name" to (q["serviceName"] ?: ""))
            "httpupgrade" -> linkedMapOf<String, Any?>("type" to "httpupgrade", "path" to path).also {
                if (host != null) it["host"] = host
            }
            "http", "h2" -> linkedMapOf<String, Any?>("type" to "http", "path" to path).also {
                if (host != null) it["host"] = listOf(host)
            }
            else -> throw IllegalArgumentException("Transport \"$type\" is not supported yet")
        }
    }
}
