package com.callflow.app.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import com.callflow.app.BuildConfig
import com.callflow.app.MainActivity
import com.callflow.app.data.local.*
import com.callflow.app.data.session.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Fixed synthetic workload for before/after comparison. Only runs against the isolated QA package. */
class LitePerformanceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun largeHistoryTabNavigationRemainsUsable() {
        assumeTrue(BuildConfig.APPLICATION_ID == "com.callflow.qa" && BuildConfig.USE_FAKE_BACKEND)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = instrumentation.uiAutomation.executeShellCommand(command).use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
        }
        val label = InstrumentationRegistry.getArguments().getString("perfLabel") ?: "run"
        listOf("READ_PHONE_STATE", "READ_CALL_LOG", "CALL_PHONE").forEach { shell("pm grant ${context.packageName} android.permission.$it") }
        context.getSharedPreferences("crm-endpoint", 0).edit().putString("url", "http://127.0.0.1:1/").putBoolean("locked", true).commit()
        context.getSharedPreferences("callflow_privacy", 0).edit().putBoolean("call_tracking_disclosure_v1", true).commit()
        runBlocking {
            OnboardingStore(context).complete()
            EncryptedSessionStore(context).save(StoredSession("qa-token", "qa-refresh", "QA Tester"))
            val db = Room.databaseBuilder(context, CallFlowDatabase::class.java, "callflow.db").build()
            val now = System.currentTimeMillis()
            for (batch in 0 until 30) {
                db.dao().upsertLeads((batch * 100 until (batch + 1) * 100).map { i ->
                    LeadEntity("perf-lead-$i", null, "QA Lead $i", "Test company", "Ahmedabad", "+919${i.toString().padStart(9, '0')}", "9000000000", "new", "local-user", null, null, now - i * 1000L, "local-user", 1)
                })
            }
            for (batch in 0 until 60) {
                db.dao().insertRemoteCalls((batch * 100 until (batch + 1) * 100).map { i ->
                    CallEntity("perf-call-$i", null, "perf-lead-${i % 3000}", "local-user", null, "+919${(i % 3000).toString().padStart(9, '0')}", "OUTGOING", now - i * 60000L, now - i * 60000L + 1000, now - i * 60000L + 30000, null, "SYNCED")
                })
                db.dao().insertRemoteNotes((batch * 500 until (batch + 1) * 500).map { i ->
                    NoteEntity("perf-note-$i", "perf-lead-${(i / 5) % 3000}", "perf-call-${i / 5}", "Note $i " + "Synthetic customer discussion. ".repeat(12), now - i * 100L, "local-user", "qa", "SYNCED")
                })
            }
            val priority = com.callflow.app.domain.usecase.PrioritizeCallingQueue(object : com.callflow.app.core.time.DateTimeProvider {
                override fun now() = java.time.Instant.ofEpochMilli(now)
            })
            val leads = com.callflow.app.core.model.Lead("p", null, "QA", null, null, "+919000000000", "9000000000", "new", "local-user", null, null, java.time.Instant.ofEpochMilli(now), 1)
            val workload = (0 until 5000).map { i -> leads.copy(id = "p$i", nextFollowUpAt = if (i % 3 == 0) leads.updatedAt.minusSeconds(i.toLong()) else null, updatedAt = leads.updatedAt.minusSeconds((i * 73L) % 5000)) }.shuffled(kotlin.random.Random(7))
            repeat(3) { priority(workload) }
            val timings = (0 until 5).map { kotlin.system.measureNanoTime { priority(workload) } / 1_000_000.0 }
            val file = java.io.File(context.getExternalFilesDir(null), "priority.txt")
            file.writeText("priority_ms=$timings\n")
            shell("cp ${file.absolutePath} /data/local/tmp/callflow-perf-$label-priority.txt")
            db.close()
        }
        fun settle() { compose.waitForIdle(); Thread.sleep(800); compose.waitForIdle() }
        repeat(3) { run ->
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntil(30_000) { compose.onAllNodesWithTag("nav-calls").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("nav-calls").performClick()
                settle()
                compose.onNodeWithText("Call History").assertIsDisplayed()
                val callSnapshot = shell("dumpsys meminfo ${context.packageName}")
                val file = java.io.File(context.getExternalFilesDir(null), "perf.txt")
                file.writeText(callSnapshot)
                shell("cp ${file.absolutePath} /data/local/tmp/callflow-perf-$label-calls-$run.txt")
                compose.onNodeWithTag("nav-leads").performClick()
                settle()
                compose.onNodeWithText("3000 assigned").assertIsDisplayed()
                // Activity recreation can restore the previous query; replace it rather than appending.
                compose.onNodeWithText("Search assigned leads").performTextReplacement("QA Lead 2999")
                compose.waitUntil(15_000) { compose.onAllNodesWithText("QA Lead 2999").fetchSemanticsNodes().isNotEmpty() }
                androidx.test.espresso.Espresso.closeSoftKeyboard()
                compose.onNodeWithTag("nav-home").performClick()
                settle()
                Thread.sleep(6500)
                // Same explicit benchmark collection in both runs; measures retained state rather than garbage awaiting collection.
                Runtime.getRuntime().gc()
                Thread.sleep(1000)
                file.writeText(shell("dumpsys meminfo ${context.packageName}"))
                shell("cp ${file.absolutePath} /data/local/tmp/callflow-perf-$label-home-$run.txt")
            }
        }
    }
}
