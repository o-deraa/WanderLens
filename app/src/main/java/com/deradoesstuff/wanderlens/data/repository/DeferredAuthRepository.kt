package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.core.navigation.AppSession
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthError
import com.deradoesstuff.wanderlens.domain.model.AuthResult
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import com.deradoesstuff.wanderlens.domain.repository.AuthRepository

/**
 * Forwards to the real repository once a backend base URL has been resolved (P10.1).
 *
 * It exists because the ViewModel is built before the first network probe finishes. Before
 * that, every call reports [AuthError.BackendUnavailable] — which is the truth, and which
 * the ViewModel already treats as "keep the local session, do not sign out".
 */
class DeferredAuthRepository(private val session: AppSession) : AuthRepository {

    private val delegate: AuthRepository?
        get() = session.repositoryOrNull()

    override val currentSession: AuthSession? get() = session.sessionManager.session.value

    override suspend fun register(email: String, password: String): AuthResult<Account> =
        repository().register(email, password)

    override suspend fun login(email: String, password: String): AuthResult<Account> =
        repository().login(email, password)

    override suspend fun verifySession(): AuthResult<Account> = repository().verifySession()

    override suspend fun logout(): AuthResult<Unit> = repository().logout()

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    ): AuthResult<Account> = repository().changePassword(currentPassword, newPassword)

    /** Resolve the backend now, or fail honestly. */
    private suspend fun repository(): AuthRepository =
        delegate ?: session.connect() ?: UnavailableAuthRepository
}

/** The backend is unreachable. Never a false success, never a fabricated account. */
private object UnavailableAuthRepository : AuthRepository {

    override val currentSession: AuthSession? get() = null

    override suspend fun register(email: String, password: String): AuthResult<Account> = down()

    override suspend fun login(email: String, password: String): AuthResult<Account> = down()

    override suspend fun verifySession(): AuthResult<Account> = down()

    override suspend fun logout(): AuthResult<Unit> = AuthResult.Failure(AuthError.BackendUnavailable)

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    ): AuthResult<Account> = down()

    private fun down(): AuthResult<Nothing> =
        AuthResult.Failure(AuthError.BackendUnavailable)
}
