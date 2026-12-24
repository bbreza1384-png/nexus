package app.nexusvpn.core.config

/**
 * The stored (and then encrypted) form of a profile. A profile with a single outbound is stored as that outbound,
 * exactly as before, so existing servers and their fingerprints stay valid.
 */
data class StoredProfile(
    val outbound: Map<String, Any?>,
    val detours: List<Map<String, Any?>> = emptyList(),
    val isEndpoint: Boolean = false,
) {
    val isSimple: Boolean get() = detours.isEmpty() && !isEndpoint

    companion object {
        private const val MARKER = "nexus_profile"

        fun encode(profile: NexusProfile): String = MiniJson.write(document(profile, profile.outbound))

        internal fun document(profile: NexusProfile, main: Map<String, Any?>): Map<String, Any?> =
            if (profile.detours.isEmpty() && !profile.isEndpoint) {
                main
            } else {
                linkedMapOf(MARKER to 1, "main" to main, "detours" to profile.detours, "endpoint" to profile.isEndpoint)
            }

        /** Returns null when [json] is not a stored profile. */
        @Suppress("UNCHECKED_CAST")
        fun decode(json: String): StoredProfile? {
            val map = try {
                JsonReader.parse(json) as? Map<String, Any?>
            } catch (e: IllegalArgumentException) {
                null
            } ?: return null
            if (MARKER !in map) return StoredProfile(map)
            val main = map["main"] as? Map<String, Any?> ?: return null
            val detours = (map["detours"] as? List<*>).orEmpty().map { it as? Map<String, Any?> ?: return null }
            return StoredProfile(main, detours, map["endpoint"] == true)
        }
    }
}
