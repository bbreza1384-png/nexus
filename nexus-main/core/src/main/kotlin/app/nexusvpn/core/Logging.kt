package app.nexusvpn.core

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

interface Logger {
    fun log(level: LogLevel, tag: String, message: String, throwable: Throwable? = null)
}

fun Logger.d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
fun Logger.i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
fun Logger.w(tag: String, message: String, t: Throwable? = null) = log(LogLevel.WARN, tag, message, t)
fun Logger.e(tag: String, message: String, t: Throwable? = null) = log(LogLevel.ERROR, tag, message, t)

/** Removes proxy links and UUIDs from text before it is logged or exported. */
object Redactor {
    private val link = Regex("""(?i)\b(vless|vmess|trojan|ss|ssr|socks5?|hysteria2?|hy2|tuic|anytls|wireguard|wg|ssh|shadowtls|brook)://[^\s"'<>]+""")
    private val webCredentials = Regex("""(?i)\b(https?)://[^\s/"'<>]+@[^\s"'<>]+""")
    private val webPath = Regex("""(?i)\b(https?://[^\s/"'<>?#]+)[/?#][^\s"'<>]+""")
    private val secretField = Regex(
        """(?i)("?\b(?:password|passwd|private_key_passphrase|private_key|pre_shared_key|public_key|short_id|token|secret|auth_str|uuid|pass|publicKey|shortId|privateKey)"?\s*[:=]\s*)("[^"]*"|[^\s,}&]+)""",
    )
    private val pem = Regex("""-----BEGIN [A-Z ]*KEY-----[\s\S]*?(-----END [A-Z ]*KEY-----|$)""")
    private val uuid = Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")

    private val host = Regex(
        """(\[[0-9a-fA-F:.]+]|(?<![\w:])([0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}|\b(\d{1,3}\.){3}\d{1,3}\b|\b([A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b)(:\d+)?""",
    )

    /** Hides host names and IP addresses, for text the user shares. */
    fun maskHosts(text: String): String = host.replace(text, "[host]")

    fun redact(text: String): String {
        val noKeys = pem.replace(text, "[key]")
        val noLinks = link.replace(noKeys) { m -> m.groupValues[1].lowercase() + "://[redacted]" }
        val noCredentials = webCredentials.replace(noLinks) { m -> m.groupValues[1].lowercase() + "://[redacted]" }
        // Subscription links carry their access token in the path or query.
        val noPaths = webPath.replace(noCredentials) { m -> m.groupValues[1] + "/[redacted]" }
        val noSecrets = secretField.replace(noPaths) { m -> m.groupValues[1] + "[redacted]" }
        return uuid.replace(noSecrets, "[uuid]")
    }
}
