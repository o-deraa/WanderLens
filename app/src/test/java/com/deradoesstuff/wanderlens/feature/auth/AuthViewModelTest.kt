package com.deradoesstuff.wanderlens.feature.auth

import com.deradoesstuff.wanderlens.data.auth.InMemorySessionStorage
import com.deradoesstuff.wanderlens.data.auth.SessionManager
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthError
import com.deradoesstuff.wanderlens.domain.model.AuthResult
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import com.deradoesstuff.wanderlens.domain.model.AuthState
import com.deradoesstuff.wanderlens.feature.planner.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Login, registration, session restore, 401 handling and offline behaviour (P10.1). */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    @get:Rule
    val dispatcher = MainDispatcherRule()

    private val storage = InMemorySessionStorage()
    private val sessions = SessionManager(storage)
    private val account = Account(id = "acct-1", email = "a@example.com")

    private fun viewModel(repository: FakeAuthRepository) = AuthViewModel(repository)

    // ------------------------------------------------------------- initialization

    @Test
    fun `no stored session settles on unauthenticated`() = runTest {
        val vm = viewModel(FakeAuthRepository(sessions))
        vm.initialize()
        advanceUntilIdle()

        assertEquals(AuthState.Unauthenticated, vm.state.value.state)
    }

    @Test
    fun `a stored session is restored and verified`() = runTest {
        sessions.adopt(AuthSession("token", future(), account))
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)

        vm.initialize()
        advanceUntilIdle()

        assertTrue(vm.state.value.state is AuthState.Authenticated)
        assertEquals(1, repository.verifyCalls)
    }

    @Test
    fun `a restored session is usable while the backend is unreachable`() = runTest {
        sessions.adopt(AuthSession("token", future(), account))
        val repository = FakeAuthRepository(
            sessions,
            AuthResult.Failure(AuthError.BackendUnavailable),
        )
        val vm = viewModel(repository)

        vm.initialize()
        advanceUntilIdle()

        // Offline is not "signed out": the account keeps its own local collection.
        val state = vm.state.value.state
        assertTrue(state is AuthState.Authenticated)
        assertTrue((state as AuthState.Authenticated).offline)
    }

    @Test
    fun `a rejected session requires signing in again and clears the token`() = runTest {
        sessions.adopt(AuthSession("token", future(), account))
        val repository = FakeAuthRepository(
            sessions,
            AuthResult.Failure(AuthError.Unauthenticated),
        )
        val vm = viewModel(repository)

        vm.initialize()
        advanceUntilIdle()

        assertTrue(vm.state.value.state is AuthState.SessionExpired)
        assertNull(sessions.session.value)
    }

    @Test
    fun `initialize runs the verification once`() = runTest {
        sessions.adopt(AuthSession("token", future(), account))
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)

        vm.initialize()
        vm.initialize()
        advanceUntilIdle()

        assertEquals(1, repository.verifyCalls)
    }

    // ---------------------------------------------------------------------- login

    @Test
    fun `login success moves to authenticated`() = runTest {
        val vm = viewModel(FakeAuthRepository(sessions))
        vm.setEmail("a@example.com")
        vm.setPassword("a-long-enough-password")

        vm.login()
        advanceUntilIdle()

        assertTrue(vm.state.value.state is AuthState.Authenticated)
        assertEquals("", vm.state.value.password)
    }

    @Test
    fun `login failure keeps the form and reports a message`() = runTest {
        val repository = FakeAuthRepository(
            sessions,
            AuthResult.Failure(AuthError.InvalidCredentials),
        )
        val vm = viewModel(repository)
        vm.setEmail("a@example.com")
        vm.setPassword("wrong-but-long-password")

        vm.login()
        advanceUntilIdle()

        assertFalse(vm.state.value.isSubmitting)
        assertEquals("The email or password is incorrect.", vm.state.value.error)
        assertTrue(vm.state.value.state is AuthState.Initializing || vm.state.value.state is AuthState.Unauthenticated)
    }

    @Test
    fun `a second tap while a request is in flight is refused`() = runTest {
        val repository = FakeAuthRepository(sessions)
        repository.pending = true
        val vm = viewModel(repository)
        vm.setEmail("a@example.com")
        vm.setPassword("a-long-enough-password")

        vm.login()
        vm.login()
        advanceUntilIdle()
        assertEquals(1, repository.loginCalls)

        repository.release()
        advanceUntilIdle()
        assertEquals(1, repository.loginCalls)
    }

    @Test
    fun `an incomplete form is never submitted`() = runTest {
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)
        vm.setEmail("not-an-email")
        vm.setPassword("x")

        vm.login()
        advanceUntilIdle()

        assertEquals(0, repository.loginCalls)
        assertNotNull(vm.state.value.emailError)
    }

    // ------------------------------------------------------------------- register

    @Test
    fun `registration rejects mismatched confirmation`() = runTest {
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)
        vm.showRegister()
        vm.setEmail("a@example.com")
        vm.setPassword("a-long-enough-password")
        vm.setConfirmPassword("a-different-password")

        vm.register()
        advanceUntilIdle()

        assertEquals(0, repository.registerCalls)
        assertNotNull(vm.state.value.confirmError)
    }

    @Test
    fun `registration enforces the local policy before calling the backend`() = runTest {
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)
        vm.showRegister()
        vm.setEmail("a@example.com")
        vm.setPassword("short")
        vm.setConfirmPassword("short")

        vm.register()
        advanceUntilIdle()

        assertEquals(0, repository.registerCalls)
        assertNotNull(vm.state.value.passwordError)
    }

    @Test
    fun `registration success signs in`() = runTest {
        val vm = viewModel(FakeAuthRepository(sessions))
        vm.showRegister()
        vm.setEmail("a@example.com")
        vm.setPassword("a-long-enough-password")
        vm.setConfirmPassword("a-long-enough-password")

        vm.register()
        advanceUntilIdle()

        assertTrue(vm.state.value.state is AuthState.Authenticated)
    }

    // ---------------------------------------------------------------- rate limits

    @Test
    fun `a rate limit message includes the server's wait`() = runTest {
        val repository = FakeAuthRepository(
            sessions,
            AuthResult.Failure(AuthError.RateLimited(42)),
        )
        val vm = viewModel(repository)
        vm.setEmail("a@example.com")
        vm.setPassword("a-long-enough-password")

        vm.login()
        advanceUntilIdle()

        assertTrue(vm.state.value.error!!.contains("42"))
    }

    // ------------------------------------------------------------ change password

    @Test
    fun `changing the password swaps the session`() = runTest {
        sessions.adopt(AuthSession("old-token", future(), account))
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)
        vm.showChangePassword()
        vm.setCurrentPassword("a-long-enough-password")
        vm.setNewPassword("another-long-password")
        vm.setConfirmNewPassword("another-long-password")

        vm.changePassword()
        advanceUntilIdle()

        assertEquals(1, repository.changePasswordCalls)
        assertEquals("token", sessions.session.value?.token)
        assertNotNull(vm.state.value.notice)
    }

    @Test
    fun `reusing the same password is refused locally`() = runTest {
        val repository = FakeAuthRepository(sessions)
        val vm = viewModel(repository)
        vm.showChangePassword()
        vm.setCurrentPassword("a-long-enough-password")
        vm.setNewPassword("a-long-enough-password")
        vm.setConfirmNewPassword("a-long-enough-password")

        vm.changePassword()
        advanceUntilIdle()

        assertEquals(0, repository.changePasswordCalls)
    }
}

private fun future(seconds: Long = 3600): String =
    Instant.now().plusSeconds(seconds).toString()
