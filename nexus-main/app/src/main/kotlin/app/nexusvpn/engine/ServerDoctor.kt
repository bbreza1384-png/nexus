package app.nexusvpn.engine

import app.nexusvpn.core.config.Protocols
import app.nexusvpn.core.health.ServerVerdict
import app.nexusvpn.core.health.ServerVerdicts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Reaches a server step by step (name, port, TLS, WebSocket). Run it with the VPN off. */
object ServerDoctor {
    data class Report(val verdict: ServerVerdict, val address: String?, val detail: String?)

    private const val TIMEOUT_MS = 6_000

    suspend fun examine(outbound: Map<*, *>): Report? = withContext(Dispatchers.IO) {
        // A WireGuard endpoint keeps its server address in the first peer.
        val peer = (outbound["peers"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val host = (outbound["server"] ?: peer?.get("address"))?.toString() ?: return@withContext null
        val port = (outbound["server_port"] ?: peer?.get("port"))?.toString()?.toIntOrNull() ?: return@withContext null
        val udp = Protocols.isUdp(outbound["type"].toString())
        val tlsMap = outbound["tls"] as? Map<*, *>
        val transport = outbound["transport"] as? Map<*, *>
        // QUIC-based and Reality servers do not answer an ordinary TLS handshake, so only name and port are checked.
        val checkTls = tlsMap != null && tlsMap["reality"] == null && !udp
        val sni = tlsMap?.get("server_name")?.toString() ?: host
        val path = transport?.takeIf { it["type"] == "ws" }?.get("path")?.toString()
        val wsHost = ((transport?.get("headers") as? Map<*, *>)?.get("Host") ?: host).toString()

        val address = runCatching { InetAddress.getByName(host) }.getOrNull()
        if (address == null) return@withContext Report(ServerVerdicts.of(false, false, null, null, false), null, null)
        val ip = address.hostAddress
        fun connect() = Socket().apply {
            connect(InetSocketAddress(address, port), TIMEOUT_MS)
            soTimeout = TIMEOUT_MS
        }
        if (udp) return@withContext Report(ServerVerdict.REACHABLE, ip, "UDP")
        val tcp = runCatching { connect().close() }
        if (tcp.isFailure) {
            return@withContext Report(ServerVerdicts.of(true, false, null, null, false), ip, tcp.exceptionOrNull()?.message)
        }

        var detail: String? = null
        var tls: Boolean? = null
        var webSocket: Boolean? = null
        if (checkTls) {
            tls = try {
                connect().use { raw ->
                    val socket = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, sni, port, true) as SSLSocket
                    if (tlsMap?.get("insecure") != true) {
                        socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    }
                    socket.startHandshake()
                    if (path != null) webSocket = upgrade(socket, path, wsHost)
                }
                true
            } catch (e: Exception) {
                detail = e.message
                false
            }
        } else if (path != null && tlsMap == null) {
            webSocket = runCatching { connect().use { upgrade(it, path, wsHost) } }.getOrDefault(false)
        }
        val plain = tls == false && path != null &&
            runCatching { connect().use { upgrade(it, path, wsHost) } }.getOrDefault(false)
        Report(ServerVerdicts.of(true, true, tls, webSocket, plain), ip, detail)
    }

    private fun upgrade(socket: Socket, path: String, host: String): Boolean {
        val request = "GET ${if (path.startsWith("/")) path else "/$path"} HTTP/1.1\r\n" +
            "Host: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n"
        socket.getOutputStream().apply {
            write(request.toByteArray())
            flush()
        }
        val line = socket.getInputStream().bufferedReader().readLine() ?: return false
        return line.startsWith("HTTP/1.1 101")
    }
}
