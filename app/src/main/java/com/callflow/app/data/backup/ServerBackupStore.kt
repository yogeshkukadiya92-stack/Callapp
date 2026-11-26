package com.callflow.app.data.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class BackupCounts(val calls: Int, val notes: Int, val followUps: Int)
data class ServerBackupState(
    val message: String = "Waiting for automatic server backup",
    val lastSavedAt: String? = null,
    val counts: BackupCounts? = null,
)

@Singleton
class ServerBackupStore @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("server_backup_sync", Context.MODE_PRIVATE)
    val state = MutableStateFlow(readState())
    private fun readState() = ServerBackupState(
        preferences.getString("message", null) ?: "Waiting for automatic server backup",
        preferences.getString("saved", null),
        if (preferences.contains("saved_calls")) BackupCounts(preferences.getInt("saved_calls", 0), preferences.getInt("saved_notes", 0), preferences.getInt("saved_followups", 0)) else null,
    )
    @Synchronized fun login(owner: String) {
        if (preferences.getString("owner", null) != owner) {
            preferences.edit().clear().commit()
            state.value = ServerBackupState()
        }
        preferences.edit().putString("owner", owner).putString("cursor", "0").putBoolean("restored", false).commit()
        message("Restoring your calls, notes and follow-ups from the server…")
    }
    @Synchronized fun dirty() {
        preferences.edit().putLong("generation", generation() + 1).commit()
        message("New changes are waiting for automatic server backup")
    }
    fun generation() = preferences.getLong("generation", 0)
    fun restored() = preferences.getBoolean("restored", false)
    fun cursor() = preferences.getString("cursor", "0") ?: "0"
    fun advance(cursor: String, restored: Boolean) { preferences.edit().putString("cursor", cursor).putBoolean("restored", restored).commit() }
    fun hash(key: String): String? = preferences.getString("hash:$key", null)
    fun accepted(hashes: Map<String, String>) { preferences.edit().apply { hashes.forEach { (key, value) -> putString("hash:$key", value) } }.commit() }
    @Synchronized fun message(value: String) { preferences.edit().putString("message", value).apply(); state.value = state.value.copy(message = value) }
    @Synchronized fun saved(at: String, expectedGeneration: Long, counts: BackupCounts) {
        check(generation() == expectedGeneration) { "New changes are waiting for backup" }
        val message = "All calls, notes and follow-ups are backed up on the server"
        check(preferences.edit().putString("saved", at).putString("message", message)
            .putInt("saved_calls", counts.calls).putInt("saved_notes", counts.notes).putInt("saved_followups", counts.followUps).commit()) { "Could not save backup status" }
        state.value = ServerBackupState(message, at, counts)
    }
}
