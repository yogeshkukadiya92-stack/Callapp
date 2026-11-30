package com.callflow.app.ui.leads

import com.callflow.app.core.model.Lead
import com.callflow.app.core.model.postCallStatuses
import com.callflow.app.data.local.LeadCallOutcome
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class LeadStatusFilterTest {
    private val lead = Lead("lead", null, "Test", null, null, "+919876543210", "9876543210", "qualified", "user", null, null, Instant.parse("2026-10-24T12:00:00Z"), 1)

    @Test fun everySelectableStatusAppearsEvenWithZeroLeads() {
        val options = callStatusOptions(emptyList(), emptyList())
        postCallStatuses.forEach { status -> assertTrue(options.contains(CALL_STATUS_PREFIX + status.code to status.name)) }
    }

    @Test fun savedCustomStatusesAreIncludedAndCodesAreDeduplicated() {
        val custom = postCallStatuses.first().copy(id = "custom", code = "CUSTOM_RESULT", name = "Custom result")
        val options = callStatusOptions(listOf(custom, custom.copy(code = "custom_result")), emptyList())
        assertEquals(1, options.count { it.first == CALL_STATUS_PREFIX + "CUSTOM_RESULT" })
    }

    @Test fun outcomesSharingOneLeadStageRemainDistinct() {
        val warm = LeadCallOutcome(lead.id, "WARM", "Warm", lead.updatedAt.toEpochMilli())
        assertTrue(matchesLeadStatus(lead, warm, CALL_STATUS_PREFIX + "WARM"))
        assertFalse(matchesLeadStatus(lead, warm, CALL_STATUS_PREFIX + "INTRO_ATTENDED"))
        assertTrue(matchesLeadStatus(lead, warm, "qualified"))
    }

    @Test fun leadsWithoutCallHistoryCanUseAnExactStatusCode() {
        assertTrue(matchesLeadStatus(lead.copy(stageId = "warm"), null, CALL_STATUS_PREFIX + "WARM"))
        assertFalse(matchesLeadStatus(lead, null, CALL_STATUS_PREFIX + "WARM"))
    }

    @Test fun assignedLeadsStayInTheirOriginalDateRangeAfterUpdates() {
        val date = LocalDate.parse("2026-08-20")
        val original = lead.copy(createdAt = Instant.parse("2026-08-19T18:30:00Z"))
        val zone = ZoneId.of("Asia/Kolkata")
        assertTrue(original.receivedInRange(date, date, zone))
        assertFalse(original.receivedInRange(date.plusDays(1), date.plusDays(1), zone))
        assertEquals(listOf(original), filterLeadsByDate(listOf(original), date, date, zone))
    }
}
