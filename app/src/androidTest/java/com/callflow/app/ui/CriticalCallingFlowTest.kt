package com.callflow.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.callflow.app.MainActivity
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CriticalCallingFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Before fun isolateQaNetwork() {
        check(com.callflow.app.BuildConfig.APPLICATION_ID == "com.callflow.qa" && com.callflow.app.BuildConfig.USE_FAKE_BACKEND)
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        listOf(android.Manifest.permission.READ_PHONE_STATE, android.Manifest.permission.READ_CALL_LOG, android.Manifest.permission.CALL_PHONE).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, it)
        }
        // Exercise offline/error UI without sending fake credentials to a live CRM.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("crm-endpoint", 0).edit()
            .putString("url", "http://127.0.0.1:1/").putBoolean("locked", true).commit()
    }

    @Test
    fun loginHomeAndAssignedLeadsNavigationRemainUsable() {
        ActivityScenario.launch(MainActivity::class.java).use {
            completeOnboardingAndLogin()
            compose.onAllNodesWithText("Analytics")[0].assertIsDisplayed()
            compose.onNodeWithTag("nav-leads").performClick()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Search assigned leads").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Today").assertIsDisplayed()
            compose.onNodeWithText("Custom").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Custom date range").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Custom date range").assertIsDisplayed()
            compose.onNodeWithText("CANCEL").performClick()
            compose.onNodeWithTag("nav-more").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Reports").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("  SIGN OUT"))
            compose.onNodeWithText("  SIGN OUT").performClick()
            compose.onNodeWithText("SIGN OUT", useUnmergedTree = true).performClick()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("SIGN IN").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("SIGN IN").assertIsEnabled()
            compose.onNodeWithText("Password").performTextInput("demo1234")
            compose.onNodeWithText("SIGN IN").performClick()
            compose.waitUntil(30_000) { compose.onAllNodesWithText("Analytics").fetchSemanticsNodes().isNotEmpty() }
    }
    }
    private fun completeOnboardingAndLogin() {
        compose.waitUntil(30_000) { compose.onAllNodesWithText("I UNDERSTAND · CONTINUE").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("I UNDERSTAND · CONTINUE").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Welcome to CallFlow").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("NEXT").performClick()
        compose.onNodeWithText("NEXT").performClick()
        compose.onNodeWithText("CONTINUE TO SIGN IN").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Mobile number or email").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("SIGN IN").performScrollTo().performClick()
        compose.onNodeWithText("Enter your Sales Access mobile number or email.").assertIsDisplayed()
        compose.onNodeWithText("Mobile number or email").performTextInput("caller@example.com")
        compose.onNodeWithText("SIGN IN").performScrollTo().performClick()
        compose.onNodeWithText("Enter your password (minimum 4 characters).").assertIsDisplayed()
        compose.onNodeWithText("Password").performTextInput("demo1234")
        androidx.test.espresso.Espresso.closeSoftKeyboard()
        compose.onNodeWithText("SIGN IN").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Analytics").fetchSemanticsNodes().isNotEmpty() }
    }
}
