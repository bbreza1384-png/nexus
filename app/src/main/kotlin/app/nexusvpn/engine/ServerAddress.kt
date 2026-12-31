package app.nexusvpn.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.StoredProfile
import app.nexusvpn.core.engine.AddressPool
import app.nexusvpn.core.engine.EngineType
import app.nexusvpn.core.engine.ServerDial
import app.nexusvpn.core.engine.StoredEngineConfig
import app.nexusvpn.core.config.MiniJson
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Looks the server's name up with the phone's own DNS, outside the tunnel. Encrypted public resolvers are
 * often slow or blocked, and then a healthy server looks dead. This lookup is not encrypted, so it is only
 * made when a "system" way is actually tried. A recent answer is kept for when DNS fails.
 */
class ServerAddress(private val context: Context) {
    private val saved by lazy { context.getSharedPreferences("server_address", Context.MODE_PRIVATE) }
    private val addresses = AddressPool()
    /** The address each name was last dialled by. */
    private val dialled = HashMap<String, String>()
    private val pool = Executors.newCachedThreadPool()

    /** The server's name in this profile, or null when it is already an address or cannot be replaced. */
    fun nameIn(payload: String): String? {
        val profile = StoredProfile.decode(payload)?.takeIf { it.isSimple } ?: return null
        val server = profile.outbound["server"] as? String ?: return null
        return server.takeIf { !AppSettings.isValidDns(it) }
    }

    /** "wifi", "cell" or "other": what works on one kind of network often does not on another. */
    fun networkKind(): String {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val all = manager.allNetworks.mapNotNull { manager.getNetworkCapabilities(it) }
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        return when {
            all.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> "wifi"
            all.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } -> "cell"
            else -> "other"
        }
    }

    /** The same server with its TLS greeting split into pieces, or null when that does not apply to it. */
    @Suppress("UNCHECKED_CAST")
    fun fragmented(config: StoredEngineConfig): StoredEngineConfig? {
        val profile = StoredProfile.decode(config.payload)?.takeIf { it.isSimple } ?: return null
        val out = LinkedHashMap(profile.outbound)
        if (out["type"].toString() !in setOf("vless", "vmess", "trojan")) return null
        val tls = out["tls"] as? Map<String, Any?> ?: return null
        if (tls["enabled"] != true || tls["reality"] != null) return null
        out["tls"] = LinkedHashMap(tls).apply { put("record_fragment", true) }
        return StoredEngineConfig(config.engine, config.version, MiniJson.write(out))
    }

    /** The address to dial now, or null when the name cannot be resolved. */
    @Synchronized
    fun lookup(name: String, ipv6: Boolean): String? {
        val key = networkKind() + "|" + name
        // Always asked anew: the system resolver caches by TTL.
        var found = runCatching {
            pool.submit<List<String>> { resolve(name, ipv6) }.get(2_500L, TimeUnit.MILLISECONDS)
        }.getOrDefault(emptyList())
        if (found.isNotEmpty()) {
            saved.edit().putString(key, addresses.remember(found)).apply()
        } else {
            found = addresses.recall(saved.getString(key, null)).filter { ipv6 || ':' !in it }
        }
        return addresses.pick(found)?.also { dialled[name] = it }
    }

    @Synchronized
    fun report(name: String, worked: Boolean) {
        val address = dialled[name] ?: return
        if (worked) addresses.markGood(address) else addresses.markBad(address)
    }

    private fun resolve(name: String, ipv6: Boolean): List<String> {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val network = manager.allNetworks.firstOrNull { n ->
            val caps = manager.getNetworkCapabilities(n)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: return emptyList()
        return AddressPool.usable(network.getAllByName(name).toList(), ipv6)
    }

    /**
     * The same server dialled by [address]. The name stays where the server expects to see it: in the TLS
     * handshake and in the HTTP host header.
     */
    fun dial(config: StoredEngineConfig, address: String, engine: EngineType): StoredEngineConfig {
        if (nameIn(config.payload) == null) return config
        val out = ServerDial.apply(StoredProfile.decode(config.payload)!!.outbound, address, engine)
        return StoredEngineConfig(config.engine, config.version, MiniJson.write(out))
    }
}
