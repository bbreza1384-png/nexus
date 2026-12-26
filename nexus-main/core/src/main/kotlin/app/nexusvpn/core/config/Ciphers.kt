package app.nexusvpn.core.config

/** Shadowsocks ciphers that sing-box 1.14 documents. */
internal object Ciphers {
    val LEGACY = setOf(
        "aes-128-ctr", "aes-192-ctr", "aes-256-ctr", "aes-128-cfb", "aes-192-cfb", "aes-256-cfb",
        "rc4-md5", "chacha20-ietf", "xchacha20",
    )
    val MODERN = setOf(
        "none", "aes-128-gcm", "aes-192-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
    )
    private val SS2022 = setOf("2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305")

    fun isDocumented(method: String) = method in LEGACY || method in MODERN || method in SS2022
}
