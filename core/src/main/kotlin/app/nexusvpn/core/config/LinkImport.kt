package app.nexusvpn.core.config

import app.nexusvpn.core.Redactor
import java.security.MessageDigest

sealed interface ImportItem {
    data class Ok(val link: ParsedLink, val fingerprint: String) : ImportItem
    data class Failed(val label: String, val message: String) : ImportItem

    /** A complete sing-box configuration, kept exactly as written. */
    data class FullConfig(val json: String, val fingerprint: String, val warnings: List<String>) : ImportItem
}

object Fingerprint {
    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Same server and credentials give the same fingerprint, whatever the link is called. */
    fun of(link: ParsedLink): String {
        val m = LinkedHashMap<String, Any?>(link.outbound)
        m.remove("tag")
        return sha256(MiniJson.write(StoredProfile.document(link, m)))
    }
}

object LinkImport {
    // Several links on one line are split only in front of a known scheme, so names may contain spaces.
    private val NEXT_LINK = Regex(
        """\s+(?=(?:vless|vmess|trojan|ss|ssr|hysteria2|hy2|hysteria|socks5?|tuic|anytls|wireguard|wg|ssh|shadowtls|brook|kcp|mkcp)://)""",
        RegexOption.IGNORE_CASE,
    )

    /** Accepts several links (one per line), or a pasted subscription body (base64 or plain list of links). */
    fun parseMany(text: String): List<ImportItem> {
        val lines = splitLines(text)
        return lines.map { line ->
            when (val r = ProxyLinkParser.parse(line)) {
                is ParseResult.Ok -> ImportItem.Ok(r.link, Fingerprint.of(r.link))
                is ParseResult.Error -> ImportItem.Failed(Redactor.redact(line).take(40), r.message)
            }
        }
    }

    /** Only the lines that look like share links. Used for subscriptions, which may carry header or status lines. */
    fun linkLines(text: String): List<String> = splitLines(text).filter { it.contains("://") }

    /**
     * Link lines of a subscription, without the decoy entries some providers add at the top of the list
     * (for example a fake server on 127.0.0.1 that only carries a message in its name).
     */
    fun subscriptionLines(text: String): List<String> = linkLines(text).filterNot { line ->
        val r = ProxyLinkParser.parse(line)
        r is ParseResult.Ok && isPlaceholderHost(r.link.server)
    }

    private fun isPlaceholderHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "localhost" || h == "0.0.0.0" || h == "::" || h == "::1" || h.startsWith("127.")
    }

    private fun splitLines(text: String): List<String> {
        val expanded = expand(text.trim())
        return expanded.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { l -> l.split(NEXT_LINK) }
            .filter { it.isNotEmpty() }
    }

    private fun expand(t: String): String {
        if (t.contains("://")) return t
        val decoded = Base64Lite.decodeToString(t.filter { !it.isWhitespace() }) ?: return t
        return if (decoded.contains("://")) decoded else t
    }
}
