package app.nexusvpn.engine

import app.nexusvpn.core.diagnostics.SocketProtection
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.VpnService
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import app.nexusvpn.BuildConfig
import app.nexusvpn.core.Logger
import app.nexusvpn.core.config.JsonReader
import app.nexusvpn.core.engine.EngineAvailability
import app.nexusvpn.core.engine.EngineConfiguration
import app.nexusvpn.core.engine.EngineDescriptor
import app.nexusvpn.core.engine.EngineError
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.engine.TrafficSnapshot
import app.nexusvpn.core.engine.VpnEngine
import app.nexusvpn.core.engine.VpnEngineFactory
import app.nexusvpn.core.engine.XrayCapabilities
import app.nexusvpn.core.i
import app.nexusvpn.core.w
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "NexusXray"
private const val CONNECT_TIMEOUT_S = 10L
private const val STOP_TIMEOUT_S = 3L

private fun <T> IBinder.call(code: Int, write: Parcel.() -> Unit = {}, read: Parcel.() -> T): T {
    val data = Parcel.obtain()
    val reply = Parcel.obtain()
    try {
        data.writeInterfaceToken(XrayIpc.DESCRIPTOR)
        data.write()
        check(transact(code, data, reply, 0)) { "The Xray process did not answer" }
        return reply.read()
    } finally {
        data.recycle()
        reply.recycle()
    }
}

/** A binding to the ":xray" process. [connect] blocks, so it must not run on the main thread. */
private class XrayConnection(private val app: Context) : ServiceConnection {
    private val connected = CountDownLatch(1)
    @Volatile private var remote: IBinder? = null
    private var bound = false

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        remote = service
        connected.countDown()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        remote = null
    }

    fun connect(): IBinder {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Xray cannot be started on the main thread" }
        bound = app.bindService(
            Intent(app, XrayProcessService::class.java), this, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
        )
        check(bound && connected.await(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)) { "The Xray process did not start" }
        return checkNotNull(remote) { "The Xray process stopped while starting" }
    }

    fun unbind() {
        if (bound) runCatching { app.unbindService(this) }
        bound = false
    }
}

/** Returns the process id. Throws if the library cannot be loaded there. */
private fun IBinder.ping(): Int = call(XrayIpc.PING) {
    val pid = readInt()
    val version = readString()
    val error = readString()
    check(version != null) { "Xray could not be loaded: $error" }
    pid
}

class XrayEngineFactory(context: Context, private val logger: Logger) : VpnEngineFactory<AndroidEngineHost> {

    private val app = context.applicationContext
    private var loaded = false

    override val descriptor = EngineDescriptor(EngineType.XRAY, XrayCapabilities.value)

    override fun availability(): EngineAvailability = when {
        !BuildConfig.XRAY_INCLUDED -> EngineAvailability.Unavailable("it is not included in this build")
        "arm64-v8a" !in Build.SUPPORTED_ABIS -> EngineAvailability.Unavailable("it needs an arm64 device")
        else -> EngineAvailability.Available
    }

    /** Proves once that the library really loads in its process. */
    @Synchronized
    override fun initialize() {
        if (loaded) return
        val connection = XrayConnection(app)
        try {
            connection.connect().ping()
            loaded = true
        } finally {
            connection.unbind()
        }
    }

    /**
     * Shape check only. The core itself checks the configuration at start: doing it here would need a second
     * instance in the process that may be running one. A rejected start keeps traffic blocked.
     */
    override fun validate(configuration: EngineConfiguration) {
        val root = runCatching { JsonReader.parse(configuration.content) as Map<*, *> }.getOrNull()
        if (root == null || "inbounds" !in root || "outbounds" !in root || configuration.tun == null) {
            throw EngineError.InvalidConfiguration("The Xray configuration is incomplete.")
        }
    }

    override fun create(host: AndroidEngineHost): VpnEngine = XrayEngine(app, host, logger)
}

/** Lets the ":xray" process protect its sockets through the running VPN service. */
private class ProtectBinder(private val service: VpnService) : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != XrayIpc.PROTECT) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(XrayIpc.DESCRIPTOR)
        val ok = ParcelFileDescriptor.CREATOR.createFromParcel(data).use { SocketProtection.record(service.protect(it.fd)) }
        reply?.writeInt(if (ok) 1 else 0)
        return true
    }
}

private class XrayEngine(
    private val app: Context,
    private val host: AndroidEngineHost,
    private val logger: Logger,
) : VpnEngine {

    private val connection = XrayConnection(app)
    private val dead = CountDownLatch(1)
    @Volatile private var closing = false
    @Volatile private var remote: IBinder? = null
    @Volatile private var pid = 0

    override fun start(configuration: EngineConfiguration, prepared: () -> Unit) {
        var spec = requireNotNull(configuration.tun) { "No VPN interface description" }
        // With "only these apps", this app must be one of them, or its health check would bypass the tunnel.
        if (spec.includedPackages.isNotEmpty()) {
            spec = spec.copy(includedPackages = (spec.includedPackages + app.packageName).distinct())
        }
        val binder = connection.connect()
        binder.linkToDeath(
            {
                remote = null
                dead.countDown()
                if (!closing) host.onEngineStopped()
            },
            0,
        )
        remote = binder
        pid = binder.ping()
        if (closing) {
            // close() ran while we were binding and could not release a binding that did not exist yet.
            connection.unbind()
            error("The VPN engine start was cancelled")
        }
        prepared()

        // The VPN service keeps the original descriptor; Xray gets its own copy.
        ParcelFileDescriptor.fromFd(host.openTun(spec)).use { tun ->
            val error = binder.call(
                XrayIpc.START,
                {
                    writeByteArray(configuration.content.toByteArray())
                    tun.writeToParcel(this, 0)
                    writeStrongBinder(ProtectBinder(host.vpnService))
                },
                { readString() },
            )
            check(error == null) { "Xray could not start: $error" }
        }
        logger.i(TAG, "started")
    }

    override fun trafficStats(): TrafficSnapshot? {
        val binder = remote ?: return null
        return runCatching {
            binder.call(XrayIpc.STATS) { createLongArray() }?.let { TrafficSnapshot(it[0], it[1]) }
        }.getOrNull()
    }

    /** Returns only after the process is gone, so its copy of the interface is certainly closed. */
    override fun close() {
        closing = true
        val binder = remote
        connection.unbind()
        if (binder == null) return
        runCatching {
            val data = Parcel.obtain()
            try {
                data.writeInterfaceToken(XrayIpc.DESCRIPTOR)
                binder.transact(XrayIpc.STOP, data, null, IBinder.FLAG_ONEWAY)
            } finally {
                data.recycle()
            }
        }
        if (!dead.await(STOP_TIMEOUT_S, TimeUnit.SECONDS) && pid != 0) {
            logger.w(TAG, "the Xray process did not stop in time and is killed")
            Process.killProcess(pid)
        }
    }
}
