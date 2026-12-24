package app.nexusvpn.engine

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.nexusvpn.R
import app.nexusvpn.core.ConnectionState
import app.nexusvpn.core.bench.Ranking
import app.nexusvpn.core.Logger
import app.nexusvpn.core.Redactor
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.Resolution
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.d
import app.nexusvpn.core.diagnostics.EventJournal
import app.nexusvpn.core.diagnostics.FailureKind
import app.nexusvpn.core.session.CrashLoopGuard
import app.nexusvpn.core.session.EngineSlot
import app.nexusvpn.core.e
import app.nexusvpn.core.health.HealthSchedule
import app.nexusvpn.core.health.HealthTracker
import app.nexusvpn.core.i
import app.nexusvpn.core.security.ConfigInspector
import app.nexusvpn.core.session.NetworkGate
import app.nexusvpn.core.session.NetworkStatus
import app.nexusvpn.core.session.SessionController
import app.nexusvpn.core.session.SessionFailure
import app.nexusvpn.core.session.SessionListener
import app.nexusvpn.core.session.SessionStatus
import app.nexusvpn.core.session.StartOrigin
import app.nexusvpn.core.session.TunnelDriver
import app.nexusvpn.core.session.TunnelSlot
import app.nexusvpn.core.w
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import kotlinx.coroutines.CoroutineExceptionHandler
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
        const val ACTION_RETRY = "app.nexusvpn.action.RETRY"
        private const val TAG = "NexusVpn"
        private const val CHANNEL_ID = "vpn_status"
        private const val NOTIFICATION_ID = 1
        private val setupDone = AtomicBoolean(false)

        /** One engine per process, whichever service instance started it. */
        private val engines = EngineSlot<Engine>(close = Engine::close)
    }

    /** One libbox instance. */
    private class Engine(private val server: CommandServer, val platform: NexusPlatform, private val logger: Logger) {
        fun start() = server.start()

        fun load(config: String) = server.startOrReloadService(config, OverrideOptions())

        fun close() {
            runCatching { server.closeService() }.onFailure { logger.w(TAG, "closeService: ${it.message}") }
            runCatching { server.close() }.onFailure { logger.w(TAG, "close: ${it.message}") }
            runCatching { platform.stopMonitor() }
        }
    }

    private val bridge: EngineBridge by inject()
    private val repo: ProfileRepository by inject()
    private val settingsStore: SettingsStore by inject()
    private val probes: ProbeStore by inject()
    private val logger: Logger by inject()
    private val journal: EventJournal by inject()

    private val guard by lazy { CrashLoopGuard(FileGuardStorage(this)) }

    // Nothing in this scope may take the process down: that would drop the VPN interface.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
            logger.e(TAG, "background task failed", t)
            journal.record("internal_error", t.javaClass.simpleName)
        },
    )
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    /** The only owner of the VPN interface. */
    private val tunnel = TunnelSlot<ParcelFileDescriptor>()

    private val main = Handler(Looper.getMainLooper())

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile private var applied: Pair<Long?, AppSettings>? = null
    @Volatile private var lastStartId = 0
    @Volatile private var lastState: ConnectionState? = null

    /** What the tunnel is built from; UI-only settings do not count. */
    private fun wanted(): Pair<Long?, AppSettings> = repo.selectedId() to
        effectiveSettings().copy(darkMode = true, persian = false, autoFastest = true, subscriptionMinutes = 0)

    /** Callbacks of one engine instance. Once that instance is replaced they are ignored. */
    private inner class EngineHandler(private val token: Long) : CommandServerHandler {
        override fun connectSSHAgent(): Int = throw UnsupportedOperationException("not supported")

        override fun getSystemProxyStatus(): SystemProxyStatus {
            val s = SystemProxyStatus()
            s.setAvailable(false)
            s.setEnabled(false)
            return s
        }

        override fun serviceReload() {
            if (!tunnel.isCurrent(token)) return
            logger.i(TAG, "reload requested by engine")
            controller.connectionLost()
        }

        override fun serviceStop() {
            if (!tunnel.isCurrent(token)) return
            // The engine gave up on its own. This is a failure, not a user disconnect: keep the tunnel.
            logger.w(TAG, "engine asked to stop")
            journal.record("engine_stopped_unexpectedly")
            controller.connectionLost()
        }

        override fun setSystemProxyEnabled(enabled: Boolean) {}

        override fun triggerNativeCrash() {}

        override fun writeDebugMessage(message: String?) {
            logger.d(TAG, message ?: "")
        }
    }

    private val driver = object : TunnelDriver {
        override fun startEngine(serverId: Long?, directDns: String, prepared: () -> Unit) {
            // A stop made while the configuration is being prepared must cancel this start.
            val ticket = engines.ticket()
            applied = wanted()
            val id = serverId ?: repo.selectedId()
            bridge.setActive(id)
            val resolved = repo.resolved(effectiveSettings(), id, directDns) ?: throw IllegalStateException("No configuration saved")
            val config = when (resolved) {
                is Resolution.Ok -> resolved.configJson
                is Resolution.Error -> throw IllegalStateException(resolved.message)
            }
            ensureLibboxSetup()
            Libbox.checkConfig(config)

            var token = 0L
            guard.engineStarting()
            engines.start(
                create = {
                    token = tunnel.newSession()
                    // False once the service is destroyed: no engine may be created after that.
                    check(tunnel.isCurrent(token)) { "The VPN service is closing" }
                    val platform = NexusPlatform(this@NexusVpnService, token, logger) { nudge.trySend(Unit) }
                    Engine(Libbox.newCommandServer(EngineHandler(token), platform), platform, logger)
                },
                run = { engine ->
                    engine.start()
                    prepared()
                    check(tunnel.isCurrent(token)) { "The VPN engine start was cancelled" }
                    engine.load(config)
                    if (tunnel.isCurrent(token)) {
                        val generated = resolved.summary != "sing-box JSON configuration"
                        bridge.setFacts(ConfigInspector.inspect(config, generated))
                    }
                },
                requested = ticket,
            )
        }

        override fun stopEngine() {
            // Invalidate first: callbacks made while closing must not act on the session.
            tunnel.endSession()
            bridge.setFacts(null)
            // Closing is native and can take long; the main thread (onDestroy) must not wait for it.
            engines.stop(async = Looper.myLooper() == Looper.getMainLooper())
            // Cleared only after the close returned, so a crash inside it is still noticed.
            guard.engineStopped()
        }

        override fun holdTunnel(): Boolean = tunnel.hold { establishBlockingTunnel() }

        override fun releaseTunnel() {
            tunnel.release()
            bridge.setActive(null)
        }

        override fun probe(): Boolean = healthCheck()

        override fun network(): NetworkStatus = networkStatus()

        override fun selection(): Long? = repo.selectedId()

        override fun failoverCandidates(): List<Long> {
            val original = repo.selectedId() ?: return emptyList()
            val results = probes.load()
            return repo.list().map { it.id }
                .filter { it != original }
                .sortedBy { Ranking.score(results[it]) }
        }
    }

    private val listener = object : SessionListener {
        override fun onStatus(status: SessionStatus) {
            bridge.setStatus(status.blocking, status.waiting)
            publishSystemProtection()
            if (status.state != lastState) {
                lastState = status.state
                journal.record("state", status.state.name + if (status.blocking) " blocking" else "")
            }
            val over = status.state == ConnectionState.DISCONNECTED ||
                (status.state == ConnectionState.ERROR && !status.blocking)
            if (!over) showForeground(textFor(status))
        }

        override fun onFailure(failure: SessionFailure, cause: Throwable?, blocking: Boolean) {
            val detail = cause?.let { Redactor.redact(it.message ?: it.javaClass.simpleName) }
            logger.e(TAG, "session failed: $failure $detail, blocking=$blocking", cause)
            val kind = FailureKind.of(cause)
            journal.record("session_failed", "$failure $kind ${detail.orEmpty()}")
            bridge.setError(
                when {
                    kind == FailureKind.CRASH_LOOP -> getString(R.string.err_crash_loop)
                    failure == SessionFailure.RECOVERY_FAILED -> getString(R.string.err_reconnect_failed)
                    else -> detail ?: getString(R.string.err_reconnect_failed)
                },
            )
        }

        override fun onAttemptFailed(cause: Throwable) {
            logger.w(TAG, "connection attempt failed: ${cause.message}")
            journal.record("attempt_failed", "${FailureKind.of(cause)} ${cause.message.orEmpty()}")
        }

        override fun onFlapping(delayMs: Long) {
            journal.record("unstable_connection", "waiting ${delayMs / 1000}s")
        }

        override fun onEnded() {
            // onStartCommand runs on the main thread, so deciding there cannot race with a new start.
            main.post {
                val state = bridge.machine.state.value
                val idle = state == ConnectionState.DISCONNECTED || (state == ConnectionState.ERROR && !controller.blocking)
                if (idle) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    // Does nothing when a newer command is already queued.
                    stopSelfResult(lastStartId)
                }
            }
        }
    }

    private val controller: SessionController by lazy {
        SessionController(scope, bridge.machine, driver, listener)
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(java.util.Locale(if (SettingsStore(newBase).load().persian) "fa" else "en"))
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate() {
        super.onCreate()
        watchNetworks()
        startMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val state = bridge.machine.state.value
        when (intent?.action) {
            // null: Android restarted the killed service. SERVICE_INTERFACE: Always-on VPN.
            null, SERVICE_INTERFACE -> startBySystem()
            ACTION_START -> {
                if (state == ConnectionState.DISCONNECTED || state == ConnectionState.ERROR) guard.reset()
                start(StartOrigin.USER)
            }
            ACTION_STOP -> {
                journal.record("user_stop")
                controller.stop()
            }
            ACTION_RETRY -> {
                if (state == ConnectionState.ERROR) guard.reset()
                controller.retry()
                if (state == ConnectionState.DISCONNECTED) stopSelfResult(startId)
            }
            else -> if (state == ConnectionState.DISCONNECTED) stopSelfResult(startId)
        }
        return if (intent?.action == ACTION_STOP) START_NOT_STICKY else START_STICKY
    }

    private fun startBySystem() {
        // While this process already runs a session, the marker belongs to that session, not to a dead one.
        val report = if (bridge.machine.state.value == ConnectionState.DISCONNECTED) guard.onSystemStart() else null
        if (report?.previousEngineLost == true) journal.record("process_lost_with_engine_running")
        if (report?.crashLoop == true) journal.record("crash_loop", "engine start held back")
        start(StartOrigin.SYSTEM, holdOnly = report?.crashLoop == true)
    }

    private fun start(origin: StartOrigin, holdOnly: Boolean = false) {
        // Must happen right away for every start command, accepted or not.
        if (!showForeground(getString(R.string.notif_starting))) {
            // Android refused the foreground service (for example, the VPN permission is gone).
            stopSelf()
            return
        }
        journal.record("start_requested", origin.name)
        if (!controller.start(origin, holdOnly)) logger.w(TAG, "start ignored in state ${bridge.machine.state.value}")
    }

    override fun onRevoke() {
        logger.w(TAG, "VPN permission revoked by the system or another VPN app")
        journal.record("vpn_permission_revoked")
        controller.stop()
    }

    override fun onDestroy() {
        scope.cancel()
        controller.destroy()
        // No late engine callback may open a new interface from here on.
        tunnel.seal()
        // Catches an engine whose creation overlapped the teardown above.
        engines.stop(async = true)
        networkCallback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        bridge.setSystemProtection(null)
        bridge.setFacts(null)
        super.onDestroy()
    }

    // ---- engine helpers --------------------------------------------------------------------

    /** The app's own traffic must always use the tunnel, otherwise the health check would test the wrong path. */
    private fun effectiveSettings(): AppSettings {
        val s = settingsStore.load()
        return when (s.splitMode) {
            SplitMode.INCLUDE -> if (s.splitPackages.isEmpty()) s else s.copy(splitPackages = s.splitPackages + packageName)
            SplitMode.EXCLUDE -> s.copy(splitPackages = s.splitPackages - packageName)
            SplitMode.OFF -> s
        }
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

    // ---- health monitoring -----------------------------------------------------------------

    private fun startMonitor() {
        scope.launch {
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
                    if (!power.isInteractive || applied == null) continue
                    // A failed read (storage) must not end the watcher.
                    val now = runCatching { wanted() }.getOrNull() ?: continue
                    // Stable for two ticks, so typing in a rules field does not restart on every key.
                    if (now != applied && now == seen) {
                        if (bridge.machine.state.value == ConnectionState.CONNECTED) controller.connectionLost(rebuild = true)
                        else if (controller.blocking) controller.retry()
                    }
                    seen = now
                }
            }
            var generation = tunnel.generation
            while (isActive) {
                val wait = HealthSchedule.delayMs(tracker.consecutiveFailures, power.isInteractive)
                val nudged = withTimeoutOrNull(wait) {
                    nudge.receive()
                    true
                } ?: false
                if (nudged) delay(3_000)
                publishSystemProtection()
                // Failures counted against an earlier engine say nothing about this one.
                if (generation != tunnel.generation) {
                    generation = tunnel.generation
                    tracker.record(true)
                }
                if (bridge.machine.state.value != ConnectionState.CONNECTED) {
                    tracker.record(true)
                    continue
                }
                val ok = healthCheck()
                // The engine was replaced while the request was running.
                if (generation != tunnel.generation) continue
                if (!ok) {
                    logger.w(TAG, "health check failed (${tracker.consecutiveFailures + 1})")
                    journal.record("health_check_failed", "${tracker.consecutiveFailures + 1}")
                }
                if (tracker.record(ok)) {
                    journal.record("tunnel_stalled")
                    controller.connectionLost()
                }
            }
        }
    }

    /** A blocked session has no engine watching the network, so the service watches too. */
    private fun watchNetworks() {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = controller.retry(byUser = false)
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, cb) }
            .onSuccess { networkCallback = cb }
            .onFailure { logger.w(TAG, "network callback: ${it.message}") }
    }

    /** Sends a real request through the tunnel. Returns false if it does not complete normally. */
    private fun healthCheck(): Boolean =
        probe("https://www.gstatic.com/generate_204") || probe("https://cp.cloudflare.com/generate_204")

    private fun probe(url: String): Boolean = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        c.instanceFollowRedirects = false
        // A kept-alive connection from before the tunnel could answer without going through it.
        c.useCaches = false
        c.setRequestProperty("Connection", "close")
        val code = c.responseCode
        c.disconnect()
        code == 204 || code == 200
    } catch (e: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    private fun networkStatus(): NetworkStatus {
        val cm = getSystemService(ConnectivityManager::class.java)
        return NetworkGate.status(
            cm.allNetworks.mapNotNull { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
                NetworkGate.Snapshot(
                    internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                    captivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
                )
            },
        )
    }

    /** Android tells a running VPN service (API 29+) whether Always-on and lockdown are on. */
    private fun publishSystemProtection() {
        if (Build.VERSION.SDK_INT < 29) return
        runCatching { bridge.setSystemProtection(EngineBridge.SystemProtection(isAlwaysOn, isLockdownEnabled)) }
    }

    // ---- tunnel ----------------------------------------------------------------------------

    /** Called by libbox (through [NexusPlatform]) when the sing-box tun inbound starts. */
    fun openTun(options: TunOptions, token: Long): Int {
        if (prepare(this) != null) throw IllegalStateException("VPN permission is not granted")
        // Without routes the interface would be up while all traffic goes around it.
        if (!options.getAutoRoute()) throw IllegalStateException("The configuration does not route device traffic")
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

        // The new interface replaces the previous one before the slot closes the old descriptor.
        val pfd = tunnel.replace(token) {
            builder.establish()
                ?: throw IllegalStateException("The system refused to create the VPN interface (permission revoked?)")
        }
        engines.current()?.platform?.applyUnderlyingNetwork()
        return pfd.fd
    }

    /**
     * An interface that routes everything and is never read, so packets are dropped. Split tunneling is kept:
     * apps the user left outside the VPN stay outside it.
     */
    private fun establishBlockingTunnel(): ParcelFileDescriptor? {
        if (prepare(this) != null) return null
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .addAddress("172.19.0.1", 30)
            .addAddress("fdfe:dcba:9876::1", 126)
            .addDnsServer("172.19.0.2")
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        val settings = effectiveSettings()
        if (settings.splitPackages.isNotEmpty()) {
            for (pkg in settings.splitPackages) {
                runCatching {
                    when (settings.splitMode) {
                        SplitMode.INCLUDE -> builder.addAllowedApplication(pkg)
                        SplitMode.EXCLUDE -> builder.addDisallowedApplication(pkg)
                        SplitMode.OFF -> builder
                    }
                }.onFailure { logger.w(TAG, "split tunnel app not found: $pkg") }
            }
        }
        return builder.establish()
    }


    // ---- notification ----------------------------------------------------------------------

    private fun textFor(s: SessionStatus): String = getString(
        when {
            s.waiting == NetworkStatus.NONE -> R.string.notif_offline
            s.waiting == NetworkStatus.CAPTIVE_PORTAL -> R.string.notif_captive
            s.state == ConnectionState.ERROR && s.blocking -> R.string.notif_blocked
            s.state == ConnectionState.ERROR -> R.string.state_failed
            s.state == ConnectionState.CONNECTED -> R.string.notif_connected
            s.state == ConnectionState.RECONNECTING -> R.string.notif_reconnecting
            s.state == ConnectionState.FAILING_OVER -> R.string.notif_failover
            s.state == ConnectionState.STOPPING -> R.string.notif_stopping
            else -> R.string.notif_starting
        },
    )

    /** False when Android refused; a background update must never crash the process for that. */
    private fun showForeground(text: String): Boolean = runCatching { postForeground(text) }
        .onFailure {
            logger.w(TAG, "foreground notification refused: ${it.message}")
            journal.record("foreground_refused", it.javaClass.simpleName)
        }
        .isSuccess

    private fun postForeground(text: String) {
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
            .setStyle(NotificationCompat.BigTextStyle())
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
