package com.deradoesstuff.wanderlens.data.auth

/**
 * Where the session survives a process restart.
 *
 * An interface only so tests can use an in-memory implementation: the production
 * implementation is [TokenVault], which encrypts with a Keystore key.
 */
interface SessionStorage {
    fun load(): String?

    /** False when the value could not be persisted safely (e.g. no usable Keystore). */
    fun store(payload: String): Boolean

    fun clear()
}

/** Non-persistent storage: a restart signs out. Used by tests and previews. */
class InMemorySessionStorage(private var payload: String? = null) : SessionStorage {
    override fun load(): String? = payload

    override fun store(payload: String): Boolean {
        this.payload = payload
        return true
    }

    override fun clear() {
        payload = null
    }
}
