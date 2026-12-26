package app.nexusvpn.core.config

object VmessParser : LinkParser {
    override val schemes = listOf("vmess")

    override fun parse(link: String): NexusProfile {
        val t = link
        ShadowrocketLink.read(t)?.let { s ->
            return fromQuery(s.id, s.host, s.port, s.name, s.query + ("encryption" to s.method))
        }
        val body = t.substring(8).substringBefore('#').trim()
        // The URI form: vmess://uuid@host:port?type=..&security=..
        if ('@' in body) {
            val u = LinkUrlParser.parse(t) ?: throw IllegalArgumentException("The VMess link is malformed")
            val id = LinkUrlParser.percentDecode(u.userInfo.orEmpty())
            return fromQuery(id, u.host, checkedPort(u.port, "VMess"), u.fragment, u.query)
        }
        val json = Base64Lite.decodeToString(body) ?: throw IllegalArgumentException("The VMess link is malformed")
        val parsed = try {
            JsonReader.parse(json)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("The VMess link is malformed")
        }
        val obj = parsed as? Map<*, *> ?: throw IllegalArgumentException("The VMess link is malformed")
        fun field(k: String): String? = obj[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val server = field("add") ?: throw IllegalArgumentException("The VMess link has no server address")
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
        require(field("tls") != "reality") { "VMess with Reality is not supported" }
        val q = linkedMapOf<String, String>()
        q["security"] = if (field("tls") == "tls") "tls" else "none"
        (field("sni") ?: field("host")?.substringBefore(',')?.trim())?.let { q["sni"] = it }
        field("alpn")?.let { q["alpn"] = it }
        field("fp")?.let { q["fp"] = it }
        field("net")?.let { q["type"] = it }
        if (listOf("allowInsecure", "insecure").any { field(it) == "1" || field(it) == "true" }) q["allowInsecure"] = "1"
        tlsBlock(q, "none", warnings)?.let { out["tls"] = it }
        val tq = linkedMapOf<String, String>()
        tq["type"] = field("net") ?: "tcp"
        field("host")?.let { tq["host"] = it }
        field("path")?.let {
            tq["path"] = it
            tq["serviceName"] = it
        }
        field("type")?.let { tq["headerType"] = it }
        if (tq["type"]?.lowercase() in listOf("xhttp", "splithttp")) {
            field("type")?.takeIf { it != "none" }?.let { tq["mode"] = it }
            when (val extra = obj["extra"]) {
                is Map<*, *> -> tq["extra"] = MiniJson.write(extra)
                is String -> if (extra.isNotBlank()) tq["extra"] = extra
            }
        }
        transportBlock(tq)?.let { out["transport"] = it }
        if (field("net") == "grpc" && field("type") == "multi") warnings += "gRPC multi mode is not supported by sing-box"
        return ParsedLink("vmess", server, port, field("ps"), out, warnings)
    }

    private fun fromQuery(id: String, server: String, port: Int, name: String?, q: Map<String, String>): NexusProfile {
        require(id.isNotEmpty()) { "The VMess link has no user id" }
        val warnings = mutableListOf<String>()
        val out = linkedMapOf<String, Any?>(
            "type" to "vmess",
            "tag" to "proxy",
            "server" to server,
            "server_port" to port,
            "uuid" to id,
            "security" to (q.first("encryption") ?: "auto"),
            "alter_id" to (q.first("aid", "alterId")?.toIntOrNull() ?: 0),
        )
        require(q["security"] != "reality") { "VMess with Reality is not supported" }
        tlsBlock(q, "none", warnings)?.let { out["tls"] = it }
        transportBlock(q)?.let { out["transport"] = it }
        warnIgnored(q, TLS_TRANSPORT_PARAMS + setOf("encryption", "aid", "alterId"), warnings)
        return NexusProfile("vmess", server, port, name, out, warnings)
    }
}
