package com.callflow.app.data.session

import android.content.Context

/**
 * Per-device notification choices. Kept in SharedPreferences so workers and
 * receivers can read them synchronously without DI.
 */
class NotificationPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("callflow_notifications", Context.MODE_PRIVATE)

    var callNoteReminders: Boolean
        get() = prefs.getBoolean(KEY_CALL_NOTES, true)
        set(value) = prefs.edit().putBoolean(KEY_CALL_NOTES, value).apply()

    var followUpReminders: Boolean
        get() = prefs.getBoolean(KEY_FOLLOW_UPS, true)
        set(value) = prefs.edit().putBoolean(KEY_FOLLOW_UPS, value).apply()

    /** How many times a single follow-up may alert (1..4). */
    var followUpMaxAlerts: Int
        get() = prefs.getInt(KEY_MAX_ALERTS, 2).coerceIn(1, 4)
        set(value) = prefs.edit().putInt(KEY_MAX_ALERTS, value.coerceIn(1, 4)).apply()

    /** Minutes between repeat alerts for the same follow-up. */
    var followUpRepeatMinutes: Int
        get() = prefs.getInt(KEY_REPEAT_MIN, 5).coerceIn(1, 120)
        set(value) = prefs.edit().putInt(KEY_REPEAT_MIN, value.coerceIn(1, 120)).apply()

    fun alertCount(followUpId: String): Int = prefs.getInt("count:$followUpId", 0)
    fun recordAlert(followUpId: String) = prefs.edit().putInt("count:$followUpId", alertCount(followUpId) + 1).apply()
    /** Reset when a follow-up is rescheduled so the new time gets fresh alerts. */
    fun resetAlerts(followUpId: String) = prefs.edit().remove("count:$followUpId").apply()

    companion object {
        private const val KEY_CALL_NOTES = "call_note_reminders"
        private const val KEY_FOLLOW_UPS = "follow_up_reminders"
        private const val KEY_MAX_ALERTS = "follow_up_max_alerts"
        private const val KEY_REPEAT_MIN = "follow_up_repeat_minutes"
    }
}
