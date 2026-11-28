package org.persiansms.app.sms

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SmsRecoveryService : JobService() {
    private var recovery: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val services = SmsServices.get(this)
        recovery = services.background.launch {
            val retry = try {
                val smsStored = services.transport.replayPending()
                val mmsStored = services.mms.replayNotices()
                !smsStored || !mmsStored
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                true
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        recovery?.cancel()
        return true
    }

    companion object {
        internal fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val component = ComponentName(context, SmsRecoveryService::class.java)
            val job = JobInfo.Builder(JOB_ID, component)
                .setMinimumLatency(10_000)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            scheduler.schedule(job)
        }

        private const val JOB_ID = 8301
    }
}
