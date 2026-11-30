package com.callflow.app.ui.leads

import com.callflow.app.core.model.DispositionOption
import com.callflow.app.core.model.Lead
import com.callflow.app.core.model.postCallStatuses
import com.callflow.app.data.local.LeadCallOutcome
import java.time.LocalDate
import java.time.ZoneId

internal const val CALL_STATUS_PREFIX = "CALL_STATUS:"

internal fun callStatusOptions(saved: List<DispositionOption>, outcomes: Collection<LeadCallOutcome>): List<Pair<String, String>> =
    (postCallStatuses.map { it.code to it.name } + saved.map { it.code to it.name } + outcomes.map { it.code to it.name })
        .filter { it.first.isNotBlank() }
        .distinctBy { it.first.uppercase(java.util.Locale.ROOT) }
        .map { CALL_STATUS_PREFIX + it.first.uppercase(java.util.Locale.ROOT) to it.second }

internal fun matchesLeadStatus(lead: Lead, outcome: LeadCallOutcome?, selected: String): Boolean = when {
    selected == "ALL" -> true
    selected == "NEW" -> lead.stageId.contains("new", true)
    selected == "OLD" -> !lead.stageId.contains("new", true)
    selected.startsWith(CALL_STATUS_PREFIX) -> {
        val code = selected.removePrefix(CALL_STATUS_PREFIX)
        if (outcome != null) outcome.code.equals(code, true)
        else lead.stageId.equals(code, true)
    }
    else -> lead.stageId.equals(selected, true)
}

internal fun Lead.receivedInRange(from: LocalDate?, to: LocalDate?, zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (from == null && to == null) return true
    val date = (createdAt ?: updatedAt).atZone(zone).toLocalDate()
    return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to))
}
