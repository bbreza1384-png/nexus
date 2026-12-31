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
import app.nexusvpn.core.config.SecurityCheck
import app.nexusvpn.core.config.SplitMode
import app.nexusvpn.core.engine.Attempt
import app.nexusvpn.core.engine.ConfigConversion
import app.nexusvpn.core.engine.ConfigFormat
import app.nexusvpn.core.engine.ConversionInput
import app.nexusvpn.core.engine.EngineError
import app.nexusvpn.core.engine.EnginePreference
import app.nexusvpn.core.engine.EngineManager
import app.nexusvpn.core.engine.EngineMemory
import app.nexusvpn.core.engine.WayRecord
import app.nexusvpn.core.engine.EnginePlan
import app.nexusvpn.core.engine.EngineRequirements
import app.nexusvpn.core.engine.IpRange
import app.nexusvpn.core.engine.TunSpec
import app.nexusvpn.core.diagnostics.EventJournal
import app.nexusvpn.core.diagnostics.FailureKind
import app.nexusvpn.core.session.CrashLoopGuard
import app.nexusvpn.core.e
import app.nexusvpn.core.health.HealthSchedule
import app.nexusvpn.core.health.HealthTracker
import app.nexusvpn.core.i
import app.nexusvpn.core.security.ConfigInspector
import app.nexusvpn.core.diagnostics.SocketProtection
import app.nexusvpn.core.session.ConfigRevision
import app.nexusvpn.core.session.watchConfigDrift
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
import app.nexusvpn.core.health.ParallelProbe
import org.koin.android.ext.android.inject
import java.net.HttpURLConnection
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.engine.StoredEngineConfig
import java.net.InetAddress
import java.net.URL

class NexusVpnService : VpnService() {

    companion object {
        const val ACTION_START = "app.nexusvpn.action.START"
        const val ACTION_STOP = "app.nexusvpn.action.STOP"
        const val ACTION_RETRY = "app.nexusvpn.action.RETRY"
        private const val TAG = "NexusVpn"
        private const val CHANNEL_ID = "vpn_status"
        private const val NOTIFICATION_ID = 1
        private const val CONNECT_PROBE_MS = 8_000
        // Longer while connected, so a slow network is not mistaken for a stalled tunnel.
        private const val MONITOR_PROBE_MS = 5_000
        private val PROBE_URLS =
            listOf("https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204")
    }

    /** A process-wide singleton, so a new service instance cannot overlap the previous engine. */
    private val engines: EngineManager<AndroidEngineHost> by inject()
    private val conversion: ConfigConversion by inject()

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

    @Volatile private var applied: Triple<Long?, AppSettings, String?>? = null
    @Volatile private var lastStartId = 0
    @Volatile private var lastState: ConnectionState? = null

    /** What the tunnel is built from; UI-only settings do not count. */
    private fun wanted(): Triple<Long?, AppSettings, String?> {
        val id = repo.selectedId()
        val settings = effectiveSettings()
            .copy(darkMode = true, persian = false, autoFastest = true, subscriptionMinutes = 0)
        return Triple(id, settings, id?.let { repo.preferredEngine(it) })
    }

    /** What one engine instance may ask of this service. Requests of a replaced engine are ignored. */
    private inner class SessionHost(private val token: Long) : AndroidEngineHost {
        override val vpnService: VpnService get() = this@NexusVpnService

        override fun openTun(spec: TunSpec): Int = this@NexusVpnService.openTun(spec, token)

        override fun onReloadRequested() {
            if (tunnel.isCurrent(token)) controller.connectionLost()
        }

        override fun onEngineStopped() {
            if (!tunnel.isCurrent(token)) return
            // The engine gave up on its own. This is a failure, not a user disconnect: keep the tunnel.
            journal.record("engine_stopped_unexpectedly")
            engines.engineFailed("The engine stopped unexpectedly")
            controller.connectionLost()
        }

        override fun onNetworkChanged() {
            nudge.trySend(Unit)
        }
    }

