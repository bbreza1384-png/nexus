package app.nexusvpn.core.config

/** Web addresses used to prove that traffic really passes through the tunnel. */
object ProbeTargets {
    private val all = listOf(
        "www.gstatic.com" to "https://www.gstatic.com/generate_204",
        "cp.cloudflare.com" to "https://cp.cloudflare.com/generate_204",
        "www.google.com" to "https://www.google.com/generate_204",
    )

    /** Leaves out hosts the user routes around the tunnel: reaching those proves nothing about the server. */
    fun urls(directDomains: String): List<String> {
        val direct = AppSettings.domains(directDomains)
        return all.filterNot { (host, _) -> direct.any { host.endsWith(it) } }.map { it.second }
    }
}
