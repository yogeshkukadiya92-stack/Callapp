package com.callflow.app.ui.leads

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callflow.app.data.remote.*
import com.callflow.app.domain.repository.SyncRepository
import com.callflow.app.ui.theme.PremiumCard
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal val workshopAttendanceLabels = linkedMapOf("not_marked" to "Not marked", "checked_in" to "Present", "late" to "Late", "joined_zoom" to "Joined Zoom", "completed" to "Completed", "absent" to "Absent")

internal data class WorkshopAttendanceState(
    val data: WorkshopAttendanceResponse = WorkshopAttendanceResponse(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
class WorkshopAttendanceViewModel @Inject constructor(private val api: CallFlowApi, private val sync: SyncRepository) : ViewModel() {
    private val mutable = MutableStateFlow(WorkshopAttendanceState())
    internal val state = mutable.asStateFlow()
    private var generation = 0
    fun refresh() {
        if (mutable.value.saving) return
        val request = ++generation
        mutable.value = mutable.value.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val data = api.workshopAttendance()
                if (request == generation) mutable.value = mutable.value.copy(data = data, loading = false, loaded = true, error = null)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (request == generation) mutable.value = mutable.value.copy(loading = false, error = attendanceError(error))
            }
        }
    }
    fun save(request: WorkshopAttendanceRequest) {
        if (mutable.value.saving) return
        ++generation
        mutable.value = mutable.value.copy(saving = true, loading = false, error = null, message = null)
        viewModelScope.launch {
            try {
                val data = api.updateWorkshopAttendance(request)
                mutable.value = mutable.value.copy(data = data, loaded = true, saving = false, message = if (request.action == "assign") "Salesperson updated in CFL. The lead will appear under the new salesperson after sync." else "Saved to CFL dashboard.")
                sync.syncPending()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.value = mutable.value.copy(saving = false, error = attendanceError(error))
            }
        }
    }
}

internal fun attendanceError(error: Throwable): String = when ((error as? retrofit2.HttpException)?.code()) {
    401, 403 -> "Workshop access requires an active CFL account. Please sign in again."
    404 -> "Workshop attendance is unavailable or the participant changed. Refresh and retry."
    409 -> "This session changed or is closed. Refresh before trying again."
    else -> "Workshop changes could not be completed. Check your connection and retry."
}

@Composable
internal fun LeadWorkshopAttendance(leadId: String, viewModel: WorkshopAttendanceViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedSession by remember(leadId) { mutableStateOf("") }
    var transfer by remember(leadId) { mutableStateOf<Pair<WorkshopAttendanceRecordDto, WorkshopSalesPersonDto>?>(null) }
    LifecycleResumeEffect(leadId) { viewModel.refresh(); onPauseOrDispose { } }
    val records = state.data.records.filter { it.leadId == leadId }
    val saving = state.saving || state.loading
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Workshop attendance", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text("Register first. Mark attendance after the participant attends. Changes save to CFL dashboard.", style = MaterialTheme.typography.bodySmall)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            TextButton(onClick = viewModel::refresh, enabled = !saving) { Text(if (state.loading) "LOADING…" else "REFRESH FROM CFL") }
            if (state.loaded) {
                val availableSessions = state.data.sessions.filter { session -> records.none { it.sessionId == session.id && it.registered } }
                if (availableSessions.isNotEmpty()) {
                    AttendanceChoice("Register for workshop", selectedSession, availableSessions.associate { it.id to "${it.workshopTitle} · ${it.title} · ${it.sessionDate}" }, !saving) { selectedSession = it }
                    OutlinedButton(enabled = !saving && availableSessions.any { it.id == selectedSession }, onClick = { viewModel.save(WorkshopAttendanceRequest("register", leadId, selectedSession)) }) { Text("REGISTER PARTICIPANT") }
                }
                if (records.isEmpty()) Text("No registration or attendance recorded for this lead.", style = MaterialTheme.typography.bodySmall)
                records.forEach { row ->
                    HorizontalDivider()
                    Text(row.sessionTitle, fontWeight = FontWeight.SemiBold)
                    Text("${row.workshopTitle} · ${row.sessionDate}", style = MaterialTheme.typography.bodySmall)
                    Text(if (row.registered) "Registered" else "Existing attendance matched", color = MaterialTheme.colorScheme.primary)
                    AttendanceChoice("Attendance", row.status, workshopAttendanceLabels.filterKeys { it != "not_marked" || row.status == "not_marked" }, !saving) { status ->
                        if (status != "not_marked" && status != row.status) viewModel.save(WorkshopAttendanceRequest("attendance", leadId, row.sessionId, status = status))
                    }
                    Text("Salesperson: ${row.assignedTo.ifBlank { "Unassigned" }}", style = MaterialTheme.typography.bodySmall)
                    AttendanceChoice("Change salesperson", row.assignedSalesPersonId, state.data.salesPeople.associate { it.id to it.name }, !saving) { personId ->
                        state.data.salesPeople.find { it.id == personId && it.id != row.assignedSalesPersonId }?.let { transfer = row to it }
                    }
                }
            }
            if (state.saving) Text("Saving to CFL…", style = MaterialTheme.typography.bodySmall)
        }
    }
    transfer?.let { (row, person) ->
        AlertDialog(onDismissRequest = { transfer = null }, title = { Text("Change salesperson?") }, text = { Text("${person.name} will own this lead and its workshop follow-up. It will move to their assigned leads in CallFlow and CFL dashboard.") }, confirmButton = { TextButton(onClick = { viewModel.save(WorkshopAttendanceRequest("assign", leadId, row.sessionId, salesPersonId = person.id)); transfer = null }) { Text("ASSIGN TO ${person.name}") } }, dismissButton = { TextButton(onClick = { transfer = null }) { Text("CANCEL") } })
    }
}

@Composable
private fun AttendanceChoice(label: String, selected: String, options: Map<String, String>, enabled: Boolean, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(enabled = enabled && options.isNotEmpty(), onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(options[selected] ?: "Select…") }
            DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
                options.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(id) }) }
            }
        }
    }
}
