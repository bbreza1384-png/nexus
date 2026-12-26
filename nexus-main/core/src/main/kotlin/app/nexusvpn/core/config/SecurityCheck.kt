package app.nexusvpn.core.config

/** Weak points of one stored server, read from its sing-box outbound. */
object SecurityCheck {
    enum class Issue { NO_CERTIFICATE_CHECK, UNENCRYPTED }

    /**
     * True when moving from [original] to [candidate] without asking would lower protection.
     * Null means the settings cannot be inspected (full JSON or unreadable), so nothing is promised about them.
     */
    fun isWeaker(candidate: Map<*, *>?, original: Map<*, *>?): Boolean {
        if (candidate == null) return original != null
        val accepted = if (original == null) emptySet() else issues(original)
        return !accepted.containsAll(issues(candidate))
    }

    fun issues(outbound: Map<*, *>): Set<Issue> {
        val result = LinkedHashSet<Issue>()
        val tls = outbound["tls"] as? Map<*, *>
        val hasTls = tls?.get("enabled") == true
        if (tls?.get("insecure") == true) result.add(Issue.NO_CERTIFICATE_CHECK)
        val plain = when (outbound["type"]) {
            // VLESS Encryption (ML-KEM) protects the traffic without a TLS layer.
            "vless" -> !hasTls && (outbound["encryption"] as? String ?: "none") == "none"
            "trojan", "http" -> !hasTls
            "vmess" -> !hasTls && outbound["security"] in listOf("none", "zero")
            "shadowsocks" -> outbound["method"] in listOf("none", "plain")
            "socks" -> true
            else -> false
        }
        if (plain) result.add(Issue.UNENCRYPTED)
        return result
    }
}
