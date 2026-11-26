package com.callflow.app.data.backup

import com.callflow.app.BuildConfig
import com.callflow.app.data.remote.*
import com.callflow.app.data.repository.LegacyFollowUpRecovery
import com.callflow.app.data.session.AccountDataOwnerStore
import com.callflow.app.data.session.SessionTokenStore
import com.callflow.app.notifications.FollowUpReminderScheduler
import com.callflow.app.data.local.CallFlowDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ServerBackupRepository @Inject constructor(
    private val local: LocalDataBackup,
    private val api: CallFlowApi,
    private val store: ServerBackupStore,
    private val sessions: SessionTokenStore,
    private val owners: AccountDataOwnerStore,
    private val recovery: LegacyFollowUpRecovery,
    private val reminders: FollowUpReminderScheduler,
    private val dao: CallFlowDao,
    private val simPreferences: com.callflow.app.data.session.SimPreferenceStore,
) {
    private val lock = Mutex()
    suspend fun sync(): Result<Unit> = runCatching { lock.withLock {
        val session = sessions.current()
        if (BuildConfig.USE_FAKE_BACKEND || session == null) return@withLock
        val expectedOwner = owners.key(session)
        val tokenParts = session.accessToken.split('.')
        val claims = JSONObject(String(java.util.Base64.getUrlDecoder().decode(if (tokenParts.size == 3) tokenParts[1] else tokenParts[0]), Charsets.UTF_8))
        val account = "${claims.optString("tenantId").ifBlank { "legacy" }}:${claims.getString("userId")}"
        suspend fun checkAccount() {
            val current = sessions.current()
            check(current != null && owners.current() == expectedOwner && owners.key(current) == expectedOwner) { "Account changed; backup stopped" }
        }
        owners.initializeFromSession(sessions.current())
        try {
            // A clean installation always downloads first; an empty phone never replaces the server copy.
            store.message(if (store.restored()) "Checking automatic server backup…" else "Restoring your account data from the server…")
            var pages = 0
            do {
                val page = api.readAccountBackup("Bearer ${session.accessToken}", account, store.cursor())
                require(page.schemaVersion == 9) { "Update CallFlow to restore your account data" }
                val tables = JSONObject()
                LocalDataBackup.TABLES.forEach { tables.put(it, JSONArray()) }
                page.records.forEach { row ->
                    require(row.table in LocalDataBackup.TABLES) { "Invalid server backup" }
                    tables.getJSONArray(row.table).put(JSONObject(row.row))
                }
                val snapshot = JSONObject().put("format", "callflow-backup").put("version", 1).put("schemaVersion", page.schemaVersion)
                    .put("owner", owners.current()).put("tables", tables).toString()
                owners.dataLock.withLock {
                checkAccount()
                local.restoreSnapshot(snapshot, finishRestore = false)
                // Acknowledge downloaded contents only; locally edited rows still have a different hash.
                store.accepted(page.records.associate { "${it.table}:${it.id}" to backupRowHash(JSONObject(it.row)) })
                store.advance(page.cursor, !page.hasMore)
                }
                pages++
                check(pages < 40 || !page.hasMore) { "Restoring more history; continuing automatically" }
            } while (page.hasMore)
            recovery.recover()
            dao.observeAllFollowUps().first().filter { it.status == "PENDING" }.forEach { reminders.schedule(it.id, java.time.Instant.ofEpochMilli(it.scheduledAt)) }
            val (generation, snapshot) = owners.dataLock.withLock {
                checkAccount()
                // Capture before reading, so an edit during the snapshot cannot
                // be mistaken for an already uploaded generation.
                store.generation() to JSONObject(local.snapshot())
            }
            val excludedCalls = excludedBackupCalls(snapshot, simPreferences.getSelectedSimSlot())
            val pending = buildList {
                val tables = snapshot.getJSONObject("tables")
                LocalDataBackup.TABLES.forEach { table ->
                    val rows = tables.getJSONArray(table)
                    for (index in 0 until rows.length()) {
                        val row = rows.getJSONObject(index)
                        val id = row.getString(if (table == "app_configuration") "key" else "id")
                        if (table == "calls" && id in excludedCalls || table == "call_events" && row.optString("callId") in excludedCalls ||
                            table in setOf("sync_events", "sync_conflicts") && row.optString("entityType") == "CALL" && row.optString("entityId") in excludedCalls) continue
                        val key = "$table:$id"
                        val hash = backupRowHash(row)
                        if (store.hash(key) != hash) {
                            val updatedAt = listOf("updatedAt", "createdAt", "endedAt", "startedAt", "occurredAt").firstNotNullOfOrNull { field ->
                                row.optLong(field, -1).takeIf { it >= 0 }
                            } ?: 0
                            val values = row.keys().asSequence().associateWith { field -> row.get(field).takeUnless { it == JSONObject.NULL } }
                            add(BackupRecordDto(table, id, updatedAt, values) to hash)
                        }
                    }
                }
            }
            if (pending.isNotEmpty()) store.message("Saving ${pending.size} records to your account…")
            pending.take(2000).chunked(100).forEach { batch ->
                val response = api.writeAccountBackup("Bearer ${session.accessToken}", account, BackupWriteRequest(9, batch.map { it.first }))
                val expected = batch.associate { "${it.first.table}:${it.first.id}" to it.second }
                check(response.accepted.toSet().containsAll(expected.keys)) { "Some records still need server backup" }
                owners.dataLock.withLock { checkAccount(); store.accepted(expected) }
            }
            check(pending.size <= 2000) { "Backing up more history; continuing automatically" }
            owners.dataLock.withLock {
                checkAccount()
                // Room invalidation callbacks are asynchronous. Check the actual
                // rows too, including edits whose dirty notification is still queued.
                val currentTables = JSONObject(local.snapshot()).getJSONObject("tables")
                val uploadedTables = snapshot.getJSONObject("tables")
                check(currentTables.toString() == uploadedTables.toString()) { "New changes are waiting for backup" }
                store.saved(java.time.Instant.now().toString(), generation, BackupCounts(
                    uploadedTables.getJSONArray("calls").length() - excludedCalls.size,
                    uploadedTables.getJSONArray("notes").length(),
                    uploadedTables.getJSONArray("follow_ups").length(),
                ))
            }
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (owners.current() == expectedOwner) store.message("Server backup pending: ${error.message ?: "waiting for connection"}. Your device data is kept; retrying automatically.")
            throw error
        }
    } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
}

internal fun backupRowHash(row: JSONObject): String {
    val canonical = JSONObject()
    row.keys().asSequence().sorted().forEach { key ->
        val raw = row.get(key)
        val value = if (raw is Number && raw.toDouble() == raw.toLong().toDouble()) raw.toLong() else raw
        canonical.put(key, value)
    }
    return MessageDigest.getInstance("SHA-256").digest(canonical.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

internal fun excludedBackupCalls(snapshot: JSONObject, selectedSlot: Int): Set<String> {
    if (selectedSlot !in 1..2) return emptySet()
    val tables = snapshot.getJSONObject("tables")
    val businessCalls = mutableSetOf<String>()
    val notes = tables.getJSONArray("notes")
    for (index in 0 until notes.length()) notes.getJSONObject(index).optString("callId").takeIf { it.isNotBlank() && it != "null" }?.let(businessCalls::add)
    val followUps = tables.getJSONArray("follow_ups")
    for (index in 0 until followUps.length()) {
        val reference = followUps.getJSONObject(index).optString("leadId")
        if (reference.startsWith("local-call:")) businessCalls.add(reference.removePrefix("local-call:"))
    }
    val calls = tables.getJSONArray("calls")
    return buildSet {
        for (index in 0 until calls.length()) {
            val call = calls.getJSONObject(index)
            if (call.optInt("simSlot", -1) != selectedSlot && call.getString("id") !in businessCalls) add(call.getString("id"))
        }
    }
}
