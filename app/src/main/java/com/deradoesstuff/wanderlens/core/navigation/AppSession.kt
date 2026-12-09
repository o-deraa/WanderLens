package com.deradoesstuff.wanderlens.core.navigation

import android.content.Context
import com.deradoesstuff.wanderlens.BuildConfig
import com.deradoesstuff.wanderlens.data.api.AuthClientFactory
import com.deradoesstuff.wanderlens.data.auth.SessionManager
import com.deradoesstuff.wanderlens.data.auth.TokenVault
import com.deradoesstuff.wanderlens.data.local.Workspace
import com.deradoesstuff.wanderlens.data.repository.BackendAuthRepository
import com.deradoesstuff.wanderlens.domain.model.AuthState
import com.deradoesstuff.wanderlens.domain.repository.AuthRepository

/**
 * One place that owns the session and the workspace (P10.1).
 *
 * The whole app shell reads from here instead of constructing its own session, so the
 * OkHttp interceptor, the workspace-scoped repositories and the UI can never disagree
 * about which account is active.
 *
 * Base URL resolution: the backend address is discovered once (emulator host, device
 * loopback, or a configured value) using the same probe the AI client uses, so a physical
 * device over `adb reverse` works without extra configuration.
 */
class AppSession private constructor(context: Context) {

    private val appContext = context.applicationContext

    /** Keystore-backed token storage; never a database, never a plain file. */
    private val vault = TokenVault(appContext)

    val sessionManager = SessionManager(vault).also { it.restore() }

    init {
        // One hook makes every AI request carry the session token, including the ones made
        // by repositories built before this object existed.
        com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory.tokenProvider = {
            sessionManager.token
        }
    }

    /** Lazily bound once a reachable backend URL is known. */
    @Volatile
    private var repository: AuthRepository? = null

    /** The workspace currently open. Guest until an account signs in. */
    @Volatile
    var workspace: Workspace = Workspace.GUEST
        private set

    /** Base URL that answered, or null while offline. */
    @Volatile
    var baseUrl: String? = null
        private set

    /**
     * Resolve the backend and build the auth repository.
     *
     * Called on an IO dispatcher; returns null when no backend answers, which is a normal
     * offline state rather than an error.
     */
    suspend fun connect(): AuthRepository? {
        repository?.let { return it }
        val url = resolveBaseUrl() ?: return null
        baseUrl = url
        return BackendAuthRepository(
            api = AuthClientFactory.create(url) { sessionManager.token },
            sessions = sessionManager,
        ).also { repository = it }
    }

    /** The repository, if a backend has already answered. */
    fun repositoryOrNull(): AuthRepository? = repository

    private suspend fun resolveBaseUrl(): String? {
        val configured = BuildConfig.AI_BACKEND_BASE_URL
        // A configured URL always wins; otherwise probe the two loopback aliases.
        val candidates = com.deradoesstuff.wanderlens.data.api.AiBackendEndpoints
            .candidates(configured)
        for (candidate in candidates) {
            if (probe(candidate)) return candidate
        }
        return null
    }

    /** `/health` is public, so this proves reachability without needing a token. */
    private suspend fun probe(url: String): Boolean = try {
        com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory
            .create(url, com.deradoesstuff.wanderlens.data.api.AiBackendClientFactory.probeClient())
            .health()
            .isSuccessful
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Point the workspace at the account the session now belongs to. */
    fun bindWorkspace(state: AuthState) {
        workspace = when (state) {
            is AuthState.Authenticated -> Workspace.of(state.account.workspaceId)
            else -> Workspace.GUEST
        }
    }

    /** Explicit guest entry: the legacy P9 workspace, untouched. */
    fun useGuestWorkspace() {
        workspace = Workspace.GUEST
    }

    companion object {
        @Volatile
        private var instance: AppSession? = null

        fun get(context: Context): AppSession =
            instance ?: synchronized(this) {
                instance ?: AppSession(context).also { instance = it }
            }
    }
}
