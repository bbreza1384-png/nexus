package app.nexusvpn.core.security

import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.config.JsonReader

enum class SecurityState { SECURE, INSECURE, UNKNOWN, CHECKING, NOT_APPLICABLE }

/** What the running configuration guarantees. Null means it cannot be told. */
data class ConfigFacts(
    val dnsProtected: Boolean?,
    val ipv6Protected: Boolean?,
    val fullTunnel: Boolean?,
)

object ConfigInspector {
    private val encrypted = setOf("https", "tls", "quic", "h3")

    /** [generated] is false for user JSON: its rules can do anything, so nothing is claimed about it. */
    fun inspect(json: String, generated: Boolean): ConfigFacts {
        val unknown = ConfigFacts(null, null, null)
        if (!generated) return unknown
        val root = runCatching { JsonReader.parse(json) as Map<*, *> }.getOrNull() ?: return unknown
        fun maps(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val dns = root["dns"] as? Map<*, *> ?: return unknown
        val route = root["route"] as? Map<*, *> ?: return unknown
        val tun = maps(root["inbounds"]).firstOrNull { it["type"] == "tun" } ?: return unknown
        val servers = maps(dns["servers"])
        val rules = maps(route["rules"])
        val final = servers.firstOrNull { it["tag"] == dns["final"] }
        val dnsOk = final?.get("detour") == "proxy" &&
            servers.filter { it["detour"] == null }.all { it["type"] in encrypted } &&
            rules.any { it["action"] == "hijack-dns" }
        val split = "include_package" in tun || "exclude_package" in tun
        val autoRoute = tun["auto_route"] == true && "route_address" !in tun
        // Without a v6 address Android blocks the whole family; with one, auto_route sends ::/0 into the tunnel.
        val directRules = rules.any { it["outbound"] == "direct" && "domain_suffix" in it }
        return ConfigFacts(
            dnsProtected = dnsOk && !split,
            ipv6Protected = if (autoRoute) !split else null,
            fullTunnel = autoRoute && !split && !directRules && route["final"] == "proxy",
        )
    }
}

data class SecurityInput(
    val state: ConnectionState,
    val blocking: Boolean,
    val facts: ConfigFacts?,
    val splitTunneling: Boolean,
    val weakServer: Boolean,
    val alwaysOn: Boolean?,
    val lockdown: Boolean?,
    val deviceHasIpv6: Boolean?,
)

data class SecurityReport(
    val vpn: SecurityState,
    val dns: SecurityState,
    val ipv6: SecurityState,
    val killSwitch: SecurityState,
) {
    val overall: SecurityState
        get() {
            val all = listOf(vpn, dns, ipv6, killSwitch)
            return listOf(SecurityState.INSECURE, SecurityState.CHECKING, SecurityState.UNKNOWN)
                .firstOrNull { it in all } ?: SecurityState.SECURE
        }
}

object SecurityEvaluator {
    private val busy = setOf(
        ConnectionState.PREPARING, ConnectionState.CONNECTING, ConnectionState.RECONNECTING,
        ConnectionState.FAILING_OVER, ConnectionState.STOPPING,
    )

    private fun of(ok: Boolean?) = when (ok) {
        true -> SecurityState.SECURE
        false -> SecurityState.INSECURE
        null -> SecurityState.UNKNOWN
    }

    fun evaluate(i: SecurityInput): SecurityReport {
        val connected = i.state == ConnectionState.CONNECTED
        fun leak(fact: Boolean?): SecurityState = when {
            // The blocking interface drops everything from tunneled apps.
            i.blocking -> of(!i.splitTunneling)
            i.state in busy -> SecurityState.CHECKING
            !connected -> SecurityState.INSECURE
            i.splitTunneling -> SecurityState.INSECURE
            else -> of(fact)
        }
        val vpn = when {
            i.state in busy -> SecurityState.CHECKING
            !connected || i.weakServer || i.splitTunneling -> SecurityState.INSECURE
            else -> of(i.facts?.fullTunnel)
        }
        var ipv6 = leak(i.facts?.ipv6Protected)
        if (!connected && !i.blocking && i.state !in busy && i.deviceHasIpv6 == false) ipv6 = SecurityState.NOT_APPLICABLE
        val kill = of(if (i.alwaysOn == null || i.lockdown == null) null else i.alwaysOn && i.lockdown)
        return SecurityReport(vpn, leak(i.facts?.dnsProtected), ipv6, kill)
    }
}
