package app.nexusvpn.core.config

sealed interface ParseResult {
    data class Ok(val link: ParsedLink) : ParseResult
    data class Error(val message: String) : ParseResult
}

/** Converts one share link using the matching [LinkParser]. Unsupported features are reported, never silently dropped. */
object ProxyLinkParser {

    fun parse(text: String): ParseResult = try {
        val t = text.trim()
        val parser = LinkParsers.find(t)
        if (parser == null) {
            ParseResult.Error(
                "Unrecognised input. Paste vless://, vmess://, trojan://, ss://, hysteria2://, hysteria://, tuic://, anytls://, wireguard://, socks://, ssh:// or HTTP proxy links, or a sing-box, Xray, Clash, Surge, Quantumult X or WireGuard configuration."
            )
        } else {
            ParseResult.Ok(parser.parse(t))
        }
    } catch (e: IllegalArgumentException) {
        ParseResult.Error(e.message ?: "Invalid link")
    }
}
