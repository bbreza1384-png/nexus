package app.nexusvpn.core.engine

/** The same server dialled by address: TLS and HTTP still see the name the engine would have sent. */
object ServerDial {
    @Suppress("UNCHECKED_CAST")
    fun apply(outbound: Map<String, Any?>, address: String, engine: EngineType): Map<String, Any?> {
        val name = outbound["server"] as? String ?: return outbound
        val out = LinkedHashMap(outbound)
        out["server"] = address
        val tls = (out["tls"] as? Map<String, Any?>)?.takeIf { it["enabled"] == true }
        val sni = (tls?.get("server_name") as? String)?.takeIf { it.isNotEmpty() }
        if (tls != null && sni == null) out["tls"] = LinkedHashMap(tls).apply { put("server_name", name) }
        val transport = out["transport"] as? Map<String, Any?> ?: return out
        val copy = LinkedHashMap(transport)
        // Without an explicit Host, Xray sends the TLS name and sing-box sends the server's own name.
        val host = if (engine == EngineType.XRAY) sni ?: name else name
        val headers = LinkedHashMap((copy["headers"] as? Map<String, Any?>).orEmpty())
        val hasHeader = headers.keys.any { it.equals("Host", ignoreCase = true) }
        when (copy["type"]) {
            "ws" -> if (!hasHeader) {
                headers["Host"] = host
                copy["headers"] = headers
            }
            "httpupgrade", "xhttp" -> if (!hasHeader && (copy["host"] as? String).isNullOrEmpty()) copy["host"] = host
        }
        out["transport"] = copy
        return out
    }
}
