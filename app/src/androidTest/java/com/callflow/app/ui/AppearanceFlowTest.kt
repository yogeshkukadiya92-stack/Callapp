package com.callflow.app.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.callflow.app.BuildConfig
import com.callflow.app.MainActivity
import com.callflow.app.data.session.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Isolated fake-account coverage; never logs in to or modifies production data. */
class AppearanceFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun themeSwitchUpdatesScreensAndSurvivesActivityRecreation() {
        assumeTrue(BuildConfig.APPLICATION_ID == "com.callflow.qa" && BuildConfig.USE_FAKE_BACKEND)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        listOf(android.Manifest.permission.CALL_PHONE, android.Manifest.permission.READ_CALL_LOG, android.Manifest.permission.READ_PHONE_STATE).forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
        context.getSharedPreferences("crm-endpoint", 0).edit().putString("url", "http://127.0.0.1:1/").putBoolean("locked", true).commit()
        context.getSharedPreferences("callflow_privacy", 0).edit().putBoolean("call_tracking_disclosure_v1", true).commit()
        ThemePreferences(context).setMode(ThemeMode.DARK)
        runBlocking {
            OnboardingStore(context).complete()
            EncryptedSessionStore(context).save(StoredSession("qa-token", "qa-refresh", "QA Tester"))
            val db = androidx.room.Room.databaseBuilder(context, com.callflow.app.data.local.CallFlowDatabase::class.java, "callflow.db").build()
            val now = System.currentTimeMillis()
            db.dao().upsertLeads(listOf(com.callflow.app.data.local.LeadEntity("theme-lead", "theme-lead", "Riya Shah", "Wellness plan", "Ahmedabad", "+919000000001", "+91 90000 00001", "hot", "local-user", null, now + 3600000, now, "local-user", 1)))
            db.close()
        }
        fun settle() { compose.waitForIdle(); Thread.sleep(500); compose.waitForIdle() }
        fun capture(name: String) {
            settle()
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            val file = java.io.File(context.getExternalFilesDir(null), "theme-$name.png")
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            instrumentation.uiAutomation.executeShellCommand("cp ${file.absolutePath} /data/local/tmp/callflow-theme-$name.png").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("nav-more").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("nav-more").performClick()
            compose.onNodeWithText("Settings").performScrollTo().performClick()
            compose.onNodeWithText("Dark mode").assertIsSelected()
            capture("settings-dark")
            compose.onNodeWithText("Light mode").performClick()
            compose.onNodeWithText("Light mode").assertIsSelected()
            assertEquals(ThemeMode.LIGHT, ThemePreferences(context).currentMode)
            capture("settings-light")
            scenario.recreate()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Light mode").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Light mode").assertIsSelected()
            capture("settings-light-reopened")
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("nav-home").performClick()
            capture("analytics-light")
            compose.onNodeWithTag("nav-leads").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Riya Shah").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Riya Shah").performScrollTo().assertIsDisplayed()
            capture("leads-light")
            compose.onAllNodesWithText("Update call")[0].performScrollTo().performClick()
            compose.onNodeWithText("Save call update").performScrollTo().assertIsDisplayed()
            capture("call-form-light")
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Custom").performClick()
            compose.onNodeWithText("From ·", substring = true).performClick()
            capture("date-picker-light")
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithText("CANCEL").performClick()
            compose.onNodeWithTag("nav-more").performClick()
            compose.onNodeWithText("Settings").performScrollTo().performClick()
            compose.onNodeWithText("Dark mode").performClick()
            compose.onNodeWithText("Dark mode").assertIsSelected()
            assertEquals(ThemeMode.DARK, ThemePreferences(context).currentMode)
            capture("settings-dark-restored")
            androidx.test.espresso.Espresso.pressBack()
            compose.onNodeWithTag("nav-leads").performClick()
            capture("leads-dark")
        }
    }
}
