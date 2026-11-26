package com.callflow.app.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.callflow.app.domain.repository.CallRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class TelecomActionReceiver : BroadcastReceiver() {
    @Inject lateinit var controller: CallUiController
    @Inject lateinit var callRepository: CallRepository
    @Inject lateinit var postCall: PostCallCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ANSWER -> controller.answer()
            ACTION_DECLINE -> controller.reject()
            ACTION_HANG_UP -> controller.disconnect()
            ACTION_SAVE_QUICK_NOTE -> {
                val remoteInput = RemoteInput.getResultsFromIntent(intent)
                val noteText = remoteInput?.getCharSequence(KEY_QUICK_NOTE)?.toString()?.trim()
                val callId = intent.getStringExtra("extra_call_id")
                val leadId = intent.getStringExtra("extra_lead_id")
                if (!callId.isNullOrBlank() && !noteText.isNullOrBlank()) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            callRepository.addCallNote(callId, leadId, noteText)
                            postCall.complete(callId)
                            com.callflow.app.sync.SyncWorker.syncNow(context)
                        } catch (e: Exception) {
                            android.util.Log.e("TelecomActionReceiver", "Failed to save quick note", e)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.callflow.app.telecom.ANSWER"
        const val ACTION_DECLINE = "com.callflow.app.telecom.DECLINE"
        const val ACTION_HANG_UP = "com.callflow.app.telecom.HANG_UP"
        const val ACTION_SAVE_QUICK_NOTE = "com.callflow.app.telecom.SAVE_QUICK_NOTE"
        const val KEY_QUICK_NOTE = "key_quick_note"
    }
}
