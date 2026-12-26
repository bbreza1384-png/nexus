package app.nexusvpn.core.config

/** Turns a stored outbound back into a share link that [ProxyLinkParser] understands. */
object ShareLink {

    /** Like [of] for a stored profile. Returns null for a chain that has no link form. */
    fun of(name: String, profile: StoredProfile): String? {
        if (profile.detours.isEmpty()) return of(name, profile.outbound)
        val main = profile.outbound
        val wrapper = profile.detours.singleOrNull() ?: return null
        if (main["type"] != "shadowsocks" || wrapper["type"] != "shadowtls") return null
        val server = wrapper["server"]?.toString() ?: return null
        val port = wrapper["server_port"]?.toString() ?: return null
        val tls = wrapper["tls"] as? Map<*, *> ?: return null
        val host = tls["server_name"]?.toString() ?: return null
        val password = wrapper["password"]?.toString()
        // ';' separates plugin options, so such a value cannot be written.
        if (';' in host || password?.contains(';') == true) return null
        val options = mutableListOf("shadow-tls", "host=$host")
        password?.let { options += "password=$it" }
        options += "version=" + wrapper["version"]
        (tls["utls"] as? Map<*, *>)?.get("fingerprint")?.let { options += "fingerprint=$it" }
        val address = (if (':' in server) "[$server]" else server) + ":" + port
        val user = base64(str(main, "method") + ":" + str(main, "password"))
        val uot = if (main["udp_over_tcp"] == true) "&uot=1" else ""
        return "ss://$user@$address/?plugin=" + encode(options.joinToString(";")) + uot + "#" + encode(name)
    }

