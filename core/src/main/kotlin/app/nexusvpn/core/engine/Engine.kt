package app.nexusvpn.core.engine

/** [id] is the stable name to persist. A type being listed here does not mean an engine for it is registered. */
enum class EngineType(val id: String, val displayName: String) {
    SING_BOX("sing-box", "sing-box"),
    XRAY("xray", "Xray");

    companion object {
        fun fromId(id: String?): EngineType? = entries.firstOrNull { it.id == id }
    }
}

/** The dialect of a ready-to-run configuration. An engine only receives formats it declares. */
enum class ConfigFormat {
    /** Built by the app from a stored server and the user's settings. */
    GENERATED,

    /** A complete configuration supplied by the user. */
    SING_BOX_JSON,
}

enum class EngineFeature { TUN, IPV6_CAPTURE, ENCRYPTED_DNS, SPLIT_TUNNEL, DOMAIN_RULES, TRAFFIC_STATS }

data class EngineCapabilities(
    val formats: Set<ConfigFormat>,
    val features: Set<EngineFeature>,
    /** Null means every protocol stored in one of [formats]. */
    val protocols: Set<String>? = null,
) {
    /** Why this engine cannot satisfy [requirements], or null. */
    fun missing(requirements: EngineRequirements): String? {
        if (requirements.format !in formats) return "this configuration format is not supported"
        if (protocols != null && requirements.protocol !in protocols) {
            return "the protocol \"${requirements.protocol}\" is not supported"
        }
        val absent = requirements.features - features
        return if (absent.isEmpty()) null else "missing features: " + absent.joinToString { it.name }
    }
}

/** An engine-specific, ready-to-run configuration. It contains credentials, so it is never printed. */
class EngineConfiguration(
    val engine: EngineType,
    val format: ConfigFormat,
    val content: String,
    /** Set when the app, not the engine, decides how the VPN interface looks. */
    val tun: TunSpec? = null,
) {
    override fun toString(): String = "EngineConfiguration($engine, $format, [redacted])"
}

sealed interface EngineAvailability {
    data object Available : EngineAvailability
    data class Unavailable(val reason: String) : EngineAvailability
}

data class EngineDescriptor(val type: EngineType, val capabilities: EngineCapabilities)

/** Failures of the engine layer itself. Errors reported by a native engine are passed through unchanged. */
sealed class EngineError(message: String, cause: Throwable? = null) : IllegalStateException(message, cause) {
    class NotRegistered(val type: EngineType) :
        EngineError("The ${type.displayName} engine is not included in this version")

    class Unavailable(val type: EngineType, reason: String) :
        EngineError("The ${type.displayName} engine is not available: $reason")

    class Unsupported(val type: EngineType, reason: String) :
        EngineError("The ${type.displayName} engine cannot run this server: $reason")

    class NoCompatibleEngine(reason: String) : EngineError("No engine can run this server. $reason")

    class AmbiguousEngine(val candidates: List<EngineType>) :
        EngineError("Choose an engine for this server: " + candidates.joinToString { it.displayName })

    class UnknownEngine(val id: String) :
        EngineError("The chosen engine \"$id\" is not known to this version")

    /** [message] says what is wrong without quoting the configuration. */
    class InvalidConfiguration(message: String) : EngineError(message)

    class InitializationFailed(val type: EngineType, cause: Throwable) :
        EngineError("The ${type.displayName} engine could not be initialized: ${cause.message}", cause)
}

data class TrafficSnapshot(val uploadBytes: Long, val downloadBytes: Long)

/** What an engine may ask of the platform. One instance serves exactly one engine instance. */
interface EngineHost {
    /** Opens the VPN interface and returns its descriptor. Only the current engine is allowed to. */
    fun openTun(spec: TunSpec): Int

    fun onReloadRequested()

    /** The engine stopped on its own. */
    fun onEngineStopped()

    fun onNetworkChanged()
}

/** One native engine instance. It is started at most once and closed exactly once. */
interface VpnEngine {
    /** Blocks until the engine runs. [prepared] is called once it is up, before the configuration is loaded. */
    fun start(configuration: EngineConfiguration, prepared: () -> Unit)

    /** The VPN interface was created or replaced. */
    fun onTunnelOpened() {}

    /** Null when the engine does not report traffic. */
    fun trafficStats(): TrafficSnapshot? = null

    fun close()
}

/** Registered once per engine type. Creating a factory must not start anything. */
interface VpnEngineFactory<in H : EngineHost> {
    val descriptor: EngineDescriptor

    fun availability(): EngineAvailability

    /** One-time process setup; safe to call repeatedly. */
    fun initialize() {}

    /** Throws when the engine would reject [configuration]. Must not touch a running engine. */
    fun validate(configuration: EngineConfiguration)

    fun create(host: H): VpnEngine
}
