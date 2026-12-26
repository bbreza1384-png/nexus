package app.nexusvpn.core.config

sealed interface Resolution {
    data class Ok(val configJson: String, val summary: String, val warnings: List<String>) : Resolution
    data class Error(val message: String) : Resolution
}

/** Turns whatever the user pasted (share link or full sing-box JSON) into a ready-to-run config. */
object ConfigInput {
    fun resolve(text: String): Resolution {
        val t = text.trim()
        if (t.isEmpty()) return Resolution.Error("Nothing to import")
        if (t.startsWith("{")) {
            return Resolution.Ok(t, "sing-box JSON configuration", emptyList())
        }
        return when (val r = ProxyLinkParser.parse(t)) {
            is ParseResult.Error -> Resolution.Error(r.message)
            is ParseResult.Ok -> {
                val l = r.link
                Resolution.Ok(
                    configJson = SingBoxConfigBuilder.build(l.outbound),
                    summary = l.protocol.uppercase() + " · " + l.server + ":" + l.port,
                    warnings = l.warnings,
                )
            }
        }
    }
}
