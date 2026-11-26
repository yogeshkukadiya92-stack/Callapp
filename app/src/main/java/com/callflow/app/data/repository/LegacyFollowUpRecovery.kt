package com.callflow.app.data.repository

import androidx.room.withTransaction
import com.callflow.app.data.local.*
import com.callflow.app.core.time.DateTimeProvider
import com.callflow.app.notifications.FollowUpReminderScheduler
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Recovers only the explicit ISO date line written by older call result forms. */
@Singleton
class LegacyFollowUpRecovery @Inject constructor(
    private val database: CallFlowDatabase,
    private val dao: CallFlowDao,
    private val clock: DateTimeProvider,
    private val reminders: FollowUpReminderScheduler,
) {
    suspend fun recover() {
        val recovered = database.withTransaction {
            buildList {
                dao.legacyScheduledCallNotes().forEach { note ->
                    val at = legacyFollowUpAt(note.body) ?: return@forEach
                    val marker = "legacy_follow_up:${note.id}"
                    if (dao.appConfigurationValue(marker) != null) return@forEach
                    val call = dao.observeCall(checkNotNull(note.callId)).first() ?: return@forEach
                    val leadId = call.leadId ?: note.leadId ?: "local-call:${call.id}"
                    val existing = dao.observeFollowUps(leadId).first().any { it.scheduledAt == at.toEpochMilli() }
                    val id = UUID.nameUUIDFromBytes("legacy-follow-up:${note.id}".toByteArray(Charsets.UTF_8)).toString()
                    val now = clock.now().toEpochMilli()
                    if (!existing && dao.getFollowUp(id) == null) {
                        dao.insertFollowUp(FollowUpEntity(id, leadId, at.toEpochMilli(), note.body, 1, "local-user", "CALL", "PENDING", note.createdAt, now, 1, "PENDING"))
                        if (!leadId.startsWith("local-call:")) {
                            val payload = JSONObject().put("leadId", leadId).put("scheduledAt", at.toEpochMilli())
                                .put("type", "Call").put("note", note.body).put("createdAt", note.createdAt).toString()
                            val event = UUID.randomUUID().toString()
                            dao.insertSyncEvent(SyncEventEntity(event, event, "FOLLOW_UP", id, "CREATE", payload, now, 0, null, "PENDING", null))
                        }
                        add(id to at)
                    }
                    // Retain this marker even if the reminder is completed, edited or deleted later.
                    dao.upsertAppConfiguration(listOf(AppConfigurationEntity(marker, id, now)))
                }
            }
        }
        recovered.forEach { (id, at) -> reminders.schedule(id, at) }
    }
}

internal fun legacyFollowUpAt(body: String): Instant? = body.lineSequence()
    .map(String::trim).firstOrNull { it.startsWith("Next follow-up: ") }
    ?.removePrefix("Next follow-up: ")?.trim()?.let { runCatching { Instant.parse(it) }.getOrNull() }
