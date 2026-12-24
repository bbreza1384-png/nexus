package app.nexusvpn.engine

import app.nexusvpn.core.config.FormatDetector
import app.nexusvpn.core.config.InputFormat
import app.nexusvpn.core.config.LinkImport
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
        data class Done(
            val added: Int,
            val duplicates: Int,
            val skipped: Int,
            val problems: List<String>,
            val warnings: List<String> = emptyList(),
        ) : Outcome
        data class Failed(val reason: Reason, val detail: String? = null) : Outcome
    }

    private val staleLock = Mutex()

    /** Last silent attempt per subscription, so a failing link is not retried every minute. */
    private val attempts = mutableMapOf<Long, Long>()

    fun list(): List<SubscriptionStore.Sub> = store.list()

    /** Deletes the subscription together with the servers it added, and returns how many servers were removed. */
    fun delete(id: Long): Int {
        val removed = profiles.deleteGroup(groupOf(id))
        store.delete(id)
        // A server another subscription also lists comes back on its next refresh, so make that happen soon.
        attempts.clear()
        store.list().forEach { store.upsert(it.copy(updatedAt = 0L)) }
        return removed
    }

    private fun groupOf(id: Long): String = "sub:" + id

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
        return refreshSub(sub, isNew = existing == null)
    }

    suspend fun refresh(id: Long): Outcome {
        val sub = store.list().firstOrNull { it.id == id } ?: return Outcome.Failed(Reason.BAD_URL)
        return refreshSub(sub, isNew = false)
    }

    /** Silent refresh of subscriptions that have not been updated for [maxAgeMs]. Failures are stored on the subscription. */
    suspend fun refreshStale(maxAgeMs: Long) = staleLock.withLock {
        for (s in store.list()) {
            val now = System.currentTimeMillis()
            if (now - maxOf(s.updatedAt, attempts[s.id] ?: 0L) > maxAgeMs) {
                attempts[s.id] = now
                refreshSub(s, isNew = false)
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
        val detected = FormatDetector.detect(fetched.body)
        val importable = when (detected.format) {
            InputFormat.SHARE_LINKS -> LinkImport.subscriptionLines(detected.text).joinToString("\n")
            else -> if (FormatDetector.problem(detected.format) == null) detected.text else ""
        }
        if (importable.isBlank()) {
            val problem = FormatDetector.problem(detected.format)
            if (!isNew) store.upsert(sub.copy(lastError = problem ?: "No supported servers"))
            return Outcome.Failed(Reason.EMPTY, problem)
        }
        // Deleted while it was downloading: do not bring it back.
        if (!isNew && store.list().none { it.id == sub.id }) return Outcome.Failed(Reason.BAD_URL)
        val report = withContext(Dispatchers.IO) {
            val imported = profiles.importText(importable, groupOf(sub.id))
            // Like other clients: what the provider no longer lists is removed, so old settings do not pile up.
            if (imported.added + imported.duplicates > 0) profiles.removeMissing(groupOf(sub.id), importable)
            imported
        }
        val total = report.added + report.duplicates
        if (total == 0 && isNew) {
            return Outcome.Failed(Reason.EMPTY, report.failed.firstOrNull())
        }
        store.upsert(
            sub.copy(
                title = fetched.title ?: sub.title,
                updatedAt = System.currentTimeMillis(),
                count = total,
                upload = fetched.info?.upload,
                download = fetched.info?.download,
                total = fetched.info?.total,
                expireEpochSeconds = fetched.info?.expireEpochSeconds,
                lastError = null,
            ),
        )
        return Outcome.Done(report.added, report.duplicates, report.failed.size, report.failed.take(3), report.warnings)
    }
}