    /** Returns null when the outbound type has no link format. */
    fun of(name: String, outbound: Map<*, *>): String? {
        if (outbound["type"] == "wireguard") return wireGuard(name, outbound)
        val server = outbound["server"]?.toString() ?: return null
        val port = outbound["server_port"]?.toString() ?: return null
        val address = (if (':' in server) "[$server]" else server) + ":" + port
        val fragment = "#" + encode(name)
        return when (outbound["type"]) {
            "vless" -> {
                // VLESS Encryption keys are part of the server: without them the link does not connect.
                val q = linkedMapOf("encryption" to (outbound["encryption"]?.toString() ?: "none"))
                outbound["flow"]?.let { q["flow"] = it.toString() }
                val encoding = outbound["packet_encoding"]?.toString()
                if (encoding != "xudp") q["packetEncoding"] = encoding ?: "none"
                tlsQuery(outbound, q)
                transportQuery(outbound, q)
                "vless://" + encode(str(outbound, "uuid")) + "@" + address + query(q) + fragment
            }
            "trojan" -> {
                val q = linkedMapOf<String, String>()
                tlsQuery(outbound, q)
                transportQuery(outbound, q)
                "trojan://" + encode(str(outbound, "password")) + "@" + address + query(q) + fragment
            }
            "shadowsocks" -> {
                val user = base64(str(outbound, "method") + ":" + str(outbound, "password"))
                val plugin = outbound["plugin"]?.toString()?.let { p ->
                    val opts = outbound["plugin_opts"]?.toString()
                    "/?plugin=" + encode(if (opts == null) p else "$p;$opts")
                } ?: ""
                "ss://$user@$address$plugin$fragment"
            }
            "hysteria2" -> {
                val q = linkedMapOf<String, String>()
                val tls = outbound["tls"] as? Map<*, *>
                tls?.get("server_name")?.let { q["sni"] = it.toString() }
                (tls?.get("alpn") as? List<*>)?.let { q["alpn"] = it.joinToString(",") }
                if (tls?.get("insecure") == true) q["insecure"] = "1"
                if (tls?.get("disable_sni") == true) q["disable_sni"] = "1"
                mport(outbound)?.let { q["mport"] = it }
                (outbound["obfs"] as? Map<*, *>)?.let {
                    q["obfs"] = it["type"].toString()
                    q["obfs-password"] = it["password"].toString()
                }
                "hysteria2://" + encode(str(outbound, "password")) + "@" + address + query(q) + fragment
            }
            "socks" -> {
                val user = outbound["username"]?.toString()
                val password = outbound["password"]?.toString()
                val auth = when {
                    user == null -> ""
                    password == null -> encode(user) + "@"
                    else -> base64("$user:$password") + "@"
                }
                "socks://$auth$address$fragment"
            }
            "vmess" -> vmess(name, server, port, outbound)
            "tuic" -> {
                val q = linkedMapOf<String, String>()
                outbound["congestion_control"]?.let { q["congestion_control"] = it.toString() }
                outbound["udp_relay_mode"]?.let { q["udp_relay_mode"] = it.toString() }
                if (outbound["zero_rtt_handshake"] == true) q["reduce_rtt"] = "1"
                quicTlsQuery(outbound, q, "sni")
                "tuic://" + encode(str(outbound, "uuid")) + ":" + encode(str(outbound, "password")) + "@" + address + query(q) + fragment
            }
            "hysteria" -> {
                val q = linkedMapOf<String, String>()
                mport(outbound)?.let { q["mport"] = it }
                q["upmbps"] = str(outbound, "up_mbps")
                q["downmbps"] = str(outbound, "down_mbps")
                outbound["auth_str"]?.let { q["auth"] = it.toString() }
                outbound["obfs"]?.let {
                    q["obfs"] = "xplus"
                    q["obfsParam"] = it.toString()
                }
                quicTlsQuery(outbound, q, "peer")
                "hysteria://" + address + query(q) + fragment
            }
            "http" -> {
                val user = outbound["username"]?.toString()
                val password = outbound["password"]?.toString()
                val auth = when {
                    user == null -> ""
                    password == null -> encode(user) + "@"
                    else -> encode(user) + ":" + encode(password) + "@"
                }
                val q = linkedMapOf<String, String>()
                val secure = outbound["tls"] != null
                if (secure) {
                    tlsQuery(outbound, q)
                    q.remove("security")
                }
                (if (secure) "https://" else "http://") + auth + address + query(q) + fragment
            }
            "ssh" -> {
                val password = outbound["password"]?.toString()
                val auth = encode(str(outbound, "user")) + (password?.let { ":" + encode(it) } ?: "") + "@"
                fun joined(v: Any?) = if (v is List<*>) v.joinToString(",") else v?.toString()
                val q = linkedMapOf<String, String>()
                joined(outbound["private_key"])?.let { q["private_key"] = it }
                outbound["private_key_passphrase"]?.let { q["private_key_passphrase"] = it.toString() }
                joined(outbound["host_key"])?.let { q["host_key"] = it }
                joined(outbound["host_key_algorithms"])?.let { q["host_key_algorithms"] = it }
                outbound["client_version"]?.let { q["client_version"] = it.toString() }
                "ssh://" + auth + address + query(q) + fragment
            }
            "anytls" -> {
                val q = linkedMapOf<String, String>()
                tlsQuery(outbound, q)
                "anytls://" + encode(str(outbound, "password")) + "@" + address + query(q) + fragment
            }
            else -> null
        }
    }

    /** ["20000:30000", "443:443"] back to "20000-30000,443". */
    private fun mport(o: Map<*, *>): String? = (o["server_ports"] as? List<*>)?.joinToString(",") {
        val from = it.toString().substringBefore(':')
        val to = it.toString().substringAfter(':')
        if (from == to) from else "$from-$to"
    }

    private fun vmess(name: String, server: String, port: String, o: Map<*, *>): String {
        val json = linkedMapOf<String, Any?>(
            "v" to "2", "ps" to name, "add" to server, "port" to port,
            "id" to str(o, "uuid"), "aid" to (o["alter_id"]?.toString() ?: "0"),
            "scy" to (o["security"]?.toString() ?: "auto"),
        )
        val q = linkedMapOf<String, String>()
        tlsQuery(o, q)
        transportQuery(o, q)
        json["net"] = q["type"] ?: "tcp"
        json["tls"] = if (q["security"] == "none") "" else "tls"
        q["sni"]?.let { json["sni"] = it }
        q["alpn"]?.let { json["alpn"] = it }
        q["fp"]?.let { json["fp"] = it }
        q["allowInsecure"]?.let { json["allowInsecure"] = it }
        q["host"]?.let { json["host"] = it }
        (q["serviceName"] ?: q["path"])?.let { json["path"] = it }
        // The VMess form keeps the XHTTP mode in "type".
        q["mode"]?.let { json["type"] = it }
        q["extra"]?.let { json["extra"] = it }
        return "vmess://" + base64(MiniJson.write(json))
    }

