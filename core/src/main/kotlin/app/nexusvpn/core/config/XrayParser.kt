package app.nexusvpn.core.config

/** Xray / V2Ray JSON (one configuration or a list of them). Only the servers are imported. */
internal object XrayParser : DocumentParser {
    private val NOT_SERVERS = setOf("freedom", "blackhole", "dns", "loopback")

    override fun read(text: String): List<ImportItem> {
        val root = JsonReader.parse(text)
        val configs = (if (root is List<*>) root else listOf(root)).filterIsInstance<Map<*, *>>()
        val items = configs.flatMap { config ->
            val all = (config["outbounds"] as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>()
            val servers = all.filter { it["protocol"]?.toString() !in NOT_SERVERS }
            val remarks = config["remarks"]?.toString()
            servers.map { outbound ->
                val tag = outbound["tag"]?.toString()
                val name = (if (servers.size == 1) remarks ?: tag else listOfNotNull(remarks, tag).joinToString(" ")).orEmpty()
                entry(outbound, all, name)
            }
        }
        return items.ifEmpty { listOf(ImportItem.Failed("Xray", "No servers found in the Xray configuration")) }
    }

    private fun entry(outbound: Map<*, *>, all: List<Map<*, *>>, name: String): ImportItem {
        val f = Fields(outbound)
        val notes = mutableListOf("Only servers were imported from Xray JSON, not its routing or DNS rules")
        return Links.item(name, { notes + Links.ignored(f) }) { link(f, all, name, notes) }
    }

    private fun link(f: Fields, all: List<Map<*, *>>, name: String, notes: MutableList<String>): String {
        val protocol = f.str("protocol").orEmpty()
        f.raw("tag")
        val stream = f.child("streamSettings")
        val dialer = stream.child("sockopt").str("dialerProxy") ?: f.child("proxySettings").str("tag")
        if (dialer != null) {
            val target = all.firstOrNull { it["tag"] == dialer }
            require(target?.get("protocol") == "freedom") { "Chained proxies are not supported" }
            notes += "Fragment settings were not applied"
        }
        if (f.child("mux").flag("enabled")) notes += "Xray mux is not supported and was ignored"
        val settings = f.child("settings")

        if (protocol == "wireguard") {
            val peer = settings.items("peers").singleOrNull()
                ?: throw IllegalArgumentException("WireGuard must have exactly one peer")
            val endpoint = LinkUrlParser.splitHostPort(peer.str("endpoint").orEmpty())
            return Links.build(
                "wireguard", settings.str("secretKey"), null, endpoint?.first, endpoint?.second?.toString(),
                mapOf(
                    "publickey" to peer.str("publicKey"), "presharedkey" to peer.str("preSharedKey"),
                    "address" to settings.list("address").joinToString(","),
                    "allowedips" to peer.list("allowedIPs").joinToString(","), "keepalive" to peer.str("keepAlive"),
                    "mtu" to settings.str("mtu"), "reserved" to settings.list("reserved").joinToString(","),
                ),
                name,
            )
        }

        // Older files nest the server under vnext or servers; newer ones write it directly in settings.
        val nested = settings.items("vnext").ifEmpty { settings.items("servers") }
        require(nested.size <= 1) { "Several servers in one outbound are not supported" }
        val server = nested.firstOrNull() ?: settings
        val user = server.items("users").firstOrNull() ?: server
        val host = server.str("address")
        val port = server.str("port")
        user.raw("level")
        user.raw("email")

        return when (protocol) {
            "vless" -> Links.build(
                "vless", user.str("id"), null, host, port,
                query(stream) + mapOf("flow" to user.str("flow"), "encryption" to user.str("encryption")), name,
            )
            "trojan" -> Links.build("trojan", server.str("password"), null, host, port, query(stream), name)
            "vmess" -> {
                val q = query(stream)
                require(q["security"] != "reality") { "VMess with Reality is not supported" }
                Links.vmess(
                    mapOf(
                        "ps" to name, "add" to host, "port" to port, "id" to user.str("id"), "aid" to user.str("alterId"),
                        "scy" to user.str("security"), "net" to q["type"], "tls" to if (q["security"] == "tls") "tls" else null,
                        "sni" to q["sni"], "alpn" to q["alpn"], "fp" to q["fp"], "host" to q["host"],
                        "path" to (q["serviceName"] ?: q["path"]), "type" to (q["mode"] ?: q["headerType"]), "insecure" to q["insecure"],
                        "extra" to q["extra"],
                    ),
                )
            }
            "shadowsocks" -> {
                require(stream.str("network") in listOf(null, "tcp", "raw") && stream.str("security") in listOf(null, "none")) {
                    "Shadowsocks over an Xray transport or TLS is not supported"
                }
                Links.build(
                    "ss", server.str("method"), server.str("password").orEmpty(), host, port,
                    mapOf("uot" to if (server.flag("uot")) "1" else null), name,
                )
            }
            "socks" -> {
                require(stream.str("security") in listOf(null, "none")) { "SOCKS over TLS is not supported by sing-box" }
                Links.build("socks", user.str("user"), user.str("pass"), host, port, emptyMap(), name)
            }
            "http" -> {
                val q = query(stream)
                val secure = q["security"] == "tls"
                val extra = if (secure) q.filterKeys { it in setOf("sni", "alpn", "fp", "insecure") } else emptyMap()
                Links.build(if (secure) "https" else "http", user.str("user"), user.str("pass"), host, port, extra, name)
            }
            else -> throw IllegalArgumentException("Xray protocol \"$protocol\" is not supported")
        }
    }

    private fun query(stream: Fields): Map<String, String?> {
        val q = linkedMapOf<String, String?>()
        val security = stream.str("security") ?: "none"
        q["security"] = security
        val tls = stream.child(if (security == "reality") "realitySettings" else "tlsSettings")
        q["sni"] = tls.str("serverName")
        q["alpn"] = tls.list("alpn").joinToString(",")
        q["fp"] = tls.str("fingerprint")
        if (tls.flag("allowInsecure")) q["insecure"] = "1"
        if (security == "reality") {
            q["pbk"] = tls.str("publicKey", "password")
            q["sid"] = tls.str("shortId")
            q["spx"] = tls.str("spiderX")
        }
        var network = stream.str("network", "method") ?: "tcp"
        if (network == "raw") network = "tcp"
        q["type"] = network
        when (network) {
            "tcp" -> {
                val raw = stream.child(if (stream.raw("rawSettings") != null) "rawSettings" else "tcpSettings")
                q["headerType"] = raw.child("header").str("type")
            }
            "ws", "httpupgrade", "http", "h2" -> {
                val key = when (network) {
                    "ws" -> "wsSettings"
                    "httpupgrade" -> "httpupgradeSettings"
                    else -> "httpSettings"
                }
                val t = stream.child(key)
                q["path"] = t.str("path")
                q["host"] = t.list("host").firstOrNull() ?: t.child("headers").str("Host", "host")
            }
            "xhttp", "splithttp" -> {
                val key = if (stream.raw("xhttpSettings") != null) "xhttpSettings" else "splithttpSettings"
                val t = stream.child(key)
                q["path"] = t.str("path")
                q["host"] = t.str("host") ?: t.child("headers").str("Host", "host")
                q["mode"] = t.str("mode")
                q["extra"] = t.raw("extra")?.let { MiniJson.write(it) }
            }
            "grpc" -> {
                val grpc = stream.child("grpcSettings")
                q["serviceName"] = grpc.str("serviceName")
            }
        }
        return q
    }
}
