package app.nexusvpn.engine

import app.nexusvpn.core.engine.ConfigConversion
import app.nexusvpn.core.engine.EngineManager
import app.nexusvpn.core.engine.EngineRegistry
import app.nexusvpn.core.engine.EngineSelector
import app.nexusvpn.core.engine.SingBoxConfigConverter
import app.nexusvpn.core.engine.VpnEngineFactory
import app.nexusvpn.core.engine.XrayConfigConverter
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** The engines this build contains. A new engine is one more entry. */
class EngineFactories(val all: List<VpnEngineFactory<AndroidEngineHost>>)

/** Engine wiring without Android or native code, so tests can supply their own [EngineFactories]. */
val engineModule = module {
    single {
        val factories = get<EngineFactories>()
        EngineRegistry<AndroidEngineHost>().also { registry -> factories.all.forEach { registry.register(it) } }
    }
    single { EngineSelector<AndroidEngineHost>(get()) }
    single { EngineManager<AndroidEngineHost>(get(), get()) }
}

/** The real engines and their configuration converters. */
val platformEngineModule = module {
    single {
        EngineFactories(
            listOf(SingBoxEngineFactory(androidContext(), get()), XrayEngineFactory(androidContext(), get())),
        )
    }
    single { ConfigConversion(listOf(SingBoxConfigConverter(androidContext().packageName), XrayConfigConverter())) }
}
