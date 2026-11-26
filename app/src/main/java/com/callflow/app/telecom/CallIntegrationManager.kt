package com.callflow.app.telecom

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.role.RoleManager
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.callflow.app.core.model.Outcome
import com.callflow.app.core.model.AppError
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

sealed interface CallIntegrationState { data object ManualMode : CallIntegrationState; data object RoleRequired : CallIntegrationState; data object Ready : CallIntegrationState }
data class CallingAccount(val id: String, val label: String, val slotIndex: Int? = null)

interface CallIntegrationManager {
    fun state(): CallIntegrationState
    fun roleRequestIntent(): Intent?
    fun callingAccounts(): List<CallingAccount>
    fun initiateCall(phoneNumber: String, accountId: String? = null): Outcome<Unit>
}

class SafeDialerCallIntegrationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val identityResolver: CallerIdentityResolver,
    private val notifications: CallNotificationManager,
) : CallIntegrationManager {
    override fun state(): CallIntegrationState = CallIntegrationState.Ready
    override fun roleRequestIntent(): Intent? = null
    override fun callingAccounts(): List<CallingAccount> = runCatching {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return@runCatching emptyList()
        }
        val telecom = context.getSystemService(TelecomManager::class.java)
        val subscriptionManager = context.getSystemService(android.telephony.SubscriptionManager::class.java)
        val subscriptions = subscriptionManager?.activeSubscriptionInfoList.orEmpty()
        val accounts = telecom?.callCapablePhoneAccounts.orEmpty()
        if (accounts.isNotEmpty()) {
            accounts.mapIndexed { index, handle ->
                val accountLabel = telecom?.getPhoneAccount(handle)?.label?.toString()?.takeIf(String::isNotBlank)
                val sub = subscriptions.firstOrNull { it.subscriptionId.toString() == handle.id }
                    ?: subscriptions.firstOrNull { it.iccId?.isNotBlank() == true && it.iccId == handle.id }
                    ?: subscriptions.firstOrNull { it.simSlotIndex == index }
                val slot = sub?.simSlotIndex?.plus(1) ?: (index + 1)
                val label = sub?.displayName?.toString()?.takeIf(String::isNotBlank)
                    ?: sub?.carrierName?.toString()?.takeIf(String::isNotBlank)
                    ?: accountLabel
                    ?: "SIM $slot"
                CallingAccount(handle.id, label, slot)
            }
        } else if (subscriptions.isNotEmpty()) {
            subscriptions.map { sub ->
                val slot = sub.simSlotIndex + 1
                val label = sub.displayName?.toString()?.takeIf(String::isNotBlank)
                    ?: sub.carrierName?.toString()?.takeIf(String::isNotBlank)
                    ?: "SIM $slot"
                CallingAccount(sub.subscriptionId.toString(), label, slot)
            }
        } else emptyList()
    }.getOrDefault(emptyList())

    override fun initiateCall(phoneNumber: String, accountId: String?): Outcome<Unit> {
        val number = phoneNumber.filter { it.isDigit() || it == '+' }
        if (number.count(Char::isDigit) < 7) return Outcome.Failure(AppError.Unknown(IllegalArgumentException("Invalid phone number")))
        val uri = Uri.fromParts("tel", number, null)
        return try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java))
                val extras = Bundle()
                if (!accountId.isNullOrBlank()) {
                    val handle = telecom.callCapablePhoneAccounts.firstOrNull { it.id == accountId }
                        ?: return Outcome.Failure(AppError.Unknown(IllegalStateException("Selected SIM is unavailable")))
                    extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
                // Send directly to Android Telecom instead of relying on an
                // OEM activity to route ACTION_CALL to the phone service.
                ActiveCallTracker.setOutgoing(number)
                telecom.placeCall(uri, extras)
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        val identity = identityResolver.resolve(number)
                        notifications.showOutgoingCallerId(identity, number)
                    }
                }
            } else {
                context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Outcome.Success(Unit)
        } catch (error: SecurityException) {
            ActiveCallTracker.clear()
            Outcome.Failure(AppError.PermissionDenied)
        } catch (error: Exception) {
            ActiveCallTracker.clear()
            Outcome.Failure(AppError.Unknown(error))
        }
    }
}
