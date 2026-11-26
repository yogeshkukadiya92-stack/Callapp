package com.callflow.app.ui.operations

import com.callflow.app.core.model.SyncHealth
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SyncStatusMessageTest {
    private val healthy = SyncHealth(lastSuccessfulAt = Instant.EPOCH)

    @Test fun failedConnectionNeverClaimsUpToDateEvenWithNoPendingChanges() {
        assertEquals("Sync incomplete · Please retry", syncStatusMessage(false, 0, 0, 2, healthy.copy(lastError = "failed to connect")))
    }

    @Test fun conflictsAndRejectedRecordsPreventSuccessStatus() {
        assertEquals("2 conflicts need review", syncStatusMessage(false, 0, 0, 2, healthy))
        assertEquals("1 records need sync retry", syncStatusMessage(false, 0, 1, 0, healthy))
    }

    @Test fun successRequiresCompletedSync() {
        assertEquals("Waiting for first successful sync", syncStatusMessage(false, 0, 0, 0, SyncHealth()))
        assertEquals("Everything is up to date", syncStatusMessage(false, 0, 0, 0, healthy))
    }

    @Test fun connectionErrorsShowRecoveryWithoutInternalAddresses() {
        val message = syncErrorMessage("failed to connect to dashboard.coachforlife.in/13.140.130.27 (port 443) after 10000ms")
        assertFalse(message.contains("13.140"))
        assertEquals("Last error: Server rejected this event", syncErrorMessage("Server rejected this event"))
    }

    @Test fun serverAndSessionFailuresAreNotReportedAsInternetFailures() {
        assertEquals("Your CRM session has expired. Sign in again to continue syncing.", syncErrorMessage("HTTP 401 Unauthorized"))
        assertEquals("The CRM server is temporarily unavailable. Tap SYNC NOW to retry.", syncErrorMessage("HTTP 503 Service Unavailable"))
    }
}
