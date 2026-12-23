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
            lower.startsWith("vmess://") -> ParseResult.Ok(parseVmess(t))
            lower.startsWith("socks://") || lower.startsWith("socks5://") -> ParseResult.Ok(parseSocks(t))
            lower.startsWith("hysteria2://") || lower.startsWith("hy2://") -> ParseResult.Ok(parseHysteria2(t))
            else -> ParseResult.Error(
                "Unrecognised input. Paste vless://, vmess://, trojan://, ss://, hysteria2:// or socks:// links, or a full sing-box JSON config."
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
        require(enc.isNullOrEmpty() || enc == "none") {
            "VLESS Encryption (ML-KEM) is an Xray-core feature that the sing-box engine cannot run"
        }
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "vless",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "uuid" to uuid,
        )
        // Xray's "-udp443" variant is the same flow on the wire; sing-box only knows the plain name.
        q["flow"]?.takeIf { it.isNotEmpty() }?.let { out["flow"] = it.removeSuffix("-udp443") }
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
        var plugin: String? = null
        var pluginOpts: String? = null
        val qm = rest.indexOf('?')
        if (qm >= 0) {
            val query = rest.substring(qm + 1)
            rest = rest.substring(0, qm)
            val raw = query.split('&').firstOrNull { it.startsWith("plugin=") }
            if (raw != null) {
                val value = LinkUrlParser.percentDecode(raw.removePrefix("plugin="))
                val pluginName = value.substringBefore(';').trim()
                pluginOpts = value.substringAfter(';', "").takeIf { it.isNotEmpty() }
                plugin = when (pluginName) {
                    "obfs-local", "simple-obfs" -> "obfs-local"
                    "v2ray-plugin" -> "v2ray-plugin"
                    else -> throw IllegalArgumentException("Shadowsocks plugin \"$pluginName\" is not supported yet")
                }
            }
        }
        rest = rest.trimEnd('/')
        val creds: String
        val hostPort: String
        val at = rest.lastIndexOf('@')
        if (at >= 0) {
            val ui = LinkUrlParser.percentDecode(rest.substring(0, at))
            hostPort = rest.substring(at + 1)
            creds = if (ui.contains(':')) {
                ui
            } else {
                Base64Lite.decodeToString(ui) ?: throw IllegalArgumentException("The Shadowsocks link has invalid credentials")
            }
        } else {
            val all = Base64Lite.decodeToString(LinkUrlParser.percentDecode(rest))
                ?: throw IllegalArgumentException("The Shadowsocks link is malformed")
            val at2 = all.lastIndexOf('@')
            require(at2 > 0) { "The Shadowsocks link is malformed" }
            creds = all.substring(0, at2)
            hostPort = all.substring(at2 + 1)
        }
        val colon = creds.indexOf(':')
        require(colon > 0) { "The Shadowsocks link has no cipher or password" }
        val method = creds.substring(0, colon)
        val password = creds.substring(colon + 1)
        val hp = LinkUrlParser.splitHostPort(hostPort.trimEnd('/')) ?: throw IllegalArgumentException("The Shadowsocks link has an invalid server address")
        val port = checkedPort(hp.second, "Shadowsocks")
        val out = linkedMapOf<String, Any?>(
            "type" to "shadowsocks",
            "tag" to "proxy",
            "server" to hp.first,
            "server_port" to port,
            "method" to method,
            "password" to password,
        )
        if (plugin != null) {
            out["plugin"] = plugin
            if (pluginOpts != null) out["plugin_opts"] = pluginOpts
        }
        return ParsedLink("shadowsocks", hp.first, port, name, out, emptyList())
    }

    private fun parseHysteria2(t: String): ParsedLink {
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
        return ParsedLink("hysteria2", u.host, port, u.fragment, out, warnings)
    }

    private fun parseVmess(t: String): ParsedLink {
        val body = t.substring(8).substringBefore('#').trim()
        val json = Base64Lite.decodeToString(body) ?: throw IllegalArgumentException("The VMess link is malformed")
        val parsed = try {
            JsonReader.parse(json)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("The VMess link is malformed")
        }
        val obj = parsed as? Map<*, *> ?: throw IllegalArgumentException("The VMess link is malformed")
        fun field(k: String): String? = obj[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val server = field("add")?.removeSurrounding("[", "]") ?: throw IllegalArgumentException("The VMess link has no server address")
        val port = checkedPort(field("port")?.toIntOrNull(), "VMess")
        val id = field("id") ?: throw IllegalArgumentException("The VMess link has no user id")
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "vmess",
            "tag" to "proxy",
            "server" to server,
            "server_port" to port,
            "uuid" to id,
            "security" to (field("scy") ?: "auto"),
            "alter_id" to (field("aid")?.toIntOrNull() ?: 0),
        )
        val q = linkedMapOf<String, String>()
        q["security"] = if (field("tls") == "tls") "tls" else "none"
        (field("sni") ?: field("host"))?.let { q["sni"] = it }
        field("alpn")?.let { q["alpn"] = it }
        field("fp")?.let { q["fp"] = it }
        field("net")?.let { q["type"] = it }
        val skipVerify = field("allowInsecure") ?: field("insecure")
        if (skipVerify == "1" || skipVerify == "true") q["allowInsecure"] = "1"
        tlsBlock(q, "none", warnings)?.let { out["tls"] = it }
        val tq = linkedMapOf<String, String>()
        tq["type"] = field("net") ?: "tcp"
        field("host")?.let { tq["host"] = it }
        field("path")?.let {
            tq["path"] = it
            tq["serviceName"] = it
        }
        field("type")?.let { tq["headerType"] = it }
        transportBlock(tq)?.let { out["transport"] = it }
        return ParsedLink("vmess", server, port, field("ps"), out, warnings)
    }

    private fun parseSocks(t: String): ParsedLink {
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
        val transportType = transportName(q)
        val httpLike = transportType == "ws" || transportType == "httpupgrade" || transportType == "http" || transportType == "h2"
        // Like other clients, fall back to the Host header for the TLS server name when the link has no sni.
        val serverName = (q["sni"] ?: q["peer"])?.takeIf { it.isNotEmpty() }
            ?: q["host"]?.takeIf { it.isNotEmpty() && httpLike }
        if (serverName != null) tls["server_name"] = serverName
        var alpn = q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        // WebSocket and HTTP upgrade only work over HTTP/1.1. Offering h2 makes the server pick it and the tunnel carries no data.
        if (alpn != null && (transportType == "ws" || transportType == "httpupgrade")) alpn = alpn.filter { it != "h2" }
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

    /** "raw" is the newer Xray name for plain TCP. */
    private fun transportName(q: Map<String, String>): String =
        (q["type"] ?: "tcp").lowercase().let { if (it.isEmpty() || it == "raw") "tcp" else it }

    private fun transportBlock(q: Map<String, String>): Map<String, Any?>? {
        val type = transportName(q)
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
            "xhttp", "splithttp" -> throw IllegalArgumentException("XHTTP is an Xray-core transport that the sing-box engine cannot run")
            else -> throw IllegalArgumentException("Transport \"$type\" is not supported yet")
        }
    }
}
