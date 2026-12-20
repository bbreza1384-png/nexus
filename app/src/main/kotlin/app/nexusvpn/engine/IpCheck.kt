package app.nexusvpn.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Asks a public endpoint which IP address and country it sees for this device. Nothing is simulated. */
object IpCheck {
    data class Result(val ip: String?, val country: String?, val error: String?)

    suspend fun fetch(): Result = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            val text = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            val map = HashMap<String, String>()
            for (line in text.lineSequence()) {
                val i = line.indexOf('=')
                if (i > 0) map[line.substring(0, i)] = line.substring(i + 1)
            }
            Result(map["ip"], map["loc"], null)
        } catch (t: Throwable) {
            Result(null, null, t.message ?: t.javaClass.simpleName)
        }
    }
}
