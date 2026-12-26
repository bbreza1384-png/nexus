package app.nexusvpn.core.config

import java.io.ByteArrayOutputStream

internal data class LinkUrl(
    val scheme: String,
    val userInfo: String?,
    val host: String,
    val port: Int?,
    val query: Map<String, String>,
    val fragment: String?,
)

internal object LinkUrlParser {
    private val USER_INFO_END = Regex("""@(\[[0-9a-fA-F:.%]+\]|[^@/?#:\[\]\s]+):\d{1,5}(?=[/?#]|$)""")

    fun parse(link: String): LinkUrl? {
        val s = link.trim().replace("&amp;", "&")
        val schemeEnd = s.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = s.substring(0, schemeEnd).lowercase()
        var rest = s.substring(schemeEnd + 3)
        // A password may contain an unencoded '/', '?' or '#'. When the part before the first of those is not
        // a valid address, the user info ends at the first '@' that is followed by host:port.
        var looseUserInfo: String? = null
        val cut = rest.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (cut < 0) rest else rest.substring(0, cut)
        if ('@' !in authority && splitHostPort(authority)?.second == null) {
            val match = USER_INFO_END.find(rest)
            if (match != null) {
                looseUserInfo = rest.substring(0, match.range.first)
                rest = rest.substring(match.range.first + 1)
            }
        }
        var fragment: String? = null
        val hash = rest.indexOf('#')
        if (hash >= 0) {
            fragment = percentDecode(rest.substring(hash + 1))
            rest = rest.substring(0, hash)
        }
        var queryString = ""
        val qm = rest.indexOf('?')
        if (qm >= 0) {
            queryString = rest.substring(qm + 1)
            rest = rest.substring(0, qm)
        }
        val slash = rest.indexOf('/')
        if (slash >= 0) rest = rest.substring(0, slash)
        val at = rest.lastIndexOf('@')
        val userInfo = if (at >= 0) rest.substring(0, at) else looseUserInfo
        val hostPort = if (at >= 0) rest.substring(at + 1) else rest
        val (host, port) = splitHostPort(hostPort) ?: return null
        return LinkUrl(scheme, userInfo, host, port, parseQuery(queryString), fragment)
    }

    fun splitHostPort(hostPort: String): Pair<String, Int?>? {
        val v = hostPort.trim()
        if (v.isEmpty()) return null
        if (v.startsWith("[")) {
            val end = v.indexOf(']')
            if (end < 0) return null
            val host = v.substring(1, end)
            val after = v.substring(end + 1)
            val port: Int? = if (after.startsWith(":")) (after.substring(1).toIntOrNull() ?: return null) else null
            if (host.isEmpty()) return null
            return Pair(host, port)
        }
        val colon = v.lastIndexOf(':')
        if (colon < 0) return Pair(v, null)
        val host = v.substring(0, colon)
        val port = v.substring(colon + 1).toIntOrNull() ?: return null
        if (host.isEmpty()) return null
        return Pair(host, port)
    }

    private fun parseQuery(q: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (q.isEmpty()) return map
        for (part in q.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val key = percentDecode(if (eq >= 0) part.substring(0, eq) else part)
            val value = if (eq >= 0) percentDecode(part.substring(eq + 1)) else ""
            map[key] = value
        }
        return map
    }

    /** Percent-decodes without treating '+' as a space (base64 and passwords may contain it). */
    fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && isHex(s[i + 1]) && isHex(s[i + 2])) {
                out.write(s.substring(i + 1, i + 3).toInt(16))
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i += 1
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
}
