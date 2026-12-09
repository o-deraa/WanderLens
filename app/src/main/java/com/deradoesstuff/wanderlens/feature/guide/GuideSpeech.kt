package com.deradoesstuff.wanderlens.feature.guide

/**
 * Pure narration planning (P7.3).
 *
 * The engine has a hard limit on one utterance, and a guide section is often longer. Two
 * rules keep playback honest:
 *
 * 1. **Split at sentence boundaries**, so a chunk never cuts a thought in half.
 * 2. **Every section is its own utterance**, so Previous/Next and resume-from-position are
 *    index bookkeeping rather than guesswork.
 *
 * Free of Android types so the splitting and stepping rules can be unit-tested on a JVM.
 */
object GuideSpeech {

    /** Conservative chunk size; the engine's own limit varies by implementation. */
    const val MAX_CHUNK_CHARS = 3800

    /** Speakable chunks for one section, in order. Blank input yields nothing. */
    fun chunksFor(text: String, limit: Int = MAX_CHUNK_CHARS): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.length <= limit) return listOf(trimmed)

        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in splitSentences(trimmed)) {
            if (current.isEmpty()) {
                if (sentence.length > limit) chunks += sentence.chunked(limit) else current.append(sentence)
                continue
            }
            if (current.length + 1 + sentence.length <= limit) {
                current.append(' ').append(sentence)
            } else {
                chunks += current.toString()
                current.setLength(0)
                if (sentence.length > limit) chunks += sentence.chunked(limit) else current.append(sentence)
            }
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    private val SENTENCE_BREAK = Regex("(?<=[.!?])\\s+|\\n+")

    private fun splitSentences(text: String): List<String> =
        text.split(SENTENCE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }
}

/** One speakable section, already narrowed to what the user will hear. */
data class NarrationSectionText(val title: String, val text: String)

/**
 * The section playlist for one guide.
 *
 * Holds the sections that actually have text plus the index being spoken. Pause is a stop at
 * a known index; resume replays from that index. Nothing here mutates the guide.
 */
class NarrationPlaylist(sections: List<NarrationSectionText>) {

    val sections: List<NarrationSectionText> = sections.filter { it.text.isNotBlank() }

    var index: Int = 0
        private set

    val isEmpty: Boolean get() = sections.isEmpty()

    val size: Int get() = sections.size

    val current: NarrationSectionText? get() = sections.getOrNull(index)

    val hasNext: Boolean get() = index < sections.size - 1

    val hasPrevious: Boolean get() = index > 0

    /** Move to the next section, or null at the end. */
    fun next(): NarrationSectionText? {
        if (!hasNext) return null
        index += 1
        return current
    }

    /** Move to the previous section, or null at the start. */
    fun previous(): NarrationSectionText? {
        if (!hasPrevious) return null
        index -= 1
        return current
    }

    /** Jump to a section, clamped to the available range. */
    fun seek(target: Int): NarrationSectionText? {
        if (isEmpty) return null
        index = target.coerceIn(0, size - 1)
        return current
    }

    /** Playback finished; restart from the top next time. */
    fun reset() {
        index = 0
    }
}
