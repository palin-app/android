package org.persiansms.app.sms

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SmsRecoveryService : JobService() {
    private val recoveries = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val services = SmsServices.get(this)
        recoveries[params.jobId] = services.background.launch {
            val recovery = coroutineContext[Job]
            val retry = try {
                val smsStored = services.transport.replayPending()
                val mmsStored = params.jobId == SMS_JOB_ID || services.mms.replayNotices()
                !smsStored || !mmsStored
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                true
            }
            withContext(Dispatchers.Main.immediate) {
                if (recoveries[params.jobId] === recovery) {
                    recoveries.remove(params.jobId)
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        recoveries.remove(params.jobId)?.cancel()
        return true
    }

    companion object {
        internal fun schedule(context: Context) = schedule(context, JOB_ID)

        internal fun scheduleSms(context: Context) = schedule(context, SMS_JOB_ID)

        internal fun cancelSms(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(SMS_JOB_ID)
        }

        private fun schedule(context: Context, id: Int) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(id) != null) return
            val component = ComponentName(context, SmsRecoveryService::class.java)
            val job = JobInfo.Builder(id, component)
                .setMinimumLatency(10_000)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            scheduler.schedule(job)
        }

        private const val JOB_ID = 8301
        private const val SMS_JOB_ID = 8302
    }
}
