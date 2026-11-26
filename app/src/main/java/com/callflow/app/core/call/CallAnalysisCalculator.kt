package com.callflow.app.core.call

import com.callflow.app.core.model.CallRecord
import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.CallStatus
import com.callflow.app.core.model.status
import java.time.Duration
import java.time.ZoneId

data class CallAnalysis(
    val totalCalls: Int = 0,
    val connectedCalls: Int = 0,
    val connectionRatePercent: Int = 0,
    val totalTalkTimeSeconds: Long = 0,
    val averageTalkTimeSeconds: Long = 0,
    val missedCalls: Int = 0,
    val notConnectedCalls: Int = 0,
    val incomingCalls: Int = 0,
    val outgoingCalls: Int = 0,
    val uniqueNumbers: Int = 0,
    val longestTalkTimeSeconds: Long = 0,
    val peakHour: Int? = null,
    val peakHourCalls: Int = 0,
)

object CallAnalysisCalculator {
    fun calculate(calls: List<CallRecord>, zoneId: ZoneId = ZoneId.systemDefault()): CallAnalysis {
        var connected = 0
        var incoming = 0
        var missed = 0
        var notConnected = 0
        var totalTalkTime = 0L
        var completedDurations = 0
        var longest = 0L
        val uniqueNumbers = HashSet<String>()
        val callsByHour = IntArray(24)
        for (call in calls) {
            if (call.direction == CallDirection.INCOMING) incoming++
            if (call.answeredAt != null) {
                connected++
                call.endedAt?.let { end ->
                    val seconds = Duration.between(call.answeredAt, end).seconds.coerceAtLeast(0)
                    totalTalkTime += seconds
                    completedDurations++
                    longest = maxOf(longest, seconds)
                }
            }
            when (call.status) {
                CallStatus.MISSED -> missed++
                CallStatus.NOT_CONNECTED -> notConnected++
                else -> Unit
            }
            if (call.phone.isNotBlank()) uniqueNumbers.add(call.phone)
            callsByHour[call.startedAt.atZone(zoneId).hour]++
        }
        // First maximum preserves the existing earliest-hour tie break.
        val peakHour = if (calls.isEmpty()) null else callsByHour.indices.maxByOrNull { callsByHour[it] }
        return CallAnalysis(
            totalCalls = calls.size,
            connectedCalls = connected,
            connectionRatePercent = if (calls.isEmpty()) 0 else (connected * 100f / calls.size).toInt(),
            totalTalkTimeSeconds = totalTalkTime,
            averageTalkTimeSeconds = if (completedDurations == 0) 0 else totalTalkTime / completedDurations,
            missedCalls = missed,
            notConnectedCalls = notConnected,
            incomingCalls = incoming,
            outgoingCalls = calls.size - incoming,
            uniqueNumbers = uniqueNumbers.size,
            longestTalkTimeSeconds = longest,
            peakHour = peakHour,
            peakHourCalls = peakHour?.let { callsByHour[it] } ?: 0,
        )
    }
}
