package com.callflow.app.ui.auth

import com.callflow.app.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LoginScreen(viewModel: LoginViewModel = hiltViewModel(), workspaceViewModel: WorkspaceConfigViewModel = hiltViewModel()) {
    var showSignup by rememberSaveable { mutableStateOf(false) }
    if (showSignup) {
        SignupScreen(onBack = { showSignup = false }, onCreated = { email ->
            viewModel.identity(email); viewModel.password(""); showSignup = false
        })
        return
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var passwordVisible by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    var showPasswordReset by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 32.dp), verticalArrangement = Arrangement.Center) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(64.dp)) { Icon(Icons.Outlined.Call, "CallFlow", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp)) }
        Text("Welcome to CallFlow", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text("Sign in to your business calling workspace", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(32.dp))
        DashboardSelector(enabled = !state.loading, onChanged = { viewModel.identity(""); viewModel.password(""); focusManager.clearFocus() }, viewModel = workspaceViewModel)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(state.identity, viewModel::identity, label = { Text("Mobile number or email") }, singleLine = true, enabled = !state.loading, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(state.password, viewModel::password, label = { Text("Password") }, singleLine = true, visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { IconButton(onClick = { passwordVisible = !passwordVisible }) { Icon(if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (passwordVisible) "Hide password" else "Show password") } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus(); viewModel.login() }), enabled = !state.loading, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth())
        TextButton(
            onClick = { focusManager.clearFocus(); showPasswordReset = true },
            enabled = !state.loading,
            modifier = Modifier.align(Alignment.End),
        ) { Text("Forgot password?") }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = viewModel::login, enabled = !state.loading, modifier = Modifier.fillMaxWidth().height(56.dp)) { if (state.loading) CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("SIGN IN") }
        TextButton(onClick = { viewModel.password(""); showSignup = true }, enabled = !state.loading && !BuildConfig.USE_FAKE_BACKEND, modifier = Modifier.fillMaxWidth()) { Text("New here? Create your own workspace") }
        Text(
            if (BuildConfig.USE_FAKE_BACKEND) "Demo mode: use any email/mobile and password."
            else "Connected to ${workspaceViewModel.workspace?.title ?: "your CRM"}. Sign in with your workspace or dashboard account.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 18.dp),
        )
        WorkspaceSupport(allowConfiguration = !state.loading, viewModel = workspaceViewModel, onConnectionChanged = { viewModel.identity(""); viewModel.password("") })
    }
    if (showPasswordReset) {
        PasswordResetDialog(
            identity = state.identity,
            workspace = workspaceViewModel.workspace?.title ?: "configured CRM",
            onDismiss = { showPasswordReset = false },
        )
    }
}

@Composable
private fun PasswordResetDialog(identity: String, workspace: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var account by rememberSaveable { mutableStateOf(identity) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset password") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Enter the mobile number or email for your $workspace account. Send a request to support; your administrator will verify your identity and help reset your password.")
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it; error = null },
                    label = { Text("Mobile number or email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Do not include your password. Opening email does not send the request automatically.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (account.isBlank()) {
                    error = "Enter your account mobile number or email."
                } else {
                    val subject = "CallFlow password reset request"
                    val body = "Please help reset my CallFlow password.\n\nDashboard: $workspace\nAccount mobile/email: ${account.trim()}\n\nPlease verify my identity before resetting access."
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(
                        "mailto:Yogeshkukadiya92@gmail.com?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
                    ))
                    runCatching { context.startActivity(intent) }
                        .onSuccess { onDismiss() }
                        .onFailure { error = "No email app available. Contact your dashboard administrator or email Yogeshkukadiya92@gmail.com to request a password reset." }
                }
            }) { Text("OPEN EMAIL REQUEST") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL") } },
    )
}
