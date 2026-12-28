package app.nexusvpn.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.nexusvpn.core.config.AppSettings
import app.nexusvpn.core.config.StoredProfile
import app.nexusvpn.core.engine.StoredEngineConfig
import app.nexusvpn.core.config.MiniJson
import java.net.Inet4Address
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Looks the server's name up with the phone's own DNS, outside the tunnel. Encrypted public resolvers are
 * often slow or blocked, and then a healthy server looks dead. The last answer is kept for when DNS fails.
 */
class ServerAddress(private val context: Context) {
    private val saved by lazy { context.getSharedPreferences("server_address", Context.MODE_PRIVATE) }
    private val recent = HashMap<String, Pair<Long, String>>()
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

    @Synchronized
    fun lookup(name: String): String? {
        val now = System.currentTimeMillis()
        recent[name]?.let { if (now - it.first < 60_000L) return it.second }
        val fresh = runCatching {
            pool.submit<String?> { resolve(name) }.get(2_500L, TimeUnit.MILLISECONDS)
        }.getOrNull()
        if (fresh != null) {
            recent[name] = now to fresh
            saved.edit().putString(name, fresh).apply()
            return fresh
        }
        return saved.getString(name, null)
    }

    private fun resolve(name: String): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val network = manager.allNetworks.firstOrNull { n ->
            val caps = manager.getNetworkCapabilities(n)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: return null
        // Blocked names are often answered with a private or empty address: those are ignored.
        return network.getAllByName(name).firstOrNull {
            it is Inet4Address && !it.isSiteLocalAddress && !it.isLoopbackAddress && !it.isAnyLocalAddress &&
                !it.isLinkLocalAddress && !it.isMulticastAddress
        }?.hostAddress
    }

    /**
     * The same server dialled by [address]. The name stays where the server expects to see it: in the TLS
     * handshake and in the HTTP host header.
     */
    @Suppress("UNCHECKED_CAST")
    fun dial(config: StoredEngineConfig, address: String): StoredEngineConfig {
        val name = nameIn(config.payload) ?: return config
        val out = LinkedHashMap(StoredProfile.decode(config.payload)!!.outbound)
        out["server"] = address
        val tls = out["tls"] as? Map<String, Any?>
        if (tls != null && tls["enabled"] == true && (tls["server_name"] as? String).isNullOrEmpty()) {
            out["tls"] = LinkedHashMap(tls).apply { put("server_name", name) }
        }
        val transport = out["transport"] as? Map<String, Any?>
        if (transport != null) {
            val copy = LinkedHashMap(transport)
            val sni = (tls?.get("server_name") as? String)?.takeIf { it.isNotEmpty() } ?: name
            val headers = LinkedHashMap((copy["headers"] as? Map<String, Any?>).orEmpty())
            val hasHeader = headers.keys.any { it.equals("Host", ignoreCase = true) }
            when (copy["type"]) {
                "ws" -> if (!hasHeader) {
                    headers["Host"] = sni
                    copy["headers"] = headers
                }
                "httpupgrade", "xhttp" -> if (!hasHeader && (copy["host"] as? String).isNullOrEmpty()) copy["host"] = sni
            }
            out["transport"] = copy
        }
        return StoredEngineConfig(config.engine, config.version, MiniJson.write(out))
    }
}