    private val driver = object : TunnelDriver {
        private val memory by lazy { getSharedPreferences("engine_memory", Context.MODE_PRIVATE) }

        private val addresses by lazy { ServerAddress(applicationContext) }

        /** The kind of network the running attempt started on. */
        @Volatile private var startedOn = "other"

        private fun memoryKey(id: Long, kind: String, attempt: Attempt): String = "$id|3|$kind|${attempt.id}"

        private fun recordOf(key: String): WayRecord = WayRecord.decode(memory.getString(key, null))

        override fun attempts(serverId: Long?): List<Attempt> {
            val id = serverId ?: repo.selectedId()
            val source = id?.let { repo.source(it) } ?: throw IllegalStateException("No configuration saved")
            val settings = effectiveSettings()
            val chosen = EnginePreference.fromIds(source.preferredEngine, settings.engine)
            val plan = EnginePlan.build(
                payload = if (source.protocol == "json") null else source.config.payload,
                settings = settings,
                serverChoice = chosen.profile,
                appChoice = chosen.user,
                lastGood = null,
                xrayAvailable = app.nexusvpn.BuildConfig.XRAY_INCLUDED &&
                    "arm64-v8a" in android.os.Build.SUPPORTED_ABIS,
            )
            val all = if (source.protocol == "json") plan else withFallbacks(plan, source.config)
            // Recent successes go first and repeated failures last, for this server on this kind of network.
            val kind = addresses.networkKind()
            return EngineMemory.order(all, System.currentTimeMillis()) { recordOf(memoryKey(id, kind, it)) }
        }

        /**
         * The usual ways come first and are unchanged. Behind them: two tries with addresses from the phone's
         * own DNS, and for sing-box a fragmented TLS greeting. Nothing is looked up here.
         */
        private fun withFallbacks(plan: List<Attempt>, config: StoredEngineConfig): List<Attempt> {
            val first = plan.firstOrNull() ?: return plan
            val extra = ArrayList<Attempt>()
            if (addresses.nameIn(config.payload) != null) {
                extra += Attempt(first.engine, "system")
                extra += Attempt(first.engine, "system2")
            }
            if (plan.any { it.engine == EngineType.SING_BOX } && addresses.fragmented(config) != null) {
                extra += Attempt(EngineType.SING_BOX, "fragment")
            }
            return plan + extra
        }

        override fun succeeded(serverId: Long?, attempt: Attempt) {
            val id = serverId ?: repo.selectedId() ?: return
            val record = EngineMemory.succeeded(System.currentTimeMillis())
            memory.edit().putString(memoryKey(id, startedOn, attempt), record.encode()).apply()
            report(id, attempt, true)
        }

        override fun failed(serverId: Long?, attempt: Attempt) {
            val id = serverId ?: repo.selectedId() ?: return
            val key = memoryKey(id, startedOn, attempt)
            val record = EngineMemory.failed(recordOf(key), System.currentTimeMillis())
            memory.edit().putString(key, record.encode()).apply()
            report(id, attempt, false)
        }

        private fun report(id: Long, attempt: Attempt, worked: Boolean) {
            if (!attempt.directDns.startsWith("system")) return
            val name = repo.source(id)?.let { addresses.nameIn(it.config.payload) } ?: return
            addresses.report(name, worked)
        }

        override fun startEngine(serverId: Long?, attempt: Attempt, prepared: () -> Unit) {
            // A stop made while the configuration is being prepared must cancel this start.
            val ticket = engines.ticket()
            applied = wanted()
            startedOn = addresses.networkKind()
            val id = serverId ?: repo.selectedId()
            bridge.setActive(id)
            val settings = effectiveSettings()
            val source = id?.let { repo.source(it) } ?: throw IllegalStateException("No configuration saved")
            val requirements = EngineRequirements.forProfile(source.protocol, settings)
            val preference = EnginePreference(profile = attempt.engine)
            // Selection, conversion and validation happen before anything is created.
            var config = source.config
            var directDns = attempt.directDns
            if (directDns.startsWith("system")) {
                directDns = if (attempt.engine == EngineType.XRAY) "https" else "udp"
                val name = addresses.nameIn(config.payload)
                if (name != null) {
                    val address = addresses.lookup(name, settings.ipv6)
                        ?: throw IllegalStateException("DNS lookup of the server's name failed")
                    config = addresses.dial(config, address, attempt.engine)
                }
            } else if (directDns == "fragment") {
                directDns = "udp"
                config = addresses.fragmented(config) ?: config
            }
            val plan = engines.prepare(requirements, preference) { type ->
                conversion.convert(type, ConversionInput(source.protocol, config, settings, directDns))
            }

            var token = 0L
            SocketProtection.reset()
            guard.engineStarting()
            engines.start(
                prepared = plan,
                requested = ticket,
                host = {
                    token = tunnel.newSession()
                    // False once the service is destroyed: no engine may be created after that.
                    check(tunnel.isCurrent(token)) { "The VPN service is closing" }
                    SessionHost(token)
                },
                onPrepared = {
                    prepared()
                    check(tunnel.isCurrent(token)) { "The VPN engine start was cancelled" }
                },
            )
            if (tunnel.isCurrent(token)) {
                val generated = plan.configuration.format == ConfigFormat.GENERATED
                bridge.setFacts(ConfigInspector.inspect(plan.configuration.content, generated))
            }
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

        override fun probe(): Boolean = healthCheck(CONNECT_PROBE_MS)

        override fun network(): NetworkStatus = networkStatus()

        override fun selection(): Long? = repo.selectedId()

        override fun failoverCandidates(): List<Long> {
            val original = repo.selectedId() ?: return emptyList()
            val results = probes.load()
            val chosen = repo.outbound(original)
            // Failover never moves to a server with weaker settings than the one the user chose.
            return repo.list().map { it.id }
                .filter { it != original }
                .sortedBy { Ranking.score(results[it]) }
                .asSequence()
                .filterNot { SecurityCheck.isWeaker(repo.outbound(it), chosen) }
                .take(3)
                .toList()
        }
    }

    private val listener = object : SessionListener {
        override fun onStatus(status: SessionStatus) {
            bridge.setStatus(status.blocking, status.waiting)
            if (status.state != ConnectionState.CONNECTED) bridge.setDegraded(false)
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
                    cause is EngineError -> engineErrorText(cause)
                    failure == SessionFailure.RECOVERY_FAILED -> getString(R.string.err_reconnect_failed)
                    detail != null -> listOfNotNull(hintFor(kind), detail).joinToString("\n")
                    else -> getString(R.string.err_reconnect_failed)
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

    private fun engineErrorText(error: EngineError): String = when (error) {
        is EngineError.NotRegistered -> getString(R.string.err_engine_missing, error.type.displayName)
        is EngineError.Unavailable -> getString(R.string.err_engine_unavailable, error.type.displayName)
        is EngineError.Unsupported -> getString(R.string.err_engine_unsupported, error.type.displayName) +
            // The reason names settings, never their values.
            "\n" + Redactor.redact(error.message.orEmpty())
        is EngineError.NoCompatibleEngine -> getString(R.string.err_engine_none)
        is EngineError.AmbiguousEngine -> getString(R.string.err_engine_choose)
        is EngineError.UnknownEngine -> getString(R.string.err_engine_unknown)
        is EngineError.InitializationFailed -> getString(R.string.err_engine_init, error.type.displayName)
        // Already says what is wrong with the configuration.
        is EngineError.InvalidConfiguration -> Redactor.redact(error.message.orEmpty())
    }

    /** A plain explanation in front of the engine's own message. The classification is a best effort. */
    private fun hintFor(kind: FailureKind): String? = when (kind) {
        FailureKind.DNS -> R.string.hint_dns
        FailureKind.TLS -> R.string.hint_tls
        FailureKind.AUTHENTICATION -> R.string.hint_auth
        FailureKind.NETWORK, FailureKind.NO_CONNECTIVITY -> R.string.hint_network
        FailureKind.PERMISSION -> R.string.hint_permission
        FailureKind.ENGINE_TIMEOUT, FailureKind.ENGINE_BUSY -> R.string.hint_engine
        FailureKind.CONFIG -> R.string.hint_config
        FailureKind.CANCELLED, FailureKind.CRASH_LOOP, FailureKind.ENGINE -> null
    }?.let { getString(it) }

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
                watchConfigDrift(
                    revision = ConfigRevision.value,
                    state = bridge.machine.state,
                    settleMs = 2_000,
                    applied = { applied },
                    wanted = ::wanted,
                    blocking = { controller.blocking },
                    rebuild = { controller.connectionLost(rebuild = true) },
                    retry = { controller.retry() },
                )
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
                    bridge.setDegraded(false)
                }
                if (bridge.machine.state.value != ConnectionState.CONNECTED) {
                    tracker.record(true)
                    continue
                }
                val ok = healthCheck()
                // The engine was replaced while the request was running.
                if (generation != tunnel.generation) continue
                bridge.setDegraded(!ok)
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
            override fun onAvailable(network: Network) {
                controller.retry(byUser = false)
                // A new network can strand the engine's connections; check soon instead of at the next period.
                nudge.trySend(Unit)
            }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, cb) }
            .onSuccess { networkCallback = cb }
            .onFailure { logger.w(TAG, "network callback: ${it.message}") }
    }

    /** Sends a real request through the tunnel. Returns false if it does not complete normally. */
    private fun healthCheck(timeoutMs: Int = MONITOR_PROBE_MS): Boolean =
        ParallelProbe.any(PROBE_URLS.map { url -> { probe(url, timeoutMs) } }, timeoutMs.toLong())

    private fun probe(url: String, timeoutMs: Int): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            // A kept-alive connection from before the tunnel could answer without going through it.
            c.useCaches = false
            c.setRequestProperty("Connection", "close")
            val code = c.responseCode
            code == 204 || code == 200
        } catch (e: Exception) {
            false
        } finally {
            // Also after a timeout, so failed checks do not hold their sockets.
            c?.disconnect()
        }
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

    /** Creates the interface a running engine asked for. */
    private fun openTun(spec: TunSpec, token: Long): Int {
        if (prepare(this) != null) throw IllegalStateException("VPN permission is not granted")
        // Without routes the interface would be up while all traffic goes around it.
        if (!spec.autoRoute) throw IllegalStateException("The configuration does not route device traffic")
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(spec.mtu)
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        for (a in spec.addresses4 + spec.addresses6) builder.addAddress(a.address, a.prefix)
        for (server in spec.dnsServers) builder.addDnsServer(server)
        for (r: IpRange in spec.effectiveRoutes) builder.addRoute(r.address, r.prefix)

        if (Build.VERSION.SDK_INT >= 33) {
            for (x in spec.excludedRoutes) {
                builder.excludeRoute(IpPrefix(InetAddress.getByName(x.address), x.prefix))
            }
        }

        for (pkg in spec.includedPackages) {
            runCatching { builder.addAllowedApplication(pkg) }
                .onFailure { logger.w(TAG, "allowed app not found: $pkg") }
        }
        for (pkg in spec.excludedPackages) {
            runCatching { builder.addDisallowedApplication(pkg) }
                .onFailure { logger.w(TAG, "disallowed app not found: $pkg") }
        }

        // The new interface replaces the previous one before the slot closes the old descriptor.
        val pfd = tunnel.replace(token) {
            builder.establish()
                ?: throw IllegalStateException("The system refused to create the VPN interface (permission revoked?)")
        }
        engines.onTunnelOpened()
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
            .setContentText(listOfNotNull(text, bridge.activeServer.value?.let { repo.name(it) }).joinToString(" · "))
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
