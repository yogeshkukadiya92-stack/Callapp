package com.callflow.app.telecom

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CallerIdNotificationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val notifications = CallNotificationManager(context)
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Test
    fun incomingCallerIdDoesNotCoverTheNativeAnswerScreen() {
        notifications.showIncomingCallerId(
            CallerIdentity(name = "Test caller", phoneNumber = "5550100"),
            "5550100",
        )

        val notification = manager.activeNotifications.single().notification
        assertNull(notification.fullScreenIntent)
        assertNotNull(notification.contentIntent)
        assertEquals("Test caller", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notification.CATEGORY_CALL, notification.category)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(notification.channelId).importance)
    }

    @Test
    fun outgoingCallerIdDoesNotLaunchTheAppOverTheDialer() {
        notifications.showOutgoingCallerId(
            CallerIdentity(name = null, phoneNumber = "5550100"),
            "5550100",
        )

        assertNull(manager.activeNotifications.single().notification.fullScreenIntent)
    }
}
