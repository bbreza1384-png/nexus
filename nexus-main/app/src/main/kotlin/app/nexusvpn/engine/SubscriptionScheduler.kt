package app.nexusvpn.engine

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** Refreshes subscriptions while the app is closed, using the system job scheduler. */
object SubscriptionScheduler {
    private const val JOB_ID = 4101

    /** A bit less than the interval, so a run that comes slightly early is not skipped. */
    fun maxAgeMs(minutes: Int): Long = minutes * 60_000L * 4 / 5

    /** Android does not run periodic jobs more often than every 15 minutes, and may delay them to save battery. */
    fun apply(context: Context, minutes: Int) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (minutes <= 0) {
            scheduler.cancel(JOB_ID)
            return
        }
        val period = maxOf(minutes, 15) * 60_000L
        // Scheduling again would restart the countdown, so keep a job that already has this period.
        if (scheduler.getPendingJob(JOB_ID)?.intervalMillis == period) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, SubscriptionJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(period)
            .build()
        runCatching { scheduler.schedule(job) }
    }
}

class SubscriptionJob : JobService() {
    private val subscriptions: SubscriptionRepository by inject()
    private val settings: SettingsStore by inject()
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val minutes = settings.load().subscriptionMinutes
        if (minutes <= 0) return false
        work = MainScope().launch {
            try {
                subscriptions.refreshStale(SubscriptionScheduler.maxAgeMs(minutes))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The failure is stored on the subscription; the next run tries again.
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}
