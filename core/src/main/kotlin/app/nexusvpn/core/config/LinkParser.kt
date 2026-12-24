package app.nexusvpn.core.config

/**
 * One share link format. To support a new one, write an object that implements this and add it to [LinkParsers].
 * [parse] throws IllegalArgumentException with a message for the user when the link cannot be converted.
 */
interface LinkParser {
    val schemes: List<String>
    fun parse(link: String): NexusProfile
}

object LinkParsers {
    val all: List<LinkParser> = listOf(
        VlessParser, TrojanParser, ShadowsocksParser, VmessParser, SocksParser, Hysteria2Parser,
        TuicParser, HysteriaParser, AnyTlsParser, WireGuardParser,
        HttpProxyParser, SshParser, SsrParser, UnsupportedParser,
    )

    fun find(link: String): LinkParser? {
        val lower = link.lowercase()
        return all.firstOrNull { parser -> parser.schemes.any { lower.startsWith("$it://") } }
    }
}
