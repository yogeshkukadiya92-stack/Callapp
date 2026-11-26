package com.callflow.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.callflow.app.sync.SyncWorker
import javax.inject.Inject
import kotlinx.coroutines.*
import com.callflow.app.notifications.FollowUpNotificationManager
import com.callflow.app.core.contacts.DeviceContactResolver

@HiltAndroidApp
class CallFlowApplication : Application(), Configuration.Provider, DefaultLifecycleObserver {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var followUpNotifications: FollowUpNotificationManager
    @Inject lateinit var serverBackup: com.callflow.app.data.backup.ServerBackupStore
    @Inject lateinit var owners: com.callflow.app.data.session.AccountDataOwnerStore
    @Inject lateinit var sessions: com.callflow.app.data.session.SessionTokenStore
    @Inject lateinit var database: com.callflow.app.data.local.CallFlowDatabase
    @Inject lateinit var recovery: com.callflow.app.data.repository.LegacyFollowUpRecovery
    @Inject lateinit var accountBackup: com.callflow.app.data.backup.ServerBackupRepository
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var foregroundSync: Job? = null
    private val backupRequests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    @Inject lateinit var contactResolver: DeviceContactResolver

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super<Application>.onCreate()
        followUpNotifications.createChannel()
        applicationScope.launch {
            // Edits arriving during an upload leave a next pass queued. Durable work
            // handles network retries and process death independently of this loop.
            for (request in backupRequests) {
                delay(500)
                accountBackup.sync()
            }
        }
        applicationScope.launch {
            runCatching {
                owners.initializeFromSession(sessions.current())
                recovery.recover()
                if (sessions.current() != null) followUpNotifications.reschedulePending()
            }.onFailure { android.util.Log.e("FollowUpRecovery", "Could not recover scheduled call notes", it) }
        }
        database.invalidationTracker.addObserver(object : androidx.room.InvalidationTracker.Observer("calls", "notes", "follow_ups", "sync_events") {
            override fun onInvalidated(tables: Set<String>) {
                if ("notes" in tables) {
                    com.callflow.app.sync.ForegroundCrmSyncWorker.enqueue(this@CallFlowApplication)
                }
                serverBackup.dirty()
                backupRequests.trySend(Unit)
                android.app.backup.BackupManager.dataChanged(packageName)
                com.callflow.app.data.backup.ServerBackupWorker.enqueue(this@CallFlowApplication)
            }
        })
        com.callflow.app.data.backup.ServerBackupWorker.schedule(this)
        SyncWorker.schedule(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        foregroundSync?.cancel()
        foregroundSync = applicationScope.launch {
            while (isActive) {
                if (sessions.current() != null) com.callflow.app.sync.ForegroundCrmSyncWorker.enqueue(this@CallFlowApplication)
                delay(30_000)
            }
        }
        // Keep device call-log reconciliation on foreground entry.
        SyncWorker.syncNow(this)
        com.callflow.app.data.backup.ServerBackupWorker.enqueue(this)
        backupRequests.trySend(Unit)
    }

    override fun onStop(owner: LifecycleOwner) {
        foregroundSync?.cancel()
        foregroundSync = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_RUNNING_LOW) {
            contactResolver.trimCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        contactResolver.trimCache()
    }
}
