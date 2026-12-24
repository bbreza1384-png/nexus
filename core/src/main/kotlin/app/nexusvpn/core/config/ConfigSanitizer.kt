package app.nexusvpn.core.config

/**
 * A full sing-box JSON can come from a subscription or a QR code, so it is not trusted. Before it runs,
 * everything that could open a port on the device or write to a chosen file is removed.
 */
object ConfigSanitizer {
    fun sanitize(json: String): String {
        val root = JsonReader.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("The configuration is not a JSON object")
        val out = LinkedHashMap<Any?, Any?>(root)
        out.remove("services")
        (out["inbounds"] as? List<*>)?.let { list ->
            out["inbounds"] = list.filter { (it as? Map<*, *>)?.get("type") == "tun" }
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
}
