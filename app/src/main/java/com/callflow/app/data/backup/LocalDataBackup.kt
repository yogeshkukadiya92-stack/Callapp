package com.callflow.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.withTransaction
import com.callflow.app.data.local.CallFlowDatabase
import com.callflow.app.data.repository.LegacyFollowUpRecovery
import com.callflow.app.data.session.AccountDataOwnerStore
import com.callflow.app.data.session.SessionTokenStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

/** User-owned documents survive uninstall; tokens and device registrations are never exported. */
class LocalDataBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CallFlowDatabase,
    private val owners: AccountDataOwnerStore,
    private val sessions: SessionTokenStore,
    private val recovery: LegacyFollowUpRecovery,
    private val reminders: com.callflow.app.notifications.FollowUpReminderScheduler,
) {
    suspend fun save(uri: Uri) = withContext(Dispatchers.IO) {
        val snapshot = snapshot()
        require(snapshot.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Backup is larger than 50 MB" }
        val stream = requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Could not open backup file" }
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(snapshot) }
    }

    suspend fun restore(uri: Uri): Int = withContext(Dispatchers.IO) {
        val stream = requireNotNull(context.contentResolver.openInputStream(uri)) { "Could not open backup file" }
        val bytes = stream.use { it.readBytes(MAX_BYTES + 1) }
        require(bytes.size <= MAX_BYTES) { "Backup is larger than 50 MB" }
        restoreSnapshot(bytes.toString(Charsets.UTF_8))
    }

    internal suspend fun snapshot(): String {
        require(sessions.current() != null) { "Sign in before saving a backup" }
        recovery.recover()
        val owner = requireNotNull(owners.current()) { "Sign in again before saving a backup" }
        return database.withTransaction {
            val tables = JSONObject()
            TABLES.forEach { table ->
                val rows = JSONArray()
                database.openHelper.writableDatabase.query("SELECT * FROM `$table`").use { cursor ->
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        cursor.columnNames.forEachIndexed { index, column ->
                            val value: Any = when (cursor.getType(index)) {
                                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                                Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                                Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                                else -> error("Unsupported backup field")
                            }
                            row.put(column, value)
                        }
                        rows.put(row)
                    }
                }
                tables.put(table, rows)
            }
            JSONObject().put("format", "callflow-backup").put("version", 1)
                .put("schemaVersion", database.openHelper.writableDatabase.version)
                .put("owner", owner).put("createdAt", java.time.Instant.now().toString()).put("tables", tables).toString()
        }
    }

    internal suspend fun restoreSnapshot(snapshot: String, finishRestore: Boolean = true): Int {
        require(sessions.current() != null) { "Sign in to the same account before restoring" }
        val document = JSONObject(snapshot)
        require(document.optString("format") == "callflow-backup" && document.optInt("version") == 1) { "Choose a CallFlow backup file" }
        require(document.getString("owner") == owners.current()) { "This backup belongs to another account. Sign in to that account first." }
        require(document.getInt("schemaVersion") == database.openHelper.writableDatabase.version) { "Update CallFlow to restore this backup" }
        val tables = document.getJSONObject("tables")
        require(tables.keys().asSequence().toSet() == TABLES.toSet()) { "Backup is incomplete" }
        val count = database.withTransaction {
            var imported = 0
            val db = database.openHelper.writableDatabase
            TABLES.forEach { table ->
                val columns = db.query("PRAGMA table_info(`$table`)").use { cursor ->
                    buildSet { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
                }
                val rows = tables.getJSONArray(table)
                for (index in 0 until rows.length()) {
                    val row = rows.getJSONObject(index)
                    require(row.keys().asSequence().toSet() == columns) { "Backup contains incompatible records" }
                    val values = ContentValues()
                    columns.forEach { column ->
                        when (val value = row.get(column)) {
                            JSONObject.NULL -> values.putNull(column)
                            is String -> values.put(column, if (table == "sync_events" && column == "status" && value == "SYNCING") "FAILED" else value)
                            is Int -> values.put(column, value)
                            is Long -> values.put(column, value)
                            is Double -> values.put(column, value)
                            else -> error("Backup contains an invalid field")
                        }
                    }
                    // Restore missing records and newer server state. In particular,
                    // an old pending reminder must not replace a completed reminder.
                    if (db.insert(table, SQLiteDatabase.CONFLICT_IGNORE, values) != -1L) {
                        imported++
                    } else {
                        val fields = when (table) {
                            "follow_ups", "leads" -> listOf("updatedAt", "version")
                            "calls" -> listOf("endedAt", "answeredAt", "startedAt")
                            "app_configuration" -> listOf("updatedAt")
                            else -> emptyList()
                        }
                        if (fields.isNotEmpty()) {
                            val key = if (table == "app_configuration") "key" else "id"
                            val id = row.getString(key)
                            val newer = db.query("SELECT * FROM `$table` WHERE `$key` = ?", arrayOf(id)).use { existing ->
                                if (!existing.moveToFirst()) false else {
                                    fields.asSequence().map { field ->
                                        val index = existing.getColumnIndexOrThrow(field)
                                        row.optLong(field, -1).compareTo(if (existing.isNull(index)) -1 else existing.getLong(index))
                                    }.firstOrNull { it != 0 }?.let { it > 0 } ?: false
                                }
                            }
                            if (newer) imported += db.update(table, SQLiteDatabase.CONFLICT_ABORT, values, "`$key` = ?", arrayOf(id))
                        }
                    }
                }
            }
            imported
        }
        database.invalidationTracker.refreshVersionsAsync()
        if (finishRestore) {
        recovery.recover()
        database.dao().observeAllFollowUps().first().filter { it.status == "PENDING" }.forEach {
            reminders.schedule(it.id, java.time.Instant.ofEpochMilli(it.scheduledAt))
        }
        }
        return count
    }

    companion object {
        private const val MAX_BYTES = 50 * 1024 * 1024
        internal val TABLES = listOf("leads", "calls", "call_events", "notes", "follow_ups", "sync_events", "app_configuration", "lead_stages", "dispositions", "call_dispositions", "sync_conflicts")
    }
}

private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
