package app.nexusvpn.core.health

/** Which step of reaching a server fails. */
enum class ServerVerdict { DNS_FAILED, PORT_CLOSED, TLS_NOT_SPOKEN, TLS_FAILED, WEBSOCKET_REFUSED, REACHABLE }

object ServerVerdicts {
    /**
     * [tls] and [webSocket] are null when the server's settings do not use that layer.
     * [plainWebSocket] is true when the server accepted a WebSocket upgrade without TLS.
     */
    fun of(dns: Boolean, tcp: Boolean, tls: Boolean?, webSocket: Boolean?, plainWebSocket: Boolean): ServerVerdict = when {
        !dns -> ServerVerdict.DNS_FAILED
        !tcp -> ServerVerdict.PORT_CLOSED
        tls == false && plainWebSocket -> ServerVerdict.TLS_NOT_SPOKEN
        tls == false -> ServerVerdict.TLS_FAILED
        webSocket == false -> ServerVerdict.WEBSOCKET_REFUSED
        else -> ServerVerdict.REACHABLE
    }
}
