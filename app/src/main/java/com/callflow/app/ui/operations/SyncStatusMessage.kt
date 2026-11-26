package com.callflow.app.ui.operations

import com.callflow.app.core.model.SyncHealth

internal fun syncStatusMessage(syncing: Boolean, pending: Int, failed: Int, conflicts: Int, health: SyncHealth): String = when {
    syncing -> "Syncing…"
    health.lastError != null -> "Sync incomplete · Please retry"
    failed > 0 -> "$failed records need sync retry"
    conflicts > 0 -> "$conflicts conflicts need review"
    pending > 0 -> "$pending changes waiting to sync"
    health.lastSuccessfulAt == null -> "Waiting for first successful sync"
    else -> "Everything is up to date"
}

internal fun syncErrorMessage(error: String): String = when {
    error.contains("HTTP 401", true) -> "Your CRM session has expired. Sign in again to continue syncing."
    error.contains("HTTP 403", true) -> "CRM access was denied. Ask your administrator to check your account permissions."
    error.contains("HTTP 404", true) -> "This CRM endpoint is unavailable. Ask support to check the dashboard connection."
    Regex("HTTP 5\\d\\d", RegexOption.IGNORE_CASE).containsMatchIn(error) -> "The CRM server is temporarily unavailable. Tap SYNC NOW to retry."
    listOf("failed to connect", "timeout", "timed out", "unable to resolve host", "unreachable", "connection reset").any { error.contains(it, ignoreCase = true) } ->
        "Couldn’t reach the CRM. Check your internet connection and tap SYNC NOW. If it continues, try another network."
    else -> "Last error: $error"
}
