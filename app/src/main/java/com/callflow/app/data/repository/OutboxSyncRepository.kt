package com.callflow.app.data.repository

import androidx.room.withTransaction
import com.callflow.app.BuildConfig
import com.callflow.app.core.time.DateTimeProvider
import com.callflow.app.data.local.CallFlowDao
import com.callflow.app.data.local.CallFlowDatabase
import com.callflow.app.data.remote.BatchSyncRequest
import com.callflow.app.data.remote.CallFlowApi
import com.callflow.app.data.remote.SyncEventDto
import com.callflow.app.domain.repository.SyncRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.callflow.app.data.session.SyncCursorStore
import com.callflow.app.sync.DeltaSyncApplier
import com.callflow.app.data.session.SyncHealthStore
import com.callflow.app.core.model.SyncHealth
import com.callflow.app.data.session.SessionTokenStore
import com.callflow.app.data.session.SimPreferenceStore

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Singleton
class OutboxSyncRepository @Inject constructor(
    private val database: CallFlowDatabase,
    private val dao: CallFlowDao,
    private val api: CallFlowApi,
    private val clock: DateTimeProvider,
    private val cursors: SyncCursorStore,
    private val deltaApplier: DeltaSyncApplier,
    private val healthStore: SyncHealthStore,
    private val sessions: SessionTokenStore,
    private val simPreferenceStore: SimPreferenceStore,
    private val recovery: LegacyFollowUpRecovery,
) : SyncRepository {
    override fun observePendingCount(): Flow<Int> = simPreferenceStore.selectedSimSlot.flatMapLatest { slot ->
        dao.observePendingSyncCount(slot)
    }
    override fun observeConflictCount(): Flow<Int> = dao.observeOpenConflictCount()
    override fun observeHealth(): Flow<SyncHealth> = healthStore.health

    private val syncLock = Mutex()

    override suspend fun syncPending(): Result<Unit> = syncLock.withLock { syncOnce() }

    private suspend fun syncOnce(): Result<Unit> = runCatching {
        // The singleton mutex guarantees there is no active upload here. A killed
        // process can leave SYNCING rows behind; otherwise they are never retried.
        dao.recoverInterruptedSyncEvents()
        recovery.recover()
        val selectedSimSlot = simPreferenceStore.getSelectedSimSlot()
        if (selectedSimSlot in 1..2) {
            // Apply saved privacy choices to queued events created by older app versions.
            // This prevents excluded SIM calls from uploading if the user later selects All SIMs.
            dao.purgePendingCallSyncEventsForOtherSims(selectedSimSlot)
        }
        if (!BuildConfig.USE_FAKE_BACKEND && sessions.current() == null) return@runCatching
        val attemptAt = clock.now().toEpochMilli()
        healthStore.attempted(attemptAt)
        val events = dao.pendingSyncEvents(100, selectedSimSlot)
        if (BuildConfig.USE_FAKE_BACKEND) {
            if (events.isNotEmpty()) database.withTransaction { dao.markAccepted(events.map { it.eventUuid }) }
            healthStore.succeeded(clock.now().toEpochMilli())
            return@runCatching
        }
        try {
            val cursor = cursors.current()
            // Older installs retained the cursor when createdAt was added. Fetch the
            // snapshot to recover dates even when those leads have not changed since.
            deltaApplier.apply(api.changes(if (dao.hasLeadsMissingCreatedAt()) null else cursor))
            recovery.recover()
            val subscriptionReadOnly = dao.appConfigurationValue("subscription_access")?.contains("\"mode\":\"READ_ONLY\"") == true
            if (events.isNotEmpty() && !subscriptionReadOnly) {
                database.withTransaction { dao.markSyncing(events.map { it.id }, clock.now().toEpochMilli()) }
                val deviceId = sessions.current()?.deviceId ?: error("Registered device session is required for sync")
                val response = api.batchSync(BatchSyncRequest(deviceId, cursor, events.map { SyncEventDto(it.eventUuid, it.entityType, it.entityId, it.operation, mapOf("raw" to it.payload)) }))
                if (response.acceptedEventIds.isNotEmpty()) database.withTransaction { dao.markAccepted(response.acceptedEventIds) }
                if (response.failedEventIds.isNotEmpty()) dao.markSyncFailed(response.failedEventIds, "Server rejected this event")
            }
            // Historical conflicts may refer to rows before the saved cursor. Recheck
            // the initial server snapshot only once their local outbox is acknowledged.
            // DeltaSyncApplier closes only records explicitly confirmed by that response.
            if (dao.hasConflictsReadyForRefresh()) deltaApplier.apply(api.changes(null))
            healthStore.succeeded(clock.now().toEpochMilli())
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (events.isNotEmpty()) dao.markSyncFailed(events.map { it.eventUuid }, error.message?.take(300) ?: "Sync failed")
            healthStore.failed(clock.now().toEpochMilli(), error.message ?: "Sync failed")
            throw error
        }
    }.onFailure { if (it is CancellationException) throw it }
}
