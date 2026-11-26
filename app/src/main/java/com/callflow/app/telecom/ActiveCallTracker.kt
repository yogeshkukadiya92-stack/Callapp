package com.callflow.app.telecom

/**
 * Tracks recent active and outgoing calls across native dialer invocations
 * to reliably correlate call states with caller identity and contact resolution.
 */
object ActiveCallTracker {
    @Volatile
    private var lastOutgoingPhone: String? = null

    @Volatile
    private var lastOutgoingTimestamp: Long = 0L

    fun setOutgoing(phone: String) {
        lastOutgoingPhone = phone.trim()
        lastOutgoingTimestamp = System.currentTimeMillis()
    }

    fun getLastOutgoingNumberIfRecent(): String? {
        val phone = lastOutgoingPhone
        return if (phone != null && (System.currentTimeMillis() - lastOutgoingTimestamp) < 180_000) {
            phone
        } else null
    }

    fun clear() {
        lastOutgoingPhone = null
        lastOutgoingTimestamp = 0L
    }
}
