package app.nexusvpn.core.engine

import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.ConfigSanitizer
import app.nexusvpn.core.config.ConfigValidator
import app.nexusvpn.core.config.SingBoxConfigBuilder
import app.nexusvpn.core.config.StoredProfile

/**
 * A server's configuration as it is stored: [payload] is written in the dialect of [engine], schema [version].
 * The payload is never rewritten by conversion, so fields this version does not know are kept.
 */
class StoredEngineConfig(val engine: String, val version: Int, val payload: String) {
    override fun toString(): String = "StoredEngineConfig($engine, v$version, [redacted])"
}

data class ConversionInput(
    val protocol: String,
    val stored: StoredEngineConfig,
    val settings: AppSettings,
    val directDns: String,
)

/** Turns a stored server into what one engine runs. Throws [EngineError] instead of guessing. */
interface ConfigConverter {
    val target: EngineType
    fun convert(input: ConversionInput): EngineConfiguration
}

class ConfigConversion(converters: List<ConfigConverter>) {
    private val byType = converters.associateBy { it.target }

    init {
        require(byType.size == converters.size) { "Two converters for one engine" }
    }

    fun convert(type: EngineType, input: ConversionInput): EngineConfiguration =
        byType[type]?.convert(input)
            ?: throw EngineError.Unsupported(type, "it cannot read this server's configuration")
}

class SingBoxConfigConverter(private val ownPackage: String) : ConfigConverter {
    override val target = EngineType.SING_BOX

    override fun convert(input: ConversionInput): EngineConfiguration {
        val stored = input.stored
        if (stored.engine != target.id) {
            throw EngineError.Unsupported(target, "the server was saved for another engine")
        }
        if (stored.version != VERSION) {
            throw EngineError.InvalidConfiguration(
                "This server was saved in a configuration format this version cannot read.",
            )
        }
        val damaged = "The saved server is damaged. Remove it and import it again."
        if (input.protocol == "json") {
            val safe = runCatching { ConfigSanitizer.sanitize(stored.payload, ownPackage) }.getOrNull()
                ?: throw EngineError.InvalidConfiguration(damaged)
            ConfigValidator.problem(safe)?.let { throw EngineError.InvalidConfiguration(it) }
            return EngineConfiguration(target, ConfigFormat.SING_BOX_JSON, safe)
        }
        val profile = StoredProfile.decode(stored.payload) ?: throw EngineError.InvalidConfiguration(damaged)
        val json = SingBoxConfigBuilder.build(
            profile.outbound, input.settings, profile.detours, profile.isEndpoint, input.directDns,
        )
        return EngineConfiguration(target, ConfigFormat.GENERATED, json)
    }

    companion object {
        /** The only schema so far: a stored profile or a full sing-box JSON, as written since 0.5.0. */
        const val VERSION = 1
    }
}
