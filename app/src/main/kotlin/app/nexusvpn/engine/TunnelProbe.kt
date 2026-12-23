package app.nexusvpn.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/** Sends real traffic through the VPN network itself, so it can never succeed over Wi-Fi or mobile data. */
object TunnelProbe {
    @Suppress("DEPRECATION")
    private fun vpnNetwork(context: Context): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    /** True when one of [urls] answers 204 through the tunnel (DNS, TCP, TLS and HTTP all work). */
    fun web(context: Context, urls: List<String>): Boolean {
        val network = vpnNetwork(context) ?: return false
        return urls.any { url ->
            runCatching {
                val c = network.openConnection(URL(url)) as HttpURLConnection
                try {
                    c.connectTimeout = 5_000
                    c.readTimeout = 5_000
                    c.instanceFollowRedirects = false
                    c.useCaches = false
                    c.setRequestProperty("Connection", "close")
                    c.responseCode == 204
                } finally {
                    c.disconnect()
                }
            }.getOrDefault(false)
        }
    }

    /** True when a UDP request (NTP) gets an answer through the tunnel. Many servers do not relay UDP. */
    fun udp(context: Context): Boolean {
        val network = vpnNetwork(context) ?: return false
        return runCatching {
            DatagramSocket().use { socket ->
                network.bindSocket(socket)
                socket.soTimeout = 3_000
                val address: InetAddress = network.getByName("time.cloudflare.com")
                val request = ByteArray(48).also { it[0] = 0x1B }
                socket.send(DatagramPacket(request, request.size, address, 123))
                socket.receive(DatagramPacket(ByteArray(48), 48))
                true
            }
        }.getOrDefault(false)
    }
}
