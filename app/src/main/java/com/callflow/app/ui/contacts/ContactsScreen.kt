package com.callflow.app.ui.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.callflow.app.core.model.CreateLeadResult
import com.callflow.app.core.model.NewLead
import com.callflow.app.domain.repository.LeadRepository
import com.callflow.app.ui.redesign.ActionIcon
import com.callflow.app.ui.redesign.IncomingGreen
import com.callflow.app.ui.redesign.PageHeader
import com.callflow.app.ui.redesign.SoftCard
import com.callflow.app.ui.redesign.copyNumber
import com.callflow.app.ui.redesign.openUri
import com.callflow.app.ui.theme.Slate
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class PhoneContact(val id: Long, val name: String, val numbers: List<String>) {
    val primary: String get() = numbers.first()
}

data class ContactRow(val contact: PhoneContact, val leadId: String?)

data class ContactsUiState(val loading: Boolean = true, val total: Int = 0, val rows: List<ContactRow> = emptyList())

private fun String.last10() = filter(Char::isDigit).takeLast(10)

@OptIn(FlowPreview::class)
@HiltViewModel
class ContactsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val leads: LeadRepository,
) : ViewModel() {
    private val contacts = MutableStateFlow<List<PhoneContact>?>(null)
    val query = MutableStateFlow("")

    val state: StateFlow<ContactsUiState> = combine(contacts, leads.observeAllAssignedLeads(), query.debounce(150)) { list, leadList, q ->
        if (list == null) return@combine ContactsUiState()
        val leadByPhone = leadList.associateBy { it.normalizedPhone.last10() }
        val rows = list.asSequence()
            .filter { c -> q.isBlank() || c.name.contains(q, true) || c.numbers.any { it.filter(Char::isDigit).contains(q.filter(Char::isDigit).ifEmpty { "\u0000" }) } }
            .map { c -> ContactRow(c, c.numbers.firstNotNullOfOrNull { leadByPhone[it.last10()]?.id }) }
            .toList()
        ContactsUiState(false, list.size, rows)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsUiState())

    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Reads every phone contact with a number. Runs on IO; one query, grouped by contact. */
    fun reload() {
        if (!hasPermission()) { contacts.value = emptyList(); return }
        viewModelScope.launch {
            contacts.value = withContext(Dispatchers.IO) {
                val byId = LinkedHashMap<Long, Pair<String, LinkedHashSet<String>>>()
                runCatching {
                    context.contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY, ContactsContract.CommonDataKinds.Phone.NUMBER),
                        null, null,
                        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC",
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            val number = cursor.getString(2)?.trim().orEmpty()
                            if (number.isEmpty()) continue
                            val entry = byId.getOrPut(id) { (cursor.getString(1)?.trim().orEmpty().ifBlank { number }) to LinkedHashSet() }
                            if (entry.second.none { it.last10() == number.last10() }) entry.second += number
                        }
                    }
                }
                byId.map { (id, value) -> PhoneContact(id, value.first, value.second.toList()) }
            }
        }
    }

    fun addAsLead(row: ContactRow, onResult: (String) -> Unit) { viewModelScope.launch {
        val result = runCatching { leads.createLead(NewLead(row.contact.name, row.contact.primary)) }.getOrNull()
        onResult(when (result) {
            is CreateLeadResult.Created -> "${row.contact.name} added to leads"
            is CreateLeadResult.Duplicate -> "Already a lead: ${result.existing.name}"
            is CreateLeadResult.Invalid -> result.reason
            null -> "Could not add lead"
        })
    } }
}

@Composable
fun ContactsScreen(onOpenLead: (String) -> Unit, viewModel: ContactsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(viewModel.hasPermission()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; viewModel.reload() }
    LaunchedEffect(granted) { viewModel.reload() }
    // Live sync: any add/edit/delete in the phone's contacts refreshes this list.
    DisposableEffect(granted) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(selfChange: Boolean) { viewModel.reload() } }
        if (granted) context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
        onDispose { runCatching { context.contentResolver.unregisterContentObserver(observer) } }
    }
    Column(Modifier.fillMaxSize()) {
        PageHeader("Contacts") { IconButton(onClick = viewModel::reload) { Icon(Icons.Outlined.Refresh, "Refresh contacts") } }
        if (!granted) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Allow contacts access to see all your phone contacts here.", color = Slate)
                Button(onClick = { launcher.launch(Manifest.permission.READ_CONTACTS) }) { Text("ALLOW CONTACTS") }
            }
            return@Column
        }
        OutlinedTextField(query, { viewModel.query.value = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Search name or number") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
        Text(if (state.loading) "Loading contacts…" else "${state.rows.size} of ${state.total} contacts · synced from phone", color = Slate, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (state.loading) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else if (state.rows.isEmpty()) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text("No contacts data available", color = Slate) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(state.rows, key = { it.contact.id }, contentType = { "contact" }) { row ->
                ContactCard(row, onOpenLead) { viewModel.addAsLead(row) { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() } }
            }
        }
    }
}

@Composable
private fun ContactCard(row: ContactRow, onOpenLead: (String) -> Unit, onAddLead: () -> Unit) {
    val context = LocalContext.current
    val contact = row.contact
    SoftCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), onClick = row.leadId?.let { id -> { onOpenLead(id) } }) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Text(contact.name.firstOrNull()?.uppercase() ?: "#", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(contact.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(contact.numbers.joinToString(" · "), color = Slate, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (row.leadId != null) Surface(shape = RoundedCornerShape(6.dp), color = IncomingGreen.copy(alpha = .15f)) {
                    Text("Lead", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = IncomingGreen, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionIcon(Icons.Outlined.Call, "Call ${contact.name}", MaterialTheme.colorScheme.primary) { context.openUri("tel:${contact.primary}", android.content.Intent.ACTION_DIAL) }
                ActionIcon(Icons.Outlined.ChatBubbleOutline, "WhatsApp", IncomingGreen) { context.openUri("https://wa.me/${contact.primary.filter(Char::isDigit).let { if (it.length == 10) "91$it" else it }}") }
                ActionIcon(Icons.Outlined.ContentCopy, "Copy number", Slate) { context.copyNumber(contact.primary) }
                ActionIcon(Icons.Outlined.Sms, "SMS", MaterialTheme.colorScheme.primary) { context.openUri("sms:${contact.primary}") }
                if (row.leadId == null) ActionIcon(Icons.Outlined.PersonAdd, "Add as lead", MaterialTheme.colorScheme.primary, onAddLead)
            }
        }
    }
}
