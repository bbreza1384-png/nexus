package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.SplitMode

/** What a server together with the user's settings needs from an engine. */
data class EngineRequirements(
    val format: ConfigFormat,
    val protocol: String,
    val features: Set<EngineFeature>,
) {
    companion object {
        /** [protocol] is the stored protocol name; "json" marks a complete user configuration. */
        fun forProfile(protocol: String, settings: AppSettings): EngineRequirements {
            // Settings are not applied to a user's own configuration, so they require nothing from the engine.
            if (protocol == "json") {
                return EngineRequirements(ConfigFormat.SING_BOX_JSON, protocol, setOf(EngineFeature.TUN))
            }
            val features = mutableSetOf(EngineFeature.TUN, EngineFeature.IPV6_CAPTURE, EngineFeature.ENCRYPTED_DNS)
            if (settings.splitMode != SplitMode.OFF && settings.splitPackages.isNotEmpty()) {
                features += EngineFeature.SPLIT_TUNNEL
            }
            if (AppSettings.domains(settings.blockDomains).isNotEmpty() ||
                AppSettings.domains(settings.directDomains).isNotEmpty()
            ) {
                features += EngineFeature.DOMAIN_RULES
            }
            return EngineRequirements(ConfigFormat.GENERATED, protocol, features)
        }
    }
}

object SingBoxCapabilities {
    val value = EngineCapabilities(
        formats = setOf(ConfigFormat.GENERATED, ConfigFormat.SING_BOX_JSON),
        features = setOf(
            EngineFeature.TUN, EngineFeature.IPV6_CAPTURE, EngineFeature.ENCRYPTED_DNS,
            EngineFeature.SPLIT_TUNNEL, EngineFeature.DOMAIN_RULES,
        ),
    )
}
