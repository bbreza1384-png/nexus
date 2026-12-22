package app.nexusvpn.engine

import app.nexusvpn.core.bench.LatencyStats
import app.nexusvpn.core.bench.SpeedMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/**
 * Real measurements over the current network path (through the tunnel when the VPN is on).
 * A value that could not be measured is null; nothing is estimated.
 */
object SpeedTester {
    enum class Step { LATENCY, DNS, DOWNLOAD, UPLOAD }

    data class Report(val latency: LatencyStats, val dnsMs: Long?, val downMbps: Double?, val upMbps: Double?)

    private const val DOWN_BYTES = 10_000_000
    private const val UP_BYTES = 4_000_000
    private const val TRANSFER_LIMIT_NANOS = 20_000_000_000L

    suspend fun run(onStep: (Step) -> Unit): Report = withContext(Dispatchers.IO) {
        onStep(Step.LATENCY)
        request() // warm-up, so the samples do not include the first TLS handshake
        val samples = ArrayList<Long?>()
        repeat(10) {
            ensureActive()
            samples.add(request())
        }
        onStep(Step.DNS)
        ensureActive()
        val dns = runCatching {
            val start = System.nanoTime()
            InetAddress.getByName("www.wikipedia.org")
            (System.nanoTime() - start) / 1_000_000
        }.getOrNull()
        onStep(Step.DOWNLOAD)
        val down = attempt { download { ensureActive() } }
        onStep(Step.UPLOAD)
        val up = attempt { upload { ensureActive() } }
        Report(SpeedMath.latency(samples), dns, down, up)
    }

    private inline fun attempt(block: () -> Double?): Double? = try {
        block()
    } catch (e: IOException) {
        null
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 10_000
        c.useCaches = false
        return c
    }

    private fun request(): Long? = try {
        val start = System.nanoTime()
        val c = open("https://www.gstatic.com/generate_204")
        val code = c.responseCode
        c.inputStream.close()
        if (code == 204) (System.nanoTime() - start) / 1_000_000 else null
    } catch (e: IOException) {
        null
    }

    private inline fun download(check: () -> Unit): Double? {
        val c = open("https://speed.cloudflare.com/__down?bytes=$DOWN_BYTES")
        try {
            if (c.responseCode != 200) return null
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            val start = System.nanoTime()
            c.inputStream.use { input ->
                while (System.nanoTime() - start < TRANSFER_LIMIT_NANOS) {
                    check()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                }
            }
            return SpeedMath.mbps(total, System.nanoTime() - start)
        } finally {
            c.disconnect()
        }
    }

    private inline fun upload(check: () -> Unit): Double? {
        val c = open("https://speed.cloudflare.com/__up")
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setFixedLengthStreamingMode(UP_BYTES)
            val chunk = ByteArray(32 * 1024)
            var sent = 0
            val start = System.nanoTime()
            c.outputStream.use { out ->
                while (sent < UP_BYTES) {
                    check()
                    val n = minOf(chunk.size, UP_BYTES - sent)
                    out.write(chunk, 0, n)
                    sent += n
                }
            }
            // The time includes the server's reply, so data still sitting in local buffers is not counted as sent.
            if (c.responseCode != 200) return null
            return SpeedMath.mbps(sent.toLong(), System.nanoTime() - start)
        } finally {
            c.disconnect()
        }
    }
}
