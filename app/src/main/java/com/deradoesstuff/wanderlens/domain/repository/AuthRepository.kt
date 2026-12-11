package com.deradoesstuff.wanderlens.domain.repository

import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthResult

/**
 * Account access (P10.1).
 *
 * Deliberately tiny: no cloud sync, no token refresh, no provider selection. The app
 * authenticates against its own backend and stores the token in Keystore-backed storage;
 * everything else about accounts is the backend's business.
 */
interface AuthRepository {

    /** The session held in memory right now, or null when signed out. */
    val currentSession: com.deradoesstuff.wanderlens.domain.model.AuthSession?

    suspend fun register(email: String, password: String): AuthResult<Account>

    suspend fun login(email: String, password: String): AuthResult<Account>

    /**
     * Check the stored session against `/auth/me`.
     *
     * A network failure is reported as [com.deradoesstuff.wanderlens.domain.model.AuthError.BackendUnavailable]
     * and must **not** be treated as an invalid session.
     */
    suspend fun verifySession(): AuthResult<Account>

    suspend fun logout(): AuthResult<Unit>

    suspend fun changePassword(currentPassword: String, newPassword: String): AuthResult<Account>
}
