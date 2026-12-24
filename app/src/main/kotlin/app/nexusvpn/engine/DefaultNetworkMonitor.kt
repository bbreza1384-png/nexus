package app.nexusvpn.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import app.nexusvpn.core.Logger
import app.nexusvpn.core.w
import io.nekohasekai.libbox.InterfaceUpdateListener

/**
 * Tracks the best physical (non-VPN) network and tells libbox when it changes.
 * NetworkRequest.Builder() excludes VPN networks by default, so our own tunnel is never reported.
 */
class DefaultNetworkMonitor(
    context: Context,
    private val service: VpnService,
    private val logger: Logger,
    private val onChange: () -> Unit = {},
) {
    private val cm: ConnectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var listener: InterfaceUpdateListener? = null
    private var lastName: String? = null
    private var lastNetwork: Network? = null
    private var lastIndex: Int = -2
    private var lastExpensive: Boolean = false

    @Synchronized
    fun start(l: InterfaceUpdateListener) {
        stop()
        listener = l
        lastName = null
        lastNetwork = null
        lastIndex = -2
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refresh()
        }
        callback = cb
        cm.registerNetworkCallback(request, cb)
        refresh()
    }

    @Synchronized
    fun stop() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        listener = null
    }

    /**
     * setUnderlyingNetworks() is ignored while no interface exists, so it is repeated once one is established.
     * Not synchronized, and the engine is not called back: this runs inside its own openTun, while refresh() may
     * hold the lock and be calling into the engine.
     */
    fun applyUnderlying() {
        val best = pickBest() ?: return
        runCatching { service.setUnderlyingNetworks(arrayOf(best)) }
            .onFailure { logger.w("Network", "setUnderlyingNetworks failed: ${it.message}") }
    }

    @Synchronized
    private fun refresh() {
        val l = listener ?: return
        val best = pickBest()
        if (best == null) {
            if (lastIndex != -1) {
                lastName = null
                lastNetwork = null
                lastIndex = -1
                runCatching { service.setUnderlyingNetworks(null) }
                l.updateDefaultInterface("", -1, false, false)
                onChange()
            }
            return
        }
        val name = cm.getLinkProperties(best)?.interfaceName ?: return
        val index = runCatching { java.net.NetworkInterface.getByName(name)?.index }.getOrNull() ?: 0
        val caps = cm.getNetworkCapabilities(best)
        val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        // Two Wi-Fi networks share the interface name and index, so the network itself is compared too.
        if (best == lastNetwork && name == lastName && index == lastIndex && expensive == lastExpensive) return
        lastNetwork = best
        lastName = name
        lastIndex = index
        lastExpensive = expensive
        runCatching { service.setUnderlyingNetworks(arrayOf(best)) }
            .onFailure { logger.w("Network", "setUnderlyingNetworks failed: ${it.message}") }
        l.updateDefaultInterface(name, index, expensive, false)
        onChange()
    }

    @Suppress("DEPRECATION")
    private fun pickBest(): Network? {
        var best: Network? = null
        var bestScore = -1
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (cm.getLinkProperties(n)?.interfaceName == null) continue
            var score = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 100
            score += when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 30
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 20
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 10
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                best = n
            }
        }
        return best
    }
}
