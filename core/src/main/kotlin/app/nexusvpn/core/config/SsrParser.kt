package app.nexusvpn.core.config

/**
 * sing-box has no ShadowsocksR. One SSR setup is not really SSR: protocol "origin" with obfs "plain" sends the
 * ordinary Shadowsocks stream, so only that one is imported (as Shadowsocks). Everything else is refused.
 */
object SsrParser : LinkParser {
    override val schemes = listOf("ssr")

    private val LEGACY = setOf(
        "aes-128-ctr", "aes-192-ctr", "aes-256-ctr", "aes-128-cfb", "aes-192-cfb", "aes-256-cfb",
        "rc4-md5", "chacha20-ietf", "xchacha20",
    )
    private val MODERN = setOf(
        "none", "aes-128-gcm", "aes-192-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
    )

    override fun parse(link: String): NexusProfile {
        val malformed = "The SSR link is malformed"
        val decoded = Base64Lite.decodeToString(link.substringAfter("://").substringBefore('#').trim())
            ?: throw IllegalArgumentException(malformed)
        val parts = decoded.substringBefore("/?").trimEnd('/').split(':')
        require(parts.size >= 6) { malformed }
        val (port, protocol, method, obfs, secret) = parts.takeLast(5)
        val host = parts.dropLast(5).joinToString(":").removePrefix("[").removeSuffix("]")
        require(host.isNotEmpty()) { malformed }
        require(protocol == "origin" && obfs == "plain") {
            "ShadowsocksR (protocol \"$protocol\", obfs \"$obfs\") is not supported by sing-box"
        }
        val cipher = method.lowercase()
        require(cipher in LEGACY || cipher in MODERN) { "The cipher \"$method\" is not supported by sing-box" }
        val password = Base64Lite.decodeToString(secret).orEmpty()
        require(password.isNotEmpty()) { "The SSR link has no password" }
        val serverPort = checkedPort(port.toIntOrNull(), "SSR")
        val name = decoded.substringAfter("/?", "").split('&')
            .firstOrNull { it.startsWith("remarks=") }
            ?.let { Base64Lite.decodeToString(it.removePrefix("remarks=")) }
            ?.takeIf { it.isNotEmpty() }

        val warnings = mutableListOf("SSR link with origin/plain was imported as ordinary Shadowsocks")
        if (cipher in LEGACY) warnings += "This server uses an old, weak Shadowsocks cipher"
        val out = linkedMapOf<String, Any?>(
            "type" to "shadowsocks",
            "tag" to "proxy",
            "server" to host,
            "server_port" to serverPort,
            "method" to cipher,
            "password" to password,
        )
        return NexusProfile("shadowsocks", host, serverPort, name, out, warnings)
    }
}
