package app.nexusvpn.core.engine

data class IpRange(val address: String, val prefix: Int)

/** The VPN interface an engine asks for, independent of any engine's own types. */
data class TunSpec(
    val mtu: Int,
    val autoRoute: Boolean,
    val addresses4: List<IpRange> = emptyList(),
    val addresses6: List<IpRange> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val routes4: List<IpRange> = emptyList(),
    val routes6: List<IpRange> = emptyList(),
    val excludedRoutes: List<IpRange> = emptyList(),
    val includedPackages: List<String> = emptyList(),
    val excludedPackages: List<String> = emptyList(),
) {
    /** An address family with an address but no explicit routes is routed completely. */
    val effectiveRoutes: List<IpRange>
        get() = routes4.ifEmpty { if (addresses4.isEmpty()) emptyList() else listOf(IpRange("0.0.0.0", 0)) } +
            routes6.ifEmpty { if (addresses6.isEmpty()) emptyList() else listOf(IpRange("::", 0)) }
}
