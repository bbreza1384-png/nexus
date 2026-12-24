package app.nexusvpn.core.config

/**
 * Other apps' formats are rewritten as share links and then read by the ordinary [LinkParsers],
 * so every format gets the same validation and there is one converter per protocol.
 */

/** A map from a foreign file that remembers which settings were read, so the others can be reported. */
internal class Fields(private val map: Map<*, *>) {
    private val read = HashSet<String>()
    private val children = mutableListOf<Pair<String, Fields>>()

    fun raw(key: String): Any? {
        read.add(key)
        return map[key]
    }

    fun str(vararg keys: String): String? = keys.firstNotNullOfOrNull { raw(it)?.toString()?.takeIf { v -> v.isNotEmpty() } }

    fun flag(vararg keys: String): Boolean = str(*keys)?.lowercase().let { it == "true" || it == "1" }

    fun list(key: String): List<String> = when (val v = raw(key)) {
        null -> emptyList()
        is List<*> -> v.mapNotNull { it?.toString() }
        else -> v.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun child(key: String): Fields = Fields(raw(key) as? Map<*, *> ?: emptyMap<String, Any?>()).also { children.add("$key." to it) }

    fun items(key: String): List<Fields> =
        (raw(key) as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { m -> Fields(m).also { children.add("$key." to it) } }

    fun unread(): List<String> = map.entries.filter { (k, v) ->
        k.toString() !in read && v != null && v.toString().lowercase() !in setOf("", "false", "0", "[]", "{}")
    }.map { it.key.toString() } + children.flatMap { (prefix, child) -> child.unread().map { prefix + it } }
}

internal object Links {
    fun encode(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
            else append('%').append("%02X".format(b.toInt() and 0xFF))
        }
    }

    fun build(
        scheme: String,
        user: String?,
        password: String?,
        host: String?,
        port: String?,
        params: Map<String, String?>,
        name: String,
        path: String = "",
    ): String {
        require(!host.isNullOrEmpty()) { "No server address" }
        require(port?.toIntOrNull() != null) { "No server port" }
        require(host.none { it in "@/?# " }) { "The server address is not valid" }
        val auth = if (user == null && password == null) {
            ""
        } else {
            encode(user.orEmpty()) + (password?.let { ":" + encode(it) } ?: "") + "@"
        }
        val address = if (':' in host) "[$host]" else host
        val query = params.entries.filter { !it.value.isNullOrEmpty() }.joinToString("&") { it.key + "=" + encode(it.value!!) }
        return "$scheme://$auth$address:$port$path" + (if (query.isEmpty()) "" else "?$query") + "#" + encode(name)
    }

    fun vmess(json: Map<String, String?>): String =
        "vmess://" + ShareLink.base64(MiniJson.write(json.filterValues { !it.isNullOrEmpty() }))

    fun item(name: String, notes: () -> List<String>, link: () -> String): ImportItem = try {
        when (val r = ProxyLinkParser.parse(link())) {
            is ParseResult.Error -> ImportItem.Failed(name.take(40), r.message)
            is ParseResult.Ok -> {
                val profile = r.link.copy(warnings = r.link.warnings + notes())
                ImportItem.Ok(profile, Fingerprint.of(profile))
            }
        }
    } catch (e: IllegalArgumentException) {
        ImportItem.Failed(name.take(40), e.message ?: "Invalid entry")
    }

    fun ignored(fields: Fields): List<String> = fields.unread().let {
        if (it.isEmpty()) emptyList() else listOf("Ignored settings: " + it.joinToString(", "))
    }
}
