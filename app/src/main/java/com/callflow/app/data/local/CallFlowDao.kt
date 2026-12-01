package com.callflow.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CallFlowDao {
    @Query("UPDATE sync_events SET status = 'FAILED', lastError = 'Previous sync interrupted; retrying' WHERE status = 'SYNCING'")
    suspend fun recoverInterruptedSyncEvents()

    @Query("SELECT EXISTS(SELECT 1 FROM leads WHERE serverId IS NOT NULL AND createdAt IS NULL)")
    suspend fun hasLeadsMissingCreatedAt(): Boolean

    @Query("UPDATE leads SET createdAt = :createdAt WHERE id = :id AND createdAt IS NULL")
    suspend fun backfillLeadCreatedAt(id: String, createdAt: Long)

    @Query("DELETE FROM call_dispositions") suspend fun clearCallDispositions()
    @Query("DELETE FROM call_events") suspend fun clearCallEvents()
    @Query("DELETE FROM notes") suspend fun clearNotes()
    @Query("DELETE FROM follow_ups") suspend fun clearFollowUps()
    @Query("DELETE FROM calls") suspend fun clearCalls()
    @Query("DELETE FROM sync_conflicts") suspend fun clearSyncConflicts()
    @Query("DELETE FROM sync_events") suspend fun clearSyncEvents()
    @Query("DELETE FROM leads") suspend fun clearLeads()
    @Query("DELETE FROM dispositions") suspend fun clearDispositions()
    @Query("DELETE FROM lead_stages") suspend fun clearLeadStages()
    @Query("DELETE FROM app_configuration") suspend fun clearAppConfiguration()

    @Transaction
    suspend fun clearAccountData() {
        clearCallDispositions(); clearCallEvents(); clearNotes(); clearFollowUps(); clearCalls()
        clearSyncConflicts(); clearSyncEvents(); clearLeads(); clearDispositions(); clearLeadStages(); clearAppConfiguration()
    }

    @Query("SELECT * FROM leads ORDER BY COALESCE(nextFollowUpAt, 9223372036854775807), updatedAt DESC LIMIT :limit")
    fun observeCallingQueue(limit: Int = 50): Flow<List<LeadEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM leads LIMIT 1)")
    suspend fun hasAnyLeads(): Boolean

    @Query("SELECT * FROM leads ORDER BY updatedAt DESC")
    fun observeAllLeads(): Flow<List<LeadEntity>>

    @Query("SELECT * FROM leads WHERE name LIKE '%' || :query || '%' OR company LIKE '%' || :query || '%' OR city LIKE '%' || :query || '%' OR (:digits != '' AND normalizedPhone LIKE '%' || :digits || '%') ORDER BY updatedAt DESC LIMIT :limit")
    fun searchLeads(query: String, digits: String, limit: Int = 100): Flow<List<LeadEntity>>

    @Query("SELECT * FROM leads WHERE normalizedPhone = :normalizedPhone OR (length(:last10) >= 10 AND normalizedPhone LIKE '%' || :last10)")
    suspend fun findByPhoneWithFallback(normalizedPhone: String, last10: String): List<LeadEntity>

    suspend fun findByPhone(normalizedPhone: String): List<LeadEntity> {
        val digits = normalizedPhone.filter(Char::isDigit)
        val last10 = if (digits.length >= 10) digits.takeLast(10) else ""
        return findByPhoneWithFallback(normalizedPhone, last10)
    }

    @Query("SELECT * FROM leads WHERE id = :id LIMIT 1")
    suspend fun getLead(id: String): LeadEntity?

    @Query("SELECT * FROM leads WHERE id = :id LIMIT 1")
    fun observeLead(id: String): Flow<LeadEntity?>

    @Query("SELECT * FROM notes WHERE leadId = :leadId ORDER BY createdAt DESC")
    fun observeNotes(leadId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE callId = :callId ORDER BY createdAt DESC")
    fun observeCallNotes(callId: String): Flow<List<NoteEntity>>

    @Query("SELECT substr(body, 1, 500) FROM notes WHERE callId = :callId ORDER BY createdAt DESC, rowid DESC LIMIT 1")
    fun observeLatestCallNotePreview(callId: String): Flow<String?>

    @Query("SELECT * FROM notes WHERE callId IS NOT NULL AND body LIKE '%Next follow-up:%' ORDER BY createdAt")
    suspend fun legacyScheduledCallNotes(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE callId IS NOT NULL ORDER BY createdAt DESC")
    fun observeAllCallNotes(): Flow<List<NoteEntity>>

    @Query("""SELECT n.callId, n.body FROM notes n
        WHERE n.callId IN (SELECT id FROM calls ORDER BY startedAt DESC LIMIT :limit)
        AND n.rowid = (SELECT latest.rowid FROM notes latest WHERE latest.callId = n.callId
            ORDER BY latest.createdAt DESC, latest.rowid DESC LIMIT 1)""")
    fun observeRecentCallNotes(limit: Int = 250): Flow<List<RecentCallNote>>

    @Query("""SELECT id, name FROM leads
        WHERE id IN (SELECT leadId FROM calls ORDER BY startedAt DESC LIMIT :limit)""")
    fun observeRecentCallLeadNames(limit: Int = 250): Flow<List<LeadName>>

    @Query("SELECT * FROM calls WHERE leadId = :leadId ORDER BY startedAt DESC")
    fun observeCalls(leadId: String): Flow<List<CallEntity>>

    @Query("""SELECT leadId, COUNT(*) AS attempts,
        COALESCE(SUM(CASE WHEN answeredAt IS NOT NULL THEN 1 ELSE 0 END), 0) AS connected,
        COALESCE(SUM(CASE WHEN direction = 'INCOMING' AND answeredAt IS NULL THEN 1 ELSE 0 END), 0) AS missed,
        COALESCE(SUM(CASE WHEN direction = 'OUTGOING' AND answeredAt IS NULL THEN 1 ELSE 0 END), 0) AS notConnected,
        COALESCE(SUM(CASE WHEN answeredAt IS NOT NULL AND endedAt IS NOT NULL THEN MAX(0, (endedAt - answeredAt) / 1000) ELSE 0 END), 0) AS talkTimeSeconds,
        MIN(startedAt) AS firstContactedAt, MAX(startedAt) AS lastContactedAt
        FROM calls WHERE leadId IS NOT NULL GROUP BY leadId""")
    fun observeLeadCallSummaries(): Flow<List<LeadCallSummary>>

    @Query("""SELECT cd.leadId, d.code, d.name, cd.createdAt
        FROM call_dispositions cd JOIN dispositions d ON d.id = cd.dispositionId
        WHERE cd.id = (SELECT latest.id FROM call_dispositions latest
            WHERE latest.leadId = cd.leadId ORDER BY latest.createdAt DESC, latest.rowid DESC LIMIT 1)""")
    fun observeLatestLeadCallOutcomes(): Flow<List<LeadCallOutcome>>

    @Query("SELECT * FROM follow_ups WHERE leadId = :leadId ORDER BY scheduledAt DESC")
    fun observeFollowUps(leadId: String): Flow<List<FollowUpEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLeads(leads: List<LeadEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLead(lead: LeadEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCall(call: CallEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedCall(call: CallEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoteCalls(calls: List<CallEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCallEvent(event: CallEventEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoteCallEvents(events: List<CallEventEntity>)

    @Query("UPDATE calls SET answeredAt = COALESCE(answeredAt, :at) WHERE id = :callId")
    suspend fun markCallAnswered(callId: String, at: Long)

    @Query("UPDATE calls SET endedAt = COALESCE(endedAt, :at), failureReason = COALESCE(failureReason, :failureReason) WHERE id = :callId")
    suspend fun markCallEnded(callId: String, at: Long, failureReason: String? = null)

    @Query("SELECT * FROM calls WHERE id = :id LIMIT 1")
    fun observeCall(id: String): Flow<CallEntity?>

    @Query("SELECT EXISTS(SELECT 1 FROM call_dispositions WHERE callId = :callId)")
    suspend fun hasCallDisposition(callId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM call_dispositions WHERE callId = :callId) OR EXISTS(SELECT 1 FROM notes WHERE callId = :callId)")
    suspend fun hasCallResult(callId: String): Boolean

    @Query("SELECT * FROM calls ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecentCalls(limit: Int = 250): Flow<List<CallEntity>>

    @Query("DELETE FROM call_events WHERE callId LIKE 'skipped-%'")
    suspend fun clearSkippedCallLogMarkers()

    @Query("SELECT DISTINCT phoneAccountId FROM calls WHERE phoneAccountId IS NOT NULL AND phoneAccountId != ''")
    suspend fun distinctCallPhoneAccountIds(): List<String>

    @Query("UPDATE calls SET simSlot = :slot, simLabel = COALESCE(:label, simLabel) WHERE phoneAccountId = :accountId AND (simSlot IS NOT :slot)")
    suspend fun updateCallSimForAccount(accountId: String, slot: Int?, label: String?): Int

    @Query("SELECT * FROM calls ORDER BY startedAt DESC")
    fun observeCallHistory(): Flow<List<CallEntity>>

    @Query("SELECT * FROM calls WHERE id GLOB 'legacy-*' ORDER BY startedAt DESC")
    fun observeImportedCallHistory(): Flow<List<CallEntity>>

    @Query("SELECT * FROM calls WHERE normalizedPhone = :phone AND direction = 'OUTGOING' AND endedAt IS NULL AND startedAt >= :since ORDER BY startedAt DESC LIMIT 2")
    suspend fun findRecentOpenCalls(phone: String, since: Long): List<CallEntity>

    @Query("SELECT * FROM calls WHERE leadId IS NULL AND normalizedPhone = :phone AND id NOT GLOB 'legacy-*' ORDER BY startedAt")
    suspend fun unmatchedCallsByPhone(phone: String): List<CallEntity>

    @Query("""UPDATE calls SET leadId = :leadId WHERE id = :callId AND id GLOB 'legacy-*'
        AND serverId = :callId AND leadId IS NULL AND syncStatus = 'SYNCED'
        AND EXISTS (SELECT 1 FROM leads WHERE id = :leadId AND serverId IS NOT NULL)""")
    suspend fun backfillImportedCallLead(callId: String, leadId: String)

    @Query("UPDATE calls SET leadId = :leadId, campaignId = :campaignId, syncStatus = 'PENDING' WHERE id = :callId AND leadId IS NULL")
    suspend fun linkCallToLead(callId: String, leadId: String, campaignId: String?)

    @Query("SELECT * FROM notes WHERE callId = :callId AND leadId IS NULL")
    suspend fun unmatchedCallNotes(callId: String): List<NoteEntity>

    @Query("UPDATE notes SET leadId = :leadId WHERE id = :noteId")
    suspend fun linkNoteToLead(noteId: String, leadId: String)

    @Query("SELECT * FROM calls WHERE normalizedPhone = :phone AND direction = :direction AND startedAt BETWEEN :from AND :to AND id NOT LIKE 'call-log-%' AND NOT EXISTS (SELECT 1 FROM call_events WHERE callId = calls.id AND type LIKE 'SYSTEM_LOG:%') ORDER BY ABS(startedAt - :startedAt) LIMIT 1")
    suspend fun findMatchingPlatformCall(phone: String, direction: String, startedAt: Long, from: Long, to: Long): CallEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM call_events WHERE type = :marker)")
    suspend fun hasSystemCallLogMarker(marker: String): Boolean

    @Query("UPDATE calls SET leadId = COALESCE(leadId, :leadId), campaignId = COALESCE(campaignId, :campaignId), startedAt = :startedAt, answeredAt = :answeredAt, endedAt = :endedAt, failureReason = :failureReason, simSlot = :simSlot, simLabel = :simLabel, phoneAccountId = :phoneAccountId, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun reconcileCallFromSystemLog(id: String, leadId: String?, campaignId: String?, startedAt: Long, answeredAt: Long?, endedAt: Long, failureReason: String?, simSlot: Int?, simLabel: String?, phoneAccountId: String?)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoteNotes(notes: List<NoteEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFollowUp(followUp: FollowUpEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFollowUps(values: List<FollowUpEntity>)

    @Query("SELECT * FROM follow_ups WHERE id = :id LIMIT 1")
    suspend fun getFollowUp(id: String): FollowUpEntity?

    @Query("DELETE FROM follow_ups WHERE id = :id")
    suspend fun deleteFollowUp(id: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCallDisposition(disposition: CallDispositionEntity)

    @Query("UPDATE leads SET stageId = :stageId, nextFollowUpAt = :followUpAt, updatedAt = :updatedAt, updatedBy = :updatedBy, version = version + 1 WHERE id = :leadId")
    suspend fun updateLeadAfterDisposition(leadId: String, stageId: String, followUpAt: Long?, updatedAt: Long, updatedBy: String)

    @Query("UPDATE leads SET doNotCall = 1, updatedAt = :updatedAt, updatedBy = :updatedBy, version = version + 1 WHERE id = :leadId")
    suspend fun markLeadDoNotCall(leadId: String, updatedAt: Long, updatedBy: String)

    @Query("SELECT * FROM dispositions WHERE active = 1 ORDER BY sortOrder")
    fun observeDispositions(): Flow<List<DispositionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDispositions(values: List<DispositionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLeadStages(values: List<LeadStageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppConfiguration(values: List<AppConfigurationEntity>)

    @Query("SELECT * FROM app_configuration ORDER BY updatedAt DESC")
    fun observeAppConfiguration(): Flow<List<AppConfigurationEntity>>

    @Query("SELECT value FROM app_configuration WHERE `key` = :key LIMIT 1")
    suspend fun appConfigurationValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSyncEvent(event: SyncEventEntity)

    @Transaction
    suspend fun insertCallAttemptWithOutbox(call: CallEntity, lifecycle: CallEventEntity, event: SyncEventEntity) {
        insertCall(call)
        insertCallEvent(lifecycle)
        insertSyncEvent(event)
    }

    @Transaction
    suspend fun insertImportedCallWithOutbox(call: CallEntity, lifecycle: List<CallEventEntity>, event: SyncEventEntity): Boolean {
        if (insertImportedCall(call) == -1L) return false
        lifecycle.forEach { insertCallEvent(it) }
        insertSyncEvent(event)
        return true
    }

    @Transaction
    suspend fun reconcileImportedCallWithOutbox(id: String, leadId: String?, campaignId: String?, startedAt: Long, answeredAt: Long?, endedAt: Long, failureReason: String?, simSlot: Int?, simLabel: String?, phoneAccountId: String?, event: SyncEventEntity) {
        reconcileCallFromSystemLog(id, leadId, campaignId, startedAt, answeredAt, endedAt, failureReason, simSlot, simLabel, phoneAccountId)
        insertSyncEvent(event)
    }

    @Transaction
    suspend fun insertNoteWithOutbox(note: NoteEntity, event: SyncEventEntity) {
        insertNote(note)
        insertSyncEvent(event)
    }

    @Query("SELECT * FROM call_events WHERE callId = :callId ORDER BY occurredAt")
    suspend fun callEvents(callId: String): List<CallEventEntity>

    @Query("SELECT * FROM sync_events WHERE entityType = :entityType AND entityId = :entityId ORDER BY createdAt")
    suspend fun syncEvents(entityType: String, entityId: String): List<SyncEventEntity>

    @Query("""SELECT sync_events.* FROM sync_events
        LEFT JOIN calls ON calls.id = sync_events.entityId AND sync_events.entityType = 'CALL'
        WHERE sync_events.status IN ('PENDING', 'FAILED')
        AND (sync_events.entityType != 'CALL' OR :selectedSimSlot = 0 OR calls.simSlot = :selectedSimSlot)
        ORDER BY sync_events.createdAt LIMIT :limit""")
    suspend fun pendingSyncEvents(limit: Int, selectedSimSlot: Int = 0): List<SyncEventEntity>

    @Query("DELETE FROM sync_events WHERE entityType = 'CALL' AND entityId IN (SELECT id FROM calls WHERE simSlot IS NULL OR simSlot != :allowedSlot) AND status IN ('PENDING', 'FAILED')")
    suspend fun purgePendingCallSyncEventsForOtherSims(allowedSlot: Int)

    @Query("UPDATE sync_events SET status = 'FAILED', lastError = 'Retrying after sign-in or restore' WHERE status = 'SYNCING'")
    suspend fun retryInterruptedSyncEvents()

    @Query("UPDATE sync_events SET status = 'SYNCING', attemptCount = attemptCount + 1, lastAttemptAt = :at, lastError = NULL WHERE id IN (:ids) AND status IN ('PENDING', 'FAILED')")
    suspend fun markSyncing(ids: List<String>, at: Long)

    @Query("UPDATE sync_events SET status = 'SYNCED', lastError = NULL WHERE eventUuid IN (:eventUuids)")
    suspend fun markSynced(eventUuids: List<String>)

    @Query("UPDATE calls SET syncStatus = 'SYNCED' WHERE id IN (SELECT entityId FROM sync_events WHERE eventUuid IN (:eventUuids) AND entityType = 'CALL')")
    suspend fun markCallsSynced(eventUuids: List<String>)

    @Query("UPDATE notes SET syncStatus = 'SYNCED' WHERE id IN (SELECT entityId FROM sync_events WHERE eventUuid IN (:eventUuids) AND entityType = 'NOTE')")
    suspend fun markNotesSynced(eventUuids: List<String>)

    @Query("UPDATE follow_ups SET syncStatus = 'SYNCED' WHERE id IN (SELECT entityId FROM sync_events WHERE eventUuid IN (:eventUuids) AND entityType = 'FOLLOW_UP')")
    suspend fun markFollowUpsSynced(eventUuids: List<String>)

    @Query("UPDATE call_dispositions SET syncStatus = 'SYNCED' WHERE id IN (SELECT entityId FROM sync_events WHERE eventUuid IN (:eventUuids) AND entityType = 'CALL_DISPOSITION')")
    suspend fun markDispositionsSynced(eventUuids: List<String>)

    @Transaction
    suspend fun markAccepted(eventUuids: List<String>) {
        if (eventUuids.isEmpty()) return
        markCallsSynced(eventUuids); markNotesSynced(eventUuids); markFollowUpsSynced(eventUuids); markDispositionsSynced(eventUuids)
        markSynced(eventUuids)
    }

    @Query("UPDATE sync_events SET status = 'FAILED', lastError = :error WHERE eventUuid IN (:eventUuids) AND status != 'SYNCED'")
    suspend fun markSyncFailed(eventUuids: List<String>, error: String)

    @Query("SELECT COUNT(*) FROM sync_events WHERE entityType = :entityType AND entityId = :entityId AND status IN ('PENDING', 'SYNCING', 'FAILED')")
    suspend fun pendingMutationCount(entityType: String, entityId: String): Int

    @Query("DELETE FROM leads WHERE id = :id")
    suspend fun deleteLead(id: String)

    @Query("DELETE FROM leads WHERE serverId IS NULL OR lower(name) LIKE '%demo%' OR (name = 'Ramesh Patel' AND normalizedPhone = '+919876543210') OR (name = 'Anita Sharma' AND normalizedPhone = '+919812345678')")
    suspend fun deleteDemoLeads()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConflict(conflict: SyncConflictEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM sync_conflicts WHERE entityType = :type AND entityId = :entityId AND localVersion = :localVersion AND serverVersion = :serverVersion AND localPayload = :localPayload AND serverPayload = :serverPayload AND status = 'OPEN')")
    suspend fun hasOpenConflict(type: String, entityId: String, localVersion: Long, serverVersion: Long, localPayload: String, serverPayload: String): Boolean

    @Transaction
    suspend fun recordConflict(conflict: SyncConflictEntity) {
        if (!hasOpenConflict(conflict.entityType, conflict.entityId, conflict.localVersion, conflict.serverVersion, conflict.localPayload, conflict.serverPayload)) insertConflict(conflict)
    }

    @Query("UPDATE sync_conflicts SET status = 'RESOLVED' WHERE entityType = :type AND entityId = :entityId AND status = 'OPEN' AND serverVersion <= :confirmedVersion AND NOT EXISTS (SELECT 1 FROM sync_events WHERE entityType = :type AND entityId = :entityId AND status IN ('PENDING', 'SYNCING', 'FAILED'))")
    suspend fun resolveConfirmedConflicts(type: String, entityId: String, confirmedVersion: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM sync_conflicts AS c WHERE c.status = 'OPEN' AND NOT EXISTS (SELECT 1 FROM sync_events AS e WHERE e.entityType = c.entityType AND e.entityId = c.entityId AND e.status IN ('PENDING', 'SYNCING', 'FAILED')))")
    suspend fun hasConflictsReadyForRefresh(): Boolean

    @Query("SELECT * FROM sync_conflicts ORDER BY createdAt, id")
    suspend fun syncConflicts(): List<SyncConflictEntity>

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE status = 'OPEN'")
    fun observeOpenConflictCount(): Flow<Int>

    @Query("""SELECT COUNT(*) FROM sync_events AS e
        LEFT JOIN calls AS c ON c.id = e.entityId AND e.entityType = 'CALL'
        WHERE e.status IN ('PENDING', 'FAILED', 'SYNCING')
        AND (e.entityType != 'CALL' OR :selectedSimSlot = 0 OR c.simSlot = :selectedSimSlot)""")
    fun observePendingSyncCount(selectedSimSlot: Int = 0): Flow<Int>

    @Query("""SELECT e.status AS status, e.entityType AS entityType, COUNT(*) AS count FROM sync_events AS e
        LEFT JOIN calls AS c ON c.id = e.entityId AND e.entityType = 'CALL'
        WHERE e.status != 'SYNCED'
        AND (e.entityType != 'CALL' OR :selectedSimSlot = 0 OR c.simSlot = :selectedSimSlot)
        GROUP BY e.status, e.entityType ORDER BY e.status, e.entityType""")
    fun observeSyncQueueBreakdown(selectedSimSlot: Int = 0): Flow<List<SyncQueueBucket>>

    @Query("SELECT DISTINCT c.id, c.normalizedPhone AS phone FROM calls c JOIN follow_ups f ON f.leadId = 'local-call:' || c.id")
    fun observeFollowUpCallIdentities(): Flow<List<FollowUpCallIdentity>>

    @Query("SELECT * FROM follow_ups ORDER BY scheduledAt")
    fun observeAllFollowUps(): Flow<List<FollowUpEntity>>

    @Query("SELECT * FROM follow_ups WHERE status = 'PENDING' AND scheduledAt <= :until ORDER BY scheduledAt LIMIT 25")
    suspend fun dueFollowUps(until: Long): List<FollowUpEntity>

    @Query("UPDATE follow_ups SET status = 'COMPLETED', updatedAt = :at, version = version + 1, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun completeFollowUp(id: String, at: Long)

    @Query("UPDATE follow_ups SET scheduledAt = :scheduledAt, note = :note, status = 'PENDING', updatedAt = :at, version = version + 1, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun updateFollowUp(id: String, scheduledAt: Long, note: String?, at: Long)

    @Query("UPDATE follow_ups SET status = 'CANCELLED', updatedAt = :at, version = version + 1, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun cancelFollowUp(id: String, at: Long)
}

data class FollowUpCallIdentity(val id: String, val phone: String)