    /** A link describes one peer. A configuration with several peers has no link form. */
    private fun wireGuard(name: String, o: Map<*, *>): String? {
        val peer = (o["peers"] as? List<*>)?.singleOrNull() as? Map<*, *> ?: return null
        val host = peer["address"]?.toString() ?: return null
        fun joined(v: Any?) = (v as? List<*>)?.joinToString(",")
        val q = linkedMapOf<String, String>()
        q["publickey"] = str(peer, "public_key")
        peer["pre_shared_key"]?.let { q["presharedkey"] = it.toString() }
        joined(o["address"])?.let { q["address"] = it }
        joined(peer["allowed_ips"])?.let { q["allowedips"] = it }
        o["mtu"]?.let { q["mtu"] = it.toString() }
        peer["persistent_keepalive_interval"]?.let { q["keepalive"] = it.toString() }
        joined(peer["reserved"])?.let { q["reserved"] = it }
        val address = (if (':' in host) "[$host]" else host) + ":" + peer["port"]
        return "wireguard://" + encode(str(o, "private_key")) + "@" + address + query(q) + "#" + encode(name)
    }

    private fun quicTlsQuery(o: Map<*, *>, q: MutableMap<String, String>, nameKey: String) {
        val tls = o["tls"] as? Map<*, *> ?: return
        tls["server_name"]?.let { q[nameKey] = it.toString() }
        (tls["alpn"] as? List<*>)?.let { q["alpn"] = it.joinToString(",") }
        if (tls["disable_sni"] == true) q["disable_sni"] = "1"
        if (tls["insecure"] == true) q["insecure"] = "1"
    }

    private fun tlsQuery(o: Map<*, *>, q: MutableMap<String, String>) {
        val tls = o["tls"] as? Map<*, *>
        if (tls == null) {
            q["security"] = "none"
            return
        }
        val reality = tls["reality"] as? Map<*, *>
        q["security"] = if (reality != null) "reality" else "tls"
        tls["server_name"]?.let { q["sni"] = it.toString() }
        (tls["alpn"] as? List<*>)?.let { q["alpn"] = it.joinToString(",") }
        (tls["utls"] as? Map<*, *>)?.get("fingerprint")?.let { q["fp"] = it.toString() }
        if (tls["insecure"] == true) q["allowInsecure"] = "1"
        reality?.get("public_key")?.let { q["pbk"] = it.toString() }
        reality?.get("short_id")?.toString()?.takeIf { it.isNotEmpty() }?.let { q["sid"] = it }
    }

    private fun transportQuery(o: Map<*, *>, q: MutableMap<String, String>) {
        val t = o["transport"] as? Map<*, *>
        if (t == null) {
            q["type"] = "tcp"
            return
        }
        q["type"] = t["type"].toString()
        t["path"]?.let { q["path"] = it.toString() }
        t["service_name"]?.let { q["serviceName"] = it.toString() }
        val host = (t["headers"] as? Map<*, *>)?.get("Host") ?: t["host"]
        val first = if (host is List<*>) host.firstOrNull() else host
        first?.let { q["host"] = it.toString() }
        // XHTTP only.
        t["mode"]?.let { q["mode"] = it.toString() }
        t["extra"]?.let { q["extra"] = MiniJson.write(it) }
    }

    private fun str(o: Map<*, *>, key: String) = o[key]?.toString().orEmpty()

    private fun query(q: Map<String, String>) =
        if (q.isEmpty()) "" else "?" + q.entries.joinToString("&") { it.key + "=" + encode(it.value) }

    private fun encode(s: String) = Links.encode(s)

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    internal fun base64(text: String): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 6) {
                bits -= 6
                out.append(ALPHABET[(buffer shr bits) and 63])
            }
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (6 - bits)) and 63])
        while (out.length % 4 != 0) out.append('=')
        return out.toString()
    }
}
