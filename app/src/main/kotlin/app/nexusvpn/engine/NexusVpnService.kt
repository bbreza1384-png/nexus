package app.nexusvpn.engine

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionEvent
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.Logger
import app.nexusvpn.core.Redactor
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.Resolution
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.d
import app.nexusvpn.core.e
import app.nexusvpn.core.health.Backoff
import app.nexusvpn.core.health.HealthSchedule
import app.nexusvpn.core.health.HealthTracker
import app.nexusvpn.core.i
import app.nexusvpn.core.w
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class NexusVpnService : VpnService() {

    companion object {
        const val ACTION_START = "app.nexusvpn.action.START"
        const val ACTION_STOP = "app.nexusvpn.action.STOP"
        private const val TAG = "NexusVpn"
        private const val CHANNEL_ID = "vpn_status"
        private const val NOTIFICATION_ID = 1
        private val setupDone = AtomicBoolean(false)
    }

    private val bridge: EngineBridge by inject()
    private val repo: ProfileRepository by inject()
    private val settingsStore: SettingsStore by inject()
    private val probes: ProbeStore by inject()
    private val logger: Logger by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engineLock = Mutex()
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var server: CommandServer? = null
    @Volatile private var platform: NexusPlatform? = null
    @Volatile private var tunPfd: ParcelFileDescriptor? = null
    @Volatile private var activeConfig: String? = null
    @Volatile private var monitorJob: Job? = null

    @Volatile private var applied: Pair<Long?, AppSettings>? = null

    /** What the tunnel is built from; UI-only settings do not count. */
    private fun wanted(): Pair<Long?, AppSettings> = repo.selectedId() to
        effectiveSettings().copy(darkMode = true, persian = false, autoFastest = true, subscriptionMinutes = 0)

    private val handler = object : CommandServerHandler {
        override fun connectSSHAgent(): Int = throw UnsupportedOperationException("not supported")

        override fun getSystemProxyStatus(): SystemProxyStatus {
            val s = SystemProxyStatus()
            s.setAvailable(false)
            s.setEnabled(false)
            return s
        }

        override fun serviceReload() {
            val cfg = activeConfig ?: return
            logger.i(TAG, "reload requested by engine")
            runCatching { server?.startOrReloadService(cfg, OverrideOptions()) }
                .onFailure { logger.e(TAG, "reload failed: ${it.message}", it) }
        }

        override fun serviceStop() {
            logger.i(TAG, "stop requested by engine")
            stopEngine()
        }

        override fun setSystemProxyEnabled(enabled: Boolean) {}

        override fun triggerNativeCrash() {}

        override fun writeDebugMessage(message: String?) {
            logger.d(TAG, message ?: "")
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(java.util.Locale(if (SettingsStore(newBase).load().persian) "fa" else "en"))
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            // SERVICE_INTERFACE: started by Android's Always-on VPN.
            null, ACTION_START, SERVICE_INTERFACE -> startEngine()
            ACTION_STOP -> stopEngine()
            else -> if (bridge.machine.state.value == ConnectionState.STOPPED) stopSelf()
        }
        return if (intent?.action == ACTION_STOP) START_NOT_STICKY else START_STICKY
    }

    override fun onRevoke() {
        logger.w(TAG, "VPN permission revoked by the system or another VPN app")
        stopEngine()
    }

    override fun onDestroy() {
        scope.cancel()
        if (server != null || tunPfd != null) cleanup()
        val m = bridge.machine
        if (m.state.value != ConnectionState.STOPPED && m.state.value != ConnectionState.FAILED) {
            m.dispatch(ConnectionEvent.StopRequested)
            m.dispatch(ConnectionEvent.EngineStopped)
        }
        super.onDestroy()
    }

    // ---- lifecycle -------------------------------------------------------------------------

    private fun startEngine() {
        val m = bridge.machine
        val accepted = m.dispatch(ConnectionEvent.StartRequested)
        showForeground(if (accepted) getString(R.string.notif_starting) else textFor(m.state.value))
        if (!accepted) {
            logger.w(TAG, "start ignored in state ${m.state.value}")
            return
        }
        scope.launch { engineLock.withLock { runEngine() } }
    }

    /** Resolves the configuration, starts libbox and opens the tunnel. Throws on any failure. */
    private fun startCore(serverId: Long? = null, directDns: String = "udp") {
        applied = wanted()
        bridge.setActive(serverId ?: repo.selectedId())
        val resolved = repo.resolved(effectiveSettings(), serverId ?: repo.selectedId(), directDns) ?: throw IllegalStateException("No configuration saved")
        val config = when (resolved) {
            is Resolution.Ok -> resolved.configJson
            is Resolution.Error -> throw IllegalStateException(resolved.message)
        }
        ensureLibboxSetup()
        Libbox.checkConfig(config)
        activeConfig = config

        val p = NexusPlatform(this, logger) { nudge.trySend(Unit) }
        platform = p
        val srv = Libbox.newCommandServer(handler, p)
        server = srv
        srv.start()
        bridge.machine.dispatch(ConnectionEvent.EngineStarted)
        srv.startOrReloadService(config, OverrideOptions())
    }

    /** The app's own traffic must always use the tunnel, otherwise the health check would test the wrong path. */
    private fun effectiveSettings(): AppSettings {
        val s = settingsStore.load()
        return when (s.splitMode) {
            SplitMode.INCLUDE -> if (s.splitPackages.isEmpty()) s else s.copy(splitPackages = s.splitPackages + packageName)
            SplitMode.EXCLUDE -> s.copy(splitPackages = s.splitPackages - packageName)
            SplitMode.OFF -> s
        }
    }

    private fun runEngine() {
        val m = bridge.machine
        try {
            startCore()
            if (!healthCheck() && m.state.value == ConnectionState.CONNECTING) {
                logger.w(TAG, "no traffic, retrying with DNS over HTTPS for the server name")
                cleanup(keepTunnel = true)
                startCore(directDns = "https")
            }
            if (m.dispatch(ConnectionEvent.TunnelEstablished)) {
                logger.i(TAG, "engine started, tunnel established")
                showForeground(getString(R.string.notif_connected))
                startMonitor()
            }
        } catch (t: Throwable) {
            logger.e(TAG, "engine start failed: ${t.message}", t)
            bridge.setError(Redactor.redact(t.message ?: t.javaClass.simpleName))
            cleanup()
            // The user pressed stop meanwhile: the stop job finishes the job.
            if (m.state.value == ConnectionState.STOPPING) return
            m.dispatch(ConnectionEvent.ErrorOccurred)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopEngine() {
        val m = bridge.machine
        val s = m.state.value
        if (s == ConnectionState.STOPPED) {
            stopSelf()
            return
        }
        if (s == ConnectionState.STOPPING) return
        monitorJob?.cancel()
        monitorJob = null
        m.dispatch(ConnectionEvent.StopRequested)
        showForeground(getString(R.string.notif_stopping))
        scope.launch {
            engineLock.withLock {
                cleanup()
                m.dispatch(ConnectionEvent.EngineStopped)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /**
     * Stops the engine. With [keepTunnel] the VPN interface stays open (libbox only holds a duplicate of its
     * descriptor), so apps cannot send traffic around the VPN while the engine restarts. Packets are dropped
     * until the next [openTun] replaces the interface.
     */
    private fun cleanup(keepTunnel: Boolean = false) {
        runCatching { server?.closeService() }.onFailure { logger.w(TAG, "closeService: ${it.message}") }
        runCatching { server?.close() }.onFailure { logger.w(TAG, "close: ${it.message}") }
        server = null
        runCatching { platform?.stopMonitor() }
        platform = null
        if (!keepTunnel) {
            runCatching { tunPfd?.close() }
            tunPfd = null
        }
        activeConfig = null
        if (!keepTunnel) bridge.setActive(null)
    }

    private fun ensureLibboxSetup() {
        if (!setupDone.compareAndSet(false, true)) return
        try {
            val work = File(filesDir, "work").also { it.mkdirs() }
            val o = SetupOptions()
            o.setBasePath(filesDir.absolutePath)
            o.setWorkingPath(work.absolutePath)
            o.setTempPath(cacheDir.absolutePath)
            o.setFixAndroidStack(Build.VERSION.SDK_INT in 24..25)
            o.setCommandServerListenPort(0)
            o.setCommandServerSecret("")
            o.setLogMaxLines(500)
            o.setDebug(false)
            Libbox.setup(o)
        } catch (t: Throwable) {
            setupDone.set(false)
            throw t
        }
    }

    // ---- health monitoring and reconnection ------------------------------------------------

    private fun startMonitor() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val tracker = HealthTracker()
            val power = getSystemService(PowerManager::class.java)
            // Check soon after the screen comes back, instead of waiting out the long screen-off delay.
            val screenOn = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    nudge.trySend(Unit)
                }
            }
            ContextCompat.registerReceiver(
                this@NexusVpnService,
                screenOn,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            coroutineContext.job.invokeOnCompletion { runCatching { unregisterReceiver(screenOn) } }
            launch {
                var seen = applied
                while (isActive) {
                    delay(1_500)
                    // Settings cannot be edited with the screen off, so the files are not read then.
                    if (!power.isInteractive) continue
                    val now = wanted()
                    // Stable for two ticks, so typing in a rules field does not restart on every key.
                    if (now != applied && now == seen && bridge.machine.state.value == ConnectionState.CONNECTED) reconnect()
                    seen = now
                }
            }
            while (isActive) {
                val wait = HealthSchedule.delayMs(tracker.consecutiveFailures, power.isInteractive)
                val nudged = withTimeoutOrNull(wait) {
                    nudge.receive()
                    true
                } ?: false
                if (nudged) delay(3_000)
                if (bridge.machine.state.value != ConnectionState.CONNECTED) continue
                val ok = healthCheck()
                if (!ok) logger.w(TAG, "health check failed (${tracker.consecutiveFailures + 1})")
                if (tracker.record(ok)) reconnect()
            }
        }
    }

    /** Sends a real request through the tunnel. Returns false if it does not complete normally. */
    private fun healthCheck(): Boolean =
        probe("https://www.gstatic.com/generate_204") || probe("https://cp.cloudflare.com/generate_204")

    private fun probe(url: String): Boolean = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        c.instanceFollowRedirects = false
        val code = c.responseCode
        c.disconnect()
        code == 204 || code == 200
    } catch (e: Exception) {
        false
    }

    private suspend fun reconnect() {
        engineLock.withLock {
            val m = bridge.machine
            if (!m.dispatch(ConnectionEvent.ConnectionLost)) return
            logger.w(TAG, "connection lost, reconnecting")
            showForeground(getString(R.string.notif_reconnecting))
            val delays = Backoff.reconnectDelaysMs
            var i = 0
            while (i < delays.size) {
                if (m.state.value != ConnectionState.RECONNECTING) return
                if (delays[i] > 0) delay(delays[i])
                // Offline (e.g. airplane mode): wait without spending attempts. The old tunnel stays up meanwhile.
                if (!hasPhysicalNetwork()) {
                    logger.i(TAG, "no network, waiting")
                    while (!hasPhysicalNetwork()) {
                        if (m.state.value != ConnectionState.RECONNECTING) return
                        delay(1_000)
                    }
                    delay(2_000) // let the new network settle
                }
                if (m.state.value != ConnectionState.RECONNECTING) return
                cleanup(keepTunnel = true)
                try {
                    // If plain DNS for the server name is tampered with, every second attempt uses DNS over HTTPS.
                    startCore(directDns = if (i % 2 == 1) "https" else "udp")
                    if (!healthCheck()) {
                        delay(1_500)
                        if (!healthCheck()) throw IllegalStateException("no connectivity after restart")
                    }
                    if (m.dispatch(ConnectionEvent.TunnelEstablished)) {
                        logger.i(TAG, "reconnected on attempt ${i + 1}")
                        showForeground(getString(R.string.notif_connected))
                    }
                    return
                } catch (t: Throwable) {
                    logger.w(TAG, "reconnect attempt ${i + 1} failed: ${t.message}")
                    // An attempt that failed because the network vanished again does not count.
                    if (hasPhysicalNetwork()) i++
                }
            }
            if (failover()) return
            if (m.state.value != ConnectionState.RECONNECTING) return
            cleanup()
            bridge.setError(getString(R.string.err_reconnect_failed))
            m.dispatch(ConnectionEvent.ErrorOccurred)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** Tries up to three other servers, best test result first. Restores the old selection if all fail. */
    private suspend fun failover(): Boolean {
        val m = bridge.machine
        val original = repo.selectedId() ?: return false
        val results = probes.load()
        val others = repo.list().map { it.id }
            .filter { it != original }
            .sortedBy { Ranking.score(results[it]) }
            .take(3)
        for (id in others) {
            while (!hasPhysicalNetwork()) {
                if (m.state.value != ConnectionState.RECONNECTING) return false
                delay(1_000)
            }
            if (m.state.value != ConnectionState.RECONNECTING) break
            cleanup(keepTunnel = true)
            try {
                // The user's own selection stays as it is; only this session uses the other server.
                startCore(serverId = id)
                if (!healthCheck()) {
                    delay(1_500)
                    if (!healthCheck()) throw IllegalStateException("no connectivity")
                }
                if (m.dispatch(ConnectionEvent.TunnelEstablished)) {
                    logger.i(TAG, "failover succeeded")
                    showForeground(getString(R.string.notif_connected))
                }
                return true
            } catch (t: Throwable) {
                logger.w(TAG, "failover attempt failed: ${t.message}")
            }
        }
        return false
    }

    /** True when a non-VPN network with internet capability exists. */
    @Suppress("DEPRECATION")
    private fun hasPhysicalNetwork(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { n ->
            val caps = cm.getNetworkCapabilities(n)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }

    // ---- tunnel ----------------------------------------------------------------------------

    /** Called by libbox (through [NexusPlatform]) when the sing-box tun inbound starts. */
    fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) throw IllegalStateException("VPN permission is not granted")
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(options.getMTU())
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        val inet4 = options.getInet4Address()
        while (inet4.hasNext()) {
            val p = inet4.next()
            builder.addAddress(p.address(), p.prefix())
        }
        val inet6 = options.getInet6Address()
        while (inet6.hasNext()) {
            val p = inet6.next()
            builder.addAddress(p.address(), p.prefix())
        }

        if (options.getAutoRoute()) {
            val dns = options.getDNSServerAddress()
            while (dns.hasNext()) builder.addDnsServer(dns.next())

            val r4 = options.getInet4RouteAddress()
            if (r4.hasNext()) {
                while (r4.hasNext()) {
                    val p = r4.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            } else if (options.getInet4Address().hasNext()) {
                builder.addRoute("0.0.0.0", 0)
            }
            val r6 = options.getInet6RouteAddress()
            if (r6.hasNext()) {
                while (r6.hasNext()) {
                    val p = r6.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            } else if (options.getInet6Address().hasNext()) {
                builder.addRoute("::", 0)
            }

            if (Build.VERSION.SDK_INT >= 33) {
                val x4 = options.getInet4RouteExcludeAddress()
                while (x4.hasNext()) {
                    val p = x4.next()
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                }
                val x6 = options.getInet6RouteExcludeAddress()
                while (x6.hasNext()) {
                    val p = x6.next()
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                }
            }

            val include = options.getIncludePackage()
            while (include.hasNext()) {
                val pkg = include.next()
                runCatching { builder.addAllowedApplication(pkg) }
                    .onFailure { logger.w(TAG, "allowed app not found: $pkg") }
            }
            val exclude = options.getExcludePackage()
            while (exclude.hasNext()) {
                val pkg = exclude.next()
                runCatching { builder.addDisallowedApplication(pkg) }
                    .onFailure { logger.w(TAG, "disallowed app not found: $pkg") }
            }
        }

        val pfd = builder.establish()
            ?: throw IllegalStateException("The system refused to create the VPN interface (permission revoked?)")
        // The new interface has already replaced the previous one, so closing the old descriptor leaks nothing.
        runCatching { tunPfd?.close() }
        tunPfd = pfd
        return pfd.fd
    }

    // ---- notification ----------------------------------------------------------------------

    private fun textFor(s: ConnectionState): String = when (s) {
        ConnectionState.CONNECTED -> getString(R.string.notif_connected)
        ConnectionState.RECONNECTING -> getString(R.string.notif_reconnecting)
        ConnectionState.STOPPING -> getString(R.string.notif_stopping)
        else -> getString(R.string.notif_starting)
    }

    private fun showForeground(text: String) {
        val nm = NotificationManagerCompat.from(this)
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.notif_channel))
                .build()
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, NexusVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nexus)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(listOfNotNull(text, repo.list().firstOrNull { it.id == bridge.activeServer.value }?.name).joinToString(" · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_stop), stop)
            .build()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
        )
    }
}
