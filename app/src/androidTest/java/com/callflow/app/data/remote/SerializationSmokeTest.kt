package com.callflow.app.data.remote

import com.squareup.moshi.Moshi
import org.junit.Assert.*
import org.junit.Test

/** Verifies generated adapters parse and encode API payloads without Kotlin reflection. */
class SerializationSmokeTest {
    @Test fun loginAndSyncAdaptersWorkWithoutKotlinReflection() {
        val moshi = Moshi.Builder().build()
        val token = moshi.adapter(TokenResponse::class.java).fromJson("""{"accessToken":"test","refreshToken":"refresh","expiresAt":"2026-12-01T00:00:00Z"}""")!!
        assertEquals("test", token.accessToken)
        val delta = moshi.adapter(DeltaSyncResponse::class.java).fromJson("""{"nextCursor":"next","serverTimestamp":"2026-10-24T00:00:00Z","notes":[{"id":"n","leadId":"lead-1","callId":"c","body":"Test note","createdAt":1,"createdBy":"u","deviceId":"d"}]}""")!!
        assertEquals("Test note", delta.notes.single().body)
        assertTrue(delta.leads.isEmpty())
        val request = BatchSyncRequest("device", null, listOf(SyncEventDto("e", "NOTE", "n", "CREATE", mapOf("raw" to "{}"))))
        val json = moshi.adapter(BatchSyncRequest::class.java).toJson(request)
        assertTrue(json.contains("\"deviceId\":\"device\""))
        assertTrue(json.contains("\"entityType\":\"NOTE\""))
    }
}
