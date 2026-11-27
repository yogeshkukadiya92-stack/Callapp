package com.callflow.app.ui.redesign

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CallMade
import androidx.compose.material.icons.outlined.CallMissed
import androidx.compose.material.icons.outlined.CallReceived
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.PhoneCallback
import androidx.compose.material.icons.outlined.PhoneDisabled
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.CallRecord
import com.callflow.app.core.model.status
import com.callflow.app.reports.ReportExporter
import com.callflow.app.ui.operations.CallsViewModel
import com.callflow.app.ui.theme.Slate
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val rangeFormat = DateTimeFormatter.ofPattern("dd-MMM-yyyy")
private val timeFormat = DateTimeFormatter.ofPattern("hh:mm a").withZone(ZoneId.systemDefault())

/** Calls visible for the selected sync SIM, then the shared Analytics filter. */
@Composable
internal fun rememberFilteredCalls(viewModel: CallsViewModel, filter: CallFilter): Pair<List<CallRecord>, List<CallRecord>> {
    val allCalls by viewModel.calls.collectAsStateWithLifecycle()
    val slot by viewModel.selectedSimSlot.collectAsStateWithLifecycle()
    // Filtering thousands of calls runs off the main thread so scrolling never stutters.
    val result by androidx.compose.runtime.produceState(emptyList<CallRecord>() to emptyList<CallRecord>(), allCalls, slot, filter) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val synced = when (slot) { null -> emptyList(); 0 -> allCalls; else -> allCalls.filter { it.simSlot == slot } }
            synced to filter.apply(synced)
        }
    }
    return result
}

@Composable
internal fun DateRangeLine(filter: CallFilter) {
    val (from, to) = filter.range() ?: (null to null)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.DateRange, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(if (from == null) "All time" else "${from.format(rangeFormat)} 12:00 AM  –  ${to!!.format(rangeFormat)} 11:59 PM", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** Filter · Today ▾ · Call Method ▾ row with its sheets. */
@Composable
internal fun CallFilterChips(filter: CallFilter, methods: List<String>, onOpenFilter: () -> Unit, onChange: (CallFilter) -> Unit, extra: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    var durationSheet by remember { mutableStateOf(false) }
    var methodSheet by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillChip("Filter", onOpenFilter, badge = filter.activeCount, filterIcon = true, dropdown = false)
        extra()
        PillChip(filter.duration.label, { durationSheet = true })
        PillChip("Call Method" + if (filter.methods.isEmpty()) "" else " (${filter.methods.size})", { methodSheet = true })
    }
    if (durationSheet) RadioSheet("Select Duration", DurationPreset.entries, filter.duration, { it.label }, { durationSheet = false }, { preset ->
        durationSheet = false
        if (preset == DurationPreset.CUSTOM) pickCustomRange(context, filter) { onChange(it) } else onChange(filter.copy(duration = preset))
    })
    if (methodSheet) RadioSheet("Call Method", listOf("All") + methods, filter.methods.singleOrNull() ?: "All", { it }, { methodSheet = false }, { value ->
        methodSheet = false
        onChange(filter.copy(methods = if (value == "All") emptySet() else setOf(value)))
    })
}

private data class Metric(val kind: CallKind?, val label: String, val icon: ImageVector, val tint: Color, val count: Int?, val seconds: Long?, val route: String)

@Composable
fun AnalyticsScreen(onOpenKind: (CallKind) -> Unit, onOpenWorkIdle: () -> Unit, onOpenFilter: () -> Unit, onFixPermissions: () -> Unit, onDialNumber: () -> Unit, viewModel: CallsViewModel = hiltViewModel()) {
    val filter by CallFilterStore.filter.collectAsStateWithLifecycle()
    val (synced, calls) = rememberFilteredCalls(viewModel, filter)
    val methods = remember(synced) { synced.map { it.methodLabel() }.distinct().sorted() }
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val metrics by androidx.compose.runtime.produceState(emptyList<Metric>(), calls) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val days = workDays(calls)
        fun m(kind: CallKind, label: String, icon: ImageVector, tint: Color, talk: Boolean = true): Metric {
            val list = calls.ofKind(kind)
            return Metric(kind, label, icon, tint, list.size, if (talk) list.sumOf { it.talkSeconds() } else null, kind.route)
        }
        listOf(
            m(CallKind.ALL, "Total Phone Calls", Icons.Outlined.PhoneCallback, Color(0xFF4F6BED)),
            m(CallKind.INCOMING, "Incoming Calls", Icons.Outlined.CallReceived, IncomingGreen),
            m(CallKind.OUTGOING, "Outgoing Calls", Icons.Outlined.CallMade, OutgoingOrange),
            m(CallKind.MISSED, "Missed Calls", Icons.Outlined.CallMissed, MissedRed),
            m(CallKind.REJECTED, "Rejected Calls", Icons.Outlined.PhoneDisabled, MissedRed),
            m(CallKind.NEVER_ATTENDED, "Never Attended", Icons.Outlined.PersonOff, Color(0xFF6366F1), talk = false),
            m(CallKind.NOT_PICKED, "Not Pickup by Client", Icons.Outlined.PhoneDisabled, Color(0xFF6366F1), talk = false),
            m(CallKind.UNIQUE, "Unique Calls", Icons.Outlined.People, Color(0xFF6366F1), talk = false),
            m(CallKind.CONNECTED, "Connected Calls", Icons.Outlined.PhoneInTalk, Color(0xFF6366F1), talk = false),
            m(CallKind.UNIQUE_CONNECTED, "Unique Connected Calls", Icons.Outlined.PhoneInTalk, Color(0xFF6366F1), talk = false),
            Metric(null, "Working Hours", Icons.Outlined.WorkOutline, Color(0xFF6366F1), null, days.sumOf { it.workingSeconds }, "work"),
            Metric(null, "Idle Time", Icons.Outlined.HourglassEmpty, Color(0xFF6366F1), null, days.sumOf { it.idleSeconds }, "idle"),
        )
    } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { PageHeader("Analytics") { IconButton(onClick = onDialNumber) { Icon(Icons.Outlined.Dialpad, "Dial pad", tint = MaterialTheme.colorScheme.primary) } } }
        item { PermissionBanner(onFixPermissions) }
        item { CallFilterChips(filter, methods, onOpenFilter, { CallFilterStore.filter.value = it }) }
        item { DateRangeLine(filter) }
        item { UnderlineTabs(listOf("Summary", "Analysis"), tab, { tab = it }) }
        if (tab == 0) {
            item { SummaryHero(calls) }
            items(metrics.chunked(2), key = { it.first().route }, contentType = { "metric-row" }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { metric ->
                        MetricCard(metric, Modifier.weight(1f).testTag("metric-${metric.route}")) { metric.kind?.let(onOpenKind) ?: onOpenWorkIdle() }
                    }
                }
            }
        } else {
            item { AnalysisCard(calls) { exportSummary(context, calls) } }
        }
    }
}

