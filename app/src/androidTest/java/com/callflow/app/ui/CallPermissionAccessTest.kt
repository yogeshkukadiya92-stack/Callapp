package com.callflow.app.ui

import android.Manifest
import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.espresso.intent.matcher.IntentMatchers.hasData
import org.hamcrest.Matchers.allOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.callflow.app.ui.permissions.CallPermissionAccess
import com.callflow.app.ui.theme.CallFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallPermissionAccessTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val packageName get() = instrumentation.targetContext.packageName

    private fun grant(permission: String) = instrumentation.uiAutomation.grantRuntimePermission(packageName, permission)

    private fun capture(name: String) {
        compose.waitForIdle()
        val screenshot = compose.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
    }

    @Test fun deniedAccessRemindsAgainOnNextScreenAndGrantRefreshesHistoryOnce() {
        val route = mutableStateOf("home")
        var refreshed = 0
        val settings = mutableStateOf(false)
        compose.setContent { CallFlowTheme { CallPermissionAccess(reminderKey = route.value, showSettingsCard = settings.value, onAccessGranted = { refreshed++ }) } }
        compose.onNodeWithText("Allow call permissions").assertIsDisplayed()
        // A previously blocked Android request must open this app's settings instead.
        instrumentation.targetContext.getSharedPreferences("call-permission-requests", Context.MODE_PRIVATE)
            .edit().putBoolean(Manifest.permission.READ_CALL_LOG, true).commit()
        Intents.init()
        try {
            intending(hasAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
                .respondWith(ActivityResult(Activity.RESULT_CANCELED, null))
            compose.onNodeWithText("ALLOW PERMISSIONS").performClick()
            intended(allOf(hasAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS), hasData(Uri.parse("package:$packageName"))))
        } finally { Intents.release() }
        compose.onNodeWithText("Allow call permissions").assertIsDisplayed()
        compose.onNodeWithText("NOT NOW").performClick()
        compose.onNodeWithText("Allow call permissions").assertDoesNotExist()
        compose.runOnIdle { route.value = "calls" }
        compose.onNodeWithText("Allow call permissions").assertIsDisplayed()
        // Call history alone is insufficient: SIM identification still needs Phone state.
        grant(Manifest.permission.CALL_PHONE)
        grant(Manifest.permission.READ_CALL_LOG)
        compose.onNodeWithText("NOT NOW").performClick()
        compose.runOnIdle { settings.value = true; route.value = "settings" }
        compose.onNodeWithText("Call history: Allowed").assertIsDisplayed()
        compose.onNodeWithText("Phone state / SIM identification: Not allowed").assertIsDisplayed()
        compose.onNodeWithText("ALLOW CALL PERMISSIONS").assertIsDisplayed()
        compose.onNodeWithText("OPEN APP PERMISSIONS").assertIsDisplayed()
        capture("permission-settings")
        compose.onNodeWithText("Allow call permissions").assertDoesNotExist()
        compose.runOnIdle { settings.value = false; route.value = "home" }
        compose.onNodeWithText("Allow call permissions").assertIsDisplayed()
        grant(Manifest.permission.READ_PHONE_STATE)
        compose.runOnIdle { route.value = "leads" }
        compose.onNodeWithText("Allow call permissions").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, refreshed); route.value = "more" }
        compose.runOnIdle { assertEquals(1, refreshed) }
    }

}
