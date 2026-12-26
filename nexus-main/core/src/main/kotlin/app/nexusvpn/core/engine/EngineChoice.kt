package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.StoredProfile

/** One way to try a server: which engine runs it, and how the server's own name is looked up. */
data class Attempt(val engine: EngineType, val directDns: String) {
    /** Stable form, to remember what worked. */
    val id: String get() = "${engine.id}|$directDns"
}

/**
 * The ordered ways to try one server. In automatic mode sing-box is tried first (plain, then encrypted name
 * lookup), then Xray when it can express the server. What worked last time goes first. An explicit choice is
 * only left when the chosen engine cannot run the server at all.
 */
object EnginePlan {
    fun build(
        /** The stored profile; null for a complete sing-box JSON. */
        payload: String?,
        settings: AppSettings,
        serverChoice: EngineType?,
        appChoice: EngineType?,
        lastGood: String?,
        xrayAvailable: Boolean,
    ): List<Attempt> {
        val singBox = listOf(Attempt(EngineType.SING_BOX, "udp"), Attempt(EngineType.SING_BOX, "https"))
        // Xray has its own resolver fallback inside one configuration, so one attempt is enough.
        val xray = listOf(Attempt(EngineType.XRAY, "https"))
        if (payload == null) return singBox
        val out = StoredProfile.decode(payload)?.outbound ?: return singBox
        // The sing-box attempts differ only in how the server's name is looked up; an IP address has no name.
        val address = out["server"] as? String
        val boxWays = if (address != null && AppSettings.isValidDns(address)) singBox.take(1) else singBox

        val needsXray = (out["transport"] as? Map<*, *>)?.get("type") == "xhttp" || out["encryption"] != null
        if (needsXray) return xray
        val xrayCanExpress = runCatching { XrayConfigBuilder.build(out, settings) }.isSuccess

        when (serverChoice) {
            EngineType.SING_BOX -> return boxWays
            EngineType.XRAY -> return xray
            null -> {}
        }
        // The app-wide choice must not break servers that engine cannot run (Hysteria2, TUIC, WireGuard...).
        if (appChoice == EngineType.SING_BOX) return boxWays
        if (appChoice == EngineType.XRAY && xrayCanExpress) return xray

        val all = if (xrayAvailable && xrayCanExpress) boxWays + xray else boxWays
        val remembered = all.firstOrNull { it.id == lastGood } ?: return all
        return listOf(remembered) + (all - remembered)
    }
}
