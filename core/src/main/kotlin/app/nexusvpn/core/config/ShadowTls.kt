package app.nexusvpn.core.config

/**
 * ShadowTLS is a TLS disguise around another protocol, here Shadowsocks. In sing-box it is a second outbound
 * that the Shadowsocks outbound dials through ("detour").
 */
internal object ShadowTls {
    const val TAG = "shadowtls"

    data class Settings(
        val server: String,
        val port: Int,
        val version: Int,
        val password: String,
        val host: String,
        val fingerprint: String,
    )

    /** The SIP003 form: plugin=shadow-tls;host=..;password=..;version=3 */
    fun fromPlugin(options: String?, server: String, port: Int): Settings {
        val map = options.orEmpty().split(';').filter { it.isNotEmpty() }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=', "") }
        return settings(map, server, port)
    }

    /** The Shadowrocket form: shadow-tls=base64({"version":"3","host":..,"password":..,"address":..,"port":..}) */
    fun fromParameter(encoded: String, server: String, port: Int): Settings {
        val invalid = "The ShadowTLS settings in this link are not valid"
        val json = Base64Lite.decodeToString(encoded) ?: throw IllegalArgumentException(invalid)
        val parsed = try {
            JsonReader.parse(json)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException(invalid)
        }
        val obj = parsed as? Map<*, *> ?: throw IllegalArgumentException(invalid)
        val map = obj.entries.associate { it.key.toString() to it.value?.toString().orEmpty() }
        val otherPort = map.first("port")?.let { checkedPort(it.toIntOrNull(), "ShadowTLS") }
        return settings(map, map.first("address") ?: server, otherPort ?: port)
    }

    private fun settings(map: Map<String, String>, server: String, port: Int): Settings {
        val version = map.first("version")?.toIntOrNull() ?: if (map.flag("v3")) 3 else null
        require(version != null && version in 1..3) { "The ShadowTLS link does not say a valid version (1, 2 or 3)" }
        val password = map.first("password", "passwd").orEmpty()
        require(version == 1 || password.isNotEmpty()) { "The ShadowTLS link has no password" }
        val host = map.first("host", "sni") ?: throw IllegalArgumentException("The ShadowTLS link has no host name")
        return Settings(server, port, version, password, host, map.first("fingerprint", "fp") ?: "chrome")
    }

    fun outbound(s: Settings): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>(
            "type" to "shadowtls",
            "tag" to TAG,
            "server" to s.server,
            "server_port" to s.port,
            "version" to s.version,
        )
        if (s.version > 1) out["password"] = s.password
        out["tls"] = linkedMapOf<String, Any?>(
            "enabled" to true,
            "server_name" to s.host,
            "utls" to linkedMapOf<String, Any?>("enabled" to true, "fingerprint" to s.fingerprint),
        )
        return out
    }
}
