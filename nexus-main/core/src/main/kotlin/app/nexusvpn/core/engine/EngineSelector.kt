package app.nexusvpn.core.engine

/** Explicit choices. The choice stored with a profile wins over the app-wide one; both null means automatic. */
data class EnginePreference(val profile: EngineType? = null, val user: EngineType? = null) {
    companion object {
        /**
         * From stored ids, where null or blank means automatic. An unknown id is an error: falling back to
         * automatic selection would silently switch engines.
         */
        fun fromIds(profile: String?, user: String?): EnginePreference {
            fun parse(id: String?): EngineType? =
                if (id.isNullOrBlank()) null else EngineType.fromId(id) ?: throw EngineError.UnknownEngine(id)
            val chosen = parse(profile)
            // An app-wide value that is overridden by the profile does not matter.
            return EnginePreference(chosen, if (chosen == null) parse(user) else null)
        }
    }
}

sealed interface EngineSelection {
    data class Selected(val type: EngineType) : EngineSelection
    data class Rejected(val error: EngineError) : EngineSelection
}

/**
 * Decides which engine runs a server. An explicit choice is never replaced by another engine. Automatic
 * selection uses [default] whenever it can run the server, else the only other engine that can.
 */
class EngineSelector<H : EngineHost>(
    private val registry: EngineRegistry<H>,
    private val default: EngineType = EngineType.SING_BOX,
) {
    fun select(requirements: EngineRequirements, preference: EnginePreference = EnginePreference()): EngineSelection {
        val explicit = preference.profile ?: preference.user
        if (explicit != null) {
            val problem = problem(explicit, requirements)
            return if (problem == null) EngineSelection.Selected(explicit) else EngineSelection.Rejected(problem)
        }
        val compatible = registry.types().filter { problem(it, requirements) == null }
        return when {
            default in compatible -> EngineSelection.Selected(default)
            compatible.size == 1 -> EngineSelection.Selected(compatible.single())
            compatible.isEmpty() -> EngineSelection.Rejected(
                EngineError.NoCompatibleEngine(problem(default, requirements)?.message.orEmpty()),
            )
            else -> EngineSelection.Rejected(EngineError.AmbiguousEngine(compatible))
        }
    }

    /** Why [type] cannot run a server with these [requirements], or null. */
    fun problem(type: EngineType, requirements: EngineRequirements): EngineError? {
        val factory = registry.factory(type) ?: return EngineError.NotRegistered(type)
        val availability = registry.availability(type)
        if (availability is EngineAvailability.Unavailable) return EngineError.Unavailable(type, availability.reason)
        return factory.descriptor.capabilities.missing(requirements)?.let { EngineError.Unsupported(type, it) }
    }
}
