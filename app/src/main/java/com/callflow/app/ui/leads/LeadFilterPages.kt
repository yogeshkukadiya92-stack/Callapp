package com.callflow.app.ui.leads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.callflow.app.ui.redesign.InnerHeader
import com.callflow.app.ui.theme.Slate
import java.time.format.DateTimeFormatter

private val filterDate = DateTimeFormatter.ofPattern("dd-MM-yyyy")

/** Full-screen "Filter By" page for leads: text fields, created date, Status ›, Tags ›. */
@Composable
internal fun LeadsFilterPage(state: LeadsUiState, viewModel: LeadsViewModel, onClose: () -> Unit) {
    var picker by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    BackHandler { if (picker != null) picker = null else onClose() }
    when (picker) {
        "status" -> { SelectListPage("Select Status", state.statusChoices, state.selectedStatuses, { viewModel.setStatuses(it); picker = null }, { picker = null }); return }
        "tags" -> { SelectListPage("Select Tags", state.allTags.map { it to it }, state.selectedTags, { viewModel.setTags(it); picker = null }, { picker = null }); return }
    }
    Column(Modifier.fillMaxSize()) {
        InnerHeader("Filter By", onClose) { TextButton(onClick = viewModel::clearAllFilters) { Text("Reset All") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(leadFieldFilterKeys.take(4)) { key -> FieldBox(key, state.fieldFilters[key].orEmpty()) { viewModel.setFieldFilter(key, it) } }
            item {
                val label = if (state.startDate == null) "Any date" else "${state.startDate.format(filterDate)} to ${(state.endDate ?: state.startDate).format(filterDate)}"
                OutlinedTextField(label, {}, readOnly = true, enabled = false, label = { Text("Created Date") }, trailingIcon = { Icon(Icons.Outlined.CalendarMonth, null) }, shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().clickable {
                        com.callflow.app.ui.redesign.pickCustomRange(context, com.callflow.app.ui.redesign.CallFilter()) { picked -> viewModel.setCustomDateRange(picked.customFrom, picked.customTo) }
                    })
            }
            item {
                Row(Modifier.fillMaxWidth().clickable { viewModel.setNotContactedOnly(!state.notContactedOnly) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(state.notContactedOnly, onCheckedChange = null); Text("  View 'Not Contacted Leads'")
                }
            }
            item { NavRow("Status", state.selectedStatuses.size) { picker = "status" } }
            item { NavRow("Tags", state.selectedTags.size) { picker = "tags" } }
            items(leadFieldFilterKeys.drop(4)) { key -> FieldBox(key, state.fieldFilters[key].orEmpty()) { viewModel.setFieldFilter(key, it) } }
        }
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(12.dp).height(50.dp), shape = RoundedCornerShape(10.dp)) {
            Text("Apply (${state.activeFilterCount})  ·  ${state.matchingLeadCount} leads", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FieldBox(label: String, value: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth())

@Composable
private fun NavRow(label: String, count: Int, onClick: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.Bold)
        if (count > 0) Text("$count selected  ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        Icon(Icons.Outlined.ChevronRight, null)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
}

/** Search + checkbox list page with Done, used for Select Status and Select Tags. */
@Composable
internal fun SelectListPage(title: String, options: List<Pair<String, String>>, selected: Set<String>, onDone: (Set<String>) -> Unit, onBack: () -> Unit) {
    var draft by remember { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        InnerHeader(title, onBack) { TextButton(onClick = { onDone(draft) }) { Text("Done") } }
        OutlinedTextField(query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Search") }, singleLine = true, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp))
        val visible = options.filter { query.isBlank() || it.second.contains(query, true) }
        if (visible.isEmpty()) Text("Nothing to show", color = Slate, modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(visible, key = { it.first }) { (value, label) ->
                Row(Modifier.fillMaxWidth().clickable { draft = if (value in draft) draft - value else draft + value }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(value in draft, onCheckedChange = null, modifier = Modifier.padding(12.dp)); Text(label)
                }
            }
        }
    }
}

/** Small dialog behind the floating "+" on My Leads. */
@Composable
internal fun AddLeadDialog(viewModel: LeadsViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add lead") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone number") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
                OutlinedTextField(company, { company = it }, label = { Text("Company (optional)") }, singleLine = true)
                OutlinedTextField(city, { city = it }, label = { Text("City (optional)") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(enabled = !saving && name.isNotBlank() && phone.count(Char::isDigit) >= 10, onClick = {
            saving = true
            viewModel.addLead(name, phone, company, city) { problem -> saving = false; if (problem == null) onDismiss() else error = problem }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
