package com.callflow.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.callflow.app.core.time.DateTimeProvider
import com.callflow.app.data.remote.DeltaSyncResponse
import com.callflow.app.data.remote.FollowUpDeltaDto
import com.callflow.app.data.remote.LeadDeltaDto
import com.callflow.app.data.session.SyncCursorStore
import com.callflow.app.sync.DeltaSyncApplier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class SyncConflictRecoveryTest {
    private lateinit var db: CallFlowDatabase
    private lateinit var applier: DeltaSyncApplier
    private lateinit var cursors: SyncCursorStore
    private val now = 1_800_000_000_000L
    private val lead = LeadEntity("conflict-lead", "server-lead", "Conflict QA", null, null, "+919000000001", "9000000001", "new", "qa", null, null, now, "qa", 1)
    private val reminder = FollowUpEntity("conflict-followup", lead.id, now + 60_000, "Keep this note", 1, "qa", "CALL", "PENDING", now, now, 1, "SYNCED")

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CallFlowDatabase::class.java).build()
        cursors = SyncCursorStore(context)
        cursors.clear()
        applier = DeltaSyncApplier(db, db.dao(), cursors, object : DateTimeProvider { override fun now() = Instant.ofEpochMilli(now) })
        db.dao().upsertLeads(listOf(lead))
        db.dao().upsertFollowUps(listOf(reminder))
    }

    @After fun tearDown() { db.close() }

    private fun remoteLead(version: Long = 2, stage: String = "qualified") = LeadDeltaDto(lead.id, lead.serverId, lead.name, null, null, lead.normalizedPhone, lead.displayPhone, stage, lead.assignedUserId, null, null, now, "qa", version)
    private fun remoteReminder(version: Long = 2) = FollowUpDeltaDto(reminder.id, lead.id, reminder.scheduledAt, reminder.note, 1, "qa", "CALL", "COMPLETED", now, now, version)
    private fun delta(leads: List<LeadDeltaDto> = emptyList(), reminders: List<FollowUpDeltaDto> = emptyList(), deleted: List<String> = emptyList()) = DeltaSyncResponse(leads = leads, followUps = reminders, deletedLeadIds = deleted, nextCursor = "confirmed", serverTimestamp = Instant.ofEpochMilli(now).toString())
    private suspend fun queue(type: String, id: String, status: String = "PENDING") {
        db.dao().insertSyncEvent(SyncEventEntity(id, id, type, id, "UPDATE", "{}", now, 0, null, status, null))
    }

    @Test fun twoConflictsCloseOnlyAfterServerAcknowledgementAndFreshConfirmation() = runBlocking {
        queue("LEAD", lead.id)
        queue("FOLLOW_UP", reminder.id)
        val response = delta(listOf(remoteLead()), listOf(remoteReminder()))
        applier.apply(response)
        assertEquals(2, db.dao().observeOpenConflictCount().first())
        assertFalse(db.dao().hasConflictsReadyForRefresh())
        assertEquals("new", db.dao().getLead(lead.id)?.stageId)
        assertEquals("PENDING", db.dao().getFollowUp(reminder.id)?.status)
        // A successful upload alone must not erase conflicts before server confirmation.
        db.dao().markAccepted(listOf(lead.id, reminder.id))
        assertEquals(2, db.dao().observeOpenConflictCount().first())
        assertTrue(db.dao().hasConflictsReadyForRefresh())
        applier.apply(response)
        assertEquals(0, db.dao().observeOpenConflictCount().first())
        assertEquals("qualified", db.dao().getLead(lead.id)?.stageId)
        assertEquals("COMPLETED", db.dao().getFollowUp(reminder.id)?.status)
        assertEquals("Keep this note", db.dao().getFollowUp(reminder.id)?.note)
        assertEquals(2, db.dao().syncConflicts().size)
        assertTrue(db.dao().syncConflicts().all { it.status == "RESOLVED" && it.localPayload.isNotEmpty() && it.serverPayload.isNotEmpty() })
        assertFalse(db.dao().hasConflictsReadyForRefresh())
    }

    @Test fun repeatedDeltaDoesNotDuplicateConflictsOrOverwriteUnsyncedEdits() = runBlocking {
        queue("LEAD", lead.id, "FAILED")
        repeat(3) { applier.apply(delta(listOf(remoteLead()))) }
        assertEquals(1, db.dao().syncConflicts().size)
        assertEquals(lead, db.dao().getLead(lead.id))
        assertEquals("FAILED", db.dao().syncEvents("LEAD", lead.id).single().status)
    }

    @Test fun syncingEditsRemainProtected() = runBlocking {
        queue("FOLLOW_UP", reminder.id, "SYNCING")
        applier.apply(delta(reminders = listOf(remoteReminder())))
        assertEquals(1, db.dao().observeOpenConflictCount().first())
        assertEquals(reminder, db.dao().getFollowUp(reminder.id))
    }

    @Test fun interruptedUploadsBecomeRetryableWithoutChangingAcknowledgedEvents() = runBlocking {
        queue("LEAD", lead.id, "SYNCING")
        queue("NOTE", "saved-note", "SYNCED")
        db.dao().recoverInterruptedSyncEvents()
        assertEquals("FAILED", db.dao().syncEvents("LEAD", lead.id).single().status)
        assertTrue(db.dao().pendingSyncEvents(100).any { it.entityId == lead.id })
        assertEquals("SYNCED", db.dao().syncEvents("NOTE", "saved-note").single().status)
        assertEquals(lead, db.dao().getLead(lead.id))
    }

    @Test fun equalVersionSnapshotRecoversOriginalDateWithoutReplacingLocalEdits() = runBlocking {
        queue("LEAD", lead.id)
        val created = Instant.parse("2026-09-12T06:00:00Z").toEpochMilli()
        assertTrue(db.dao().hasLeadsMissingCreatedAt())
        applier.apply(delta(listOf(remoteLead(version = 1).copy(createdAt = created))))
        assertEquals(lead.copy(createdAt = created), db.dao().getLead(lead.id))
        assertFalse(db.dao().hasLeadsMissingCreatedAt())
        assertEquals("PENDING", db.dao().syncEvents("LEAD", lead.id).single().status)
    }

    @Test fun laterDeltaWithoutCreationDatePreservesRecoveredDate() = runBlocking {
        val original = lead.copy(createdAt = now - 86_400_000L)
        db.dao().upsertLeads(listOf(original))
        applier.apply(delta(listOf(remoteLead())))
        assertEquals(original.createdAt, db.dao().getLead(lead.id)?.createdAt)
        assertEquals("qualified", db.dao().getLead(lead.id)?.stageId)
    }

    @Test fun unrelatedAndOlderServerResponsesDoNotClearConflicts() = runBlocking {
        db.dao().insertConflict(SyncConflictEntity("old", "LEAD", lead.id, 1, 3, "local", "server", now, "OPEN"))
        applier.apply(delta())
        assertEquals(1, db.dao().observeOpenConflictCount().first())
        applier.apply(delta(listOf(remoteLead(version = 2))))
        assertEquals(1, db.dao().observeOpenConflictCount().first())
    }

    @Test fun equalVersionWithDifferentDataDoesNotClearConflicts() = runBlocking {
        db.dao().insertConflict(SyncConflictEntity("old", "LEAD", lead.id, 0, 1, "local", "server", now, "OPEN"))
        applier.apply(delta(listOf(remoteLead(version = 1))))
        assertEquals(1, db.dao().observeOpenConflictCount().first())
        assertEquals(lead, db.dao().getLead(lead.id))
    }

    @Test fun matchingServerRowClearsHistoricalDuplicatesAndRetainsAudit() = runBlocking {
        repeat(2) { db.dao().insertConflict(SyncConflictEntity("old-$it", "LEAD", lead.id, 0, 1, "local", "server", now, "OPEN")) }
        applier.apply(delta(listOf(remoteLead(version = 1, stage = "new"))))
        assertEquals(0, db.dao().observeOpenConflictCount().first())
        assertEquals(2, db.dao().syncConflicts().size)
    }

    @Test fun serverDeletionWaitsForLocalAcknowledgement() = runBlocking {
        queue("LEAD", lead.id)
        applier.apply(delta(deleted = listOf(lead.id)))
        assertNotNull(db.dao().getLead(lead.id))
        assertEquals(1, db.dao().observeOpenConflictCount().first())
        db.dao().markAccepted(listOf(lead.id))
        applier.apply(delta(deleted = listOf(lead.id)))
        assertNull(db.dao().getLead(lead.id))
        assertEquals(0, db.dao().observeOpenConflictCount().first())
        assertEquals("confirmed", cursors.current())
    }

    @Test fun normalSyncRechecksTwoHistoricalConflictsOutsideSavedCursor() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clock = object : DateTimeProvider { override fun now() = Instant.ofEpochMilli(now) }
        db.dao().insertConflict(SyncConflictEntity("old-lead", "LEAD", lead.id, 1, 2, "local", "server", now, "OPEN"))
        db.dao().insertConflict(SyncConflictEntity("old-reminder", "FOLLOW_UP", reminder.id, 1, 2, "local", "server", now, "OPEN"))
        cursors.update("saved-cursor")
        val requestedCursors = mutableListOf<String?>()
        val api = java.lang.reflect.Proxy.newProxyInstance(
            com.callflow.app.data.remote.CallFlowApi::class.java.classLoader,
            arrayOf(com.callflow.app.data.remote.CallFlowApi::class.java),
        ) { _, method, args ->
            check(method.name == "changes") { "Unexpected request: ${method.name}" }
            val cursor = args[0] as String?
            requestedCursors.add(cursor)
            if (cursor == null) delta(listOf(remoteLead()), listOf(remoteReminder())) else delta()
        } as com.callflow.app.data.remote.CallFlowApi
        val sessions = object : com.callflow.app.data.session.SessionTokenStore {
            override suspend fun current() = com.callflow.app.data.session.StoredSession("qa-token", "qa-refresh", "QA", deviceId = "qa-device")
            override suspend fun save(value: com.callflow.app.data.session.StoredSession) = Unit
            override suspend fun saveIfCurrent(expectedRefreshToken: String, value: com.callflow.app.data.session.StoredSession) = false
            override suspend fun clear() = Unit
        }
        val health = com.callflow.app.data.session.SyncHealthStore(context)
        val recovery = com.callflow.app.data.repository.LegacyFollowUpRecovery(db, db.dao(), clock, com.callflow.app.notifications.FollowUpReminderScheduler.NoOp)
        val repository = com.callflow.app.data.repository.OutboxSyncRepository(db, db.dao(), api, clock, cursors, applier, health, sessions, com.callflow.app.data.session.SimPreferenceStore(context), recovery)
        repository.syncPending().getOrThrow()
        assertEquals(listOf("saved-cursor", null), requestedCursors)
        assertEquals(0, repository.observeConflictCount().first())
        assertEquals(2, db.dao().syncConflicts().size)
        // Once resolved, the next sync must return to incremental requests.
        requestedCursors.clear()
        repository.syncPending().getOrThrow()
        assertEquals(listOf("confirmed"), requestedCursors)
        assertNull(health.health.first().lastError)
    }
}
