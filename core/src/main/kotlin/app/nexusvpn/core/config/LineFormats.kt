package app.nexusvpn.core.config

/** Splits on commas that are not inside quotes, and removes the quotes. */
private fun csv(line: String): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    for (c in line) {
        when {
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> {
                parts.add(current.toString().trim())
                current.setLength(0)
            }
            else -> current.append(c)
        }
    }
    parts.add(current.toString().trim())
    return parts
}

private fun options(parts: List<String>): Map<String, String> =
    parts.filter { '=' in it }.associate { it.substringBefore('=').trim().lowercase() to it.substringAfter('=').trim() }

/** The lines of [section], or every line when the text has no sections. */
private fun sectionLines(text: String, section: String): List<String> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(";") && !it.startsWith("//") }
    if (lines.none { it.startsWith("[") }) return lines
    return lines.dropWhile { !it.equals("[$section]", ignoreCase = true) }.drop(1).takeWhile { !it.startsWith("[") }
}

/** Surge (and Shadowrocket .conf): "Name = type, host, port, key=value". */
internal object SurgeParser : DocumentParser {
    override fun read(text: String): List<ImportItem> {
        val items = sectionLines(text, "Proxy").mapNotNull { line ->
            val name = line.substringBefore('=').trim()
            val parts = csv(line.substringAfter('=', "").trim())
            val type = parts.first().lowercase()
            if (type in setOf("direct", "reject", "reject-tinygif", "")) return@mapNotNull null
            val f = Fields(options(parts.drop(3)))
            Links.item(name, { Links.ignored(f) }) { link(type, parts, f, name) }
        }
        return items.ifEmpty { listOf(ImportItem.Failed("Surge", "No servers found in the [Proxy] section")) }
    }

    private fun link(type: String, parts: List<String>, f: Fields, name: String): String {
        val host = parts.getOrNull(1)
        val port = parts.getOrNull(2)
        val positional = parts.drop(3).filter { '=' !in it }
        val user = f.str("username") ?: positional.getOrNull(0)
        val password = f.str("password") ?: positional.getOrNull(1)
        val sni = f.str("sni")?.takeIf { it != "off" }
        val insecure = if (f.flag("skip-cert-verify")) "1" else null
        f.raw("udp-relay")
        f.raw("tfo")
        require(f.str("underlying-proxy") == null) { "Chained proxies are not supported" }
        fun make(scheme: String, u: String?, p: String?, q: Map<String, String?>) = Links.build(scheme, u, p, host, port, q, name)
        val tls = mapOf("sni" to sni, "insecure" to insecure, "alpn" to f.str("alpn"))
        val wsHost = f.str("ws-headers")?.split('|')
            ?.firstOrNull { it.substringBefore(':').trim().equals("host", ignoreCase = true) }
            ?.substringAfter(':')?.trim()
        val ws = f.flag("ws")

        return when (type) {
            "ss", "custom" -> {
                val shadowTls = f.str("shadow-tls-password")
                val plugin = when {
                    shadowTls != null -> "shadow-tls;host=" + f.str("shadow-tls-sni").orEmpty() + ";password=" + shadowTls +
                        ";version=" + (f.str("shadow-tls-version") ?: "2")
                    f.str("obfs") != null -> "obfs-local;obfs=" + f.str("obfs") +
                        (f.str("obfs-host")?.let { ";obfs-host=$it" } ?: "")
                    else -> null
                }
                make("ss", f.str("encrypt-method") ?: positional.getOrNull(0), password.orEmpty(), mapOf("plugin" to plugin))
            }
            "vmess" -> {
                f.raw("vmess-aead")
                val secure = f.flag("tls")
                Links.vmess(
                    mapOf(
                        "ps" to name, "add" to host, "port" to port, "id" to f.str("username", "uuid"),
                        "scy" to f.str("encrypt-method"), "net" to if (ws) "ws" else "tcp", "tls" to if (secure) "tls" else null,
                        "sni" to if (secure) sni else null, "insecure" to insecure,
                        "host" to if (ws) wsHost else null, "path" to if (ws) f.str("ws-path") else null,
                    ),
                )
            }
            "trojan" -> make(
                "trojan", password ?: positional.getOrNull(0), null,
                tls + mapOf("type" to if (ws) "ws" else null, "path" to f.str("ws-path"), "host" to wsHost),
            )
            "http" -> make("http", user, password, emptyMap())
            "https" -> make("https", user, password, tls)
            "socks5" -> make("socks", user, password, emptyMap())
            "ssh" -> make("ssh", user, password, emptyMap())
            "hysteria2" -> make("hysteria2", password, null, tls)
            "tuic-v5" -> make("tuic", f.str("uuid").orEmpty(), password.orEmpty(), tls)
            "anytls" -> make("anytls", password, null, tls)
            "tuic" -> throw IllegalArgumentException("TUIC v4 is not supported by sing-box")
            else -> throw IllegalArgumentException("Surge proxy type \"$type\" is not supported")
        }
    }
}

