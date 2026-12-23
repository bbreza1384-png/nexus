package app.nexusvpn.engine

import app.nexusvpn.core.config.Fingerprint
import app.nexusvpn.core.config.ImportItem
import app.nexusvpn.core.config.LinkImport
import app.nexusvpn.core.config.SubscriptionInfo
import app.nexusvpn.core.config.SubscriptionMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.MalformedURLException
import java.net.URL

/** Adds and refreshes subscriptions. Servers go through the same [ProfileRepository] importer as pasted links. */
class SubscriptionRepository(
    private val store: SubscriptionStore,
    private val profiles: ProfileRepository,
) {
    enum class Reason { BAD_URL, HTTP_NOT_ALLOWED, NETWORK, EMPTY }

    sealed interface Outcome {
        data class Done(val added: Int, val duplicates: Int, val skipped: Int, val problems: List<String>) : Outcome
        data class Failed(val reason: Reason, val detail: String? = null) : Outcome
    }

    fun list(): List<SubscriptionStore.Sub> = store.list()

    /** Deletes the subscription together with the servers it added, and returns how many servers were removed. */
    fun delete(id: Long): Int {
        val removed = profiles.deleteGroup(groupOf(id), keysOfOthers(id))
        store.delete(id)
        return removed
    }

    private fun groupOf(id: Long): String = "sub:" + id

    private fun keysOfOthers(id: Long): Map<String, Set<String>> =
        store.list().filter { it.id != id }.associate { groupOf(it.id) to it.keys }

    /** Start-up refresh, the periodic refresh and the refresh button must not run over each other. */
    private val lock = Mutex()

    suspend fun add(rawUrl: String, allowHttp: Boolean): Outcome {
        val url = rawUrl.trim()
        val parsed = try {
            URL(url)
        } catch (e: MalformedURLException) {
            return Outcome.Failed(Reason.BAD_URL)
        }
        if (parsed.protocol != "https" && parsed.protocol != "http") return Outcome.Failed(Reason.BAD_URL)
        if (parsed.host.isNullOrEmpty()) return Outcome.Failed(Reason.BAD_URL)
        if (parsed.protocol == "http" && !allowHttp) return Outcome.Failed(Reason.HTTP_NOT_ALLOWED)
        val existing = store.list().firstOrNull { it.url == url }
        val sub = existing ?: SubscriptionStore.Sub(
            id = System.currentTimeMillis(),
            url = url,
            title = parsed.host,
            allowHttp = parsed.protocol == "http",
            updatedAt = 0L,
            count = 0,
            upload = null,
            download = null,
            total = null,
            expireEpochSeconds = null,
            lastError = null,
        )
        return lock.withLock { refreshSub(sub, isNew = existing == null) }
    }

    suspend fun refresh(id: Long): Outcome {
        val sub = store.list().firstOrNull { it.id == id } ?: return Outcome.Failed(Reason.BAD_URL)
        return lock.withLock { refreshSub(sub, isNew = false) }
    }

    /** Silent refresh of subscriptions that have not been updated for [maxAgeMs]. Failures are stored on the subscription. */
    suspend fun refreshStale(maxAgeMs: Long) {
        val now = System.currentTimeMillis()
        for (s in store.list()) {
            val age = s.intervalHours?.let { minOf(it * 3_600_000L, maxAgeMs) } ?: maxAgeMs
            if (now - s.updatedAt > age) {
                // Skip a subscription the user deleted while this loop was running.
                lock.withLock { store.list().firstOrNull { it.id == s.id }?.let { refreshSub(it, isNew = false) } }
            }
        }
    }

    private suspend fun refreshSub(sub: SubscriptionStore.Sub, isNew: Boolean): Outcome {
        val fetched = try {
            SubscriptionFetcher.fetch(sub.url, sub.allowHttp)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message ?: e.javaClass.simpleName
            if (!isNew) store.upsert(sub.copy(lastError = message))
            return Outcome.Failed(Reason.NETWORK, message)
        }
        val body = fetched.body.trim()
        val importable = if (body.startsWith("{")) body else LinkImport.subscriptionLines(body).joinToString("\n")
        if (importable.isBlank()) {
            if (!isNew) store.upsert(sub.copy(lastError = "No supported servers"))
            return Outcome.Failed(Reason.EMPTY)
        }
        val keys = if (body.startsWith("{")) setOf(Fingerprint.sha256(body))
        else LinkImport.parseMany(importable).filterIsInstance<ImportItem.Ok>().map { it.fingerprint }.toSet()
        val report = withContext(Dispatchers.IO) {
            val imported = profiles.importText(importable, groupOf(sub.id))
            profiles.syncGroup(groupOf(sub.id), keys, keysOfOthers(sub.id))
            imported
        }
        val meta = SubscriptionMeta.parse(body)
        val info = fetched.info ?: SubscriptionInfo.parse(meta["subscription-userinfo"])
        val total = report.added + report.duplicates
        if (total == 0 && isNew) {
            return Outcome.Failed(Reason.EMPTY, report.failed.firstOrNull())
        }
        store.upsert(
            sub.copy(
                title = fetched.title ?: meta["profile-title"]?.takeIf { it.isNotEmpty() }?.take(60) ?: sub.title,
                keys = keys,
                notices = LinkImport.subscriptionNotices(body).take(10),
                intervalHours = (fetched.intervalHours ?: meta["profile-update-interval"]?.toIntOrNull())?.takeIf { it in 1..720 },
                updatedAt = System.currentTimeMillis(),
                count = total,
                upload = info?.upload,
                download = info?.download,
                total = info?.total,
                expireEpochSeconds = info?.expireEpochSeconds,
                lastError = null,
            ),
        )
        return Outcome.Done(report.added, report.duplicates, report.failed.size, report.failed.take(3))
    }
}
