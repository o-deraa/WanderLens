package com.deradoesstuff.wanderlens.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backend base-URL resolution.
 *
 * Emulators reach the host at `10.0.2.2`; physical devices use `adb reverse` and therefore
 * `127.0.0.1`. A configured value always wins, so a developer can point at a LAN address.
 */
class AiBackendEndpointsTest {

    @Test
    fun `configured url is tried first`() {
        val candidates = AiBackendEndpoints.candidates("http://192.168.1.10:8000/")
        assertEquals("http://192.168.1.10:8000/", candidates.first())
    }

    @Test
    fun `default candidates cover emulator then device loopback`() {
        val candidates = AiBackendEndpoints.candidates("")
        assertTrue(candidates.contains(AiBackendEndpoints.EMULATOR_HOST_URL))
        assertTrue(candidates.contains(AiBackendEndpoints.DEVICE_LOOPBACK_URL))
        // Emulator host is probed before device loopback so the common case wins.
        assertTrue(
            candidates.indexOf(AiBackendEndpoints.EMULATOR_HOST_URL) <
                candidates.indexOf(AiBackendEndpoints.DEVICE_LOOPBACK_URL),
        )
    }

    @Test
    fun `blank configured url is skipped rather than probed`() {
        val candidates = AiBackendEndpoints.candidates("   ")
        assertFalse(candidates.any { it.isBlank() })
        assertEquals(2, candidates.size)
    }

    @Test
    fun `configured url equal to a default is not duplicated`() {
        val candidates = AiBackendEndpoints.candidates(AiBackendEndpoints.EMULATOR_HOST_URL)
        assertEquals(candidates.size, candidates.distinct().size)
    }

    @Test
    fun `normalize adds scheme and trailing slash`() {
        assertEquals("http://127.0.0.1:8000/", AiBackendEndpoints.normalize("127.0.0.1:8000"))
        assertEquals("http://127.0.0.1:8000/", AiBackendEndpoints.normalize("http://127.0.0.1:8000"))
        assertEquals("http://127.0.0.1:8000/", AiBackendEndpoints.normalize("http://127.0.0.1:8000/"))
        assertEquals("https://example.test/", AiBackendEndpoints.normalize(" https://example.test/ "))
    }

    @Test
    fun `normalize keeps blank input blank`() {
        assertEquals("", AiBackendEndpoints.normalize(""))
        assertEquals("", AiBackendEndpoints.normalize("   "))
    }

    @Test
    fun `loopback hosts are recognised as local`() {
        assertTrue(AiBackendEndpoints.isLocal("http://10.0.2.2:8000/"))
        assertTrue(AiBackendEndpoints.isLocal("http://127.0.0.1:8000/"))
        assertTrue(AiBackendEndpoints.isLocal("localhost:8000"))
        assertFalse(AiBackendEndpoints.isLocal("https://api.example.com/"))
    }

    @Test
    fun `default port matches the documented backend port`() {
        assertEquals(8000, AiBackendEndpoints.DEFAULT_PORT)
        assertTrue(AiBackendEndpoints.EMULATOR_HOST_URL.contains(":8000/"))
        assertTrue(AiBackendEndpoints.DEVICE_LOOPBACK_URL.contains(":8000/"))
    }
}
