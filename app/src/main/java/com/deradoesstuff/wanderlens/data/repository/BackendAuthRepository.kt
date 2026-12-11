package com.deradoesstuff.wanderlens.data.repository

import com.deradoesstuff.wanderlens.data.api.AuthApi
import com.deradoesstuff.wanderlens.data.api.dto.ApiErrorBodyDto
import com.deradoesstuff.wanderlens.data.api.dto.ApiErrorDetailDto
import com.deradoesstuff.wanderlens.data.api.dto.ChangePasswordRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.LoginRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.RegisterRequestDto
import com.deradoesstuff.wanderlens.data.api.dto.SessionResponseDto
import com.deradoesstuff.wanderlens.data.auth.SessionManager
import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthError
import com.deradoesstuff.wanderlens.domain.model.AuthResult
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import com.deradoesstuff.wanderlens.domain.repository.AuthRepository
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.Response

/** [AuthRepository] plus the local session helpers the app shell needs. */
interface SessionControl {
    val sessionManager: SessionManager
}

/**
 * [AuthRepository] backed by the WanderLens backend (P10.1).
 *
 * Rules that matter here:
 *
 * * **The backend's stable `code` decides the error**, HTTP status only as a fallback.
 *   "Invalid credentials" and "backend unreachable" are genuinely different outcomes: one
 *   means sign in again, the other means the account is probably fine and the network is not.
 * * **A network failure never invalidates a session.** Only an explicit 401 does.
 * * **Cancellation is rethrown.** It is user intent, not a failure to report.
 * * **No credential is logged**, and no raw exception text reaches the UI.
 */
class BackendAuthRepository(
    private val api: AuthApi,
    private val sessions: SessionManager,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AuthRepository, SessionControl {

    override val sessionManager: SessionManager get() = sessions

    override val currentSession: AuthSession? get() = sessions.session.value

    override suspend fun register(email: String, password: String): AuthResult<Account> =
        call { api.register(RegisterRequestDto(email.trim(), password)) }
            .map { wire -> adopt(wire) }

    override suspend fun login(email: String, password: String): AuthResult<Account> =
        call { api.login(LoginRequestDto(email.trim(), password)) }
            .map { wire -> adopt(wire) }

    override suspend fun verifySession(): AuthResult<Account> {
        val session = sessions.session.value
            ?: return AuthResult.Failure(AuthError.Unauthenticated)
        return call { api.me() }.map { wire ->
            val account = Account(
                id = wire.id,
                email = wire.email,
                createdAt = wire.createdAt,
                updatedAt = wire.updatedAt,
            )
            // Refresh the identity the server reports; the token stays the same.
            sessions.adopt(session.copy(account = account))
            account
        }
    }

    /** Revoke the current session. Local state is cleared even if the call fails. */
    override suspend fun logout(): AuthResult<Unit> {
        val result = call { api.logout() }.map { }
        sessions.clear()
        return result
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    ): AuthResult<Account> =
        call { api.changePassword(ChangePasswordRequestDto(currentPassword, newPassword)) }
            .map { wire -> adopt(wire) }

    // ---------------------------------------------------------------- internals

    private fun adopt(wire: SessionResponseDto): Account {
        val account = Account(
            id = wire.user.id,
            email = wire.user.email,
            createdAt = wire.user.createdAt,
            updatedAt = wire.user.updatedAt,
        )
        sessions.adopt(
            AuthSession(token = wire.token, expiresAt = wire.expiresAt, account = account),
        )
        return account
    }

    private suspend fun <T> call(block: suspend () -> Response<T>): AuthResult<T> = try {
        val response = block()
        val body = response.body()
        when {
            response.isSuccessful && body != null -> AuthResult.Success(body)

            response.isSuccessful -> AuthResult.Failure(AuthError.Unknown("Empty response."))

            else -> {
                val error = mapError(response.code(), response.errorBody()?.string())
                // A rejected session is over: drop it so nothing keeps using a dead token.
                if (error is AuthError.Unauthenticated || error is AuthError.SessionExpired) {
                    sessions.clear()
                }
                AuthResult.Failure(error)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnknownHostException) {
        AuthResult.Failure(AuthError.BackendUnavailable)
    } catch (e: ConnectException) {
        AuthResult.Failure(AuthError.BackendUnavailable)
    } catch (e: SocketTimeoutException) {
        AuthResult.Failure(AuthError.BackendUnavailable)
    } catch (e: IOException) {
        AuthResult.Failure(AuthError.BackendUnavailable)
    } catch (e: SerializationException) {
        AuthResult.Failure(AuthError.Unknown("The response could not be read."))
    } catch (e: Exception) {
        AuthResult.Failure(AuthError.Unknown("Something went wrong."))
    }

    /** Map the backend's error envelope. `code` first, status second — never raw text. */
    internal fun mapError(status: Int, errorBody: String?): AuthError {
        val envelope = errorBody?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<ApiErrorBodyDto>(it) }.getOrNull() }
        return when (envelope?.error?.code) {
            "invalid_credentials" -> AuthError.InvalidCredentials
            "email_already_registered" -> AuthError.EmailAlreadyRegistered
            "unauthenticated" -> AuthError.Unauthenticated
            "session_expired" -> AuthError.SessionExpired
            "rate_limited" -> AuthError.RateLimited(envelope.error.retryAfterSeconds())
            "invalid_request" -> AuthError.InvalidInput(
                envelope.error.message.ifBlank { "Check the details and try again." },
            )
            else -> when {
                status == 401 -> AuthError.InvalidCredentials
                status == 409 -> AuthError.EmailAlreadyRegistered
                status == 422 -> AuthError.InvalidInput(
                    envelope?.error?.message?.ifBlank { null } ?: "Check the details.",
                )
                status == 429 -> AuthError.RateLimited(null)
                status >= 500 -> AuthError.BackendUnavailable
                status >= 400 -> AuthError.Unknown("The request was rejected.")
                else -> AuthError.Unknown("Something went wrong.")
            }
        }
    }

    private fun ApiErrorDetailDto.retryAfterSeconds(): Int? =
        (details?.get("retry_after_seconds") as? JsonPrimitive)
            ?.contentOrNull
            ?.toDoubleOrNull()
            ?.toInt()
            ?.takeIf { it > 0 }
}

/** Map a success value, keeping a failure unchanged. */
internal inline fun <T, R> AuthResult<T>.map(transform: (T) -> R): AuthResult<R> = when (this) {
    is AuthResult.Success -> AuthResult.Success(transform(data))
    is AuthResult.Failure -> this
}
