package com.deradoesstuff.wanderlens.data.auth

import com.deradoesstuff.wanderlens.domain.model.Account
import com.deradoesstuff.wanderlens.domain.model.AuthSession
import com.deradoesstuff.wanderlens.domain.model.AuthTime
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Session restoration, expiry and clearing (P10.1). */
class SessionManagerTest {

    private fun future(seconds: Long = 3600): String =
        Instant.now().plusSeconds(seconds).toString()

    private fun account(id: String = "acct-1", email: String = "a@example.com") =
        Account(id = id, email = email)

    @Test
    fun `stores and restores a session`() {
        val storage = InMemorySessionStorage()
        val manager = SessionManager(storage)
        manager.adopt(AuthSession("token-1", future(), account()))

        val reopened = SessionManager(storage)
        val restored = reopened.restore()

        assertNotNull(restored)
        assertEquals("token-1", restored?.token)
        assertEquals("acct-1", restored?.account?.id)
        assertEquals("a@example.com", restored?.account?.email)
    }

    @Test
    fun `an expired session is not restored`() {
        val storage = InMemorySessionStorage()
        SessionManager(storage).adopt(AuthSession("token-1", future(-60), account()))

        val reopened = SessionManager(storage)

        assertNull(reopened.restore())
        // The stale payload is dropped rather than left to be picked up again.
        assertNull(storage.load())
    }

    @Test
    fun `unparsable expiry counts as expired`() {
        val storage = InMemorySessionStorage()
        SessionManager(storage).adopt(AuthSession("token-1", "not-a-timestamp", account()))

        assertNull(SessionManager(storage).restore())
    }

    @Test
    fun `clear removes memory and storage`() {
        val storage = InMemorySessionStorage()
        val manager = SessionManager(storage)
        manager.adopt(AuthSession("token-1", future(), account()))

        manager.clear()

        assertNull(manager.token)
        assertNull(storage.load())
    }

    @Test
    fun `workspace id is the account uuid never the email`() {
        val manager = SessionManager(InMemorySessionStorage())
        manager.adopt(AuthSession("t", future(), account(id = "uuid-abc", email = "x@y.z")))

        assertEquals("uuid-abc", manager.workspaceId)
    }

    @Test
    fun `expiry comparison uses instants not strings`() {
        val past = Instant.now().minus(1, ChronoUnit.DAYS).toString()
        val soon = Instant.now().plus(1, ChronoUnit.DAYS).toString()

        assertTrue(AuthTime.isPast(past))
        assertFalse(AuthTime.isPast(soon))
        // An unparsable value is treated as expired, never as "valid forever".
        assertTrue(AuthTime.isPast("garbage"))
    }

    @Test
    fun `a corrupt payload is discarded`() {
        val storage = InMemorySessionStorage("not json at all")

        assertNull(SessionManager(storage).restore())
    }
}
