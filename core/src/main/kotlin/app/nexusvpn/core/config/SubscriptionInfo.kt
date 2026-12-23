package app.nexusvpn.core.config

/** Usage and expiry numbers a provider may send in the `subscription-userinfo` response header. */
data class SubscriptionInfo(
    val upload: Long?,
    val download: Long?,
    val total: Long?,
    val expireEpochSeconds: Long?,
) {
    val used: Long? get() = if (upload == null && download == null) null else (upload ?: 0L) + (download ?: 0L)

    companion object {
        fun parse(header: String?): SubscriptionInfo? {
            if (header.isNullOrBlank()) return null
            val map = HashMap<String, Long>()
            for (part in header.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val key = part.substring(0, eq).trim().lowercase()
                val value = part.substring(eq + 1).trim().toDoubleOrNull()?.toLong() ?: continue
                map[key] = value
            }
            val info = SubscriptionInfo(
                upload = map["upload"],
                download = map["download"],
                total = map["total"]?.takeIf { it > 0L },
                // Some panels send milliseconds instead of seconds.
                expireEpochSeconds = map["expire"]?.takeIf { it > 0L }?.let { if (it > 100_000_000_000L) it / 1000 else it },
            )
            val empty = info.upload == null && info.download == null && info.total == null && info.expireEpochSeconds == null
            return if (empty) null else info
        }
    }
}
