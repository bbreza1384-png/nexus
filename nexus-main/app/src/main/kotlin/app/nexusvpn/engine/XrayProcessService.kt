package app.nexusvpn.engine

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process

/** Called by libnexusxray for every socket it opens. */
interface SocketProtector {
    fun protect(fd: Int): Boolean
}

/** Loaded only in the ":xray" process. */
object XrayNative {
    fun load() = System.loadLibrary("nexusxray")

    /** Null on success, else the core's UTF-8 error message. */
    external fun start(config: ByteArray, tunFd: Int, protector: SocketProtector): ByteArray?
    external fun stop()
    external fun stats(): LongArray?
    external fun version(): ByteArray
}

/** The Binder protocol between the app and the ":xray" process. */
internal object XrayIpc {
    const val DESCRIPTOR = "app.nexusvpn.engine.Xray"
    const val PING = IBinder.FIRST_CALL_TRANSACTION
    const val START = IBinder.FIRST_CALL_TRANSACTION + 1
    const val STATS = IBinder.FIRST_CALL_TRANSACTION + 2
    const val STOP = IBinder.FIRST_CALL_TRANSACTION + 3
    const val PROTECT = IBinder.FIRST_CALL_TRANSACTION + 4
}

/** Asks the VPN service, in the app process, to protect a socket of this process. */
private class RemoteProtector(private val remote: IBinder) : SocketProtector {
    override fun protect(fd: Int): Boolean = runCatching {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            ParcelFileDescriptor.fromFd(fd).use { copy ->
                data.writeInterfaceToken(XrayIpc.DESCRIPTOR)
                copy.writeToParcel(data, 0)
                remote.transact(XrayIpc.PROTECT, data, reply, 0)
            }
            reply.readInt() == 1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }.getOrDefault(false)
}

/**
 * Hosts Xray in a separate process: it has its own Go runtime, and a native crash here cannot take down the
 * process that holds the VPN interface. The process ends with every engine, which releases all descriptors.
 */
class XrayProcessService : Service() {

    @Volatile private var running = false

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in XrayIpc.PING..XrayIpc.STOP) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(XrayIpc.DESCRIPTOR)
            when (code) {
                XrayIpc.PING -> {
                    val result = runCatching {
                        XrayNative.load()
                        String(XrayNative.version())
                    }
                    reply?.writeInt(Process.myPid())
                    reply?.writeString(result.getOrNull())
                    reply?.writeString(result.exceptionOrNull()?.toString())
                }
                XrayIpc.START -> {
                    val config = data.createByteArray()
                    val tun = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                    val remote = data.readStrongBinder()
                    val error = runCatching {
                        XrayNative.load()
                        // The core owns the descriptor from here; the end of this process closes it in any case.
                        XrayNative.start(requireNotNull(config), tun.detachFd(), RemoteProtector(remote))
                            ?.let { String(it) }
                    }.getOrElse { it.toString() }
                    running = error == null
                    reply?.writeString(error)
                }
                XrayIpc.STATS -> reply?.writeLongArray(runCatching { XrayNative.stats() }.getOrNull())
                XrayIpc.STOP -> {
                    runCatching { XrayNative.stop() }
                    Process.killProcess(Process.myPid())
                }
            }
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /**
     * Nobody is bound any more: the app closed the engine or its process died. A core that keeps running would
     * hold the VPN interface with no way to protect its sockets.
     */
    override fun onUnbind(intent: Intent?): Boolean {
        if (running) {
            runCatching { XrayNative.stop() }
            Process.killProcess(Process.myPid())
        }
        return false
    }
}
