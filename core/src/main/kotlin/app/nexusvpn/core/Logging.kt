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
    private val uuid = Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")

    fun redact(text: String): String {
        val noLinks = link.replace(text) { m -> m.groupValues[1].lowercase() + "://[redacted]" }
        val noCredentials = webCredentials.replace(noLinks) { m -> m.groupValues[1].lowercase() + "://[redacted]" }
        return uuid.replace(noCredentials, "[uuid]")
    }
}
