package app.nexusvpn.core.config

object ShadowsocksParser : LinkParser {
    override val schemes = listOf("ss")

    override fun parse(link: String): NexusProfile {
        val t = link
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
}
