package com.deradoesstuff.wanderlens.feature.guide

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * What the guide needs from a speech engine (P7.3).
 *
 * A tiny contract on purpose: the ViewModel owns playback state (which section, paused or
 * not), and the narrator only plays text and reports the outcome. That keeps the state
 * machine unit-testable on a JVM and keeps every Android engine detail out of it.
 */
interface Narrator {
    /**
     * Speak one section, chunk by chunk.
     *
     * [onFinished] fires once, after the last chunk of this section has been spoken.
     * [onError] fires with a user-facing message; the written guide must stay usable.
     */
    fun speak(
        sectionIndex: Int,
        chunks: List<String>,
        onFinished: (Int) -> Unit,
        onError: (String) -> Unit,
    )

    /** Stop immediately and drop anything queued. */
    fun stop()

    fun setSpeed(speed: Float)

    /**
     * Select the voice language.
     *
     * Returns null when the language is usable, or a message when the engine or the installed
     * voices cannot speak it. A missing language never falls back to a network voice.
     */
    fun setLanguage(languageTag: String): String?

    /** Register a callback invoked if audio focus is lost while speaking. */
    fun setOnAudioFocusLost(listener: () -> Unit) {}

    /** Stop and release the engine. Irreversible; called on teardown. */
    fun release()
}

/**
 * Platform TextToSpeech narrator.
 *
 * Uses the on-device engine only: no external or paid voice service, and no silent switch to
 * a network voice. Initialisation is asynchronous (the engine reports readiness on a binder
 * thread), so a speak attempt before readiness is reported as an error instead of being
 * queued into a dead engine.
 */
class GuideSpeaker(context: Context) : Narrator {

    private val appContext = context.applicationContext
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val engine: TextToSpeech = TextToSpeech(appContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) initError = NO_ENGINE
    }

    @Volatile private var ready = false
    @Volatile private var initError: String? = null

    private var focusRequest: AudioFocusRequest? = null
    @Volatile private var onFocusLost: (() -> Unit)? = null

    override fun setOnAudioFocusLost(listener: () -> Unit) {
        onFocusLost = listener
    }

    private val lock = Any()
    private var pendingChunks = 0
    private var section = -1
    private var onFinished: ((Int) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            val finished: (() -> Unit)? = synchronized(lock) {
                if (pendingChunks <= 0) return
                pendingChunks -= 1
                if (pendingChunks == 0) {
                    val done = onFinished
                    val index = section
                    onFinished = null
                    { done?.invoke(index) }
                } else {
                    null
                }
            }
            finished?.invoke()
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = reportFailure()

        override fun onError(utteranceId: String?, errorCode: Int) = reportFailure()

        private fun reportFailure() {
            val callback = synchronized(lock) {
                pendingChunks = 0
                onError.also { onError = null }
            }
            callback?.invoke(PLAYBACK_FAILED)
        }
    }

    override fun speak(
        sectionIndex: Int,
        chunks: List<String>,
        onFinished: (Int) -> Unit,
        onError: (String) -> Unit,
    ) {
        synchronized(lock) {
            stopInternal()
            if (chunks.isEmpty()) return
            if (!ready) {
                onError(initError ?: "Text-to-speech is not ready yet.")
                return
            }
            val languageProblem = initError
            if (languageProblem != null) {
                onError(languageProblem)
                return
            }
            requestFocus()
            section = sectionIndex
            this.onFinished = onFinished
            this.onError = onError
            pendingChunks = chunks.size
            // QUEUE_ADD with the whole section: chunk boundaries are internal, so the caller
            // sees one section start and one section end rather than several.
            engine.setOnUtteranceProgressListener(listener)
            chunks.forEachIndexed { i, chunk ->
                engine.speak(chunk, TextToSpeech.QUEUE_ADD, null, "guide-$sectionIndex-$i")
            }
        }
    }

    override fun stop() {
        synchronized(lock) {
            stopInternal()
            abandonFocus()
        }
    }

    private fun stopInternal() {
        runCatching { engine.stop() }
        pendingChunks = 0
        onFinished = null
        onError = null
        section = -1
    }

    override fun setSpeed(speed: Float) {
        runCatching { engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f)) }
    }

    override fun setLanguage(languageTag: String): String? {
        if (!ready) {
            // Init has not completed yet; the caller retries before the first speak.
            initError = null
            return null
        }
        val locale = Locale.forLanguageTag(languageTag)
        val result = runCatching { engine.setLanguage(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA) {
            initError = "The voice for $languageTag is not installed. The written guide still works."
            return initError
        }
        if (result == TextToSpeech.LANG_NOT_SUPPORTED) {
            initError = "This language is not supported by the installed voice."
            return initError
        }
        // Prefer an embedded voice, so narration does not require a network download.
        val installedVoices = runCatching { engine.voices }.getOrNull()
        val offlineVoice = installedVoices?.firstOrNull { voice ->
            (voice.locale.language == locale.language) &&
                !voice.isNetworkConnectionRequired &&
                !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        if (!installedVoices.isNullOrEmpty() && offlineVoice == null) {
            initError = "No offline voice for $languageTag is installed. The written guide still works."
            return initError
        }
        offlineVoice?.let { runCatching { engine.voice = it } }
        initError = null
        return null
    }

    override fun release() {
        synchronized(lock) {
            stopInternal()
            abandonFocus()
        }
        runCatching { engine.shutdown() }
        ready = false
    }

    private fun requestFocus() {
        val manager = audioManager ?: return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
                ) {
                    // Losing focus is a user intent: stop talking rather than talk over it.
                    stop()
                    onFocusLost?.invoke()
                }
            }
            .build()
        focusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { runCatching { manager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    private companion object {
        const val NO_ENGINE = "No text-to-speech engine is available on this device."
        const val PLAYBACK_FAILED =
            "Narration could not be played. The written guide is still available."
    }
}
