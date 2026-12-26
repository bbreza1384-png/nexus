package app.nexusvpn.core.session

/** What the device's physical (non-VPN) networks allow right now. */
enum class NetworkStatus { AVAILABLE, CAPTIVE_PORTAL, NONE }

object NetworkGate {
    data class Snapshot(val internet: Boolean, val vpn: Boolean, val captivePortal: Boolean)

    /**
     * Android's "validated" flag is deliberately not used: on filtered networks the system's connectivity check
     * can fail although the proxy server is reachable.
     */
    fun status(networks: List<Snapshot>): NetworkStatus {
        val physical = networks.filter { it.internet && !it.vpn }
        return when {
            physical.any { !it.captivePortal } -> NetworkStatus.AVAILABLE
            physical.isNotEmpty() -> NetworkStatus.CAPTIVE_PORTAL
            else -> NetworkStatus.NONE
        }
    }
}
