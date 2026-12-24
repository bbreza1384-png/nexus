package app.nexusvpn.engine

import app.nexusvpn.core.engine.EngineAvailability
import app.nexusvpn.core.engine.EngineConfiguration
import app.nexusvpn.core.engine.EngineDescriptor
import app.nexusvpn.core.engine.EngineManager
import app.nexusvpn.core.engine.EngineRegistry
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.engine.SingBoxCapabilities
import app.nexusvpn.core.engine.VpnEngine
import app.nexusvpn.core.engine.VpnEngineFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.koin.dsl.koinApplication
import org.koin.dsl.module

class EngineModuleTest {
    private val fake = object : VpnEngineFactory<AndroidEngineHost> {
        override val descriptor = EngineDescriptor(EngineType.SING_BOX, SingBoxCapabilities.value)
        override fun availability(): EngineAvailability = EngineAvailability.Available
        override fun validate(configuration: EngineConfiguration) {}
        override fun create(host: AndroidEngineHost): VpnEngine = error("not used")
    }

    @Test fun theGraphResolvesWithReplacedEngines() {
        val app = koinApplication {
            modules(engineModule, module { single { EngineFactories(listOf(fake)) } })
        }
        val registry = app.koin.get<EngineRegistry<AndroidEngineHost>>()
        assertEquals(listOf(EngineType.SING_BOX), registry.types())
        assertSame(fake, registry.factory(EngineType.SING_BOX))
        val manager = app.koin.get<EngineManager<AndroidEngineHost>>()
        assertSame(manager, app.koin.get<EngineManager<AndroidEngineHost>>())
        assertEquals(0, manager.liveEngines)
        app.close()
    }
}
