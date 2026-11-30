package com.callflow.app.telecom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallNotificationManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(state: InCallUiState) {
        createChannel()
        val hasName = !state.displayName.isNullOrBlank() && state.displayName != state.phoneNumber
        val title = if (hasName) state.displayName!! else state.phoneNumber.ifBlank { "Phone call" }
        val person = Person.Builder().setName(title).setImportant(true).build()
        val content = PendingIntent.getActivity(context, 20, Intent(context, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val answer = action(TelecomActionReceiver.ACTION_ANSWER, 21)
        val decline = action(TelecomActionReceiver.ACTION_DECLINE, 22)
        val hangUp = action(TelecomActionReceiver.ACTION_HANG_UP, 23)
        val style = if (state.incoming && state.state == PlatformCallState.RINGING) NotificationCompat.CallStyle.forIncomingCall(person, decline, answer) else NotificationCompat.CallStyle.forOngoingCall(person, hangUp)
        val subtext = when {
            hasName && state.phoneNumber.isNotBlank() -> "${if (state.incoming) "Incoming" else "Ongoing"} · ${state.phoneNumber}"
            state.incoming -> "Incoming call"
            else -> "Call in progress"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(com.callflow.app.R.drawable.ic_callflow)
            .setContentTitle(title)
            .setContentText(subtext)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(state.state != PlatformCallState.DISCONNECTED)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(content)
            .setFullScreenIntent(content, state.incoming && state.state == PlatformCallState.RINGING)
            .setStyle(style)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun showIncomingCallerId(identity: CallerIdentity, rawNumber: String) {
        createChannel()
        val displayName = identity.name?.takeIf(String::isNotBlank) ?: rawNumber.ifBlank { "Incoming Call" }
        val subtitle = when {
            identity.isLead -> "CRM Lead${identity.subtitle?.let { " · $it" }.orEmpty()} · $rawNumber"
            identity.isContact -> "Saved Contact · $rawNumber"
            else -> "Incoming call · $rawNumber"
        }
        val openIntent = Intent(context, com.callflow.app.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("incoming_phone", rawNumber)
            identity.name?.let { putExtra("incoming_name", it) }
            identity.leadId?.let { putExtra("target_lead_id", it) }
        }
        val contentPending = PendingIntent.getActivity(context, 101, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        // Caller ID supplements the native dialer; it must not launch MainActivity
        // over Android's incoming Answer/Decline screen. Only an explicit tap opens the app.
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(com.callflow.app.R.drawable.ic_callflow)
            .setContentTitle(displayName)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(contentPending)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(true)
            .build()

        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun showOutgoingCallerId(identity: CallerIdentity, rawNumber: String) {
        createChannel()
        val displayName = identity.name?.takeIf(String::isNotBlank) ?: rawNumber.ifBlank { "Outgoing Call" }
        val subtitle = when {
            identity.isLead -> "Calling CRM Lead${identity.subtitle?.let { " · $it" }.orEmpty()} · $rawNumber"
            identity.isContact -> "Calling Saved Contact · $rawNumber"
            else -> "Calling · $rawNumber"
        }
        val openIntent = Intent(context, com.callflow.app.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("outgoing_phone", rawNumber)
            identity.name?.let { putExtra("outgoing_name", it) }
            identity.leadId?.let { putExtra("target_lead_id", it) }
        }
        val contentPending = PendingIntent.getActivity(context, 102, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(com.callflow.app.R.drawable.ic_callflow)
            .setContentTitle(displayName)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(contentPending)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun showConnectedCallerId(identity: CallerIdentity, rawNumber: String) {
        createChannel()
        val displayName = identity.name?.takeIf(String::isNotBlank) ?: rawNumber.ifBlank { "Phone Call" }
        val subtitle = when {
            identity.isLead -> "In Call · CRM Lead · $rawNumber"
            identity.isContact -> "In Call · Saved Contact · $rawNumber"
            else -> "Call in progress · $rawNumber"
        }
        val openIntent = Intent(context, com.callflow.app.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("active_phone", rawNumber)
            identity.name?.let { putExtra("active_name", it) }
            identity.leadId?.let { putExtra("target_lead_id", it) }
        }
        val contentPending = PendingIntent.getActivity(context, 103, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(com.callflow.app.R.drawable.ic_callflow)
            .setContentTitle(displayName)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPending)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun cancel() = manager.cancel(NOTIFICATION_ID)
    private fun action(action: String, requestCode: Int) = PendingIntent.getBroadcast(context, requestCode, Intent(context, TelecomActionReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun createChannel() {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Phone calls", NotificationManager.IMPORTANCE_HIGH).apply { description = "Incoming and ongoing business calls"; lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC })
    }
    companion object { private const val CHANNEL = "callflow_calls"; private const val NOTIFICATION_ID = 4801 }
}
