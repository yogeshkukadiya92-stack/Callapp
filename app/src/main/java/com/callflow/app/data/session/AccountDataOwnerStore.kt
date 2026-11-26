package com.callflow.app.data.session

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Backed up separately from credentials, so a fresh login can safely retain restored data. */
@Singleton
class AccountDataOwnerStore @Inject constructor(@ApplicationContext context: Context) {
    val dataLock = kotlinx.coroutines.sync.Mutex()
    private val preferences = context.getSharedPreferences("callflow_data_owner", Context.MODE_PRIVATE)
    fun current(): String? = preferences.getString("owner", null)
    fun set(owner: String) { check(preferences.edit().putString("owner", owner).commit()) { "Could not save account data ownership" } }
    fun initializeFromSession(session: StoredSession?) {
        if (current() == null && session != null) runCatching { key(session) }.getOrNull()?.let(::set)
    }
    private fun legacyTokenIdentity(token: String): String? = runCatching {
        // Older stored sessions lacked mobile/account fields. Their issued token still identifies the user.
        val parts = token.split('.')
        val payload = if (parts.size == 3) parts[1] else parts.first()
        val claims = org.json.JSONObject(String(java.util.Base64.getUrlDecoder().decode(payload), Charsets.UTF_8))
        val user = claims.optString("userId").takeIf(String::isNotBlank) ?: return@runCatching null
        "user:${claims.optString("tenantId")}:$user"
    }.getOrNull()

    fun key(session: StoredSession, loginIdentity: String? = null): String {
        val tokenIdentity = legacyTokenIdentity(session.accessToken)
        val identity = tokenIdentity ?: session.employeePhone?.filter(Char::isDigit)?.takeIf(String::isNotBlank)?.let { "phone:$it" }
            ?: loginIdentity?.trim()?.lowercase()?.takeIf(String::isNotBlank)?.let { "login:$it" }
            ?: error("Sign in again before backing up your data")
        val scope = if (tokenIdentity != null) identity else "${session.accountId.orEmpty()}|$identity"
        val value = "${com.callflow.app.BuildConfig.API_BASE_URL}|$scope"
        return MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
