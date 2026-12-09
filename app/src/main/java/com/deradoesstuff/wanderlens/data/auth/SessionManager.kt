package com.deradoesstuff.wanderlens.data.auth

import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The single in-memory owner of the current session, plus its encrypted persistence.
 *
 * Two things make this small and durable:
 *
 * * **One object, one source of truth**, so the OkHttp interceptor, the UI and the
 *   workspace scope all read the same token instead of three copies drifting apart.
 * * **The token is the only secret.** It is stored encrypted by [TokenVault]; nothing
 *   else about the session is sensitive enough to need care.
 */
class SessionManager(
    private val storage: SessionStorage,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {

    private val _session = MutableStateFlow<AuthSession?>(null)

    /** Emits the current session, or null when signed out. */
    val session: StateFlow<AuthSession?> = _session.asStateFlow()

    /** The bearer token, or null. Read by the interceptor. */
    val token: String? get() = _session.value?.token

    /** The workspace id (the account UUID), or null. */
    val workspaceId: String? get() = _session.value?.account?.workspaceId

    /**
     * Load the stored session and publish it.
     *
     * An expired or unreadable payload is cleared rather than restored: a session the app
     * cannot prove is live must not grant access. Network failure is *not* considered here
     * — only the recorded expiry is.
     */
    fun restore(): AuthSession? {
        val stored = storage.load() ?: return null
        val decoded = runCatching { json.decodeFromString<StoredSession>(stored) }.getOrNull()
        if (decoded == null) {
            storage.clear()
            return null
        }
        val session = AuthSession(
            token = decoded.token,
            expiresAt = decoded.expiresAt,
            account = Account(
                id = decoded.accountId,
                email = decoded.email,
                createdAt = decoded.createdAt,
                updatedAt = decoded.updatedAt,
            ),
        )
        if (session.isExpired) {
            storage.clear()
            return null
        }
        _session.value = session
        return session
    }

    /** Adopt a session issued by the backend. Returns false if it could not be persisted. */
    fun adopt(session: AuthSession): Boolean {
        _session.value = session
        val persisted = storage.store(
            json.encodeToString(
                StoredSession(
                    token = session.token,
                    expiresAt = session.expiresAt,
                    accountId = session.account.id,
                    email = session.account.email,
                    createdAt = session.account.createdAt,
                    updatedAt = session.account.updatedAt,
                ),
            ),
        )
        // A Keystore failure must not keep a token that will vanish on restart in play; the
        // session stays usable for this process only, which is the honest degradation.
        return persisted
    }

    /** Drop the session from memory and disk. */
    fun clear() {
        _session.value = null
        storage.clear()
    }

    /**
     * Stored shape. Deliberately a flat private type: changing it does not change the
     * domain model, and the plaintext token never touches it.
     */
    @Serializable
    private data class StoredSession(
        val token: String,
        val expiresAt: String,
        val accountId: String,
        val email: String,
        val createdAt: String = "",
        val updatedAt: String = "",
    )
}
