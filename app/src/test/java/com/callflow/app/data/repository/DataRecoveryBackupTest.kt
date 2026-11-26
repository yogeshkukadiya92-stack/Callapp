package com.callflow.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.callflow.app.core.model.DeviceStatus
import com.callflow.app.core.time.DateTimeProvider
import com.callflow.app.data.backup.LocalDataBackup
import com.callflow.app.data.local.*
import com.callflow.app.data.session.*
import com.callflow.app.notifications.FollowUpReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataRecoveryBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.parse("2026-11-04T10:00:00Z")
    private val clock = object : DateTimeProvider { override fun now() = now }
    private lateinit var db: CallFlowDatabase
    private lateinit var recovery: LegacyFollowUpRecovery
    private lateinit var backup: LocalDataBackup
    private lateinit var owners: AccountDataOwnerStore
    private val sessions = object : SessionTokenStore {
        var value: StoredSession? = StoredSession("secret-access", "secret-refresh", "Employee", DeviceStatus.ACTIVE, "device", "9876543210")
        override suspend fun current() = value
        override suspend fun save(value: StoredSession) { this.value = value }
        override suspend fun clear() { value = null }
        override suspend fun saveIfCurrent(expectedRefreshToken: String, value: StoredSession): Boolean {
            if (this.value?.refreshToken != expectedRefreshToken) return false
            this.value = value; return true
        }
    }

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(context, CallFlowDatabase::class.java).allowMainThreadQueries().build()
        recovery = LegacyFollowUpRecovery(db, db.dao(), clock, FollowUpReminderScheduler.NoOp)
        owners = AccountDataOwnerStore(context)
        owners.set(owners.key(checkNotNull(sessions.value)))
        backup = LocalDataBackup(context, db, owners, sessions, recovery, FollowUpReminderScheduler.NoOp)
    }
    @After fun cleanup() { db.close(); context.getSharedPreferences("callflow_data_owner", Context.MODE_PRIVATE).edit().clear().commit() }

    private suspend fun seedLegacyNote(leadId: String? = null, date: String = "2026-11-03T12:30:00Z") {
        db.dao().insertCall(CallEntity("old-call", null, leadId, "employee", null, "+919876543210", "OUTGOING", now.minusSeconds(86400).toEpochMilli(), null, now.minusSeconds(86300).toEpochMilli(), null, "PENDING"))
        db.dao().insertNote(NoteEntity("old-note", leadId, "old-call", "Status: Follow-up\nNext follow-up: $date\nDiscuss quotation", now.minusSeconds(3600).toEpochMilli(), "local-user", "old-install", "PENDING"))
    }

    @Test fun older_sessions_without_mobile_retain_a_stable_account_owner() {
        context.getSharedPreferences("callflow_data_owner", Context.MODE_PRIVATE).edit().clear().commit()
        fun token(user: String, expiry: Long): String = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"userId\":\"$user\",\"exp\":$expiry}".toByteArray()) + ".signature"
        val old = StoredSession(token("same-user", 1), "refresh", "Employee")
        owners.initializeFromSession(old)
        val restored = AccountDataOwnerStore(context)
        assertEquals(restored.current(), restored.key(old.copy(accessToken = token("same-user", 2), employeePhone = "9876543210", accountId = "account-1")))
        assertNotEquals(restored.current(), restored.key(old.copy(accessToken = token("another-user", 2))))
    }

    @Test fun old_unassigned_note_recovers_overdue_follow_up_once_and_keeps_completed_status() = runTest {
        seedLegacyNote()
        recovery.recover(); recovery.recover()
        val reminder = db.dao().observeAllFollowUps().first().single()
        assertEquals("local-call:old-call", reminder.leadId)
        assertEquals(Instant.parse("2026-11-03T12:30:00Z").toEpochMilli(), reminder.scheduledAt)
        assertTrue(db.dao().syncEvents("FOLLOW_UP", reminder.id).isEmpty())
        db.dao().completeFollowUp(reminder.id, now.toEpochMilli())
        recovery.recover()
        assertEquals("COMPLETED", db.dao().observeAllFollowUps().first().single().status)
        db.dao().deleteFollowUp(reminder.id)
        recovery.recover()
        assertTrue(db.dao().observeAllFollowUps().first().isEmpty())
    }

    @Test fun assigned_legacy_note_recovers_with_one_dashboard_sync_event() = runTest {
        seedLegacyNote("assigned-lead")
        recovery.recover(); recovery.recover()
        val reminder = db.dao().observeAllFollowUps().first().single()
        assertEquals("assigned-lead", reminder.leadId)
        assertEquals(1, db.dao().syncEvents("FOLLOW_UP", reminder.id).size)
    }

    @Test fun invalid_legacy_dates_are_not_guessed() = runTest {
        seedLegacyNote(date = "tomorrow afternoon")
        recovery.recover()
        assertTrue(db.dao().observeAllFollowUps().first().isEmpty())
        assertNull(legacyFollowUpAt("Please call me tomorrow at 3"))
    }

    @Test fun backup_restores_notes_calls_and_followups_after_local_data_is_removed_without_credentials() = runTest {
        seedLegacyNote()
        val snapshot = backup.snapshot()
        assertFalse(snapshot.contains("secret-access"))
        assertFalse(snapshot.contains("secret-refresh"))
        db.dao().clearAccountData()
        assertTrue(backup.restoreSnapshot(snapshot) > 0)
        assertNotNull(db.dao().observeCall("old-call").first())
        assertEquals(1, db.dao().observeCallNotes("old-call").first().size)
        val reminder = db.dao().observeAllFollowUps().first().single()
        db.dao().completeFollowUp(reminder.id, now.toEpochMilli())
        backup.restoreSnapshot(snapshot)
        assertEquals("COMPLETED", db.dao().observeAllFollowUps().first().single().status)
        assertEquals(1, db.dao().observeCallNotes("old-call").first().size)
    }

    @Test fun another_accounts_backup_is_rejected() = runTest {
        seedLegacyNote()
        val snapshot = backup.snapshot()
        db.dao().clearAccountData()
        owners.set("another-account")
        assertTrue(runCatching { backup.restoreSnapshot(snapshot) }.isFailure)
        assertTrue(db.dao().observeRecentCalls().first().isEmpty())
    }

    @Test fun invalid_backup_rolls_back_every_imported_record() = runTest {
        seedLegacyNote()
        val snapshot = JSONObject(backup.snapshot())
        snapshot.getJSONObject("tables").getJSONArray("notes").getJSONObject(0).remove("body")
        db.dao().clearAccountData()
        assertTrue(runCatching { backup.restoreSnapshot(snapshot.toString()) }.isFailure)
        assertTrue(db.dao().observeRecentCalls().first().isEmpty())
    }
}
