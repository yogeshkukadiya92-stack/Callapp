package com.callflow.app.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.telephony.SubscriptionManager
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.content.ComponentName
import androidx.core.content.ContextCompat
import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.SyncStatus
import com.callflow.app.core.phone.PhoneNumberNormalizer
import com.callflow.app.data.local.CallEntity
import com.callflow.app.data.local.CallEventEntity
import com.callflow.app.data.local.CallFlowDao
import com.callflow.app.data.local.SyncEventEntity
import com.callflow.app.data.session.CallLogCursorStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class CallLogImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: CallFlowDao,
    private val normalizer: PhoneNumberNormalizer,
    private val cursorStore: CallLogCursorStore,
    private val postCall: PostCallCoordinator,
    private val database: com.callflow.app.data.local.CallFlowDatabase,
    private val contacts: com.callflow.app.core.contacts.DeviceContactResolver,
    private val simPreferenceStore: com.callflow.app.data.session.SimPreferenceStore = com.callflow.app.data.session.SimPreferenceStore(context),
) {
    private val importMutex = Mutex()
    suspend fun importNewCalls(limit: Int = 250): Int = withContext(Dispatchers.IO) { importMutex.withLock {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return@withLock 0
        // Some OEMs expose a provisional 0-second log row while the call is still active.
        // Do not mark it imported or open the note dialog until Telecom is idle.
        val activeCall = runCatching { context.getSystemService(TelecomManager::class.java)?.isInCall == true }.getOrDefault(false)
        if (activeCall) return@withLock 0
        val lastImportedAt = cursorStore.lastImportedAt()
        val allowedSimSlot = simPreferenceStore.getSelectedSimSlot()
        val backfill = readRows(lastImportedAt, limit)
        // A new installation may have years of calls. Show the latest calls now,
        // but advance the durable cursor only through the oldest contiguous batch.
        // This keeps older history recoverable without loading the entire log.
        val recent = if (backfill.size >= limit) readRows(lastImportedAt, limit, newestFirst = true) else emptyList()
        val rows = (recent + backfill).distinctBy { it.logId }
        var imported = 0
        val newestSeen = backfill.maxOfOrNull { it.startedAt } ?: lastImportedAt
        for (row in rows) {
            val marker = "SYSTEM_LOG:${row.logId}:${row.startedAt}"
            if (dao.hasSystemCallLogMarker(marker)) continue
            val sim = resolveSim(row.phoneAccountId, row.phoneAccountComponent)
            if (allowedSimSlot in 1..2 && sim.slot != allowedSimSlot) {
                // An unknown SIM cannot safely be treated as the selected business SIM.
                // Exclude it to preserve the user's SIM privacy choice.
                dao.insertCallEvent(CallEventEntity(UUID.randomUUID().toString(), "skipped-$marker", marker, row.startedAt))
                continue
            }
            val normalized = normalizer.normalize(row.number) ?: row.number.filter(Char::isDigit)
            if (normalized.isBlank()) continue
            val leads = dao.findByPhone(normalized)
            val leadId = CallMatchResolver.uniqueLeadId(leads.map { it.id }) ?: leads.maxByOrNull { it.updatedAt }?.id
            val lead = leads.singleOrNull { it.id == leadId } ?: leads.maxByOrNull { it.updatedAt }
            val matchingPlatformCall = dao.findMatchingPlatformCall(normalized, row.direction.name, row.startedAt, row.startedAt - 120_000, row.startedAt + 120_000)
            val legacyCall = dao.observeCall("call-log-${row.logId}").first()
            val id = matchingPlatformCall?.id ?: legacyCall?.id ?: UUID.nameUUIDFromBytes(marker.toByteArray(Charsets.UTF_8)).toString()
            val answeredAt = if (row.durationSeconds > 0) maxOf(row.startedAt, matchingPlatformCall?.answeredAt ?: row.startedAt) else null
            val endedAt = (answeredAt ?: row.startedAt) + row.durationSeconds * 1000
            val lifecycle = buildList {
                add(CallEventEntity(UUID.randomUUID().toString(), id, if (row.direction == CallDirection.INCOMING) "RINGING" else "INITIATED", row.startedAt))
                if (answeredAt != null) add(CallEventEntity(UUID.randomUUID().toString(), id, "CONNECTED", answeredAt))
                val terminal = when {
                    row.missed -> "MISSED"
                    row.durationSeconds == 0L && row.direction == CallDirection.OUTGOING -> "FAILED"
                    else -> "ENDED"
                }
                add(CallEventEntity(UUID.randomUUID().toString(), id, terminal, endedAt))
            }
            val failureReason = when {
                row.missed -> "Incoming call missed"
                row.durationSeconds == 0L && row.direction == CallDirection.OUTGOING -> "Outgoing call not connected"
                else -> null
            }
            val call = CallEntity(id, null, lead?.id, "local-user", lead?.campaignId, normalized, row.direction.name, row.startedAt, if (row.durationSeconds > 0) row.startedAt else null, endedAt, failureReason, SyncStatus.PENDING.name, sim.slot, sim.label, row.phoneAccountId)
            val outbox = outbox(id, lead?.id, row, normalized, endedAt, sim)
            database.withTransaction {
                if (matchingPlatformCall != null) {
                    dao.reconcileImportedCallWithOutbox(id, lead?.id, lead?.campaignId, row.startedAt, answeredAt, endedAt, failureReason, sim.slot, sim.label, row.phoneAccountId, outbox)
                    imported++
                } else if (dao.insertImportedCallWithOutbox(call, lifecycle, outbox)) imported++
                dao.insertCallEvent(CallEventEntity(UUID.randomUUID().toString(), id, marker, row.startedAt))
            }
            // Recovered recent calls also need a result; show prompt with contact/lead identity.
            val contactName = contacts.resolveContactName(normalized) ?: contacts.resolveContactName(row.number) ?: row.cachedName?.takeIf(String::isNotBlank)
            val callerDisplayName = lead?.name ?: contactName ?: normalized
            val isRecentCall = endedAt >= System.currentTimeMillis() - 900_000
            val isJustFinished = endedAt >= System.currentTimeMillis() - 300_000
            val shouldPrompt = (isJustFinished || (lastImportedAt > 0 && row.startedAt > lastImportedAt && isRecentCall)) && !dao.hasCallResult(id)
            if (shouldPrompt) {
                postCall.show(lead?.id, id, callerDisplayName, normalized)
            }
        }
        if (newestSeen > lastImportedAt) cursorStore.updateLastImportedAt(newestSeen)
        imported
    } }

    private fun readRows(since: Long, limit: Int, newestFirst: Boolean = false): List<Row> {
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID,
            CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME,
            CallLog.Calls.CACHED_NAME
        )
        val selection = "${CallLog.Calls.DATE} >= ?"
        val rows = mutableListOf<Row>()
        val order = if (newestFirst) "DESC" else "ASC"
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, projection, selection, arrayOf(since.toString()), "${CallLog.Calls.DATE} $order, ${CallLog.Calls._ID} $order")?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
            val numberIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val typeIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val dateIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
            val durationIndex = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
            val accountIdIndex = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
            val accountComponentIndex = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME)
            val cachedNameIndex = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
            while (cursor.moveToNext()) {
                // Finish a timestamp group so the next batch cannot skip same-time calls.
                if (rows.size >= limit && rows.last().startedAt > since && cursor.getLong(dateIndex) != rows.last().startedAt) break
                val type = cursor.getInt(typeIndex)
                val direction = if (type == CallLog.Calls.INCOMING_TYPE || type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE) CallDirection.INCOMING else CallDirection.OUTGOING
                val cachedName = if (cachedNameIndex >= 0) cursor.getString(cachedNameIndex) else null
                rows += Row(cursor.getLong(idIndex), cursor.getString(numberIndex).orEmpty(), direction, cursor.getLong(dateIndex), cursor.getLong(durationIndex), type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE, accountIdIndex.takeIf { it >= 0 }?.let(cursor::getString), accountComponentIndex.takeIf { it >= 0 }?.let(cursor::getString), cachedName)
            }
        }
        return rows
    }

    private fun outbox(callId: String, leadId: String?, row: Row, phone: String, endedAt: Long, sim: SimDetails): SyncEventEntity {
        val eventUuid = UUID.randomUUID().toString()
        val leadJson = leadId?.let { "\"$it\"" } ?: "null"
        val simLabel = sim.label?.replace("\\", "\\\\")?.replace("\"", "\\\"")?.let { "\"$it\"" } ?: "null"
        val accountId = row.phoneAccountId?.replace("\\", "\\\\")?.replace("\"", "\\\"")?.let { "\"$it\"" } ?: "null"
        val payload = "{\"callId\":\"$callId\",\"leadId\":$leadJson,\"phone\":\"$phone\",\"direction\":\"${row.direction.name}\",\"createdAt\":${row.startedAt},\"startedAt\":${row.startedAt},\"endedAt\":$endedAt,\"durationSeconds\":${row.durationSeconds},\"simSlot\":${sim.slot ?: "null"},\"simLabel\":$simLabel,\"phoneAccountId\":$accountId,\"source\":\"android_call_log\"}"
        return SyncEventEntity(eventUuid, eventUuid, "CALL", callId, "CREATE", payload, row.startedAt, 0, null, SyncStatus.PENDING.name, null)
    }

    @Suppress("DEPRECATION")
    private fun resolveSim(accountId: String?, component: String?): SimDetails {
        if (accountId.isNullOrBlank()) return SimDetails(null, null)
        val telecom = context.getSystemService(TelecomManager::class.java)
        val handle = component?.let(ComponentName::unflattenFromString)?.let { PhoneAccountHandle(it, accountId) }
        val accountLabel = runCatching { handle?.let { telecom?.getPhoneAccount(it)?.label?.toString() } }.getOrNull()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return SimDetails(null, accountLabel)
        return runCatching {
            val subscriptionManager = context.getSystemService(SubscriptionManager::class.java)
            val subscriptions = subscriptionManager?.activeSubscriptionInfoList.orEmpty()
            // 1. Android's own call-account → SIM mapping (API 30+). Works with ICCID-style
            //    account IDs on Samsung/Xiaomi where ICCID is hidden from apps.
            val platformSubId = if (handle != null && android.os.Build.VERSION.SDK_INT >= 30) runCatching {
                context.getSystemService(android.telephony.TelephonyManager::class.java)?.getSubscriptionId(handle)
            }.getOrNull()?.takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID } else null
            val selected = platformSubId?.let { id -> subscriptions.firstOrNull { it.subscriptionId == id } }
                // 2. Account ID equal to the subscription ID.
                ?: subscriptions.firstOrNull { it.subscriptionId.toString() == accountId }
                // 3. Account ID equal to (or a prefix-variant of) the ICCID.
                ?: subscriptions.firstOrNull { sub -> sub.iccId?.takeIf { it.length >= 10 }?.let { iccid -> accountId.startsWith(iccid) || iccid.startsWith(accountId) } == true }
                // 4. A single-SIM phone can only have used that SIM.
                ?: subscriptions.singleOrNull()?.takeIf { (subscriptionManager?.activeSubscriptionInfoCountMax ?: 2) <= 1 }
            // 5. Some OEMs use the slot index ("0"/"1") as the account ID. Only trust that when
            //    no subscription uses the same number as its ID, so SIMs are never swapped.
            val slotIndexId = accountId.toIntOrNull()?.takeIf { id -> id in 0..1 && subscriptions.none { it.subscriptionId == id } }
            val slot = selected?.simSlotIndex?.takeIf { it >= 0 }?.plus(1)
                ?: platformSubId?.let { SubscriptionManager.getSlotIndex(it) }?.takeIf { it >= 0 }?.plus(1)
                ?: slotIndexId?.plus(1)
            // Never guess: an unknown SIM stays unknown, so a SIM-specific choice excludes it.
            SimDetails(slot, selected?.displayName?.toString()?.ifBlank { null } ?: selected?.carrierName?.toString()?.ifBlank { null } ?: accountLabel)
        }.getOrDefault(SimDetails(null, accountLabel))
    }

    /**
     * After the business SIM changes, calls skipped as "other SIM" must be read again, and
     * already-saved calls re-checked, so only the newly selected SIM's calls appear.
     */
    suspend fun onSimSelectionChanged(): Int = withContext(Dispatchers.IO) {
        importMutex.withLock {
            dao.clearSkippedCallLogMarkers()
            cursorStore.updateLastImportedAt(0L)
        }
        repairSimSlots()
        var imported = 0
        // Re-scan in bounded batches; markers make repeated rows a no-op.
        repeat(20) { val count = importNewCalls(); imported += count; if (count == 0) return@withContext imported }
        imported
    }

    /**
     * Re-checks the SIM of calls already saved by older versions, whose SIM detection could
     * put a SIM 2 call on SIM 1. Uses the call log's account component for each account ID.
     */
    suspend fun repairSimSlots(): Int = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return@withContext 0
        val components = HashMap<String, String?>()
        runCatching {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    if (id !in components) components[id] = cursor.getString(1)
                }
            }
        }
        var changed = 0
        dao.distinctCallPhoneAccountIds().forEach { accountId ->
            val sim = resolveSim(accountId, components[accountId])
            changed += dao.updateCallSimForAccount(accountId, sim.slot, sim.label)
        }
        changed
    }

    private data class SimDetails(val slot: Int?, val label: String?)
    private data class Row(val logId: Long, val number: String, val direction: CallDirection, val startedAt: Long, val durationSeconds: Long, val missed: Boolean, val phoneAccountId: String?, val phoneAccountComponent: String?, val cachedName: String? = null)
}
