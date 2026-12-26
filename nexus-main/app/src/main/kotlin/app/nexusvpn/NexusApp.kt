package app.nexusvpn

import android.app.Application
import android.os.Build
import java.io.File
import android.util.Log
import app.nexusvpn.engine.engineModule
import app.nexusvpn.engine.platformEngineModule
import app.nexusvpn.core.ConnectionStateMachine
import app.nexusvpn.core.LogLevel
import app.nexusvpn.core.Logger
import app.nexusvpn.core.Redactor
import app.nexusvpn.data.DatabaseFactory
import app.nexusvpn.data.db.NexusDatabase
import app.nexusvpn.engine.ConnectionHistory
import app.nexusvpn.engine.GroupStore
import app.nexusvpn.engine.LabStore
import app.nexusvpn.engine.ProbeStore
import app.nexusvpn.engine.ProfileRepository
import app.nexusvpn.engine.SettingsStore
import app.nexusvpn.engine.SubscriptionRepository
import app.nexusvpn.engine.SubscriptionScheduler
import app.nexusvpn.engine.SubscriptionStore
import app.nexusvpn.engine.TrafficStore
import app.nexusvpn.engine.AutoConnector
import app.nexusvpn.engine.ConnectionClock
import app.nexusvpn.engine.EngineBridge
import app.nexusvpn.engine.migrateLegacyInput
import app.nexusvpn.engine.persistentJournal
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class AndroidLogger : Logger {
    override fun log(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val priority = when (level) {
            LogLevel.DEBUG -> Log.DEBUG
            LogLevel.INFO -> Log.INFO
            LogLevel.WARN -> Log.WARN
            LogLevel.ERROR -> Log.ERROR
        }
        Log.println(priority, tag, Redactor.redact(message))
        if (throwable != null) Log.println(priority, tag, Redactor.redact(Log.getStackTraceString(throwable)))
    }
}

val appModule = module {
    single<Logger> { AndroidLogger() }
    single<NexusDatabase> { DatabaseFactory.create(androidContext()) }
    single { ConnectionStateMachine() }
    single { persistentJournal(androidContext()) }
    single { EngineBridge(get()) }
    single(createdAtStart = true) { ConnectionClock(get()) }
    single { ProfileRepository(get(), androidContext()) }
    single { ProbeStore(androidContext()) }
    single { LabStore(androidContext()) }
    single { GroupStore(androidContext()) }
    single(createdAtStart = true) { ConnectionHistory(get(), androidContext()) }
    single { SettingsStore(androidContext()) }
    single(createdAtStart = true) { TrafficStore(get(), androidContext()) }
    single { SubscriptionStore(androidContext()) }
    single { AutoConnector(get(), get(), get()) }
    single { SubscriptionRepository(get(), get()) }
}

class NexusApp : Application() {
    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrDefault(packageName)
        }

    override fun onCreate() {
        super.onCreate()
        // The Xray process only hosts its native library: no database, scheduler or second Go runtime there.
        if (processName().endsWith(":xray")) return
        startKoin {
            androidContext(this@NexusApp)
            modules(appModule, engineModule, platformEngineModule)
        }
        // Off the main thread: it encrypts and writes to the database.
        Thread { migrateLegacyInput(this, get<ProfileRepository>()) }.start()
        SubscriptionScheduler.apply(this, SettingsStore(this).load().subscriptionMinutes)
    }
}
