package com.callflow.app

import android.os.Bundle
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.callflow.app.ui.CallFlowApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import com.callflow.app.telecom.CallIntegrationManager
import com.callflow.app.core.model.Outcome
import com.callflow.app.ui.theme.CallFlowTheme
import com.callflow.app.telecom.CallLogImporter
import com.callflow.app.telecom.reconcileCallLogAfterResume
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var callIntegration: CallIntegrationManager
    @Inject lateinit var callLogImporter: CallLogImporter
    @Inject lateinit var postCallCoordinator: com.callflow.app.telecom.PostCallCoordinator
    private var dialNumber by mutableStateOf<String?>(null)
    private var hasResumedOnce = false
    private var callLogReconciliation: Job? = null
    private var callTrackingDisclosureAccepted by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        if (com.callflow.app.data.session.ThemePreferences(this).currentMode == com.callflow.app.data.session.ThemeMode.LIGHT) {
            setTheme(com.callflow.app.R.style.Theme_CallFlow_Light)
        } else {
            setTheme(com.callflow.app.R.style.Theme_CallFlow)
        }
        super.onCreate(savedInstanceState)
        callTrackingDisclosureAccepted = getSharedPreferences("callflow_privacy", MODE_PRIVATE).getBoolean("call_tracking_disclosure_v1", false)
        dialNumber = intent.takeIf { it.action == Intent.ACTION_DIAL }?.data?.schemeSpecificPart.orEmpty().takeIf(String::isNotEmpty)
        handlePostCallIntent(intent)
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.rgb(25, 26, 30)))
        setContent {
            val externalDial = intent.action == Intent.ACTION_DIAL
            if (externalDial) CallFlowTheme { DialEntryScreen(dialNumber.orEmpty(), onCall = callIntegration::initiateCall, onClose = ::finish) } else {
                CallFlowApp()
                if (!callTrackingDisclosureAccepted) CallFlowTheme {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Business call tracking disclosure") },
                        text = { Text("CallFlow uses Phone and Call log access to place business calls with your mobile's native dialer. After a call appears in Android call history, its number, direction, SIM, time and duration sync to your company dashboard. Location is captured only when you start/end a shift or check in to a meeting.") },
                        confirmButton = { Button(onClick = { getSharedPreferences("callflow_privacy", MODE_PRIVATE).edit().putBoolean("call_tracking_disclosure_v1", true).apply(); callTrackingDisclosureAccepted = true }) { Text("I UNDERSTAND · CONTINUE") } },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = ::finish) { Text("EXIT") } },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dialNumber = intent.data?.schemeSpecificPart
        handlePostCallIntent(intent)
    }

    private fun handlePostCallIntent(intent: Intent?) {
        val targetCallId = intent?.getStringExtra("target_call_id")
        if (!targetCallId.isNullOrBlank()) {
            postCallCoordinator.setDirectTarget(targetCallId, intent.getStringExtra("target_lead_id"))
            // A recreated activity must not replay an already handled notification tap.
            intent.removeExtra("target_call_id")
            intent.removeExtra("target_lead_id")
            intent.removeExtra("open_post_call")
        }
    }

    override fun onResume() {
        super.onResume()
        callLogReconciliation?.cancel()
        val retryDelayedCallLog = hasResumedOnce
        hasResumedOnce = true
        // Android may publish a completed call-log row a few seconds after the dialer closes.
        // Retry only for a resumed call flow; the first app launch remains a single light read.
        callLogReconciliation = lifecycleScope.launch {
            reconcileCallLogAfterResume(retryDelayedCallLog) {
                runCatching { callLogImporter.importNewCalls() }
                    .onFailure { android.util.Log.w("CallFlow", "Call history reconciliation will retry", it) }
                    .getOrDefault(0)
            }
        }
    }

    override fun onStop() {
        callLogReconciliation?.cancel()
        callLogReconciliation = null
        super.onStop()
    }
}

@androidx.compose.runtime.Composable
private fun DialEntryScreen(initial: String, onCall: (String) -> Outcome<Unit>, onClose: () -> Unit) {
    var number by androidx.compose.runtime.saveable.rememberSaveable(initial) { mutableStateOf(initial) }
    var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("CallFlow Phone", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(number, { number = it.filter { char -> char.isDigit() || char == '+' || char == ' ' || char == '-' } }, label = { Text("Phone number") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = { if (number.filter(Char::isDigit).length < 7) error = "Enter a valid phone number" else when (onCall(number)) { is Outcome.Success -> onClose(); is Outcome.Failure -> error = "Unable to place this call" } }, modifier = Modifier.fillMaxWidth()) { Text("CALL") }
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("CANCEL") }
    }
}
