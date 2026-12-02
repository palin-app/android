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
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics

class SmsRecoveryService : JobService() {
    private val recoveries = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        if (params.jobId != SMS_JOB_ID) return false
        val services = SmsServices.get(this)
        recoveries[params.jobId] = services.background.launch {
            val recovery = coroutineContext[Job]
            val operation = Diagnostics.operationId()
            val retry = try {
                !Diagnostics.measure(
                    DiagnosticKind.RECOVERY_OPERATION, DiagnosticComponent.RECOVERY, DiagnosticStage.REPLAY, operation,
                    outcome = { complete -> if (complete) DiagnosticResult.OK else DiagnosticResult.RETRY },
                ) { services.transport.replayPending() }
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
        Diagnostics.record(
            DiagnosticKind.RECOVERY_OPERATION, DiagnosticComponent.RECOVERY,
            stage = DiagnosticStage.REPLAY, result = DiagnosticResult.CANCELLED,
        )
        return true
    }

    companion object {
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

        private const val SMS_JOB_ID = 8302
    }
}
