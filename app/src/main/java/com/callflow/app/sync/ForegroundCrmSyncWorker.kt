package com.callflow.app.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.callflow.app.domain.repository.SyncRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class ForegroundCrmSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val repository: SyncRepository,
    private val serverBackup: com.callflow.app.data.backup.ServerBackupRepository,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Poll account history too: another phone's notes can arrive through backup
        // even when no CRM lead changed and this device has nothing to upload.
        val crmResult = repository.syncPending()
        val backupResult = serverBackup.sync()
        return if (crmResult.isSuccess && backupResult.isSuccess) Result.success()
        else if (runAttemptCount < 8) Result.retry()
        else Result.failure()
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<ForegroundCrmSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "callflow-foreground-crm-sync", ExistingWorkPolicy.KEEP, request,
            )
        }
    }
}
