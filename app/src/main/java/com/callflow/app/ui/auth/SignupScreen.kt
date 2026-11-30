package com.callflow.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel

@Composable
fun SignupScreen(onBack: () -> Unit, onCreated: (String) -> Unit, viewModel: SignupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.signedIn) {
        if (state.signedIn) { val email = state.email; viewModel.reset(); onCreated(email) }
    }
    BackHandler { if (!state.loading) { viewModel.reset(); onBack() } }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (state.confirmationRequired) "Check your email" else if (state.created) "Your workspace is ready" else "Create your account", style = MaterialTheme.typography.headlineLarge)
        if (state.created) {
            Text(if (state.confirmationRequired) "Open the confirmation link sent to ${state.email}, then sign in to start using your workspace." else state.error ?: "Account created for ${state.email}. Sign in to start using your personal workspace.")
            Button(onClick = { val email = state.email; viewModel.reset(); onCreated(email) }, modifier = Modifier.fillMaxWidth()) { Text("CONTINUE TO SIGN IN") }
        } else {
            Text("Keep your leads, calls and follow-ups in your own workspace.")
            OutlinedTextField(state.name, { value -> viewModel.edit { it.copy(name = value) } }, label = { Text("Your name") }, singleLine = true, enabled = !state.loading, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(state.workspaceName, { value -> viewModel.edit { it.copy(workspaceName = value) } }, label = { Text("Workspace name") }, singleLine = true, enabled = !state.loading, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(state.email, { value -> viewModel.edit { it.copy(email = value) } }, label = { Text("Email") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true, enabled = !state.loading, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(state.password, { value -> viewModel.edit { it.copy(password = value) } }, label = { Text("Password") }, supportingText = { Text("8–128 characters") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, enabled = !state.loading, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(state.confirmation, { value -> viewModel.edit { it.copy(confirmation = value) } }, label = { Text("Confirm password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, enabled = !state.loading, modifier = Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = viewModel::signup, enabled = !state.loading, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                if (state.loading) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp) else Text("CREATE ACCOUNT")
            }
            TextButton(onClick = { viewModel.reset(); onBack() }, enabled = !state.loading) { Text("Already have an account? Sign in") }
            WorkspaceSupport()
        }
    }
}
