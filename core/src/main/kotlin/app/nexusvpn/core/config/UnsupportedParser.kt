package app.nexusvpn.core.config

/** Recognised link types that cannot run, so the user gets the reason and not "unrecognised input". */
object UnsupportedParser : LinkParser {
    private val REASONS = mapOf(
        "brook" to "Brook is not supported by sing-box",
        "kcp" to "mKCP is an Xray transport that sing-box does not have",
        "mkcp" to "mKCP is an Xray transport that sing-box does not have",
        "shadowtls" to "ShadowTLS only wraps another protocol. Import the Shadowsocks link that has the shadow-tls settings",
    )

    override val schemes = REASONS.keys.toList()

    override fun parse(link: String): NexusProfile =
        throw IllegalArgumentException(REASONS.getValue(link.substringBefore("://").lowercase()))
}
