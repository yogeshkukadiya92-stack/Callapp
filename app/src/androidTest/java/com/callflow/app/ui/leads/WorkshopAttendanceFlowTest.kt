package com.callflow.app.ui.leads

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.callflow.app.core.model.SyncHealth
import com.callflow.app.data.remote.*
import com.callflow.app.domain.repository.SyncRepository
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

class WorkshopAttendanceFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun salespersonRegistersThenMarksAttendanceAndTransfersWithConfirmation() {
        val requests = mutableListOf<WorkshopAttendanceRequest>()
        val session = WorkshopAttendanceSessionDto("session", "Introduction session", "CFL Introduction", "20 Nov 2026", true)
        val people = listOf(WorkshopSalesPersonDto("one", "QA One"), WorkshopSalesPersonDto("two", "QA Two"))
        var data = WorkshopAttendanceResponse(sessions = listOf(session), salesPeople = people)
        val api = Proxy.newProxyInstance(CallFlowApi::class.java.classLoader, arrayOf(CallFlowApi::class.java)) { _, method, args ->
            when (method.name) {
                "workshopAttendance" -> data
                "updateWorkshopAttendance" -> {
                    val request = args[0] as WorkshopAttendanceRequest
                    requests.add(request)
                    when (request.action) {
                        "register" -> data = data.copy(records = listOf(WorkshopAttendanceRecordDto("lead", "QA Participant", "9876543210", "registration", "session", session.title, session.sessionDate, session.workshopTitle, true, "not_marked", true, "one", "QA One")))
                        "attendance" -> data = data.copy(records = data.records.map { it.copy(status = checkNotNull(request.status)) })
                        "assign" -> data = data.copy(records = emptyList())
                        else -> error("Unexpected action")
                    }
                    data
                }
                else -> error("Unexpected API: ${method.name}")
            }
        } as CallFlowApi
        val sync = object : SyncRepository {
            override fun observePendingCount() = flowOf(0)
            override fun observeConflictCount() = flowOf(0)
            override fun observeHealth() = flowOf(SyncHealth())
            override suspend fun syncPending() = Result.success(Unit)
        }
        val viewModel = WorkshopAttendanceViewModel(api, sync)
        compose.setContent { MaterialTheme { androidx.compose.material3.Surface { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("QA Participant · Attendance–CallFlow")
            LeadWorkshopAttendance("lead", viewModel)
        } } } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("No registration or attendance recorded for this lead.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Select…").performClick()
        compose.onNodeWithText("CFL Introduction · Introduction session · 20 Nov 2026").performClick()
        compose.onNodeWithText("REGISTER PARTICIPANT").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Not marked").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("register", requests.single().action)
        assertNull(requests.single().status)
        compose.onNodeWithText("Not marked").performScrollTo().performClick()
        compose.onNodeWithText("Present").performClick()
        compose.waitUntil(10_000) { requests.size == 2 }
        compose.onNodeWithText("Present").assertExists()
        compose.onNodeWithText("Saved to CFL dashboard.").assertExists()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "workshop-attendance-present.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        compose.onNodeWithText("QA One").performScrollTo().performClick()
        compose.onNodeWithText("QA Two").performClick()
        compose.onNodeWithText("Change salesperson?").assertExists()
        assertEquals(2, requests.size)
        compose.onNodeWithText("ASSIGN TO QA Two").performClick()
        compose.waitUntil(10_000) { requests.size == 3 }
        assertEquals("assign", requests.last().action)
        assertEquals("two", requests.last().salesPersonId)
        compose.onNodeWithText("Salesperson updated in CFL.", substring = true).assertExists()
    }
}
