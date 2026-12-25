package app.nexusvpn.core.config

/** Clash and Clash Meta (mihomo): the "proxies" list. Rules and groups are not imported. */
internal object ClashParser : DocumentParser {
    override fun read(text: String): List<ImportItem> {
        val root = try {
            if (text.startsWith("{")) JsonReader.parse(text) else MiniYaml.parse(text)
        } catch (e: IllegalArgumentException) {
            return listOf(ImportItem.Failed("Clash", e.message ?: "The YAML is not valid"))
        } as? Map<*, *>
        val proxies = (root?.get("proxies") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        if (proxies.isEmpty()) {
            val why = if (root?.get("proxy-providers") != null) {
                "This file only points to provider links. Add those links as subscriptions"
            } else {
                "No servers found in the Clash configuration"
            }
            return listOf(ImportItem.Failed("Clash", why))
        }
        return proxies.map { map ->
            val f = Fields(map)
            val name = f.str("name").orEmpty()
            Links.item(name, { Links.ignored(f) }) { link(f, name) }
        }
    }

    private fun link(f: Fields, name: String): String {
        val type = f.str("type")?.lowercase().orEmpty()
        f.raw("udp")
        f.raw("tfo")
        // TLS is implied by some types, so the key counts as read for all of them.
        f.raw("tls")
        require(f.str("dialer-proxy") == null) { "Chained proxies (dialer-proxy) are not supported" }
        val server = f.str("server")
        val port = f.str("port")
        fun sni() = f.str("sni", "servername")
        fun insecure() = if (f.flag("skip-cert-verify")) "1" else null
        fun alpn() = f.list("alpn").joinToString(",")
        fun make(scheme: String, user: String?, password: String?, params: Map<String, String?>) =
            Links.build(scheme, user, password, server, port, params, name)
        fun quic(nameKey: String) = mapOf(
            nameKey to sni(), "insecure" to insecure(), "alpn" to alpn(),
            "disable_sni" to if (f.flag("disable-sni")) "1" else null,
        )

        return when (type) {
            "vless" -> {
                val encoding = f.str("packet-encoding") ?: if (f.flag("packet-addr")) "packetaddr" else null
                f.raw("xudp")
                make(
                    "vless", f.str("uuid"), null,
                    stream(f, if (f.flag("tls")) "tls" else "none") +
                        mapOf("flow" to f.str("flow"), "packetEncoding" to encoding, "encryption" to f.str("encryption")),
                )
            }
            "trojan" -> make("trojan", f.str("password"), null, stream(f, "tls"))
            "vmess" -> {
                val q = stream(f, if (f.flag("tls")) "tls" else "none")
                require(q["security"] != "reality") { "VMess with Reality is not supported" }
                Links.vmess(
                    mapOf(
                        "ps" to name, "add" to server, "port" to port, "id" to f.str("uuid"),
                        "aid" to f.str("alterId"), "scy" to f.str("cipher"), "net" to q["type"],
                        "tls" to if (q["security"] == "tls") "tls" else null, "sni" to q["sni"], "alpn" to q["alpn"],
                        "fp" to q["fp"], "host" to q["host"], "path" to (q["serviceName"] ?: q["path"]),
                        "type" to (q["mode"] ?: q["headerType"]), "insecure" to q["insecure"],
                    ),
                )
            }
            "ss" -> {
                val opts = f.child("plugin-opts")
                val fingerprint = f.str("client-fingerprint")
                val plugin = when (val p = f.str("plugin")) {
                    null -> null
                    "obfs" -> listOfNotNull(
                        "obfs-local", "obfs=" + (opts.str("mode") ?: "http"), opts.str("host")?.let { "obfs-host=$it" },
                    )
                    "v2ray-plugin" -> listOfNotNull(
                        "v2ray-plugin", "mode=" + (opts.str("mode") ?: "websocket"), if (opts.flag("tls")) "tls" else null,
                        opts.str("host")?.let { "host=$it" }, opts.str("path")?.let { "path=$it" },
                    )
                    "shadow-tls" -> listOfNotNull(
                        "shadow-tls", opts.str("host")?.let { "host=$it" }, opts.str("password")?.let { "password=$it" },
                        "version=" + (opts.str("version") ?: "2"), fingerprint?.let { "fingerprint=$it" },
                    )
                    else -> throw IllegalArgumentException("Shadowsocks plugin \"$p\" is not supported by sing-box")
                }?.joinToString(";")
                make(
                    "ss", f.str("cipher"), f.str("password").orEmpty(),
                    mapOf("plugin" to plugin, "uot" to if (f.flag("udp-over-tcp")) "1" else null),
                )
            }
            "ssr" -> {
                fun b64(s: String) = ShareLink.base64(s)
                "ssr://" + b64(
                    listOf(server, port, f.str("protocol"), f.str("cipher"), f.str("obfs"), b64(f.str("password").orEmpty()))
                        .joinToString(":") { it.orEmpty() } + "/?remarks=" + b64(name),
                )
            }
            "socks5" -> {
                require(!f.flag("tls")) { "SOCKS over TLS is not supported by sing-box" }
                make("socks", f.str("username"), f.str("password"), emptyMap())
            }
            "http" -> {
                val secure = f.flag("tls")
                val extra = if (secure) mapOf("sni" to sni(), "insecure" to insecure(), "fp" to f.str("client-fingerprint")) else emptyMap()
                make(if (secure) "https" else "http", f.str("username"), f.str("password"), extra)
            }
            "hysteria2" -> {
                require(f.str("obfs") == null || f.str("obfs-password") != null) { "No obfuscation password" }
                make(
                    "hysteria2", f.str("password", "auth"), null,
                    mapOf(
                        "sni" to sni(), "insecure" to insecure(), "alpn" to alpn(), "mport" to f.str("ports"),
                        "obfs" to f.str("obfs"), "obfs-password" to f.str("obfs-password"),
                    ),
                )
            }
            "hysteria" -> {
                // A bare number or "N Mbps". Other units are refused by leaving the speed empty.
                fun mbps(key: String) = f.str(key)?.trim()?.let { Regex("""^(\d+)\s*(?i:mbps)?$""").find(it)?.groupValues?.get(1) }
                val obfs = f.str("obfs")
                make(
                    "hysteria", null, null,
                    quic("peer") + mapOf(
                        "upmbps" to (mbps("up") ?: f.str("up-speed")), "downmbps" to (mbps("down") ?: f.str("down-speed")),
                        "auth" to f.str("auth-str", "auth_str"), "protocol" to f.str("protocol"), "mport" to f.str("ports"),
                        "obfs" to obfs?.let { "xplus" }, "obfsParam" to obfs,
                    ),
                )
            }
            "tuic" -> make(
                "tuic", f.str("uuid").orEmpty(), f.str("password").orEmpty(),
                quic("sni") + mapOf(
                    "congestion_control" to f.str("congestion-controller"), "udp_relay_mode" to f.str("udp-relay-mode"),
                    "reduce_rtt" to if (f.flag("reduce-rtt")) "1" else null,
                ),
            )
            "anytls" -> make(
                "anytls", f.str("password"), null,
                mapOf("sni" to sni(), "insecure" to insecure(), "alpn" to alpn(), "fp" to f.str("client-fingerprint")),
            )
            "ssh" -> make(
                "ssh", f.str("username"), f.str("password"),
                mapOf(
                    "private_key" to f.str("private-key"), "private_key_passphrase" to f.str("private-key-passphrase"),
                    "host_key" to f.list("host-key").joinToString(","),
                    "host_key_algorithms" to f.list("host-key-algorithms").joinToString(","),
                ),
            )
            "wireguard" -> {
                require(f.raw("amnezia-wg-option") == null) { "AmneziaWG is not supported by sing-box" }
                require(f.raw("peers") == null) { "A Clash WireGuard entry with several peers is not supported" }
                val reserved = f.raw("reserved").let { if (it is List<*>) it.joinToString(",") else it?.toString() }
                make(
                    "wireguard", f.str("private-key"), null,
                    mapOf(
                        "publickey" to f.str("public-key"), "presharedkey" to f.str("pre-shared-key", "preshared-key"),
                        "address" to listOfNotNull(f.str("ip"), f.str("ipv6")).joinToString(","),
                        "allowedips" to f.list("allowed-ips").joinToString(","), "reserved" to reserved,
                        "mtu" to f.str("mtu"), "keepalive" to f.str("persistent-keepalive"),
                    ),
                )
            }
            else -> throw IllegalArgumentException("Clash proxy type \"$type\" is not supported")
        }
    }

    /** TLS and transport settings in share link terms. */
    private fun stream(f: Fields, defaultSecurity: String): Map<String, String?> {
        val q = linkedMapOf<String, String?>()
        val reality = f.child("reality-opts")
        val publicKey = reality.str("public-key")
        q["security"] = if (publicKey != null) "reality" else defaultSecurity
        q["pbk"] = publicKey
        q["sid"] = reality.str("short-id")
        q["sni"] = f.str("sni", "servername")
        q["alpn"] = f.list("alpn").joinToString(",")
        q["fp"] = f.str("client-fingerprint")
        if (f.flag("skip-cert-verify")) q["insecure"] = "1"
        val network = f.str("network") ?: "tcp"
        q["type"] = network
        when (network) {
            "ws" -> {
                val ws = f.child("ws-opts")
                q["host"] = ws.child("headers").str("Host", "host")
                var path = ws.str("path") ?: "/"
                ws.str("max-early-data")?.takeIf { it != "0" }?.let {
                    path += (if ('?' in path) "&" else "?") + "ed=" + it
                    ws.raw("early-data-header-name")
                }
                q["path"] = path
                if (ws.flag("v2ray-http-upgrade")) q["type"] = "httpupgrade"
            }
            "xhttp" -> {
                val x = f.child("xhttp-opts")
                q["path"] = x.str("path")
                q["host"] = x.str("host") ?: x.child("headers").str("Host", "host")
                q["mode"] = x.str("mode")
            }
            "grpc" -> q["serviceName"] = f.child("grpc-opts").str("grpc-service-name")
            "h2" -> {
                val h2 = f.child("h2-opts")
                q["host"] = h2.list("host").firstOrNull()
                q["path"] = h2.str("path")
            }
            // Clash "http" is TCP with a fake HTTP header, not the HTTP/2 transport.
            "http" -> {
                q["type"] = "tcp"
                q["headerType"] = "http"
            }
        }
        return q
    }
}
