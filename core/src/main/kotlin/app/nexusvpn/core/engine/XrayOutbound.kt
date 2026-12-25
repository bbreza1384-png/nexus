package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings

/**
 * Translates one stored server (the sing-box outbound dialect) into an Xray outbound.
 * Every field is either translated or rejected; nothing is dropped. Messages name fields, never values.
 */
internal object XrayOutbound {

    class Result(val outbound: LinkedHashMap<String, Any?>, val server: String)

    private val VMESS_SECURITY = setOf("auto", "aes-128-gcm", "chacha20-poly1305", "none", "zero")
    private val SS_METHODS = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
    )
    private val FINGERPRINTS = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized",
    )
    private val COMMON = setOf("type", "tag", "server", "server_port")

    fun translate(source: Map<String, Any?>): Result {
        val type = text(source, "type") ?: invalid("The saved server has no protocol.")
        val server = text(source, "server") ?: invalid("The saved server has no address.")
        val port = (source["server_port"] as? Number)?.toInt()?.takeIf { it in 1..65535 }
            ?: invalid("The saved server has no valid port.")
        val settings = linkedMapOf<String, Any?>("address" to server, "port" to port)

        when (type) {
            "vless" -> {
                only(source, COMMON + setOf("uuid", "flow", "encryption", "packet_encoding", "tls", "transport"))
                settings["id"] = required(source, "uuid")
                settings["encryption"] = text(source, "encryption") ?: "none"
                text(source, "flow")?.let {
                    if (it != "xtls-rprx-vision") unsupported("this VLESS flow is not supported")
                    settings["flow"] = it
                }
                udpEncoding(source)
            }
            "vmess" -> {
                only(source, COMMON + setOf("uuid", "security", "alter_id", "packet_encoding", "tls", "transport"))
                settings["id"] = required(source, "uuid")
                if (((source["alter_id"] as? Number)?.toInt() ?: 0) != 0) {
                    unsupported("legacy VMess (alterId above 0) is not supported")
                }
                val security = text(source, "security") ?: "auto"
                if (security !in VMESS_SECURITY) unsupported("this VMess security method is not supported")
                settings["security"] = security
                udpEncoding(source)
            }
            "trojan" -> {
                only(source, COMMON + setOf("password", "tls", "transport"))
                settings["password"] = required(source, "password")
            }
            "shadowsocks" -> {
                // plugin, udp_over_tcp, detour and network are absent here, so they are rejected by name.
                only(source, COMMON + setOf("method", "password"))
                val method = required(source, "method")
                if (method !in SS_METHODS) unsupported("this Shadowsocks cipher is not supported")
                settings["method"] = method
                settings["password"] = required(source, "password")
            }
            "socks" -> {
                only(source, COMMON + setOf("version", "username", "password"))
                if ((source["version"]?.toString() ?: "5") != "5") unsupported("only SOCKS5 is supported")
                credentials(source, settings)
            }
            "http" -> {
                only(source, COMMON + setOf("username", "password", "tls"))
                credentials(source, settings)
            }
            else -> unsupported("this protocol is not supported")
        }

        val stream = stream(source, type, server, settings["flow"] != null)
        val outbound = linkedMapOf<String, Any?>(
            "tag" to "proxy",
            "protocol" to type,
            "settings" to settings,
            "streamSettings" to stream,
        )
        return Result(outbound, server)
    }

    private fun credentials(source: Map<String, Any?>, settings: MutableMap<String, Any?>) {
        val user = text(source, "username")
        val pass = text(source, "password")
        if (user == null && pass != null) unsupported("a password without a user name is not supported")
        if (user != null) {
            settings["user"] = user
            settings["pass"] = pass.orEmpty()
        }
    }

    private fun udpEncoding(source: Map<String, Any?>) {
        val encoding = text(source, "packet_encoding")
        if (encoding != null && encoding != "xudp") unsupported("this UDP packet encoding is not supported")
    }

    private fun stream(
        source: Map<String, Any?>,
        protocol: String,
        server: String,
        vision: Boolean,
    ): LinkedHashMap<String, Any?> {
        val stream = linkedMapOf<String, Any?>("network" to "raw", "security" to "none")

        val transport = block(source, "transport")
        if (transport != null) {
            when (text(transport, "type")) {
                "ws" -> {
                    only(transport, setOf("type", "path", "headers", "max_early_data", "early_data_header_name"), "transport.")
                    stream["network"] = "ws"
                    stream["wsSettings"] = webSocket(transport)
                }
                "grpc" -> {
                    only(transport, setOf("type", "service_name"), "transport.")
                    stream["network"] = "grpc"
                    stream["grpcSettings"] = linkedMapOf<String, Any?>("serviceName" to (text(transport, "service_name") ?: ""))
                }
                "httpupgrade" -> {
                    only(transport, setOf("type", "path", "host", "headers"), "transport.")
                    stream["network"] = "httpupgrade"
                    val upgrade = linkedMapOf<String, Any?>("path" to (text(transport, "path") ?: "/"))
                    val headers = headers(transport)
                    val host = text(transport, "host") ?: headers.remove("Host")
                    if (host != null) upgrade["host"] = host
                    if (headers.isNotEmpty()) upgrade["headers"] = headers
                    stream["httpupgradeSettings"] = upgrade
                }
                "xhttp" -> {
                    only(transport, setOf("type", "path", "host", "mode", "extra"), "transport.")
                    stream["network"] = "xhttp"
                    stream["xhttpSettings"] = LinkedHashMap<String, Any?>(transport).also { it.remove("type") }
                }
                else -> unsupported("this transport is not supported")
            }
        }

        val tls = block(source, "tls")?.takeIf { it["enabled"] == true }
        if (tls != null) {
            only(tls, setOf("enabled", "server_name", "alpn", "utls", "reality", "insecure"), "tls.")
            if (tls["insecure"] == true) {
                unsupported("Xray no longer allows certificate verification to be turned off (allowInsecure)")
            }
            val name = text(tls, "server_name") ?: server
            val utls = block(tls, "utls")?.takeIf { it["enabled"] == true }
            val fingerprint = utls?.let { text(it, "fingerprint") ?: "chrome" }
            if (fingerprint != null && fingerprint !in FINGERPRINTS) unsupported("this TLS fingerprint is not supported")
            val reality = block(tls, "reality")?.takeIf { it["enabled"] == true }
            if (reality != null) {
                only(reality, setOf("enabled", "public_key", "short_id"), "tls.reality.")
                if (stream["network"] !in setOf("raw", "grpc", "xhttp")) {
                    unsupported("REALITY cannot be used with this transport")
                }
                stream["security"] = "reality"
                stream["realitySettings"] = linkedMapOf<String, Any?>(
                    "serverName" to name,
                    "fingerprint" to (fingerprint ?: "chrome"),
                    "publicKey" to required(reality, "public_key"),
                    "shortId" to (text(reality, "short_id") ?: ""),
                )
            } else {
                stream["security"] = "tls"
                val settings = linkedMapOf<String, Any?>("serverName" to name)
                val alpn = when (val value = tls["alpn"]) {
                    null -> emptyList()
                    is String -> listOf(value)
                    is List<*> -> value.map { it.toString() }
                    else -> invalid("The saved TLS settings are damaged.")
                }
                // WebSocket is HTTP/1.1: offering h2 makes the server pick it and the upgrade fails.
                if (alpn.isNotEmpty() && stream["network"] != "ws" && stream["network"] != "httpupgrade") settings["alpn"] = alpn
                if (fingerprint != null) settings["fingerprint"] = fingerprint
                stream["tlsSettings"] = settings
            }
        }

        if (vision && (stream["network"] != "raw" || stream["security"] == "none")) {
            unsupported("the VLESS Vision flow needs TLS or REALITY over plain TCP")
        }
        // Xray refuses these to public servers; saying so here gives a readable error before native startup.
        if ((protocol == "vless" || protocol == "trojan") && stream["security"] == "none" && source["encryption"] == null && !isLocal(server)) {
            unsupported("Xray does not allow this protocol without TLS to a public server")
        }
        return stream
    }

    private fun webSocket(transport: Map<String, Any?>): LinkedHashMap<String, Any?> {
        var path = text(transport, "path") ?: "/"
        val early = (transport["max_early_data"] as? Number)?.toInt() ?: 0
        val earlyHeader = text(transport, "early_data_header_name")
        if (early > 0) {
            if (earlyHeader != "Sec-WebSocket-Protocol") unsupported("this kind of WebSocket early data is not supported")
            // Xray reads the early data size from the path.
            path += (if ('?' in path) "&" else "?") + "ed=" + early
        } else if (earlyHeader != null) {
            unsupported("this kind of WebSocket early data is not supported")
        }
        val result = linkedMapOf<String, Any?>("path" to path)
        val headers = headers(transport)
        headers.remove("Host")?.let { result["host"] = it }
        if (headers.isNotEmpty()) result["headers"] = headers
        return result
    }

    private fun headers(transport: Map<String, Any?>): LinkedHashMap<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((key, value) in block(transport, "headers").orEmpty()) {
            val single = if (value is List<*>) value.singleOrNull() else value
            val name = if (key.equals("host", ignoreCase = true)) "Host" else key
            result[name] = single as? String ?: unsupported("headers with several values are not supported")
        }
        return result
    }

    private fun isLocal(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost") return true
        if (!AppSettings.isValidDns(h)) return false
        if (':' in h) return h == "::1" || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80:")
        val p = h.split('.').map { it.toInt() }
        return p[0] == 10 || p[0] == 127 || (p[0] == 172 && p[1] in 16..31) ||
            (p[0] == 192 && p[1] == 168) || (p[0] == 169 && p[1] == 254)
    }

    @Suppress("UNCHECKED_CAST")
    private fun block(map: Map<String, Any?>, key: String): Map<String, Any?>? {
        val value = map[key] ?: return null
        return value as? Map<String, Any?> ?: invalid("The saved server is damaged.")
    }

    private fun text(map: Map<String, Any?>, key: String): String? {
        val value = map[key] ?: return null
        return (value as? String ?: invalid("The saved server is damaged.")).takeIf { it.isNotEmpty() }
    }

    private fun required(map: Map<String, Any?>, key: String): String =
        text(map, key) ?: invalid("The saved server has no \"$key\".")

    private fun only(map: Map<String, Any?>, known: Set<String>, prefix: String = "") {
        val extra = map.keys - known
        if (extra.isNotEmpty()) {
            unsupported("these settings cannot be used with Xray: " + extra.joinToString { prefix + it })
        }
    }

    private fun unsupported(reason: String): Nothing = throw EngineError.Unsupported(EngineType.XRAY, reason)

    private fun invalid(message: String): Nothing = throw EngineError.InvalidConfiguration(message)
}
