package app.nexusvpn.core.engine

/** The engines built into this app. It holds factories only and never creates an engine by itself. */
class EngineRegistry<H : EngineHost> {
    private val factories = LinkedHashMap<EngineType, VpnEngineFactory<H>>()

    @Synchronized
    fun register(factory: VpnEngineFactory<H>) {
        val type = factory.descriptor.type
        require(type !in factories) { "Engine ${type.id} is already registered" }
        factories[type] = factory
    }

    @Synchronized
    fun types(): List<EngineType> = factories.keys.toList()

    @Synchronized
    fun factory(type: EngineType): VpnEngineFactory<H>? = factories[type]

    fun availability(type: EngineType): EngineAvailability {
        val factory = factory(type) ?: return EngineAvailability.Unavailable("not included in this version")
        return runCatching { factory.availability() }
            .getOrElse { EngineAvailability.Unavailable(it.message ?: it.javaClass.simpleName) }
    }

    /** The factory of an engine that can be used now. Throws [EngineError] otherwise. */
    fun resolve(type: EngineType): VpnEngineFactory<H> {
        val factory = factory(type) ?: throw EngineError.NotRegistered(type)
        val availability = availability(type)
        if (availability is EngineAvailability.Unavailable) throw EngineError.Unavailable(type, availability.reason)
        return factory
    }
}
