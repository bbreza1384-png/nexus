package app.nexusvpn.core.config

/**
 * A full sing-box JSON can come from a subscription or a QR code, so it is not trusted. Before it runs,
 * everything that could open a port on the device or write to a chosen file is removed.
 */
object ConfigSanitizer {
    /** [ownPackage] is forced into the tunnel: the health check must not be able to go around it. */
    fun sanitize(json: String, ownPackage: String? = null): String {
        val root = JsonReader.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("The configuration is not a JSON object")
        val out = LinkedHashMap<Any?, Any?>(root)
        out.remove("services")
        (out["inbounds"] as? List<*>)?.let { list ->
            out["inbounds"] = list.filterIsInstance<Map<*, *>>()
                .filter { it["type"] == "tun" }
                .map { tun(it, ownPackage) }
        }
        // A WireGuard endpoint with a listen port would accept packets from the local network.
        (out["endpoints"] as? List<*>)?.let { list ->
            out["endpoints"] = list.map { e -> (e as? Map<*, *>)?.filterKeys { it != "listen_port" } ?: e }
        }
        (out["log"] as? Map<*, *>)?.let { log -> out["log"] = log.filterKeys { it != "output" } }
        (out["experimental"] as? Map<*, *>)?.let { experimental ->
            val cache = experimental["cache_file"] as? Map<*, *>
            if (cache == null) {
                out.remove("experimental")
            } else {
                out["experimental"] = mapOf("cache_file" to cache.filterKeys { it != "path" })
            }
        }
        return MiniJson.write(out)
    }

    private fun tun(inbound: Map<*, *>, ownPackage: String?): Map<Any?, Any?> {
        val tun = LinkedHashMap<Any?, Any?>(inbound)
        // "platform" can point the system HTTP proxy at any server.
        tun.remove("platform")
        if (ownPackage == null) return tun
        // sing-box accepts a single string where a list is expected.
        fun names(v: Any?): List<Any?> = if (v is List<*>) v else listOfNotNull(v)
        val include = names(tun["include_package"])
        if (include.isNotEmpty()) tun["include_package"] = if (ownPackage in include) include else include + ownPackage
        if ("exclude_package" in tun) tun["exclude_package"] = names(tun["exclude_package"]).filter { it != ownPackage }
        return tun
    }
}
