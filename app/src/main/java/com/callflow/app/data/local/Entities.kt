package com.callflow.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "leads", indices = [Index("serverId", unique = true), Index("normalizedPhone"), Index("stageId"), Index("assignedUserId"), Index("campaignId"), Index("nextFollowUpAt"), Index("city"), Index("score"), Index("quality"), Index("updatedAt")])
data class LeadEntity(
    @PrimaryKey val id: String,
    val serverId: String?,
    val name: String,
    val company: String?,
    val city: String?,
    val normalizedPhone: String,
    val displayPhone: String,
    val stageId: String,
    val assignedUserId: String,
    val campaignId: String?,
    val nextFollowUpAt: Long?,
    val updatedAt: Long,
    val updatedBy: String,
    val version: Long,
    val doNotCall: Boolean = false,
    val duplicateCount: Int = 1,
    val score: Int = 0,
    val quality: String? = null,
    val email: String? = null,
    val interest: String? = null,
    val state: String? = null,
    val country: String? = null,
    val assignedTo: String? = null,
    val bestTime: String? = null,
    val revenuePotential: Long = 0,
    val createdAt: Long? = null,
    val tags: String? = null,
    val sourceDetails: String? = null,
    val workshopsAttended: String? = null,
)

@Entity(tableName = "calls", indices = [Index("leadId"), Index("employeeId"), Index("startedAt"), Index("syncStatus"), Index("simSlot")])
data class CallEntity(
    @PrimaryKey val id: String,
    val serverId: String?,
    val leadId: String?,
    val employeeId: String,
    val campaignId: String?,
    val normalizedPhone: String,
    val direction: String,
    val startedAt: Long,
    val answeredAt: Long?,
    val endedAt: Long?,
    val failureReason: String?,
    val syncStatus: String,
    val simSlot: Int? = null,
    val simLabel: String? = null,
    val phoneAccountId: String? = null,
)

@Entity(tableName = "call_events", indices = [Index("callId"), Index("occurredAt")])
data class CallEventEntity(@PrimaryKey val id: String, val callId: String, val type: String, val occurredAt: Long)

@Entity(tableName = "notes", indices = [Index("leadId"), Index("createdAt"), Index("syncStatus"), Index(value = ["callId", "createdAt"])])
data class NoteEntity(@PrimaryKey val id: String, val leadId: String?, val callId: String?, val body: String, val createdAt: Long, val createdBy: String, val deviceId: String, val syncStatus: String)

@Entity(tableName = "follow_ups", indices = [Index("leadId"), Index("assignedTo"), Index("scheduledAt"), Index("status"), Index("syncStatus")])
data class FollowUpEntity(@PrimaryKey val id: String, val leadId: String, val scheduledAt: Long, val note: String?, val priority: Int, val assignedTo: String, val type: String, val status: String, val createdAt: Long, val updatedAt: Long, val version: Long, val syncStatus: String)

@Entity(tableName = "sync_events", indices = [Index("eventUuid", unique = true), Index("status"), Index("createdAt")])
data class SyncEventEntity(@PrimaryKey val id: String, val eventUuid: String, val entityType: String, val entityId: String, val operation: String, val payload: String, val createdAt: Long, val attemptCount: Int, val lastAttemptAt: Long?, val status: String, val lastError: String?)

@Entity(tableName = "app_configuration")
data class AppConfigurationEntity(@PrimaryKey val key: String, val value: String, val updatedAt: Long)

@Entity(tableName = "lead_stages", indices = [Index("sortOrder")])
data class LeadStageEntity(@PrimaryKey val id: String, val code: String, val name: String, val sortOrder: Int, val active: Boolean)

@Entity(tableName = "dispositions", indices = [Index("sortOrder")])
data class DispositionEntity(@PrimaryKey val id: String, val code: String, val name: String, val icon: String?, val sortOrder: Int, val active: Boolean, val requiresNote: Boolean, val requiresFollowUp: Boolean, val targetStageId: String?)

@Entity(tableName = "call_dispositions", indices = [Index("callId", unique = true), Index("leadId"), Index("createdAt"), Index("syncStatus")])
data class CallDispositionEntity(@PrimaryKey val id: String, val callId: String, val leadId: String, val dispositionId: String, val createdAt: Long, val createdBy: String, val syncStatus: String)

@Entity(tableName = "sync_conflicts", indices = [Index("entityType"), Index("entityId"), Index("status"), Index("createdAt")])
data class SyncConflictEntity(@PrimaryKey val id: String, val entityType: String, val entityId: String, val localVersion: Long, val serverVersion: Long, val localPayload: String, val serverPayload: String, val createdAt: Long, val status: String)

data class LeadCallSummary(
    val leadId: String,
    val attempts: Int,
    val connected: Int,
    val missed: Int,
    val notConnected: Int,
    val talkTimeSeconds: Long,
    val firstContactedAt: Long?,
    val lastContactedAt: Long?,
)

data class SyncQueueBucket(
    val status: String,
    val entityType: String,
    val count: Int,
)

/** Latest saved call outcome for lead filtering; query projection, not a table. */
data class LeadCallOutcome(val leadId: String, val code: String, val name: String, val createdAt: Long)

/** Small projections used by the recent call list instead of full lead/note histories. */
data class RecentCallNote(val callId: String, val body: String)
data class LeadName(val id: String, val name: String)
