package app.nexusvpn.core.config

/** Turns a stored outbound back into a share link that [ProxyLinkParser] understands. */
object ShareLink {

    /** Returns null when the outbound type has no link format. */
    fun of(name: String, outbound: Map<*, *>): String? {
        val server = outbound["server"]?.toString() ?: return null
        val port = outbound["server_port"]?.toString() ?: return null
        val address = (if (':' in server) "[$server]" else server) + ":" + port
        val fragment = "#" + encode(name)
        return when (outbound["type"]) {
            "vless" -> {
                val q = linkedMapOf("encryption" to "none")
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
            else -> null
        }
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
        return "vmess://" + base64(MiniJson.write(json))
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
    }

    private fun str(o: Map<*, *>, key: String) = o[key]?.toString().orEmpty()

    private fun query(q: Map<String, String>) =
        if (q.isEmpty()) "" else "?" + q.entries.joinToString("&") { it.key + "=" + encode(it.value) }

    private fun encode(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
            else append('%').append("%02X".format(b.toInt() and 0xFF))
        }
    }

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun base64(text: String): String {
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
