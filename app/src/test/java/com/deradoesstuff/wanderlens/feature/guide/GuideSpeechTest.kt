package com.deradoesstuff.wanderlens.feature.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Narration planning (P7.3).
 *
 * The engine cannot take arbitrarily long text, so the splitting and stepping rules are
 * pinned here rather than discovered on a device.
 */
class GuideSpeechTest {

    @Test
    fun `blank text produces nothing to speak`() {
        assertTrue(GuideSpeech.chunksFor("").isEmpty())
        assertTrue(GuideSpeech.chunksFor("   \n ").isEmpty())
    }

    @Test
    fun `short text is one chunk`() {
        assertEquals(listOf("Hello there."), GuideSpeech.chunksFor("Hello there."))
    }

    @Test
    fun `long text splits at sentence boundaries under the limit`() {
        val sentence = "This is a sentence about the place. "
        val text = sentence.repeat(40)
        val chunks = GuideSpeech.chunksFor(text, limit = 200)

        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue("chunk too long: ${it.length}", it.length <= 200) }
        // No chunk starts mid-sentence, so every chunk ends with a terminator.
        chunks.dropLast(1).forEach { assertTrue(it.trim().endsWith(".")) }
        // Nothing is lost: the words survive concatenation.
        assertEquals(text.trim().replace(" ", ""), chunks.joinToString("").replace(" ", ""))
    }

    @Test
    fun `a sentence longer than the limit is hard wrapped, not dropped`() {
        val text = "a".repeat(50)
        val chunks = GuideSpeech.chunksFor(text, limit = 20)
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun `playlist drops sections with no text`() {
        val playlist = NarrationPlaylist(
            listOf(
                NarrationSectionText("A", "First."),
                NarrationSectionText("Empty", "  "),
                NarrationSectionText("B", "Second."),
            )
        )
        assertEquals(2, playlist.size)
        assertEquals("First.", playlist.current?.text)
    }

    @Test
    fun `next and previous walk the sections and stop at the ends`() {
        val playlist = NarrationPlaylist(
            listOf(
                NarrationSectionText("A", "First."),
                NarrationSectionText("B", "Second."),
            )
        )
        assertFalse(playlist.hasPrevious)
        assertEquals("Second.", playlist.next()?.text)
        assertFalse(playlist.hasNext)
        assertNull(playlist.next())
        assertEquals("First.", playlist.previous()?.text)
        assertNull(playlist.previous())
    }

    @Test
    fun `seek clamps to the available range`() {
        val playlist = NarrationPlaylist(
            listOf(NarrationSectionText("A", "First."), NarrationSectionText("B", "Second."))
        )
        assertEquals("Second.", playlist.seek(99)?.text)
        assertEquals("First.", playlist.seek(-5)?.text)
    }

    @Test
    fun `an empty playlist yields nothing`() {
        val playlist = NarrationPlaylist(emptyList())
        assertTrue(playlist.isEmpty)
        assertNull(playlist.current)
        assertNull(playlist.next())
        assertNull(playlist.seek(0))
    }
}
