package com.callflow.app.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.callflow.app.sync.SyncWorker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Listens for phone state changes from the native Android telephony manager.
 * - On RINGING: Resolves caller identity (CRM Lead or Device Contact) and displays an incoming caller ID heads-up banner.
 * - On OFFHOOK: Dismisses ringing caller ID.
 * - On IDLE (Call Ended): Immediately imports the completed call from Android CallLog, displays the compulsory post-call note notification, and enqueues sync.
 */
@AndroidEntryPoint
class CallStateReceiver : BroadcastReceiver() {
    @Inject lateinit var callLogImporter: CallLogImporter
    @Inject lateinit var identityResolver: CallerIdentityResolver
    @Inject lateinit var notifications: CallNotificationManager

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_NEW_OUTGOING_CALL) {
            @Suppress("DEPRECATION")
            val number = intent.getStringExtra(Intent.EXTRA_PHONE_NUMBER)
            if (!number.isNullOrBlank()) {
                ActiveCallTracker.setOutgoing(number)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val identity = identityResolver.resolve(number)
                        notifications.showOutgoingCallerId(identity, number)
                    } catch (e: Exception) {
                        android.util.Log.e("CallStateReceiver", "Error resolving outgoing caller", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        val incomingNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
            ?: intent.extras?.getString(TelephonyManager.EXTRA_INCOMING_NUMBER)

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (!incomingNumber.isNullOrBlank()) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val identity = identityResolver.resolve(incomingNumber)
                            notifications.showIncomingCallerId(identity, incomingNumber)
                        } catch (e: Exception) {
                            android.util.Log.e("CallStateReceiver", "Error resolving incoming caller", e)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                val number = incomingNumber?.takeIf(String::isNotBlank)
                    ?: ActiveCallTracker.getLastOutgoingNumberIfRecent()
                if (!number.isNullOrBlank()) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val identity = identityResolver.resolve(number)
                            notifications.showConnectedCallerId(identity, number)
                        } catch (e: Exception) {
                            android.util.Log.e("CallStateReceiver", "Error resolving connected caller", e)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                notifications.cancel()
                ActiveCallTracker.clear()
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // Allow Android native dialer to flush the call log entry
                        delay(1000)
                        var imported = callLogImporter.importNewCalls()
                        if (imported == 0) {
                            delay(1500)
                            imported = callLogImporter.importNewCalls()
                        }
                        SyncWorker.syncNow(context)
                    } catch (e: Exception) {
                        android.util.Log.e("CallStateReceiver", "Error importing call on idle", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
