package com.callflow.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.callflow.app.MainActivity
import com.callflow.app.R
import com.callflow.app.data.local.CallFlowDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FollowUpNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: CallFlowDao,
) : FollowUpReminderScheduler {
    fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, "Sales follow-ups", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Due and overdue lead follow-up reminders"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private val preferences = com.callflow.app.data.session.NotificationPreferences(context)

    /** Arms a timer for each pending follow-up that still has alerts left. Existing timers are kept. */
    suspend fun reschedulePending() {
        if (!preferences.followUpReminders) return
        val max = preferences.followUpMaxAlerts
        dao.observeAllFollowUps().first().filter { it.status == "PENDING" }.forEach {
            if (preferences.alertCount(it.id) < max) enqueue(it.id, Instant.ofEpochMilli(it.scheduledAt), ExistingWorkPolicy.KEEP)
        }
    }

    /** Shows one alert for a single follow-up, then arms the next repeat if allowed. */
    suspend fun notifyFollowUp(followUpId: String) {
        if (!preferences.followUpReminders) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val followUp = dao.getFollowUp(followUpId)?.takeIf { it.status == "PENDING" } ?: return
        val max = preferences.followUpMaxAlerts
        val sent = preferences.alertCount(followUpId)
        if (sent >= max) return
        val now = Instant.now().toEpochMilli()
        if (followUp.scheduledAt > now + 60_000) { enqueue(followUpId, Instant.ofEpochMilli(followUp.scheduledAt), ExistingWorkPolicy.REPLACE); return }
        val leadName = dao.getLead(followUp.leadId)?.name
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_callflow)
            .setContentTitle(if (leadName.isNullOrBlank()) "Follow-up due now" else "Follow-up due · $leadName")
            .setContentText(followUp.note?.takeIf(String::isNotBlank) ?: "Open CallFlow to contact this lead")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        NotificationManagerCompat.from(context).notify(followUp.id.hashCode(), notification)
        preferences.recordAlert(followUpId)
        if (sent + 1 < max) {
            enqueue(followUpId, Instant.now().plusSeconds(preferences.followUpRepeatMinutes * 60L), ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
    }

    override fun schedule(followUpId: String, at: Instant) {
        // A new or rescheduled time gets a fresh set of alerts.
        preferences.resetAlerts(followUpId)
        enqueue(followUpId, at, ExistingWorkPolicy.REPLACE)
    }

    private fun enqueue(followUpId: String, at: Instant, policy: ExistingWorkPolicy) {
        val delay = Duration.between(Instant.now(), at).coerceAtLeast(Duration.ZERO)
        val request = OneTimeWorkRequestBuilder<FollowUpReminderWorker>()
            .setInitialDelay(delay)
            .setInputData(workDataOf("followUpId" to followUpId))
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("follow-up-$followUpId", policy, request)
    }

    override fun cancel(followUpId: String) {
        WorkManager.getInstance(context).cancelUniqueWork("follow-up-$followUpId")
        NotificationManagerCompat.from(context).cancel(followUpId.hashCode())
    }

    fun cancelAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }

    private companion object {
        const val CHANNEL_ID = "sales_follow_ups"
        const val TAG = "follow-up-reminder"
    }
}
