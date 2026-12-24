package app.nexusvpn.core.config

/** Weak points of one stored server, read from its sing-box outbound. */
object SecurityCheck {
    enum class Issue { NO_CERTIFICATE_CHECK, UNENCRYPTED }

    fun issues(outbound: Map<*, *>): Set<Issue> {
        val result = LinkedHashSet<Issue>()
        val tls = outbound["tls"] as? Map<*, *>
        val hasTls = tls?.get("enabled") == true
        if (tls?.get("insecure") == true) result.add(Issue.NO_CERTIFICATE_CHECK)
        val plain = when (outbound["type"]) {
            "vless", "trojan", "http" -> !hasTls
            "vmess" -> !hasTls && outbound["security"] in listOf("none", "zero")
            "shadowsocks" -> outbound["method"] in listOf("none", "plain")
            "socks" -> true
            else -> false
        }
        if (plain) result.add(Issue.UNENCRYPTED)
        return result
    }
}
