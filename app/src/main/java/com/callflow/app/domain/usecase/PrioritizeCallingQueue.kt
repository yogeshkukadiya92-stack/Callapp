package com.callflow.app.domain.usecase

import com.callflow.app.core.model.Lead
import com.callflow.app.core.model.QueuePriority
import com.callflow.app.core.time.DateTimeProvider
import javax.inject.Inject

class PrioritizeCallingQueue @Inject constructor(private val clock: DateTimeProvider) {
    operator fun invoke(leads: List<Lead>): List<Lead> {
        val now = clock.now()
        val dueSoonBefore = now.plusSeconds(24 * 60 * 60)
        return leads.filterNot(Lead::doNotCall).sortedWith(compareBy<Lead> {
            priorityAt(it, now, dueSoonBefore).ordinal
        }.thenBy { it.nextFollowUpAt }.thenByDescending { it.updatedAt })
    }

    fun priority(lead: Lead): QueuePriority = priorityAt(lead, clock.now())

    private fun priorityAt(lead: Lead, now: java.time.Instant, dueSoonBefore: java.time.Instant = now.plusSeconds(24 * 60 * 60)): QueuePriority {
        return when {
            lead.nextFollowUpAt?.isBefore(now) == true -> QueuePriority.OVERDUE
            lead.nextFollowUpAt != null && lead.nextFollowUpAt.isBefore(dueSoonBefore) -> QueuePriority.DUE_SOON
            lead.stageId.equals("hot", true) -> QueuePriority.HOT
            lead.stageId.equals("new", true) || lead.stageId.equals("new leads", true) -> QueuePriority.NEW
            else -> QueuePriority.STANDARD
        }
    }
}
