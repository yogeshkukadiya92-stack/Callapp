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
        if (BuildConfig.USE_FAKE_BACKEND) {
            val events = dao.pendingSyncEvents(100, selectedSimSlot)
            if (events.isNotEmpty()) database.withTransaction { dao.markAccepted(events.map { it.eventUuid }) }
            healthStore.succeeded(clock.now().toEpochMilli())
            return@runCatching
        }
        var firstError: Exception? = null
        fun remember(error: Exception) {
            if (error is CancellationException) throw error
            if (firstError == null) firstError = error
        }
        val cursor = cursors.current()
        // A slow or failed download must not block uploads: pull and push are independent.
        try {
            downloadChanges(cursor)
            recovery.recover()
        } catch (error: Exception) { remember(error) }
        val subscriptionReadOnly = dao.appConfigurationValue("subscription_access")?.contains("\"mode\":\"READ_ONLY\"") == true
        var uploadedAny = false
        if (!subscriptionReadOnly) {
            // Drain the backlog in bounded batches so large queues catch up in one run.
            for (batch in 1..MAX_BATCHES_PER_RUN) {
                val events = dao.pendingSyncEvents(BATCH_SIZE, selectedSimSlot)
                if (events.isEmpty()) break
                try {
                    database.withTransaction { dao.markSyncing(events.map { it.id }, clock.now().toEpochMilli()) }
                    val deviceId = sessions.current()?.deviceId ?: error("Registered device session is required for sync")
                    val response = api.batchSync(BatchSyncRequest(deviceId, cursor, events.map { SyncEventDto(it.eventUuid, it.entityType, it.entityId, it.operation, mapOf("raw" to it.payload)) }))
                    if (response.acceptedEventIds.isNotEmpty()) database.withTransaction { dao.markAccepted(response.acceptedEventIds) }
                    if (response.failedEventIds.isNotEmpty()) dao.markSyncFailed(response.failedEventIds, "Server rejected this event")
                    uploadedAny = uploadedAny || response.acceptedEventIds.isNotEmpty()
                    // Anything the server neither accepted nor rejected must not stay SYNCING.
                    val unanswered = events.map { it.eventUuid } - response.acceptedEventIds.toSet() - response.failedEventIds.toSet()
                    if (unanswered.isNotEmpty()) dao.markSyncFailed(unanswered, "Server did not acknowledge this event")
                    if (response.acceptedEventIds.isEmpty()) { remember(IllegalStateException("Server accepted no events")); return@runCatching finish(firstError) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    dao.markSyncFailed(events.map { it.eventUuid }, error.message?.take(300) ?: "Sync failed")
                    remember(error)
                    return@runCatching finish(firstError)
                }
            }
        }
        // Historical conflicts may refer to rows before the saved cursor. Recheck
        // the initial server snapshot only after new uploads were acknowledged, so
        // a large snapshot is not re-downloaded on every sync attempt.
        if (uploadedAny) {
            try {
                if (dao.hasConflictsReadyForRefresh()) downloadChanges(null)
            } catch (error: Exception) { remember(error) }
        }
        finish(firstError)
    }.onFailure { if (it is CancellationException) throw it }

    private suspend fun downloadChanges(startCursor: String?) {
        var cursor = startCursor
        do {
            val page = api.changes(cursor)
            check(!page.hasMore || page.nextCursor != cursor) { "CRM sync cursor did not advance" }
            deltaApplier.apply(page)
            cursor = page.nextCursor
        } while (page.hasMore)
    }

    private suspend fun finish(error: Exception?) {
        if (error == null) healthStore.succeeded(clock.now().toEpochMilli())
        else {
            healthStore.failed(clock.now().toEpochMilli(), error.message ?: error.javaClass.simpleName)
            throw error
        }
    }

    private companion object {
        const val BATCH_SIZE = 100
        const val MAX_BATCHES_PER_RUN = 20
    }
}