/** Quantumult X server lines: "type=host:port, key=value, tag=Name". */
internal object QuantumultParser : DocumentParser {
    override fun read(text: String): List<ImportItem> {
        val items = sectionLines(text, "server_local").map { line ->
            val parts = csv(line)
            val type = parts.first().substringBefore('=').trim().lowercase()
            val address = parts.first().substringAfter('=', "").trim()
            val f = Fields(options(parts.drop(1)))
            val name = f.str("tag") ?: address
            Links.item(name, { Links.ignored(f) }) { link(type, address, f, name) }
        }
        return items.ifEmpty { listOf(ImportItem.Failed("Quantumult X", "No servers found")) }
    }

    private fun link(type: String, address: String, f: Fields, name: String): String {
        val hp = LinkUrlParser.splitHostPort(address)
        val host = hp?.first
        val port = hp?.second?.toString()
        val password = f.str("password")
        val obfs = f.str("obfs")?.lowercase()
        val obfsHost = f.str("obfs-host")
        val path = f.str("obfs-uri")
        val secure = f.flag("over-tls") || obfs == "wss" || obfs == "over-tls"
        val ws = obfs == "ws" || obfs == "wss"
        val sni = f.str("tls-host") ?: obfsHost?.takeIf { secure }
        val insecure = if (f.str("tls-verification") == "false") "1" else null
        val publicKey = f.str("reality-base64-pubkey")
        f.raw("udp-relay")
        f.raw("fast-open")
        fun make(scheme: String, u: String?, p: String?, q: Map<String, String?>) = Links.build(scheme, u, p, host, port, q, name)
        val tls = mapOf("sni" to sni, "insecure" to insecure, "alpn" to f.str("tls-alpn"))
        fun stream() = tls + mapOf(
            "security" to if (publicKey != null) "reality" else if (secure) "tls" else "none",
            "pbk" to publicKey, "sid" to f.str("reality-hex-shortid"),
            "type" to if (ws) "ws" else "tcp", "host" to if (ws) obfsHost else null, "path" to if (ws) path else null,
            "headerType" to if (obfs == "http") "http" else null,
        )

        return when (type) {
            "shadowsocks" -> {
                require(f.str("ssr-protocol") == null) { "ShadowsocksR is not supported by sing-box" }
                val plugin = when {
                    obfs == null -> null
                    obfs == "http" || obfs == "tls" -> "obfs-local;obfs=$obfs" + (obfsHost?.let { ";obfs-host=$it" } ?: "")
                    ws -> listOfNotNull(
                        "v2ray-plugin", "mode=websocket", if (obfs == "wss") "tls" else null,
                        obfsHost?.let { "host=$it" }, path?.let { "path=$it" },
                    ).joinToString(";")
                    else -> throw IllegalArgumentException("Shadowsocks obfs \"$obfs\" is not supported")
                }
                make("ss", f.str("method"), password.orEmpty(), mapOf("plugin" to plugin))
            }
            "vmess" -> {
                f.raw("aead")
                require(publicKey == null) { "VMess with Reality is not supported" }
                val q = stream()
                Links.vmess(
                    mapOf(
                        "ps" to name, "add" to host, "port" to port, "id" to password, "scy" to f.str("method"),
                        "net" to q["type"], "tls" to if (secure) "tls" else null, "sni" to sni, "insecure" to insecure,
                        "host" to q["host"], "path" to q["path"], "type" to q["headerType"],
                    ),
                )
            }
            "vless" -> {
                f.raw("method")
                make("vless", password, null, stream() + mapOf("flow" to f.str("vless-flow")))
            }
            "trojan" -> make(
                "trojan", password, null,
                stream() + mapOf("security" to if (publicKey != null) "reality" else "tls"),
            )
            "http" -> make(if (secure) "https" else "http", f.str("username"), password, if (secure) tls else emptyMap())
            "socks5" -> {
                require(!secure) { "SOCKS over TLS is not supported by sing-box" }
                make("socks", f.str("username"), password, emptyMap())
            }
            "anytls" -> make("anytls", password, null, tls)
            else -> throw IllegalArgumentException("Quantumult X type \"$type\" is not supported")
        }
    }
}
