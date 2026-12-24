package app.nexusvpn.engine

import android.content.Context
import android.net.VpnService
import android.os.Build
import app.nexusvpn.core.Logger
import app.nexusvpn.core.d
import app.nexusvpn.core.engine.EngineAvailability
import app.nexusvpn.core.engine.EngineConfiguration
import app.nexusvpn.core.engine.EngineDescriptor
import app.nexusvpn.core.engine.EngineHost
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.engine.SingBoxCapabilities
import app.nexusvpn.core.engine.VpnEngine
import app.nexusvpn.core.engine.VpnEngineFactory
import app.nexusvpn.core.i
import app.nexusvpn.core.w
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus
import java.io.File

private const val TAG = "NexusVpn"

/** An [EngineHost] backed by a running Android VPN service. */
interface AndroidEngineHost : EngineHost {
    val vpnService: VpnService
}

/**
 * The sing-box adapter. libbox types stay in this file, [NexusPlatform] and [DefaultNetworkMonitor].
 */
class SingBoxEngineFactory(context: Context, private val logger: Logger) : VpnEngineFactory<AndroidEngineHost> {

    private val app = context.applicationContext
    private var setupDone = false

    override val descriptor = EngineDescriptor(EngineType.SING_BOX, SingBoxCapabilities.value)

    /** libbox is built for arm64 only. */
    override fun availability(): EngineAvailability =
        if ("arm64-v8a" in Build.SUPPORTED_ABIS) {
            EngineAvailability.Available
        } else {
            EngineAvailability.Unavailable("it needs an arm64 device")
        }

    @Synchronized
    override fun initialize() {
        if (setupDone) return
        val work = File(app.filesDir, "work").also { it.mkdirs() }
        val o = SetupOptions()
        o.setBasePath(app.filesDir.absolutePath)
        o.setWorkingPath(work.absolutePath)
        o.setTempPath(app.cacheDir.absolutePath)
        o.setFixAndroidStack(Build.VERSION.SDK_INT in 24..25)
        o.setCommandServerListenPort(0)
        o.setCommandServerSecret("")
        o.setLogMaxLines(500)
        o.setDebug(false)
        Libbox.setup(o)
        setupDone = true
    }

    override fun validate(configuration: EngineConfiguration) {
        Libbox.checkConfig(configuration.content)
    }

    override fun create(host: AndroidEngineHost): VpnEngine = SingBoxEngine(host, logger)
}

/** One libbox instance. */
private class SingBoxEngine(host: AndroidEngineHost, private val logger: Logger) : VpnEngine {

    private val platform = NexusPlatform(host.vpnService, logger, host::openTun) { host.onNetworkChanged() }
    private val server: CommandServer = Libbox.newCommandServer(SingBoxHandler(host, logger), platform)

    override fun start(configuration: EngineConfiguration, prepared: () -> Unit) {
        server.start()
        prepared()
        server.startOrReloadService(configuration.content, OverrideOptions())
    }

    override fun onTunnelOpened() {
        platform.applyUnderlyingNetwork()
    }

    override fun close() {
        runCatching { server.closeService() }.onFailure { logger.w(TAG, "closeService: ${it.message}") }
        runCatching { server.close() }.onFailure { logger.w(TAG, "close: ${it.message}") }
        runCatching { platform.stopMonitor() }
    }
}

/** Callbacks of one engine instance. The host ignores them once that instance is replaced. */
private class SingBoxHandler(private val host: EngineHost, private val logger: Logger) : CommandServerHandler {
    override fun connectSSHAgent(): Int = throw UnsupportedOperationException("not supported")

    override fun getSystemProxyStatus(): SystemProxyStatus {
        val s = SystemProxyStatus()
        s.setAvailable(false)
        s.setEnabled(false)
        return s
    }

    override fun serviceReload() {
        logger.i(TAG, "reload requested by engine")
        host.onReloadRequested()
    }

    override fun serviceStop() {
        logger.w(TAG, "engine asked to stop")
        host.onEngineStopped()
    }

    override fun setSystemProxyEnabled(enabled: Boolean) {}

    override fun triggerNativeCrash() {}

    override fun writeDebugMessage(message: String?) {
        logger.d(TAG, message ?: "")
    }
}
