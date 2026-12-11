package com.deradoesstuff.wanderlens.domain.model

/**
 * Local account identity (P10.1).
 *
 * [id] is the backend's immutable UUID and is what scopes local storage. It is never
 * derived from the email, so changing an email cannot orphan someone's trips.
 */
data class Account(
    val id: String,
    val email: String,
    val createdAt: String = "",
    val updatedAt: String = "",
) {
    /** Directory name for this account's database, DataStore and avatar. */
    val workspaceId: String get() = id
}

/** A session as the app holds it. The token lives only in Keystore-backed storage. */
data class AuthSession(
    val token: String,
    val expiresAt: String,
    val account: Account,
) {
    val isExpired: Boolean get() = AuthTime.isPast(expiresAt)
}

/** Typed authentication result, mirroring [AiResult] so the UI handles both the same way. */
sealed interface AuthResult<out T> {
    data class Success<out T>(val data: T) : AuthResult<T>
    data class Failure(val error: AuthError) : AuthResult<Nothing>
}

/** Typed authentication failures, mapped from the backend's stable `code` first. */
sealed interface AuthError {
    /** Same message for a wrong password and an unknown email. */
    data object InvalidCredentials : AuthError

    /** The address is already registered. */
    data object EmailAlreadyRegistered : AuthError

    /** The password broke the policy (too short, too common, too long). */
    data class InvalidInput(val message: String) : AuthError

    /** No session, or the token was revoked server-side. Sign in again. */
    data object Unauthenticated : AuthError

    /** The session passed its expiry (or the backend said so). Sign in again. */
    data object SessionExpired : AuthError

    /** Too many attempts. [retryAfterSeconds] is the server's own window. */
    data class RateLimited(val retryAfterSeconds: Int?) : AuthError

    /** The backend could not be reached. This is **not** evidence the session is invalid. */
    data object BackendUnavailable : AuthError

    /** Anything else, already reduced to a safe message. */
    data class Unknown(val message: String) : AuthError
}

/** User-facing wording. Deliberately never repeats raw exception text. */
fun AuthError.userFacingMessage(): String = when (this) {
    AuthError.InvalidCredentials -> "The email or password is incorrect."
    AuthError.EmailAlreadyRegistered -> "An account already exists for that email."
    is AuthError.InvalidInput -> message
    AuthError.Unauthenticated -> "Sign in to continue."
    AuthError.SessionExpired -> "Your session has ended. Sign in again."
    is AuthError.RateLimited -> retryAfterSeconds?.let {
        "Too many attempts. Try again in ${it.coerceAtLeast(1)} seconds."
    } ?: "Too many attempts. Wait a moment and try again."
    AuthError.BackendUnavailable ->
        "Cannot reach the WanderLens backend. Check that it is running."
    is AuthError.Unknown -> message
}

/** The signed-in state the UI reacts to. */
sealed interface AuthState {
    /** Reading the stored session. Nothing is shown that would flicker. */
    data object Initializing : AuthState

    data object Unauthenticated : AuthState

    /**
     * A session that has been, or could not yet be, verified.
     *
     * [offline] means `/auth/me` was unreachable: the account keeps access to its own
     * local collection. Server-side revocation cannot be checked offline — that limit is
     * a documented property, not a bug.
     */
    data class Authenticated(val account: Account, val offline: Boolean = false) : AuthState

    /** The stored session is over. Sign in again; local data is intact. */
    data class SessionExpired(val message: String) : AuthState
}
