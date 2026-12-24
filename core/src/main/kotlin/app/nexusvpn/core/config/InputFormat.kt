package app.nexusvpn.core.config

enum class InputFormat { EMPTY, SHARE_LINKS, SING_BOX_JSON, XRAY_JSON, OTHER_JSON, INVALID_JSON, CLASH_YAML, WIREGUARD_CONF, SURGE, QUANTUMULT_X }

/** Decides what kind of document was pasted, scanned, opened or downloaded. */
object FormatDetector {
    /** [text] is the document to read: the input itself, or its content when the input was base64-wrapped. */
    data class Detected(val format: InputFormat, val text: String)

    fun detect(input: String): Detected {
        val text = input.trim().removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return Detected(InputFormat.EMPTY, text)
        val direct = classify(text)
        if (direct != InputFormat.SHARE_LINKS || text.contains("://")) return Detected(direct, text)
        val decoded = Base64Lite.decodeToString(text.filter { !it.isWhitespace() })?.trim()
        if (!decoded.isNullOrEmpty()) {
            val inner = classify(decoded)
            if (inner != InputFormat.SHARE_LINKS) return Detected(inner, decoded)
        }
        return Detected(InputFormat.SHARE_LINKS, text)
    }

    /** Why a recognised format cannot be imported, or null for the formats that can. */
    fun problem(format: InputFormat): String? = when (format) {
        InputFormat.EMPTY -> "Nothing to import"
        InputFormat.OTHER_JSON -> "This JSON is not a supported configuration (it has no outbounds or proxies)"
        InputFormat.INVALID_JSON -> "The JSON is not valid"
        else -> null
    }

    private val CLASH = Regex("""(?m)^(proxies|proxy-providers):""")
    private val WIREGUARD = Regex("""(?mi)^\s*\[Interface\]\s*$""")

    private val SURGE = Regex("""(?mi)^\s*(\[Proxy]\s*$|[^=\n\[]+=\s*(ss|vmess|trojan|https?|socks5|ssh|hysteria2|tuic|tuic-v5|anytls|snell)\s*,\s*[^,\n]+,\s*\d+)""")
    private val QUANTUMULT = Regex("""(?mi)^\s*(\[server_local]\s*$|(shadowsocks|vmess|vless|trojan|http|socks5|anytls)\s*=\s*[^,\n=]+:\d+\s*,)""")

    private fun classify(text: String): InputFormat = when {
        WIREGUARD.containsMatchIn(text) -> InputFormat.WIREGUARD_CONF
        !text.startsWith("{") && QUANTUMULT.containsMatchIn(text) -> InputFormat.QUANTUMULT_X
        !text.startsWith("{") && SURGE.containsMatchIn(text) -> InputFormat.SURGE
        text.startsWith("{") || text.startsWith("[") -> classifyJson(text)
        CLASH.containsMatchIn(text) -> InputFormat.CLASH_YAML
        else -> InputFormat.SHARE_LINKS
    }

    private fun classifyJson(text: String): InputFormat {
        val value = try {
            JsonReader.parse(text)
        } catch (e: IllegalArgumentException) {
            return InputFormat.INVALID_JSON
        }
        // Some Xray subscriptions are a list of complete configurations.
        val roots = (if (value is List<*>) value else listOf(value)).filterIsInstance<Map<*, *>>()
        val root = roots.firstOrNull() ?: return InputFormat.OTHER_JSON
        if (root["proxies"] is List<*>) return InputFormat.CLASH_YAML
        fun objects(key: String) = (root[key] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        // Xray names the protocol of an inbound or outbound "protocol"; sing-box names it "type".
        if ((objects("outbounds") + objects("inbounds")).any { "protocol" in it && "type" !in it }) return InputFormat.XRAY_JSON
        if (value is List<*>) return InputFormat.OTHER_JSON
        val isSingBox = (objects("outbounds") + objects("endpoints")).any { "type" in it }
        return if (isSingBox) InputFormat.SING_BOX_JSON else InputFormat.OTHER_JSON
    }
}
