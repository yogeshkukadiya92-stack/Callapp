package com.callflow.app.data.backup

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class ServerBackupWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters, private val repository: ServerBackupRepository) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = repository.sync().fold({ Result.success() }, { Result.retry() })
    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<ServerBackupWorker>()
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork("callflow-account-backup", ExistingWorkPolicy.KEEP, request)
        }

        // Separate from CRM sync: failed lead sync must never stop account backups.
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ServerBackupWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("callflow-account-backup-periodic", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
