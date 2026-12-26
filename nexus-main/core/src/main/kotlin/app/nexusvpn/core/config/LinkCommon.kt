package app.nexusvpn.core.config

internal fun checkedPort(port: Int?, label: String): Int {
    val p = requireNotNull(port) { "The $label link has no port" }
    require(p in 1..65535) { "The $label link has an invalid port" }
    return p
}

internal fun tlsBlock(q: Map<String, String>, defaultSecurity: String, warnings: MutableList<String>): Map<String, Any?>? {
    val security = (q["security"] ?: defaultSecurity).lowercase().ifEmpty { "none" }
    if (security == "none") return null
    require(security == "tls" || security == "reality") { "Security \"$security\" is not supported yet" }
    val tls = linkedMapOf<String, Any?>("enabled" to true)
    val transportType = (q["type"] ?: "tcp").lowercase()
    val httpLike = transportType == "ws" || transportType == "httpupgrade" || transportType == "http" || transportType == "h2"
    // Like other clients, fall back to the Host header for the TLS server name when the link has no sni.
    val serverName = (q["sni"] ?: q["peer"])?.takeIf { it.isNotEmpty() }
        ?: q["host"]?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() && httpLike }
    if (serverName != null) tls["server_name"] = serverName
    var alpn = q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    // WebSocket and HTTP upgrade only work over HTTP/1.1. Offering h2 makes the server pick it and the tunnel carries no data.
    if (alpn != null && (transportType == "ws" || transportType == "httpupgrade")) alpn = alpn.filter { it != "h2" }
    if (!alpn.isNullOrEmpty()) tls["alpn"] = alpn
    val fp = q["fp"]?.takeIf { it.isNotEmpty() && it != "none" }
    if (security == "reality" || fp != null) {
        tls["utls"] = linkedMapOf<String, Any?>("enabled" to true, "fingerprint" to (fp ?: "chrome"))
    }
    val insecure = q["allowInsecure"] == "1" || q["allowInsecure"] == "true" || q["insecure"] == "1" || q["insecure"] == "true"
    if (insecure) {
        tls["insecure"] = true
        warnings += "This link disables certificate verification (allowInsecure)"
    }
    if (security == "reality") {
        val pbk = q["pbk"].orEmpty()
        require(pbk.isNotEmpty()) { "The Reality link has no public key (pbk)" }
        require(Base64Lite.decode(pbk)?.size == 32) { "The Reality public key (pbk) is invalid" }
        tls["reality"] = linkedMapOf<String, Any?>(
            "enabled" to true,
            "public_key" to pbk,
            "short_id" to (q["sid"] ?: ""),
        )
        if (!q["spx"].isNullOrEmpty()) warnings += "spiderX (spx) is not used by sing-box and was ignored"
    }
    return tls
}

internal fun transportBlock(q: Map<String, String>): Map<String, Any?>? {
    val type = (q["type"] ?: "tcp").lowercase().ifEmpty { "tcp" }
    val host = q["host"]?.takeIf { it.isNotEmpty() }
    val path = q["path"]?.takeIf { it.isNotEmpty() } ?: "/"
    return when (type) {
        "tcp", "raw" -> {
            val header = q["headerType"]
            require(header.isNullOrEmpty() || header == "none") { "TCP HTTP header obfuscation is not supported yet" }
            null
        }
        "ws" -> linkedMapOf<String, Any?>("type" to "ws", "path" to path).also {
            if (host != null) it["headers"] = linkedMapOf<String, Any?>("Host" to host)
        }
        "grpc" -> linkedMapOf<String, Any?>("type" to "grpc", "service_name" to (q["serviceName"] ?: ""))
        "httpupgrade" -> linkedMapOf<String, Any?>("type" to "httpupgrade", "path" to path).also {
            if (host != null) it["host"] = host
        }
        "http", "h2" -> linkedMapOf<String, Any?>("type" to "http", "path" to path).also {
            if (host != null) it["host"] = listOf(host)
        }
        "kcp", "mkcp" -> throw IllegalArgumentException("mKCP is an Xray transport that sing-box does not have")
        "xhttp", "splithttp" -> linkedMapOf<String, Any?>("type" to "xhttp", "path" to path).also {
            if (host != null) it["host"] = host
            q["mode"]?.takeIf { m -> m.isNotEmpty() }?.let { m -> it["mode"] = m }
            q["extra"]?.takeIf { e -> e.isNotEmpty() }?.let { e ->
                it["extra"] = JsonReader.parse(e) as? Map<*, *> ?: throw IllegalArgumentException("The XHTTP extra settings are not valid")
            }
        }
        else -> throw IllegalArgumentException("Transport \"$type\" is not supported yet")
    }
}

/** Reports link parameters that have no effect, so nothing disappears without the user knowing. */
internal fun warnIgnored(q: Map<String, String>, known: Set<String>, warnings: MutableList<String>) {
    val ignored = q.filter { (key, value) ->
        value.isNotEmpty() && key !in known && !(key == "mode" && (value == "gun" || value == "auto"))
    }.keys
    if (ignored.isNotEmpty()) warnings += "Ignored link settings: " + ignored.joinToString(", ")
}

internal val TLS_TRANSPORT_PARAMS = setOf(
    "security", "type", "sni", "peer", "host", "path", "serviceName", "headerType",
    "alpn", "fp", "allowInsecure", "insecure", "pbk", "sid", "spx",
)

/** The first of [keys] that has a value. */
internal fun Map<String, String>.first(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> this[key]?.takeIf { it.isNotEmpty() } }

internal fun Map<String, String>.flag(vararg keys: String): Boolean = first(*keys).let { it == "1" || it == "true" }

internal val QUIC_TLS_PARAMS = setOf("alpn", "insecure", "allowInsecure", "allow_insecure", "disable_sni")

/** TLS for QUIC protocols. uTLS and Reality do not apply to QUIC, so they are never set here. */
internal fun quicTls(q: Map<String, String>, warnings: MutableList<String>, serverName: String?): Map<String, Any?> {
    val tls = linkedMapOf<String, Any?>("enabled" to true)
    if (serverName != null) tls["server_name"] = serverName
    val alpn = q["alpn"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    if (!alpn.isNullOrEmpty()) tls["alpn"] = alpn
    if (q.flag("disable_sni")) tls["disable_sni"] = true
    if (q.flag("insecure", "allowInsecure", "allow_insecure")) {
        tls["insecure"] = true
        warnings += "This link disables certificate verification (insecure)"
    }
    return tls
}
