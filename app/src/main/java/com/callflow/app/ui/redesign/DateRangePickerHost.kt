package com.callflow.app.ui.redesign

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One pending "pick a date range" request; shown by [DateRangePickerHost]. */
class DateRangeRequest(val from: LocalDate?, val to: LocalDate?, val onPicked: (LocalDate, LocalDate) -> Unit)

object DateRangePickerController {
    val request = MutableStateFlow<DateRangeRequest?>(null)

    /** Opens one calendar: tap the start date, then the end date. */
    fun pick(from: LocalDate? = null, to: LocalDate? = null, onPicked: (LocalDate, LocalDate) -> Unit) {
        request.value = DateRangeRequest(from, to, onPicked)
    }
}

/** Compatibility entry used by Analytics and lead filters. */
internal fun pickCustomRange(@Suppress("UNUSED_PARAMETER") context: android.content.Context, filter: CallFilter, onPicked: (CallFilter) -> Unit) {
    val hasCustom = filter.duration == DurationPreset.CUSTOM
    DateRangePickerController.pick(if (hasCustom) filter.customFrom else null, if (hasCustom) filter.customTo else null) { from, to ->
        onPicked(filter.copy(duration = DurationPreset.CUSTOM, customFrom = from, customTo = to))
    }
}

private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcDate() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
private val chipFormat = DateTimeFormatter.ofPattern("dd MMM yyyy")

/** Place once near the app root; renders the single-calendar range picker when requested. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangePickerHost() {
    val request by DateRangePickerController.request.collectAsStateWithLifecycle()
    val current = request ?: return
    val todayMillis = LocalDate.now().utcMillis()
    val state = remember(current) {
        androidx.compose.material3.DateRangePickerState(
            locale = java.util.Locale.getDefault(),
            initialSelectedStartDateMillis = current.from?.utcMillis(),
            initialSelectedEndDateMillis = current.to?.utcMillis(),
            initialDisplayedMonthMillis = (current.to ?: current.from)?.utcMillis() ?: todayMillis,
            yearRange = 2020..LocalDate.now().year + 1,
            initialDisplayMode = androidx.compose.material3.DisplayMode.Picker,
            selectableDates = androidx.compose.material3.DatePickerDefaults.AllDates,
        )
    }
    fun close() { DateRangePickerController.request.value = null }
    fun apply(from: LocalDate, to: LocalDate) { close(); current.onPicked(minOf(from, to), maxOf(from, to)) }
    DatePickerDialog(
        onDismissRequest = ::close,
        confirmButton = {
            TextButton(enabled = state.selectedStartDateMillis != null, onClick = {
                val start = state.selectedStartDateMillis!!.utcDate()
                apply(start, state.selectedEndDateMillis?.utcDate() ?: start)
            }) { Text("APPLY", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = ::close) { Text("CANCEL") } },
    ) {
        // Quick ranges, then a single calendar for any start → end selection.
        androidx.compose.foundation.layout.Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val today = LocalDate.now()
            listOf(
                "Today" to (today to today),
                "Yesterday" to (today.minusDays(1) to today.minusDays(1)),
                "Last 7 days" to (today.minusDays(6) to today),
                "This month" to (today.withDayOfMonth(1) to today),
                "Last month" to (today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)),
            ).forEach { (label, range) -> PillChip(label, { apply(range.first, range.second) }, dropdown = false) }
        }
        DateRangePicker(
            state = state,
            modifier = Modifier.height(440.dp),
            title = { Text("Select start and end date", Modifier.padding(start = 24.dp, end = 12.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall) },
            headline = {
                val start = state.selectedStartDateMillis?.utcDate()?.format(chipFormat) ?: "Start date"
                val end = state.selectedEndDateMillis?.utcDate()?.format(chipFormat) ?: "End date"
                Text("$start  →  $end", Modifier.padding(start = 24.dp, end = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            },
            showModeToggle = false,
        )
        }
    }
}
