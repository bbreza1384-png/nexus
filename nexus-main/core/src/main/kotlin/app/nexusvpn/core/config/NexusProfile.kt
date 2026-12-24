package app.nexusvpn.core.config

/**
 * The internal model of one imported server, independent of the format it came from.
 *
 * [outbound] is the main sing-box object. [detours] are extra outbounds the main one dials through (they carry
 * their own tags). [isEndpoint] marks protocols that sing-box only accepts under "endpoints".
 */
data class NexusProfile(
    val protocol: String,
    val server: String,
    val port: Int,
    val name: String?,
    val outbound: Map<String, Any?>,
    val warnings: List<String>,
    val detours: List<Map<String, Any?>> = emptyList(),
    val isEndpoint: Boolean = false,
)

typealias ParsedLink = NexusProfile
