package com.callflow.app.ui.redesign

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.CallMade
import androidx.compose.material.icons.outlined.CallMissed
import androidx.compose.material.icons.outlined.CallReceived
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.CallRecord
import com.callflow.app.core.model.CallStatus
import com.callflow.app.core.model.status
import com.callflow.app.ui.operations.CallsViewModel
import com.callflow.app.ui.theme.Slate
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class CallSort(val label: String) { EARLIEST("Earliest Calls"), LATEST("Latest Calls"), SHORTEST("Shortest Duration"), LONGEST("Longest Duration") }

private val dayTime = DateTimeFormatter.ofPattern("hh:mm a").withZone(ZoneId.systemDefault())
private val dayLabel = DateTimeFormatter.ofPattern("dd MMM yyyy")

/**
 * Call History tab (topLevel = true) and the lists opened from Analytics cards.
 * Uses the shared Analytics filter so both always show the same period and SIM.
 */
@Composable
fun CallListScreen(
    kind: CallKind,
    topLevel: Boolean,
    onBack: () -> Unit,
    onOpenFilter: () -> Unit,
    onOpenCall: (String) -> Unit,
    onAddNote: (String) -> Unit,
    onDialNumber: () -> Unit,
    onFixPermissions: () -> Unit,
    viewModel: CallsViewModel = hiltViewModel(),
) {
    val filter by CallFilterStore.filter.collectAsStateWithLifecycle()
    val (synced, calls) = rememberFilteredCalls(viewModel, filter)
    val leadNames by viewModel.leadNames.collectAsStateWithLifecycle()
    val contactNames by viewModel.contactNames.collectAsStateWithLifecycle()
    val methods = remember(synced) { synced.map { it.methodLabel() }.distinct().sorted() }
    var sort by remember { mutableStateOf(CallSort.LATEST) }
    var sortSheet by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    fun nameOf(call: CallRecord) = call.leadId?.let(leadNames::get) ?: contactNames[call.phone]
    val visible by androidx.compose.runtime.produceState(emptyList<CallRecord>(), calls, kind, sort, query, leadNames, contactNames) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        calls.ofKind(kind)
            .filter { query.isBlank() || it.phone.contains(query, true) || nameOf(it)?.contains(query, true) == true }
            .let { list ->
                when (sort) {
                    CallSort.EARLIEST -> list.sortedBy { it.startedAt }
                    CallSort.LATEST -> list.sortedByDescending { it.startedAt }
                    CallSort.SHORTEST -> list.sortedBy { it.talkSeconds() }
                    CallSort.LONGEST -> list.sortedByDescending { it.talkSeconds() }
                }
            }
    } }
    val grouped = remember(visible, sort) {
        if (sort == CallSort.LATEST || sort == CallSort.EARLIEST) visible.groupBy { it.startedAt.atZone(ZoneId.systemDefault()).toLocalDate() } else mapOf(null to visible)
    }
    if (sortSheet) RadioSheet("Sort By:", CallSort.entries, sort, { it.label }, { sortSheet = false }, { sort = it; sortSheet = false })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            if (topLevel) PageHeader("Call History") {
                IconButton(onClick = { exportCalls(context, "Call history", visible, ::nameOf) }) { Icon(Icons.Outlined.TableChart, "Export to Excel", tint = IncomingGreen) }
                IconButton(onClick = onDialNumber) { Icon(Icons.Outlined.Dialpad, "Dial pad", tint = MaterialTheme.colorScheme.primary) }
            } else InnerHeader(kind.title, onBack, onExport = { exportCalls(context, kind.title, visible, ::nameOf) })
        }
        if (topLevel) item { PermissionBanner(onFixPermissions) }
        item {
            CallFilterChips(filter, methods, onOpenFilter, { CallFilterStore.filter.value = it }) {
                PillChip("Sort By", { sortSheet = true })
            }
        }
        item { DateRangeLine(filter) }
        item {
            OutlinedTextField(query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Search name or number") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
        }
        item { Text("${visible.size} calls", color = Slate, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        if (visible.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Text("No calls data available", color = Slate) } }
        grouped.forEach { (day, dayCalls) ->
            if (day != null) item(key = "day-$day") {
                Text(when (day) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> day.format(dayLabel) }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            items(dayCalls, key = { it.id }, contentType = { "call" }) { call ->
                val note by remember(call.id) { viewModel.observeLatestCallNotePreview(call.id) }.collectAsStateWithLifecycle(initialValue = null)
                CallCard(call, nameOf(call), note, { onOpenCall(call.id) }, { onAddNote(call.id) })
            }
        }
    }
}

@Composable
fun CallCard(call: CallRecord, name: String?, note: String?, onOpen: () -> Unit, onAddNote: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val color = call.directionColor()
    val icon: ImageVector = when {
        call.status == CallStatus.MISSED || call.isRejected -> Icons.Outlined.CallMissed
        call.direction == CallDirection.INCOMING -> Icons.Outlined.CallReceived
        else -> Icons.Outlined.CallMade
    }
    SoftCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), onClick = onOpen) {
        Column {
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(36.dp).background(color.copy(alpha = .15f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), tint = color) }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(name ?: call.phone, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (name != null) Text(call.phone, color = Slate, style = MaterialTheme.typography.bodySmall)
                    Text(call.methodLabel(), color = Slate, style = MaterialTheme.typography.labelSmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(dayTime.format(call.startedAt), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Timer, null, Modifier.size(13.dp), tint = Slate)
                        Text(" " + if (call.status == CallStatus.CONNECTED) hm(call.talkSeconds()) else "0m 0s", color = Slate, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionIcon(Icons.Outlined.Call, "Call", MaterialTheme.colorScheme.primary) { context.openUri("tel:${call.phone}", Intent.ACTION_DIAL) }
                ActionIcon(Icons.Outlined.ChatBubbleOutline, "WhatsApp", IncomingGreen) { context.openUri("https://wa.me/${call.phone.filter(Char::isDigit)}") }
                ActionIcon(Icons.Outlined.ContentCopy, "Copy number", Slate) { context.copyNumber(call.phone) }
                ActionIcon(Icons.Outlined.Sms, "SMS", MaterialTheme.colorScheme.primary) { context.openUri("sms:${call.phone}") }
                Box {
                    ActionIcon(Icons.Outlined.MoreVert, "More", Slate) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Call details") }, onClick = { menu = false; onOpen() })
                        DropdownMenuItem(text = { Text("Add note") }, onClick = { menu = false; onAddNote() })
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            Row(Modifier.fillMaxWidth().clickable(onClick = onAddNote).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, null, Modifier.size(15.dp), tint = Slate)
                Text("  " + (note?.takeIf(String::isNotBlank) ?: "Tap here to add notes"), color = if (note.isNullOrBlank()) Slate else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ActionIcon(icon: ImageVector, description: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) =
    IconButton(onClick = onClick) { Icon(icon, description, Modifier.size(21.dp), tint = tint) }

internal fun Context.openUri(uri: String, action: String = Intent.ACTION_VIEW) {
    runCatching { startActivity(Intent(action, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(this, "No app found to open this", Toast.LENGTH_SHORT).show() }
}

internal fun Context.copyNumber(phone: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Phone", phone))
    Toast.makeText(this, "Number copied", Toast.LENGTH_SHORT).show()
}
