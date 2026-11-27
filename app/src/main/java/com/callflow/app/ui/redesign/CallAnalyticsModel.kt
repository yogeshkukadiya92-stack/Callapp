package com.callflow.app.ui.redesign

import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.CallRecord
import com.callflow.app.core.model.CallStatus
import com.callflow.app.core.model.status
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Duration presets used by Analytics, Call History and the call lists. */
enum class DurationPreset(val label: String) { TODAY("Today"), YESTERDAY("Yesterday"), WEEK("Week"), MONTH("Month"), CUSTOM("Custom"), ALL_TIME("All Time") }

data class CallFilter(
    val duration: DurationPreset = DurationPreset.TODAY,
    val customFrom: LocalDate = LocalDate.now(),
    val customTo: LocalDate = LocalDate.now(),
    /** Empty = all call methods. Values are SIM display labels. */
    val methods: Set<String> = emptySet(),
    val excludeNumbers: Boolean = false,
    val excludedNumbers: Set<String> = emptySet(),
) {
    fun range(today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate>? = when (duration) {
        DurationPreset.TODAY -> today to today
        DurationPreset.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
        DurationPreset.WEEK -> today.minusDays(6) to today
        DurationPreset.MONTH -> today.minusDays(29) to today
        DurationPreset.CUSTOM -> minOf(customFrom, customTo) to maxOf(customFrom, customTo)
        DurationPreset.ALL_TIME -> null
    }

    val activeCount: Int get() = 1 + (if (methods.isNotEmpty()) 1 else 0) + (if (excludeNumbers && excludedNumbers.isNotEmpty()) 1 else 0)

    fun apply(calls: List<CallRecord>, zone: ZoneId = ZoneId.systemDefault()): List<CallRecord> {
        val bounds = range()
        val excluded = if (excludeNumbers) excludedNumbers.map { it.filter(Char::isDigit).takeLast(10) }.filter { it.length >= 6 }.toSet() else emptySet()
        return calls.filter { call ->
            val day = call.startedAt.atZone(zone).toLocalDate()
            (bounds == null || (!day.isBefore(bounds.first) && !day.isAfter(bounds.second))) &&
                (methods.isEmpty() || call.methodLabel() in methods) &&
                (excluded.isEmpty() || call.phone.filter(Char::isDigit).takeLast(10) !in excluded)
        }
    }
}

/** Shared filter so Analytics cards open lists with the same date and SIM selection. */
object CallFilterStore { val filter = MutableStateFlow(CallFilter()) }

fun CallRecord.methodLabel(): String = when {
    !simLabel.isNullOrBlank() -> simLabel
    simSlot != null -> "SIM $simSlot"
    else -> "Phone"
}

fun CallRecord.talkSeconds(): Long = answeredAt?.let { start -> endedAt?.let { Duration.between(start, it).seconds } }?.coerceAtLeast(0) ?: 0
fun CallRecord.ringSeconds(): Long = (answeredAt ?: endedAt)?.let { Duration.between(startedAt, it).seconds }?.coerceAtLeast(0) ?: 0
val CallRecord.isRejected: Boolean get() = failureReason?.contains("reject", ignoreCase = true) == true

/** Analytics card kinds; also used as the call-list route argument. */
enum class CallKind(val route: String, val title: String) {
    ALL("all", "Total Calls"), INCOMING("incoming", "Incoming Calls"), OUTGOING("outgoing", "Outgoing Calls"),
    MISSED("missed", "Missed Calls"), REJECTED("rejected", "Rejected Calls"), NEVER_ATTENDED("never-attended", "Never Attended"),
    NOT_PICKED("not-picked", "Not Pickup by Client"), UNIQUE("unique", "Unique Calls"), CONNECTED("connected", "Connected Calls"),
    UNIQUE_CONNECTED("unique-connected", "Unique Connected Calls");

    companion object { fun from(route: String?) = entries.firstOrNull { it.route == route } ?: ALL }
}

fun List<CallRecord>.ofKind(kind: CallKind): List<CallRecord> = when (kind) {
    CallKind.ALL -> this
    CallKind.INCOMING -> filter { it.direction == CallDirection.INCOMING }
    CallKind.OUTGOING -> filter { it.direction == CallDirection.OUTGOING }
    CallKind.MISSED -> filter { it.status == CallStatus.MISSED && !it.isRejected }
    CallKind.REJECTED -> filter { it.isRejected }
    CallKind.NEVER_ATTENDED -> {
        // Missed incoming numbers that were never connected later in the same period.
        val connected = filter { it.status == CallStatus.CONNECTED }.map { it.phone }.toSet()
        filter { it.status == CallStatus.MISSED && it.phone !in connected }.distinctBy { it.phone }
    }
    CallKind.NOT_PICKED -> filter { it.direction == CallDirection.OUTGOING && it.status != CallStatus.CONNECTED }
    CallKind.UNIQUE -> distinctBy { it.phone }
    CallKind.CONNECTED -> filter { it.status == CallStatus.CONNECTED }
    CallKind.UNIQUE_CONNECTED -> filter { it.status == CallStatus.CONNECTED }.distinctBy { it.phone }
}

data class WorkSlot(val working: Boolean, val start: Instant, val end: Instant, val calls: Int) {
    val seconds: Long get() = Duration.between(start, end).seconds.coerceAtLeast(0)
}

data class WorkDay(val date: LocalDate, val slots: List<WorkSlot>) {
    val workingSeconds: Long get() = slots.filter { it.working }.sumOf { it.seconds }
    val idleSeconds: Long get() = slots.filterNot { it.working }.sumOf { it.seconds }
}

/**
 * Splits each day into working slots (calls separated by at most [mergeGap]) and the idle
 * gaps between them. A call with no end time counts its ring time, or one minute.
 */
fun workDays(calls: List<CallRecord>, zone: ZoneId = ZoneId.systemDefault(), mergeGap: Duration = Duration.ofMinutes(2)): List<WorkDay> =
    calls.groupBy { it.startedAt.atZone(zone).toLocalDate() }.toSortedMap(compareByDescending { it }).map { (date, dayCalls) ->
        val slots = mutableListOf<WorkSlot>()
        var start: Instant? = null
        var end: Instant? = null
        var count = 0
        dayCalls.sortedBy { it.startedAt }.forEach { call ->
            val callEnd = maxOf(call.endedAt ?: call.startedAt.plusSeconds(60), call.startedAt.plusSeconds(60))
            val currentEnd = end
            if (start == null || currentEnd == null) { start = call.startedAt; end = callEnd; count = 1 }
            else if (Duration.between(currentEnd, call.startedAt) <= mergeGap) { end = maxOf(currentEnd, callEnd); count++ }
            else {
                slots += WorkSlot(true, start!!, currentEnd, count)
                slots += WorkSlot(false, currentEnd, call.startedAt, 0)
                start = call.startedAt; end = callEnd; count = 1
            }
        }
        if (start != null && end != null) slots += WorkSlot(true, start!!, end!!, count)
        WorkDay(date, slots)
    }

fun hms(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return "%02d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
}

fun hm(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "${s / 3600}h ${s % 3600 / 60}m ${s % 60}s" else "${s / 60}m ${s % 60}s"
}
