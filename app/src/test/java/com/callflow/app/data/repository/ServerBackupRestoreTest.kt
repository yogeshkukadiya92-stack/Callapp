package com.callflow.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.callflow.app.core.time.DateTimeProvider
import com.callflow.app.data.backup.*
import com.callflow.app.data.local.*
import com.callflow.app.data.remote.*
import com.callflow.app.data.session.*
import com.callflow.app.notifications.FollowUpReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServerBackupRestoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.parse("2026-11-04T12:00:00Z")
    private val clock = object : DateTimeProvider { override fun now() = now }
    private lateinit var db: CallFlowDatabase
    private lateinit var store: ServerBackupStore
    private lateinit var owners: AccountDataOwnerStore
    private lateinit var repository: ServerBackupRepository
    private var failUpload = false
    private var onRead: (() -> Unit)? = null
    private var onWrite: (() -> Unit)? = null
    private val server = linkedMapOf<String, Pair<Long, BackupRecordDto>>()
    private var revision = 0L
    private val sessions = object : SessionTokenStore {
        var value: StoredSession? = StoredSession(Base64.getUrlEncoder().withoutPadding().encodeToString("{\"userId\":\"user-a\"}".toByteArray()) + ".signature", "refresh", "Employee", employeePhone="9876543210")
        override suspend fun current() = value
        override suspend fun save(value: StoredSession) { this.value = value }
        override suspend fun clear() { value = null }
        override suspend fun saveIfCurrent(expectedRefreshToken: String, value: StoredSession) = false
    }
    @Before fun setup() {
        context.getSharedPreferences("server_backup_sync", 0).edit().clear().commit()
        context.getSharedPreferences("callflow_data_owner", 0).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, CallFlowDatabase::class.java).allowMainThreadQueries().build()
        owners = AccountDataOwnerStore(context); owners.set(owners.key(checkNotNull(sessions.value)))
        store = ServerBackupStore(context); store.login(checkNotNull(owners.current()))
        val api = Proxy.newProxyInstance(CallFlowApi::class.java.classLoader, arrayOf(CallFlowApi::class.java)) { _, method, args ->
            assertEquals("Bearer ${sessions.value?.accessToken}", args[0])
            assertEquals("legacy:user-a", args[1])
            when(method.name) {
                "readAccountBackup" -> {
                    onRead?.invoke()
                    val after = (args[2] as String).toLong()
                    val records = server.values.filter { it.first > after }.sortedBy { it.first }
                    BackupReadResponse(9, records.map { it.second }, (records.lastOrNull()?.first ?: after).toString(), false)
                }
                "writeAccountBackup" -> {
                    if (failUpload) error("Server temporarily offline")
                    val request = args[2] as BackupWriteRequest
                    request.records.forEach { row -> server["${row.table}:${row.id}"] = ++revision to row }
                    onWrite?.invoke()
                    BackupWriteResponse(request.records.map { "${it.table}:${it.id}" }, now.toString())
                }
                else -> error("Unexpected CRM dependency: ${method.name}")
            }
        } as CallFlowApi
        val recovery = LegacyFollowUpRecovery(db, db.dao(), clock, FollowUpReminderScheduler.NoOp)
        val local = LocalDataBackup(context, db, owners, sessions, recovery, FollowUpReminderScheduler.NoOp)
        repository = ServerBackupRepository(local, api, store, sessions, owners, recovery, FollowUpReminderScheduler.NoOp, db.dao(), SimPreferenceStore(context))
    }
    @After fun cleanup() { db.close() }
    private suspend fun seed() {
        db.dao().insertCall(CallEntity("old-call", null, null, "user-a", null, "+919876543210", "OUTGOING", now.toEpochMilli(), null, now.toEpochMilli(), null, "PENDING"))
        db.dao().insertNote(NoteEntity("note-1", null, "old-call", "Discuss quotation", now.toEpochMilli(), "local-user", "old-install", "PENDING"))
        db.dao().insertFollowUp(FollowUpEntity("follow-1", "local-call:old-call", now.plusSeconds(3600).toEpochMilli(), "Call again", 1, "local-user", "CALL", "PENDING", now.toEpochMilli(), now.toEpochMilli(), 1, "PENDING"))
    }
    private suspend fun reinstall() {
        db.dao().clearAccountData()
        context.getSharedPreferences("server_backup_sync",0).edit().clear().commit()
        store.login(checkNotNull(owners.current()))
    }
    @Test fun reinstall_same_account_automatically_restores_unassigned_notes_calls_and_followups() = runTest {
        seed(); repository.sync().getOrThrow()
        assertTrue(server.containsKey("notes:note-1"))
        reinstall(); repository.sync().getOrThrow()
        assertEquals("Discuss quotation", db.dao().observeCallNotes("old-call").first().single().body)
        assertEquals("local-call:old-call", db.dao().observeAllFollowUps().first().single().leadId)
        assertNotNull(db.dao().observeCall("old-call").first())
        assertNotNull(store.state.value.lastSavedAt)
    }
    @Test fun completed_followup_is_restored_as_completed() = runTest {
        seed(); repository.sync().getOrThrow()
        db.dao().completeFollowUp("follow-1", now.plusSeconds(60).toEpochMilli())
        repository.sync().getOrThrow()
        reinstall(); repository.sync().getOrThrow()
        assertEquals("COMPLETED", db.dao().getFollowUp("follow-1")?.status)
    }
    @Test fun active_device_downloads_another_devices_lead_note_without_relogin() = runTest {
        db.dao().insertNote(NoteEntity("local-note", "lead-1", null, "Keep my note", now.toEpochMilli(), "user-a", "this-device", "PENDING"))
        repository.sync().getOrThrow()
        val remote = BackupRecordDto("notes", "remote-note", now.plusSeconds(30).toEpochMilli(), mapOf(
            "id" to "remote-note", "leadId" to "lead-1", "callId" to null,
            "body" to "Other phone: quotation sent", "createdAt" to now.plusSeconds(30).toEpochMilli(),
            "createdBy" to "user-a", "deviceId" to "other-device", "syncStatus" to "SYNCED",
        ))
        server["notes:remote-note"] = ++revision to remote
        repository.sync().getOrThrow()
        repository.sync().getOrThrow()
        val notes = db.dao().observeNotes("lead-1").first()
        assertEquals(2, notes.size)
        assertEquals("Other phone: quotation sent", notes.first().body)
        assertTrue(notes.any { it.id == "local-note" && it.body == "Keep my note" })
    }
    @Test fun failed_upload_keeps_device_data_and_retries_without_duplicates() = runTest {
        seed(); failUpload=true
        assertTrue(repository.sync().isFailure)
        assertNull(store.state.value.lastSavedAt)
        assertNotNull(db.dao().observeCall("old-call").first())
        failUpload=false; repository.sync().getOrThrow(); repository.sync().getOrThrow()
        assertEquals(1, server.values.count { it.second.table=="notes" })
    }
    @Test fun account_switch_during_restore_never_imports_other_accounts_rows() = runTest {
        seed(); repository.sync().getOrThrow(); reinstall()
        onRead={ owners.set("another-account") }
        assertTrue(repository.sync().isFailure)
        assertTrue(db.dao().observeRecentCalls().first().isEmpty())
        assertTrue(db.dao().observeAllCallNotes().first().isEmpty())
    }
    @Test fun edits_during_upload_keep_status_pending_until_the_next_backup() = runTest {
        seed(); onWrite={store.dirty()}
        assertTrue(repository.sync().isFailure)
        assertNull(store.state.value.lastSavedAt)
        onWrite=null; repository.sync().getOrThrow()
        assertNotNull(store.state.value.lastSavedAt)
    }
    @Test fun database_edits_during_upload_are_detected_before_room_dirty_callback() = runTest {
        seed()
        onWrite = {
            onWrite = null
            kotlinx.coroutines.runBlocking {
                db.dao().insertNote(NoteEntity("late-note", null, "old-call", "Added while uploading", now.toEpochMilli(), "local-user", "old-install", "PENDING"))
            }
        }
        assertTrue(repository.sync().isFailure)
        assertNull(store.state.value.lastSavedAt)
        repository.sync().getOrThrow()
        assertTrue(server.containsKey("notes:late-note"))
        assertEquals(BackupCounts(1, 2, 1), store.state.value.counts)
        reinstall(); repository.sync().getOrThrow()
        assertEquals(2, db.dao().observeCallNotes("old-call").first().size)
    }
    @Test fun newer_completed_server_followup_replaces_stale_local_pending_reminder() = runTest {
        seed(); repository.sync().getOrThrow()
        val key = "follow_ups:follow-1"
        val old = server.getValue(key).second
        val row = old.row.toMutableMap().apply {
            put("status", "COMPLETED"); put("updatedAt", now.plusSeconds(60).toEpochMilli()); put("version", 2L)
        }
        server[key] = ++revision to old.copy(updatedAt = now.plusSeconds(60).toEpochMilli(), row = row)
        repository.sync().getOrThrow()
        assertEquals("COMPLETED", db.dao().getFollowUp("follow-1")?.status)
        assertEquals("COMPLETED", server.getValue(key).second.row["status"])
    }
    @Test fun changing_accounts_clears_previous_accounts_backup_summary() = runTest {
        seed(); repository.sync().getOrThrow()
        assertNotNull(store.state.value.counts)
        store.login("another-account")
        assertNull(store.state.value.counts)
        assertNull(store.state.value.lastSavedAt)
        assertFalse(store.restored())
        assertEquals("0", store.cursor())
    }
    @Test fun cancellation_is_propagated_without_claiming_backup_success() = runTest {
        seed()
        onRead = { throw kotlinx.coroutines.CancellationException("Work stopped") }
        assertTrue(runCatching { repository.sync() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertNull(store.state.value.lastSavedAt)
    }
    @Test fun http_backup_retries_and_restores_paginated_history_into_a_fresh_install() = runTest {
        val moshi = com.squareup.moshi.Moshi.Builder().add(BackupWriteJsonAdapterFactory).build()
        val writeAdapter = moshi.adapter(BackupWriteRequest::class.java)
        val readAdapter = moshi.adapter(BackupReadResponse::class.java).serializeNulls()
        val responseAdapter = moshi.adapter(BackupWriteResponse::class.java)
        val records = linkedMapOf<String, Pair<Long, BackupRecordDto>>()
        var nextRevision = 0L
        var unavailable = true
        var downloadedPages = 0
        val http = okhttp3.mockwebserver.MockWebServer()
        http.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                if (request.getHeader("Authorization") != "Bearer ${sessions.value?.accessToken}" || request.getHeader("X-CallFlow-Backup-Account") != "legacy:user-a")
                    return okhttp3.mockwebserver.MockResponse().setResponseCode(401)
                if (request.method == "POST") {
                    if (unavailable) return okhttp3.mockwebserver.MockResponse().setResponseCode(503)
                    val body = checkNotNull(writeAdapter.fromJson(request.body.readUtf8()))
                    synchronized(records) {
                        body.records.forEach { row -> records["${row.table}:${row.id}"] = ++nextRevision to row }
                    }
                    return okhttp3.mockwebserver.MockResponse().setHeader("Content-Type", "application/json")
                        .setBody(responseAdapter.toJson(BackupWriteResponse(body.records.map { "${it.table}:${it.id}" }, now.toString())))
                }
                val after = request.requestUrl?.queryParameter("cursor")?.toLong() ?: 0
                val remaining = synchronized(records) { records.values.filter { it.first > after }.sortedBy { it.first } }
                val page = remaining.take(100)
                downloadedPages++
                return okhttp3.mockwebserver.MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(readAdapter.toJson(BackupReadResponse(9, page.map { it.second }, (page.lastOrNull()?.first ?: after).toString(), remaining.size > page.size)))
            }
        }
        http.start()
        try {
            val api = retrofit2.Retrofit.Builder().baseUrl(http.url("/"))
                .addConverterFactory(retrofit2.converter.moshi.MoshiConverterFactory.create(moshi)).build().create(CallFlowApi::class.java)
            fun newRepository(): ServerBackupRepository {
                val recovery = LegacyFollowUpRecovery(db, db.dao(), clock, FollowUpReminderScheduler.NoOp)
                val local = LocalDataBackup(context, db, owners, sessions, recovery, FollowUpReminderScheduler.NoOp)
                return ServerBackupRepository(local, api, store, sessions, owners, recovery, FollowUpReminderScheduler.NoOp, db.dao(), SimPreferenceStore(context))
            }
            seed()
            db.dao().insertRemoteCalls((0 until 284).map { index -> CallEntity("history-$index", null, null, "user-a", null, "+919876543210", "OUTGOING", now.minusSeconds(index + 1L).toEpochMilli(), null, now.toEpochMilli(), null, "SYNCED") })
            db.dao().insertRemoteNotes((0 until 310).map { index -> NoteEntity("history-note-$index", null, "history-${index % 284}", "Saved note $index", now.toEpochMilli(), "local-user", "old-install", "PENDING") })
            db.dao().completeFollowUp("follow-1", now.plusSeconds(60).toEpochMilli())
            var liveRepository = newRepository()
            assertTrue(liveRepository.sync().isFailure)
            assertNull(store.state.value.lastSavedAt)
            assertEquals(311, db.dao().observeAllCallNotes().first().size)
            unavailable = false
            liveRepository.sync().getOrThrow()
            assertEquals(BackupCounts(285, 311, 1), store.state.value.counts)
            // New Room database and new backup preferences: no local rows or upload
            // acknowledgements survive. Only the authenticated server copy remains.
            db.close()
            db = Room.inMemoryDatabaseBuilder(context, CallFlowDatabase::class.java).allowMainThreadQueries().build()
            context.getSharedPreferences("server_backup_sync", 0).edit().clear().commit()
            context.getSharedPreferences("callflow_data_owner", 0).edit().clear().commit()
            owners = AccountDataOwnerStore(context)
            owners.set(owners.key(checkNotNull(sessions.value)))
            store = ServerBackupStore(context); store.login(checkNotNull(owners.current()))
            liveRepository = newRepository()
            downloadedPages = 0
            liveRepository.sync().getOrThrow()
            assertTrue(downloadedPages >= 6)
            assertEquals(285, db.dao().observeCallHistory().first().size)
            assertEquals(311, db.dao().observeAllCallNotes().first().size)
            assertEquals("COMPLETED", db.dao().getFollowUp("follow-1")?.status)
            assertEquals("Discuss quotation", db.dao().observeCallNotes("old-call").first().single().body)
            assertEquals(BackupCounts(285, 311, 1), store.state.value.counts)
            assertEquals(597, records.size)
        } finally { http.shutdown() }
    }
    @Test fun excluded_sim_history_is_not_uploaded_but_saved_business_notes_are_preserved() {
        val snapshot = JSONObject("{\"tables\":{\"calls\":[{\"id\":\"personal\",\"simSlot\":2},{\"id\":\"noted\",\"simSlot\":2},{\"id\":\"business\",\"simSlot\":1}],\"notes\":[{\"callId\":\"noted\"}],\"follow_ups\":[]}}")
        assertEquals(setOf("personal"), excludedBackupCalls(snapshot, 1))
        assertTrue(excludedBackupCalls(snapshot, 0).isEmpty())
    }
    @Test fun network_backup_keeps_null_columns_for_complete_reinstall_recovery() {
        val moshi = com.squareup.moshi.Moshi.Builder().add(BackupWriteJsonAdapterFactory).build()
        val request = BackupWriteRequest(9, listOf(BackupRecordDto("notes", "note-1", 1, mapOf("id" to "note-1", "leadId" to null, "callId" to "old-call", "body" to "Call again"))))
        val wire = JSONObject(moshi.adapter(BackupWriteRequest::class.java).toJson(request))
        val row = wire.getJSONArray("records").getJSONObject(0).getJSONObject("row")
        assertTrue(row.has("leadId"))
        assertTrue(row.isNull("leadId"))
    }
    @Test fun row_hash_is_stable_across_json_key_order_and_network_number_types() {
        assertEquals(backupRowHash(JSONObject("{\"id\":\"a\",\"version\":1,\"note\":null}")), backupRowHash(JSONObject("{\"note\":null,\"version\":1.0,\"id\":\"a\"}")))
    }
}
