package org.persiansms.app.feature.sms

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.sms.PalinTrainingExport
import org.persiansms.app.sms.SmsBackup
import org.persiansms.app.sms.SmsBackupMode
import org.persiansms.app.sms.SmsBackupResult

internal class SmsBackupActions(
    private val backup: SmsBackup,
    private val labeledSpam: PalinTrainingExport,
    private val mutableState: MutableStateFlow<SmsUiState>,
    private val scope: CoroutineScope,
) {
    private var backupJob: Job? = null

    fun saveLabeledSpam(uri: Uri, alert: (Int) -> Unit) {
        runBackup {
            try {
                val count = labeledSpam.save(uri)
                alert(R.string.sms_palin_export_saved)
                SmsBackupResult(importing = false, messages = count)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_backup_export_error)
                SmsBackupResult(importing = false, messages = 0, failed = true)
            }
        }
    }

    fun prepareExport(uri: Uri, mode: SmsBackupMode) {
        mutableState.update {
            if (it.backupBusy) it else it.copy(backupRequest = SmsBackupRequest(uri, mode), backupResult = null)
        }
    }

    fun dismissPassword() {
        mutableState.update { it.copy(backupRequest = null, backupResult = null) }
    }

    fun cancel() {
        if (mutableState.value.backupBusy && !mutableState.value.backupStopping) {
            mutableState.update { it.copy(backupStopping = true) }
            backupJob?.cancel()
        }
    }

    fun prepareBackupImport(uri: Uri) {
        runBackup {
            val encrypted = try {
                backup.requiresPassword(uri)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@runBackup SmsBackupResult(importing = true, messages = 0, failed = true)
            }
            if (encrypted) {
                mutableState.update { it.copy(backupRequest = SmsBackupRequest(uri)) }
                null
            } else backup.import(uri, onProgress = ::reportBackupProgress)
        }
    }

    fun submitBackupPassword(password: CharArray) {
        val request = mutableState.value.backupRequest
        if (request == null || mutableState.value.backupBusy || password.size !in 1..128) {
            password.fill('\u0000')
            return
        }
        runBackup {
            try {
                val mode = request.mode
                val result = if (mode == null) backup.import(request.uri, password, ::reportBackupProgress)
                else backup.export(request.uri, mode, password, ::reportBackupProgress)
                if (!result.passwordRejected) mutableState.update { it.copy(backupRequest = null) }
                result
            } finally {
                password.fill('\u0000')
            }
        }
    }

    private fun runBackup(operation: suspend () -> SmsBackupResult?) {
        if (mutableState.value.backupBusy) return
        mutableState.update { it.copy(backupBusy = true, backupResult = null, backupProgress = null, backupCancelled = false) }
        backupJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val result = operation()
                mutableState.update { it.copy(backupResult = result) }
            } finally {
                mutableState.update {
                    if (it.backupStopping) {
                        it.copy(
                            backupBusy = false, backupProgress = null, backupStopping = false,
                            backupCancelled = true, backupRequest = null, backupResult = null,
                        )
                    } else it.copy(backupBusy = false, backupProgress = null)
                }
            }
        }
    }

    private fun reportBackupProgress(percent: Int) {
        if (mutableState.value.backupProgress != percent) mutableState.update {
            if (it.backupStopping) it else it.copy(backupProgress = percent)
        }
    }
}
