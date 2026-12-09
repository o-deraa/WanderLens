package com.deradoesstuff.wanderlens.feature.auth

import com.deradoesstuff.wanderlens.data.auth.InMemorySessionStorage
import com.deradoesstuff.wanderlens.data.auth.SessionManager
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthError
import com.deradoesstuff.wanderlens.domain.model.AuthResult
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import com.deradoesstuff.wanderlens.domain.repository.AuthRepository
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred

/**
 * Scriptable [AuthRepository] for JVM tests.
 *
 * [pending] makes a call suspend until [release]: that is how the duplicate-submission test
 * proves a second tap is ignored while a request is still in flight.
 */
class FakeAuthRepository(
    val sessions: SessionManager,
    private val result: AuthResult<Account> = AuthResult.Success(
        Account(id = "acct-1", email = "a@example.com"),
    ),
) : AuthRepository {

    var loginCalls = 0
    var registerCalls = 0
    var logoutCalls = 0
    var changePasswordCalls = 0
    var verifyCalls = 0

    var pending = false

    private val gate = CompletableDeferred<Unit>()

    fun release() {
        if (!gate.isCompleted) gate.complete(Unit)
    }

    override val currentSession: AuthSession? get() = sessions.session.value

    override suspend fun register(email: String, password: String): AuthResult<Account> {
        registerCalls++
        awaitIfPending()
        return adopt(result)
    }

    override suspend fun login(email: String, password: String): AuthResult<Account> {
        loginCalls++
        awaitIfPending()
        return adopt(result)
    }

    override suspend fun verifySession(): AuthResult<Account> {
        verifyCalls++
        awaitIfPending()
        // Mirrors the real repository: a rejected session is dropped, a network failure is not.
        if (result is AuthResult.Failure) {
            val error = result.error
            if (error is AuthError.Unauthenticated || error is AuthError.SessionExpired) {
                sessions.clear()
            }
        }
        return result
    }

    override suspend fun logout(): AuthResult<Unit> {
        logoutCalls++
        sessions.clear()
        return AuthResult.Success(Unit)
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    ): AuthResult<Account> {
        changePasswordCalls++
        awaitIfPending()
        return adopt(result)
    }

    private suspend fun awaitIfPending() {
        if (pending) gate.await()
    }

    private fun adopt(result: AuthResult<Account>): AuthResult<Account> {
        if (result is AuthResult.Success) {
            sessions.adopt(
                AuthSession(
                    token = "token",
                    expiresAt = Instant.now().plusSeconds(3600).toString(),
                    account = result.data,
                ),
            )
        }
        return result
    }

    companion object {
        fun failing(error: AuthError): FakeAuthRepository =
            FakeAuthRepository(
                SessionManager(InMemorySessionStorage()),
                AuthResult.Failure(error),
            )
    }
}
