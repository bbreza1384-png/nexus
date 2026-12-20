package app.nexusvpn.engine

import app.nexusvpn.core.bench.Connector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.coroutines.resume

/** Measures a real TCP handshake to the server. Cancelling closes the socket immediately. */
class SocketConnector : Connector {
    override suspend fun connect(host: String, port: Int, timeoutMs: Int): Long? = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine<Long?> { cont ->
            val socket = Socket()
            cont.invokeOnCancellation { runCatching { socket.close() } }
            try {
                val address = InetSocketAddress(host, port)
                if (address.isUnresolved) {
                    runCatching { socket.close() }
                    cont.resume(null)
                } else {
                    val start = System.nanoTime()
                    socket.connect(address, timeoutMs)
                    val ms = (System.nanoTime() - start) / 1_000_000
                    runCatching { socket.close() }
                    cont.resume(ms)
                }
            } catch (e: Exception) {
                runCatching { socket.close() }
                cont.resume(null)
            }
        }
    }
}
