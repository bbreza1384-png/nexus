package app.nexusvpn.core.config

/**
 * Structural checks made before a configuration reaches the engine. libbox checks the syntax; this rejects
 * configurations that would run without protecting anything while the app says it is connected.
 */
object ConfigValidator {
    private const val MAX_CHARS = 1024 * 1024
    private val notProxies = setOf("direct", "block", "dns", "selector", "urltest")

    /** Returns why [json] must not run, or null. Messages never quote values from the configuration. */
    fun problem(json: String): String? {
        if (json.length > MAX_CHARS) return "The configuration is too large"
        val root = runCatching { JsonReader.parse(json) as Map<*, *> }.getOrNull()
            ?: return "The configuration is not a valid JSON object"

        fun maps(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val tun = maps(root["inbounds"]).firstOrNull { it["type"] == "tun" }
            ?: return "This configuration has no tun inbound, so it cannot carry device traffic."
        if (tun["auto_route"] != true) return "The tun inbound does not route device traffic (auto_route is off)."

        val outbounds = maps(root["outbounds"])
        val endpoints = maps(root["endpoints"])
        val all = outbounds + endpoints
        if (all.none { it["type"] is String && it["type"] !in notProxies }) return "The configuration has no proxy server."
        val tags = all.mapNotNull { it["tag"] as? String }
        if (tags.size != tags.toSet().size) return "The configuration uses the same outbound tag twice."
        if (all.any { o -> (o["detour"] as? String)?.let { it !in tags } == true }) {
            return "The configuration refers to an outbound that does not exist."
        }

        val route = root["route"] as? Map<*, *>
        val final = route?.get("final") as? String
        if (final != null && final !in tags) return "The configuration refers to an outbound that does not exist."
        val byTag = all.associateBy { it["tag"] }
        val fallback = if (final != null) byTag[final] else outbounds.firstOrNull()
        val sendsToProxy = maps(route?.get("rules")).any { rule ->
            val target = byTag[rule["outbound"] as? String] ?: return@any false
            target["type"] != "direct" && target["type"] != "block"
        }
        if (fallback != null && (fallback["type"] == "direct" || fallback["type"] == "block") && !sendsToProxy) {
            return "The configuration never sends traffic to a proxy server."
        }
        return null
    }
}
