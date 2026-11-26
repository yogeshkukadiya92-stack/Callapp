package com.callflow.app.ui.auth

import com.callflow.app.core.model.SessionState
import com.callflow.app.domain.repository.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @Test fun connectionFailuresGiveSpecificRecoveryInstructions() {
        assertTrue(loginErrorMessage(java.net.UnknownHostException()).contains("DNS"))
        assertTrue(loginErrorMessage(javax.net.ssl.SSLHandshakeException("certificate")).contains("date and time"))
        assertTrue(loginErrorMessage(java.net.SocketTimeoutException()).contains("too long"))
        assertTrue(loginErrorMessage(java.net.ConnectException()).contains("reach the dashboard"))
        assertTrue(loginErrorMessage(java.io.IOException()).contains("interrupted"))
    }
    @Test fun successfulLoginAllowsAnotherSignInAfterLogoutWithoutRetainingPassword() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var loginCount = 0
            val repository = object : AuthRepository {
                override val session = MutableStateFlow<SessionState>(SessionState.SignedOut)
                override suspend fun login(identity: String, password: String): Result<Unit> {
                    loginCount++
                    session.value = SessionState.SignedIn(identity, null, com.callflow.app.core.model.DeviceStatus.ACTIVE)
                    return Result.success(Unit)
                }
                override suspend fun logout() { session.value = SessionState.SignedOut }
                override suspend fun refreshDeviceStatus() = Result.success(Unit)
            }
            val viewModel = LoginViewModel(repository)
            viewModel.identity("caller@example.com")
            viewModel.password("test-password")
            viewModel.login()
            advanceUntilIdle()
            repository.logout()
            assertFalse("Sign-in must not remain disabled after signing out", viewModel.state.value.loading)
            assertEquals("", viewModel.state.value.password)
            viewModel.password("another-password")
            viewModel.login()
            advanceUntilIdle()
            assertEquals(2, loginCount)
        } finally { Dispatchers.resetMain() }
    }
}