@Composable
private fun MetricCard(metric: Metric, modifier: Modifier, onClick: () -> Unit) = SoftCard(modifier, onClick) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconBadge(metric.icon, metric.tint)
            Text(metric.label, style = MaterialTheme.typography.labelMedium, color = Slate, maxLines = 2)
        }
        metric.count?.let { Text(it.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        metric.seconds?.let { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Icons.Outlined.Timer, null, Modifier.size(14.dp), tint = Slate); Text(hm(it), style = if (metric.count == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (metric.count == null) MaterialTheme.colorScheme.onSurface else Slate) } }
        if (metric.count == null && metric.seconds == null) Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AnalysisCard(calls: List<CallRecord>, onExport: () -> Unit) {
    val rows = listOf(
        Triple("Incoming", IncomingGreen, calls.ofKind(CallKind.INCOMING)),
        Triple("Outgoing", OutgoingOrange, calls.ofKind(CallKind.OUTGOING)),
        Triple("Missed", MissedRed, calls.ofKind(CallKind.MISSED)),
        Triple("Rejected", Color(0xFF9F1239), calls.ofKind(CallKind.REJECTED)),
    )
    val total = rows.sumOf { it.third.size }.coerceAtLeast(1)
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { rows.take(3).forEach { (label, color, _) -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).background(color, CircleShape)); Text(" $label", style = MaterialTheme.typography.labelSmall) } } }
                Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(16.dp)) {
                        var start = -90f
                        if (calls.isEmpty()) drawArc(Color.LightGray, 0f, 360f, false, style = Stroke(48f), size = Size(size.width, size.height))
                        rows.forEach { (_, color, list) ->
                            val sweep = 360f * list.size / total
                            if (sweep > 0) drawArc(color, start, sweep, false, style = Stroke(48f), size = Size(size.width, size.height))
                            start += sweep
                        }
                    }
                    Text(calls.size.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                rows.filter { it.third.isNotEmpty() }.let { visible -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { visible.forEach { (label, color, list) -> Text("$label ${"%.1f".format(list.size * 100f / total)}%", color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) } } }
            }
        }
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row { Text("", Modifier.weight(1.2f)); Text("Calls", Modifier.weight(.8f), fontWeight = FontWeight.Bold); Text("Duration", Modifier.weight(1f), fontWeight = FontWeight.Bold) }
                rows.forEach { (label, color, list) ->
                    Row { Text(label, Modifier.weight(1.2f), color = color); Text(list.size.toString(), Modifier.weight(.8f)); Text(if (label == "Missed" || label == "Rejected") "-" else hm(list.sumOf { it.talkSeconds() }), Modifier.weight(1f)) }
                }
                HorizontalDivider()
                Row { Text("Total", Modifier.weight(1.2f), fontWeight = FontWeight.Bold); Text(calls.size.toString(), Modifier.weight(.8f), fontWeight = FontWeight.Bold); Text(hm(calls.sumOf { it.talkSeconds() }), Modifier.weight(1f), fontWeight = FontWeight.Bold) }
                TextButton(onClick = onExport) { Text("Export to Excel") }
            }
        }
    }
}

