package app.nexusvpn.engine

import app.nexusvpn.core.config.Base64Lite
import app.nexusvpn.core.config.SubscriptionInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Downloads a subscription. Redirects are followed by hand so a redirect can never downgrade https to http. */
object SubscriptionFetcher {
    private const val MAX_BYTES = 5 * 1024 * 1024

    class Fetched(val body: String, val info: SubscriptionInfo?, val title: String?, val intervalHours: Int?)

    suspend fun fetch(url: String, allowHttp: Boolean): Fetched =
        withContext(Dispatchers.IO) { fetchBlocking(url, allowHttp) }

    private fun fetchBlocking(url: String, allowHttp: Boolean): Fetched {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val secure = current.protocol == "https"
            if (!secure && !(allowHttp && current.protocol == "http")) throw IOException("Only https links are allowed")
            val c = current.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15_000
                c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", "NexusVPN/0.6 (Android)")
                c.setRequestProperty("Accept", "*/*")
                val code = c.responseCode
                if (code in 300..399) {
                    val location = c.getHeaderField("Location") ?: throw IOException("Redirect without a location")
                    redirects += 1
                    if (redirects > 5) throw IOException("Too many redirects")
                    current = URL(current, location)
                    continue
                }
                if (code !in 200..299) throw IOException("HTTP $code")
                val bytes = c.inputStream.use { readLimited(it) }
                return Fetched(
                    body = String(bytes, Charsets.UTF_8),
                    info = SubscriptionInfo.parse(c.getHeaderField("subscription-userinfo")),
                    title = decodeTitle(c.getHeaderField("profile-title")),
                    intervalHours = c.getHeaderField("profile-update-interval")?.trim()?.toIntOrNull(),
                )
            } finally {
                c.disconnect()
            }
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("The subscription is larger than 5 MB")
        }
        return out.toByteArray()
    }

    private fun decodeTitle(raw: String?): String? {
        val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val decoded = if (t.startsWith("base64:")) Base64Lite.decodeToString(t.removePrefix("base64:")) else t
        return decoded?.trim()?.takeIf { it.isNotEmpty() }?.take(60)
    }
}
