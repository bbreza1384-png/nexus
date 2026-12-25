package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.StoredProfile

/** Which engine "automatic" means for one server and one attempt. Null: the usual default. */
object EngineChoice {
    fun automatic(payload: String, settings: AppSettings, secondTry: Boolean, xrayAvailable: Boolean): EngineType? {
        val out = StoredProfile.decode(payload)?.outbound ?: return null
        val needsXray = (out["transport"] as? Map<*, *>)?.get("type") == "xhttp" || out["encryption"] != null
        if (needsXray) return EngineType.XRAY
        // sing-box did not carry traffic: try Xray, when it can express this server.
        val fallback = secondTry && xrayAvailable && runCatching { XrayConfigBuilder.build(out, settings) }.isSuccess
        return if (fallback) EngineType.XRAY else null
    }
}
