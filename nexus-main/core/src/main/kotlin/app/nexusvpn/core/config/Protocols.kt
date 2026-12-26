package app.nexusvpn.core.config

/** Facts about stored protocols that the screens and the server tests share. */
object Protocols {
    private val UDP = setOf("hysteria2", "hysteria", "tuic", "wireguard")

    /** True when the server listens on UDP only, so a TCP connect says nothing about it. */
    fun isUdp(protocol: String): Boolean = protocol in UDP

    /** False for UDP servers and for full JSON profiles, which have no single address. */
    fun canTcpTest(protocol: String): Boolean = protocol != "json" && !isUdp(protocol)
}