private fun exportSummary(context: android.content.Context, calls: List<CallRecord>) {
    val rows = CallKind.entries.map { kind -> val list = calls.ofKind(kind); listOf(kind.title, list.size.toString(), hm(list.sumOf { it.talkSeconds() })) }
    ReportExporter.shareCsv(context, "Call summary", listOf("Type", "Calls", "Duration"), rows)
}

internal fun exportCalls(context: android.content.Context, title: String, calls: List<CallRecord>, names: (CallRecord) -> String?) {
    val format = DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a").withZone(ZoneId.systemDefault())
    ReportExporter.shareCsv(context, title, listOf("Name", "Number", "Type", "Date", "Duration (sec)", "Call Method"), calls.map { c ->
        listOf(names(c).orEmpty(), c.phone, c.direction.name.lowercase(), format.format(c.startedAt), c.talkSeconds().toString(), c.methodLabel())
    })
}

/** Full-screen "Filter By": left rail of sections, options on the right, Apply at the bottom. */
@Composable
fun CallFilterScreen(onBack: () -> Unit, viewModel: CallsViewModel = hiltViewModel()) {
    val current by CallFilterStore.filter.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf(current) }
    var section by remember { mutableIntStateOf(0) }
    val allCalls by viewModel.calls.collectAsStateWithLifecycle()
    val methods = remember(allCalls) { allCalls.map { it.methodLabel() }.distinct().sorted() }
    val context = LocalContext.current
    var numbersText by remember { mutableStateOf(current.excludedNumbers.joinToString(", ")) }
    Column(Modifier.fillMaxSize()) {
        InnerHeader("Filter By", onBack) { TextButton(onClick = { draft = CallFilter(); numbersText = "" }) { Text("Reset All") } }
        Row(Modifier.weight(1f)) {
            Column(Modifier.width(120.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer)) {
                listOf("Duration", "Call Method", "Exclude Numbers").forEachIndexed { index, label ->
                    Row(
                        Modifier.fillMaxWidth().background(if (section == index) MaterialTheme.colorScheme.surface else Color.Transparent).clickable { section = index }.padding(horizontal = 12.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = if (section == index) FontWeight.Bold else FontWeight.Normal)
                        val active = when (index) { 0 -> true; 1 -> draft.methods.isNotEmpty(); else -> draft.excludeNumbers }
                        if (active) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                when (section) {
                    0 -> DurationPreset.entries.forEach { preset ->
                        Row(Modifier.fillMaxWidth().clickable {
                            if (preset == DurationPreset.CUSTOM) pickCustomRange(context, draft) { draft = it } else draft = draft.copy(duration = preset)
                        }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (preset == DurationPreset.CUSTOM && draft.duration == preset) "Custom (${draft.customFrom.format(rangeFormat)} – ${draft.customTo.format(rangeFormat)})" else preset.label, Modifier.weight(1f))
                            RadioButton(draft.duration == preset, onClick = null)
                        }
                    }
                    1 -> if (methods.isEmpty()) Text("No call methods yet", color = Slate, modifier = Modifier.padding(12.dp)) else methods.forEach { method ->
                        Row(Modifier.fillMaxWidth().clickable { draft = draft.copy(methods = if (method in draft.methods) draft.methods - method else draft.methods + method) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(method, Modifier.weight(1f)); Checkbox(method in draft.methods, onCheckedChange = null)
                        }
                    }
                    else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Exclude numbers mentioned in Exclude Phone Numbers", style = MaterialTheme.typography.labelMedium, color = Slate, modifier = Modifier.padding(top = 8.dp))
                        listOf(true to "Yes", false to "No").forEach { (value, label) ->
                            Row(Modifier.fillMaxWidth().clickable { draft = draft.copy(excludeNumbers = value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); RadioButton(draft.excludeNumbers == value, onClick = null) }
                        }
                        OutlinedTextField(numbersText, { numbersText = it }, label = { Text("Exclude phone numbers") }, placeholder = { Text("Comma separated") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    }
                }
            }
        }
        val applied = draft.copy(excludedNumbers = numbersText.split(',', '\n', ' ').map(String::trim).filter(String::isNotBlank).toSet())
        Button(onClick = { CallFilterStore.filter.value = applied; onBack() }, modifier = Modifier.fillMaxWidth().padding(12.dp).height(50.dp), shape = RoundedCornerShape(10.dp)) {
            Text("Apply (${applied.activeCount})", fontWeight = FontWeight.Bold)
        }
    }
}

/** Day-by-day timeline of working and idle slots. */
@Composable
fun WorkIdleScreen(onBack: () -> Unit, viewModel: CallsViewModel = hiltViewModel()) {
    val filter by CallFilterStore.filter.collectAsStateWithLifecycle()
    val (_, calls) = rememberFilteredCalls(viewModel, filter)
    val days by androidx.compose.runtime.produceState(emptyList<WorkDay>(), calls) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { workDays(calls) } }
    val context = LocalContext.current
    val dayFormat = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            InnerHeader("Work & Idle Time Sheet", onBack, onExport = {
                ReportExporter.shareCsv(context, "Work and idle time", listOf("Date", "Slot", "From", "To", "Time", "Calls"), days.flatMap { day ->
                    day.slots.map { listOf(day.date.toString(), if (it.working) "Working" else "Idle", timeFormat.format(it.start), timeFormat.format(it.end), hms(it.seconds), it.calls.toString()) }
                })
            })
        }
        item { DateRangeLine(filter) }
        if (days.isEmpty()) item { Text("No calls in this period", color = Slate, modifier = Modifier.padding(24.dp)) }
        days.forEach { day ->
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (day.date) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> day.date.format(dayFormat) }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Icon(Icons.Outlined.WorkOutline, null, Modifier.size(16.dp)); Text(" ${hms(day.workingSeconds)}   ", fontWeight = FontWeight.Bold)
                    Icon(Icons.Outlined.HourglassEmpty, null, Modifier.size(16.dp)); Text(" ${hms(day.idleSeconds)}", fontWeight = FontWeight.Bold)
                }
            }
            items(day.slots) { slot ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1.2f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (slot.working) Icons.Outlined.WorkOutline else Icons.Outlined.HourglassEmpty, null, Modifier.size(15.dp), tint = if (slot.working) IncomingGreen else Slate); Text(if (slot.working) " Working Slot" else " Idle Slot", style = MaterialTheme.typography.labelMedium) }
                        Text("${timeFormat.format(slot.start)} - ${timeFormat.format(slot.end)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Schedule, null, Modifier.size(15.dp)); Text(if (slot.working) " Working Time" else " Idle Time", style = MaterialTheme.typography.labelMedium) }
                        Text(hms(slot.seconds), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(.5f)) {
                        if (slot.working) { Text("Calls", style = MaterialTheme.typography.labelMedium); Text(slot.calls.toString(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            }
        }
    }
}

internal fun CallRecord.directionColor(): Color = when {
    status == com.callflow.app.core.model.CallStatus.MISSED || isRejected -> MissedRed
    direction == CallDirection.INCOMING -> IncomingGreen
    else -> OutgoingOrange
}


@Composable
private fun SummaryHero(calls: List<CallRecord>) {
    val connected = calls.count { it.status == com.callflow.app.core.model.CallStatus.CONNECTED }
    val rate = if (calls.isEmpty()) 0 else connected * 100 / calls.size
    GradientHero(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TOTAL CALLS", color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.labelMedium)
                Text(calls.size.toString(), color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text("Talk time ${hm(calls.sumOf { it.talkSeconds() })}", color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawArc(Color.White.copy(alpha = .22f), 0f, 360f, false, style = Stroke(16f))
                    drawArc(Color.White, -90f, 360f * rate / 100f, false, style = Stroke(16f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$rate%", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("connected", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
