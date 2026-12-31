package app.nexusvpn.core.engine

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Chooses among the addresses of a server's name. Nothing here replaces DNS: fresh answers come from the
 * system resolver, which honours their TTL. This only remembers addresses that just failed, and limits how
 * long an old answer may stand in when the resolver gives none (Android does not expose the TTL there).
 */
class AddressPool(private val clock: () -> Long = System::currentTimeMillis) {
    private val bad = HashMap<String, Long>()

    @Synchronized
    fun markBad(address: String) {
        bad[address] = clock()
    }

    @Synchronized
    fun markGood(address: String) {
        bad.remove(address)
    }

    /** The first address that did not just fail. When all of them did, they are all tried again. */
    @Synchronized
    fun pick(addresses: List<String>): String? {
        val now = clock()
        bad.values.removeAll { now - it >= BAD_MS }
        addresses.firstOrNull { it !in bad }?.let { return it }
        addresses.forEach { bad.remove(it) }
        return addresses.firstOrNull()
    }

    fun remember(addresses: List<String>): String = "${clock()}|" + addresses.joinToString(",")

    /** The remembered answer, or nothing once it is too old to be trusted. */
    fun recall(saved: String?): List<String> {
        val at = saved?.substringBefore('|', "")?.toLongOrNull() ?: return emptyList()
        if (clock() - at !in 0 until STALE_MS) return emptyList()
        return saved.substringAfter('|').split(',').filter { it.isNotEmpty() }
    }

    companion object {
        const val BAD_MS = 5 * 60_000L
        const val STALE_MS = 10 * 60_000L

        /** IPv4 and IPv6 take turns, IPv4 first. Answers that cannot be a public server are dropped. */
        fun usable(answers: List<InetAddress>, ipv6: Boolean): List<String> {
            val good = answers.filter { isPublic(it) }
            val four = good.filterIsInstance<Inet4Address>()
            val six = if (ipv6) good.filterIsInstance<Inet6Address>() else emptyList()
            return (0 until maxOf(four.size, six.size))
                .flatMap { listOfNotNull(four.getOrNull(it), six.getOrNull(it)) }
                .mapNotNull { it.hostAddress }
                .distinct()
        }

        private fun isPublic(a: InetAddress): Boolean {
            if (a.isSiteLocalAddress || a.isLoopbackAddress || a.isAnyLocalAddress ||
                a.isLinkLocalAddress || a.isMulticastAddress
            ) {
                return false
            }
            val b = a.address
            // Unique local IPv6 (fc00::/7), and the stand-in range 198.18.0.0/15.
            return if (b.size == 16) {
                (b[0].toInt() and 0xfe) != 0xfc
            } else {
                !(b[0] == 198.toByte() && (b[1].toInt() and 0xfe) == 18)
            }
        }
    }
}
