package com.callflow.app.ui.auth

import com.callflow.app.core.model.SessionState
import com.callflow.app.domain.repository.AuthRepository
import com.callflow.app.domain.repository.SignupResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignupViewModelTest {
    private val valid = SignupUiState(name = "Test User", workspaceName = "My Work", email = "user@example.com", password = "password123", confirmation = "password123")
    @Test fun rejectsInvalidFields() {
        assertNull(signupValidation(valid))
        assertNotNull(signupValidation(valid.copy(email = "bad-email")))
        assertNotNull(signupValidation(valid.copy(confirmation = "different")))
        assertNotNull(signupValidation(valid.copy(password = "        ", confirmation = "        ")))
        assertNotNull(signupValidation(valid.copy(workspaceName = " ")))
    }
    @Test fun preventsDoubleSubmitClearsSecretsAndSignsIn() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val response = CompletableDeferred<Result<SignupResult>>()
            var count = 0
            val repo = object : AuthRepository {
                override val session = MutableStateFlow<SessionState>(SessionState.SignedOut)
                override suspend fun login(identity: String, password: String): Result<Unit> { session.value = SessionState.SignedIn(identity, null, com.callflow.app.core.model.DeviceStatus.ACTIVE); return Result.success(Unit) }
                override suspend fun signup(name: String, workspaceName: String, email: String, password: String): Result<SignupResult> { count++; return response.await() }
                override suspend fun logout() {}
                override suspend fun refreshDeviceStatus() = Result.success(Unit)
            }
            val vm = SignupViewModel(repo)
            vm.edit { valid }
            vm.signup(); vm.signup(); runCurrent()
            assertEquals(1, count)
            assertTrue(vm.state.value.loading)
            response.complete(Result.success(SignupResult.READY)); advanceUntilIdle()
            assertTrue(vm.state.value.created)
            assertEquals("", vm.state.value.password)
            assertEquals("", vm.state.value.confirmation)
            assertTrue(repo.session.value is SessionState.SignedIn)
            vm.reset(); assertEquals(SignupUiState(), vm.state.value)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun failedSignupAllowsRetryWithoutReportingSuccess() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var count = 0
            val repo = object : AuthRepository {
                override val session = MutableStateFlow<SessionState>(SessionState.SignedOut)
                override suspend fun login(identity: String, password: String) = Result.success(Unit)
                override suspend fun signup(name: String, workspaceName: String, email: String, password: String): Result<SignupResult> {
                    count++
                    return if (count == 1) Result.failure(java.io.IOException()) else Result.success(SignupResult.READY)
                }
                override suspend fun logout() {}
                override suspend fun refreshDeviceStatus() = Result.success(Unit)
            }
            val vm = SignupViewModel(repo)
            vm.edit { valid }; vm.signup(); advanceUntilIdle()
            assertFalse(vm.state.value.created)
            assertFalse(vm.state.value.loading)
            assertNotNull(vm.state.value.error)
            vm.signup(); advanceUntilIdle()
            assertTrue(vm.state.value.created)
            assertEquals(2, count)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun emailConfirmationDoesNotAttemptLogin() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var loginCount = 0
            val repo = object : AuthRepository {
                override val session = MutableStateFlow<SessionState>(SessionState.SignedOut)
                override suspend fun login(identity: String, password: String): Result<Unit> { loginCount++; return Result.success(Unit) }
                override suspend fun signup(name: String, workspaceName: String, email: String, password: String) = Result.success(SignupResult.EMAIL_CONFIRMATION_REQUIRED)
                override suspend fun logout() {}
                override suspend fun refreshDeviceStatus() = Result.success(Unit)
            }
            val vm = SignupViewModel(repo)
            vm.edit { valid }; vm.signup(); advanceUntilIdle()
            assertTrue(vm.state.value.confirmationRequired)
            assertFalse(vm.state.value.signedIn)
            assertEquals(0, loginCount)
            assertEquals("", vm.state.value.password)
            assertEquals("", vm.state.value.confirmation)
        } finally { Dispatchers.resetMain() }
    }

}
