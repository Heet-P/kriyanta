package com.naanstop.kriyanta.integrations

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Speech → text for "Bas bolo / Just tell me" and for narration while screen-teaching.
 * SpeechRecognizer must live on the main thread; every public method may be called from any thread.
 * Needs RECORD_AUDIO granted. Call [release] when the screen goes away.
 *
 * continuous = true keeps listening across pauses (Android ends a session after ~2 s of silence) and
 * accumulates every final result into [State.transcript] until [stop].
 */
class VoiceInput(context: Context) {

    data class State(
        val listening: Boolean = false,
        /** Words of the phrase being spoken right now (partial results). */
        val partial: String = "",
        /** The last finished phrase. */
        val final: String = "",
        /** All finished phrases of this session, joined. Use this as the narration text. */
        val transcript: String = "",
        val error: String? = null,
        /** 0..1 microphone level for a waveform. */
        val level: Float = 0f,
    ) {
        /** transcript + the phrase in progress, for a live caption. */
        val live: String get() = listOf(transcript, partial).filter { it.isNotBlank() }.joinToString(" ")
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var language = "en-IN"
    private var continuous = false
    private var preferOffline = true
    private var wanted = false

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(app)

    /**
     * Starts a session. language: "en-IN" (Hinglish comes out in Latin script, which the compilers read best)
     * or "hi-IN" (Devanagari).
     */
    fun start(language: String = "en-IN", continuous: Boolean = false) = ui {
        this.language = language
        this.continuous = continuous
        preferOffline = true
        wanted = true
        _state.value = State(listening = true)
        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            fail("Speech recognition isn't available on this phone. Type it instead.")
            return@ui
        }
        listen()
    }

    /** Stops listening; the words heard so far still arrive as a final result. */
    fun stop() = ui {
        wanted = false
        recognizer?.stopListening()
        _state.update { it.copy(listening = false, level = 0f) }
    }

    /** Stops and throws away the phrase in progress. */
    fun cancel() = ui {
        wanted = false
        recognizer?.cancel()
        _state.update { it.copy(listening = false, partial = "", level = 0f) }
    }

    /** Clears the transcript (e.g. "start over"). */
    fun clear() = ui { _state.update { it.copy(partial = "", final = "", transcript = "", error = null) } }

    fun release() = ui {
        wanted = false
        recognizer?.destroy()
        recognizer = null
    }

    private fun ui(block: () -> Unit) { main.post(block) }

    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(app).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        }
        r.startListening(intent)
    }

    private fun fail(message: String) {
        wanted = false
        _state.update { it.copy(listening = false, error = message, level = 0f) }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { _state.update { it.copy(listening = true, error = null) } }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            // Typical range -2..10 dB.
            _state.update { it.copy(level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { _state.update { it.copy(level = 0f) } }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (text.isNotBlank()) _state.update { it.copy(partial = text) }
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
            _state.update {
                it.copy(
                    partial = "",
                    final = text.ifEmpty { it.final },
                    transcript = if (text.isEmpty()) it.transcript else listOf(it.transcript, text).filter(String::isNotBlank).joinToString(" "),
                    listening = continuous && wanted,
                    level = 0f,
                )
            }
            if (continuous && wanted) listen() else wanted = false
        }

        override fun onError(error: Int) {
            when {
                // The offline pack for this language is missing: try again online once.
                preferOffline && error in OFFLINE_ERRORS -> { preferOffline = false; if (wanted) listen() }
                // Silence in continuous mode is just a pause.
                continuous && wanted && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) -> listen()
                error == SpeechRecognizer.ERROR_CLIENT && !wanted -> _state.update { it.copy(listening = false, level = 0f) }
                else -> fail(message(error))
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private companion object {
        // ERROR_LANGUAGE_NOT_SUPPORTED (12), ERROR_LANGUAGE_UNAVAILABLE (13), ERROR_SERVER_DISCONNECTED (11)
        val OFFLINE_ERRORS = setOf(11, 12, 13)

        fun message(error: Int): String = when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Kriyanta needs the microphone permission for this."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "No internet for speech recognition. Type it instead."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap the mic and try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The microphone is busy. Try again in a moment."
            SpeechRecognizer.ERROR_AUDIO -> "Couldn't record audio."
            12, 13 -> "This language isn't available for speech on this phone."
            else -> "Speech recognition stopped (code $error). Type it instead."
        }
    }
}
