package com.callflow.app.ui.leads

import com.callflow.app.core.model.CallDirection
import com.callflow.app.core.model.CallRecord
import com.callflow.app.core.model.SyncStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportedContactsInRangeTest {
    @Test fun findsHistoricalContactsByCallDayAndShowsOneRowPerNumber() {
        fun call(id: String, phone: String, time: String) = CallRecord(
            id, null, phone, CallDirection.OUTGOING, Instant.parse(time),
            null, null, null, SyncStatus.SYNCED,
        )
        val first = call("first", "+919000000001", "2026-08-31T18:30:00Z")
        val latest = call("latest", "9000000001", "2026-09-30T18:29:59Z")
        val outside = call("outside", "+919000000002", "2026-09-30T18:30:00Z")
        val visible = call("visible", "+919000000003", "2026-09-15T10:00:00Z")
        val result = importedContactsInRange(
            listOf(first, outside, visible, latest), LocalDate.parse("2026-09-01"),
            LocalDate.parse("2026-09-30"), "", setOf("9000000003"), ZoneId.of("Asia/Kolkata"),
        )
        assertEquals(listOf(latest), result)
    }
}
