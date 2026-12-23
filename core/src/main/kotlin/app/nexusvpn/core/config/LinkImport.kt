package app.nexusvpn.core.config

import app.nexusvpn.core.Redactor
import java.security.MessageDigest

sealed interface ImportItem {
    data class Ok(val link: ParsedLink, val fingerprint: String) : ImportItem
    data class Failed(val label: String, val message: String) : ImportItem
}

object Fingerprint {
    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Same server and credentials give the same fingerprint, whatever the link is called. */
    fun of(link: ParsedLink): String {
        val m = LinkedHashMap<String, Any?>(link.outbound)
        m.remove("tag")
        return sha256(MiniJson.write(m))
    }
}

object LinkImport {
    /** Accepts several links (one per line), or a pasted subscription body (base64 or plain list of links). */
    fun parseMany(text: String): List<ImportItem> {
        val lines = splitLines(text)
        return lines.map { line ->
            when (val r = ProxyLinkParser.parse(line)) {
                is ParseResult.Ok -> ImportItem.Ok(r.link, Fingerprint.of(r.link))
                is ParseResult.Error -> ImportItem.Failed(nameOf(line) ?: Redactor.redact(line).take(40), r.message)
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

    /** The messages those decoy entries carry (remaining traffic, expiry and the like), to show to the user. */
    fun subscriptionNotices(text: String): List<String> = linkLines(text).mapNotNull { line ->
        val r = ProxyLinkParser.parse(line)
        if (r is ParseResult.Ok && isPlaceholderHost(r.link.server)) r.link.name?.trim()?.takeIf { it.isNotEmpty() } else null
    }.distinct()

    /** The name after "#", so a skipped server can be recognised. It holds no credentials. */
    private fun nameOf(line: String): String? {
        val raw = line.substringAfter('#', "")
        return Redactor.redact(LinkUrlParser.percentDecode(raw)).trim().take(40).takeIf { it.isNotEmpty() }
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
            .flatMap { l -> if (l.split("://").size > 2) l.split(Regex("\\s+")) else listOf(l) }
            .filter { it.isNotEmpty() }
    }

    private fun expand(t: String): String {
        if (t.contains("://")) return t
        val decoded = Base64Lite.decodeToString(t.filter { !it.isWhitespace() }) ?: return t
        return if (decoded.contains("://")) decoded else t
    }
}
