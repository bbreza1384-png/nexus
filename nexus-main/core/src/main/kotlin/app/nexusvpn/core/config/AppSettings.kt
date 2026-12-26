package app.nexusvpn.core.config

enum class SplitMode { OFF, EXCLUDE, INCLUDE }

/** User settings that shape the generated sing-box configuration. */
data class AppSettings(
    val dnsPreset: String = "cloudflare",
    val customDns: String = "",
    val ipv6: Boolean = true,
    val splitMode: SplitMode = SplitMode.OFF,
    val splitPackages: Set<String> = emptySet(),
    val directDomains: String = "",
    val blockDomains: String = "",
    /** When on, Connect tests the servers, picks the fastest one that really carries traffic and connects to it. */
    val autoFastest: Boolean = true,
    /** How often subscriptions are refreshed, in minutes. 0 turns this off. */
    val subscriptionMinutes: Int = 720,
    val darkMode: Boolean = true,
    /** Show the app in Persian instead of English. */
    val persian: Boolean = false,
    /** The engine id chosen for all servers; empty means automatic. */
    val engine: String = "",
) {
    fun dnsServer(): String = when (dnsPreset) {
        "google" -> "8.8.8.8"
        "quad9" -> "9.9.9.9"
        "custom" -> if (isValidDns(customDns)) customDns.trim() else "1.1.1.1"
        else -> "1.1.1.1"
    }

    fun toJson(): String = MiniJson.write(
        linkedMapOf<String, Any?>(
            "dns" to dnsPreset,
            "customDns" to customDns,
            "ipv6" to ipv6,
            "splitMode" to splitMode.name,
            "splitPackages" to splitPackages.sorted(),
            "directDomains" to directDomains,
            "blockDomains" to blockDomains,
            "autoFastest" to autoFastest,
            "subscriptionMinutes" to subscriptionMinutes,
            "darkMode" to darkMode,
            "persian" to persian,
            "engine" to engine,
        )
    )

    companion object {
        /** Splits user text into clean domain suffixes. */
        fun domains(text: String): List<String> = text.split(',', '،', '؛', ' ', '\n')
            .map { it.trim().lowercase() }
            .map { if ("://" in it) it.substringAfter("://").substringBefore('/') else it }
            .map { it.removePrefix("*.").removePrefix(".") }
            .filter { it.isNotEmpty() && '/' !in it && ':' !in it }
            .distinct()

        private val ipv4 = Regex("""^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$""")

        /** A second public resolver for looking up the server's own name. */
        fun fallbackDns(primary: String): String = if (primary == "8.8.8.8") "1.1.1.1" else "8.8.8.8"

        fun isValidDns(text: String): Boolean {
            val s = text.trim()
            if (ipv4.matches(s)) return true
            val groups = s.split(':')
            return groups.size >= 3 && ":::" !in s && s.split("::").size <= 2 &&
                ("::" in s || groups.size == if ('.' in s) 7 else 8) &&
                groups.all { it.length <= 4 || '.' in it } &&
                s.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }

        fun fromJson(text: String?): AppSettings {
            if (text.isNullOrBlank()) return AppSettings()
            val m = try {
                JsonReader.parse(text) as? Map<*, *>
            } catch (e: IllegalArgumentException) {
                null
            } ?: return AppSettings()
            val mode = try {
                SplitMode.valueOf(m["splitMode"]?.toString() ?: "OFF")
            } catch (e: IllegalArgumentException) {
                SplitMode.OFF
            }
            val packages = (m["splitPackages"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
            return AppSettings(
                dnsPreset = m["dns"] as? String ?: "cloudflare",
                customDns = m["customDns"] as? String ?: "",
                ipv6 = m["ipv6"] as? Boolean ?: true,
                splitMode = mode,
                splitPackages = packages,
                directDomains = m["directDomains"] as? String ?: "",
                blockDomains = m["blockDomains"] as? String ?: "",
                autoFastest = m["autoFastest"] as? Boolean ?: true,
                // Older versions stored whole hours.
                subscriptionMinutes = (m["subscriptionMinutes"] as? Number)?.toInt()
                    ?: (m["subscriptionHours"] as? Number)?.let { it.toInt() * 60 }
                    ?: 720,
                darkMode = m["darkMode"] as? Boolean ?: true,
                persian = m["persian"] as? Boolean ?: false,
                engine = m["engine"] as? String ?: "",
            )
        }
    }
}
