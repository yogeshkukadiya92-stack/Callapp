package com.callflow.app.ui.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.callflow.app.ui.theme.PremiumCard

internal val requiredCallPermissions = linkedMapOf(
    Manifest.permission.CALL_PHONE to "Phone calls",
    Manifest.permission.READ_CALL_LOG to "Call history",
    Manifest.permission.READ_PHONE_STATE to "Phone state / SIM identification",
)

internal fun missingCallPermissions(context: Context): List<String> = requiredCallPermissions.keys.filter {
    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Reminds on each new screen/foreground visit, without looping Android's permission dialog. */
@Composable
fun CallPermissionAccess(
    reminderKey: String? = null,
    showSettingsCard: Boolean = false,
    onAccessGranted: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val requested = remember { context.getSharedPreferences("call-permission-requests", Context.MODE_PRIVATE) }
    var missing by remember { mutableStateOf(missingCallPermissions(context)) }
    var showReminder by remember { mutableStateOf(false) }
    var requestInFlight by remember { mutableStateOf(false) }
    val onGranted by rememberUpdatedState(onAccessGranted)

    fun refresh(remind: Boolean) {
        val wasMissing = missing.isNotEmpty()
        missing = missingCallPermissions(context)
        if (missing.isEmpty()) {
            showReminder = false
            if (wasMissing) onGranted()
        } else if (remind && !requestInFlight && !showSettingsCard) showReminder = true
    }

    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        requestInFlight = false
        refresh(true)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        requestInFlight = false
        refresh(true)
    }
    fun openSettings() {
        showReminder = false
        requestInFlight = true
        settingsLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
    fun requestAccess() {
        val current = missingCallPermissions(context)
        val activity = context.activity()
        if (current.isEmpty()) { refresh(false); return }
        val blocked = current.any { requested.getBoolean(it, false) && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        if (blocked) { openSettings(); return }
        requested.edit().apply { current.forEach { putBoolean(it, true) } }.apply()
        showReminder = false
        requestInFlight = true
        permissionLauncher.launch(current.toTypedArray())
    }

    DisposableEffect(lifecycle, showSettingsCard) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh(true)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(reminderKey) { refresh(reminderKey != null) }

    if (showReminder && missing.isNotEmpty()) AlertDialog(
        onDismissRequest = { showReminder = false },
        title = { Text("Allow call permissions") },
        text = { Text("Calls may not appear until you allow: ${missing.joinToString { requiredCallPermissions.getValue(it) }}. Allow access to read completed SIM calls and update your call history. If Android no longer asks, enable these permissions in App settings.") },
        confirmButton = { TextButton(onClick = ::requestAccess) { Text("ALLOW PERMISSIONS") } },
        dismissButton = { TextButton(onClick = { showReminder = false }) { Text("NOT NOW") } },
    )
    if (showSettingsCard) PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Call permissions", style = MaterialTheme.typography.titleMedium)
            requiredCallPermissions.forEach { (permission, label) ->
                Text("$label: ${if (permission in missing) "Not allowed" else "Allowed"}")
            }
            Text("Allow Phone, Call history and Phone state so completed SIM calls can appear in CallFlow.")
            if (missing.isNotEmpty()) Button(onClick = ::requestAccess) { Text("ALLOW CALL PERMISSIONS") }
            OutlinedButton(onClick = ::openSettings) { Text("OPEN APP PERMISSIONS") }
        }
    }
}
