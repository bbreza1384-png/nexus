package app.nexusvpn.core.config

/** Metadata some providers write as "#key: value" lines in the body instead of response headers. */
object SubscriptionMeta {
    fun parse(body: String): Map<String, String> {
        val text = if ("://" in body || body.trimStart().startsWith("#")) body
        else Base64Lite.decodeToString(body.filterNot { it.isWhitespace() }) ?: body
        return text.lineSequence()
            .map { it.trim() }
            .filter { (it.startsWith("#") || it.startsWith("//")) && ':' in it }
            .map { it.removePrefix("//").removePrefix("#") }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
    }
}

/** Decides what happens to a subscription's saved servers after a successful refresh. */
object SubscriptionSync {
    data class Owned(val id: Long, val fingerprint: String, val favorite: Boolean)

    sealed interface Action {
        val id: Long

        /** The provider no longer lists it. */
        data class Delete(override val id: Long) : Action

        /** Another subscription also lists it, so ownership moves there. */
        data class Transfer(override val id: Long, val group: String) : Action

        /** Gone from the provider, but the user marked it, so it stays as their own server. */
        data class Detach(override val id: Long) : Action
    }

    /**
     * [incoming] are the fingerprints in the new list and [others] those of every other subscription.
     * An empty [incoming] removes nothing: it usually means an error page, not an empty plan.
     */
    fun plan(owned: List<Owned>, incoming: Set<String>, others: Map<String, Set<String>>): List<Action> {
        if (incoming.isEmpty()) return emptyList()
        return owned.filter { it.fingerprint !in incoming }.map { server ->
            val other = others.entries.firstOrNull { server.fingerprint in it.value }?.key
            when {
                other != null -> Action.Transfer(server.id, other)
                server.favorite -> Action.Detach(server.id)
                else -> Action.Delete(server.id)
            }
        }
    }
}
