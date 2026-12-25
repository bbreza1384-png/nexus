package app.nexusvpn.core.config

object VlessParser : LinkParser {
    override val schemes = listOf("vless")

    override fun parse(link: String): NexusProfile {
        // Shadowrocket writes these links differently.
        val t = ShadowrocketLink.read(link)?.let { s ->
            Links.build("vless", s.id, null, s.host, s.port.toString(), s.query - "aid", s.name.orEmpty())
        } ?: link
        val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The VLESS link is malformed")
        val uuid = LinkUrlParser.percentDecode(u.userInfo ?: "")
        require(uuid.isNotBlank()) { "The VLESS link has no user id" }
        val port = checkedPort(u.port, "VLESS")
        val q = u.query
        val enc = q["encryption"]
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "vless",
            "tag" to "proxy",
            "server" to u.host,
            "server_port" to port,
            "uuid" to uuid,
        )
        q["flow"]?.takeIf { it.isNotEmpty() }?.let {
            require(it == "xtls-rprx-vision") { "VLESS flow \"$it\" is not supported by sing-box" }
            out["flow"] = it
        }
        when (val encoding = q["packetEncoding"].orEmpty()) {
            "", "xudp" -> out["packet_encoding"] = "xudp"
            "packetaddr" -> out["packet_encoding"] = encoding
            "none" -> {}
            else -> throw IllegalArgumentException("VLESS packet encoding \"$encoding\" is not supported")
        }
        tlsBlock(q, "none", warnings)?.let { out["tls"] = it }
        transportBlock(q)?.let { out["transport"] = it }
        if (!enc.isNullOrEmpty() && enc != "none") out["encryption"] = enc
        warnIgnored(q, TLS_TRANSPORT_PARAMS + setOf("encryption", "flow", "packetEncoding", "mode", "extra", "x_padding_bytes"), warnings)
        return ParsedLink("vless", u.host, port, u.fragment, out, warnings)
    }
}
