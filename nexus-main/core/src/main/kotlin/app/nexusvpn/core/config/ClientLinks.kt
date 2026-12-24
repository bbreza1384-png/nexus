package app.nexusvpn.core.config

/**
 * The Shadowrocket form of vmess and vless links, scheme://base64(method:id@host:port)?remarks=..&obfs=..,
 * rewritten in the standard terms. Returns null for any other link.
 */
internal object ShadowrocketLink {
    data class Parts(val id: String, val method: String, val host: String, val port: Int, val name: String?, val query: Map<String, String>)

    fun read(link: String): Parts? {
        val body = link.substringAfter("://").substringBefore('#')
        val encoded = body.substringBefore('?').trimEnd('/')
        if ('@' in encoded || '?' !in body) return null
        val decoded = Base64Lite.decodeToString(LinkUrlParser.percentDecode(encoded)) ?: return null
        val at = decoded.lastIndexOf('@')
        if (at < 0) return null
        val hp = LinkUrlParser.splitHostPort(decoded.substring(at + 1)) ?: return null
        val port = hp.second ?: return null
        val raw = LinkUrlParser.parse("x://h:1?" + body.substringAfter('?'))?.query ?: return null
        val q = linkedMapOf<String, String>()
        val obfs = raw["obfs"].orEmpty()
        q["type"] = when (obfs) {
            "websocket" -> "ws"
            "", "none" -> "tcp"
            else -> obfs
        }
        if (obfs == "http") {
            q["type"] = "tcp"
            q["headerType"] = "http"
        }
        raw["obfsParam"]?.takeIf { it.isNotEmpty() }?.let { param ->
            val json = if (param.startsWith("{")) runCatching { JsonReader.parse(param) as? Map<*, *> }.getOrNull() else null
            q["host"] = json?.get("Host")?.toString() ?: param
        }
        raw["path"]?.let {
            q["path"] = it
            if (obfs == "grpc") q["serviceName"] = it
        }
        val publicKey = raw["pbk"].orEmpty()
        q["security"] = if (publicKey.isNotEmpty()) "reality" else if (raw["tls"] == "1") "tls" else "none"
        if (publicKey.isNotEmpty()) q["pbk"] = publicKey
        raw["sid"]?.let { q["sid"] = it }
        (raw["peer"] ?: raw["sni"])?.let { q["sni"] = it }
        raw["alpn"]?.let { q["alpn"] = it }
        raw["fp"]?.let { q["fp"] = it }
        if (raw["allowInsecure"] == "1") q["insecure"] = "1"
        if (raw["xtls"] == "2") q["flow"] = "xtls-rprx-vision"
        raw["alterId"]?.let { q["aid"] = it }
        val userInfo = decoded.substring(0, at)
        return Parts(userInfo.substringAfter(':'), userInfo.substringBefore(':', "auto"), hp.first, port, raw["remarks"], q)
    }
}
