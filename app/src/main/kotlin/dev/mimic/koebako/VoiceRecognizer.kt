package dev.mimic.koebako

import android.Manifest
import android.content.Context
import android.content.ContextParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * The system speech-recognition service: chosen as the device's voice input, it answers every
 * app that asks SpeechRecognizer for speech (and every keyboard mic key that goes through it).
 */
class VoiceRecognizer : RecognitionService() {
    private val main = Handler(Looper.getMainLooper())
    private var listener: Listener? = null
    private var callback: Callback? = null
    private var committed = ""
    private var partial = ""
    private var began = false

    override fun onStartListening(intent: Intent, cb: Callback) {
        // shortcut: EXTRA_AUDIO_SOURCE (caller-supplied audio stream) is ignored, the mic is used — add when an app needs it
        listener?.cancel()
        listener = null
        committed = ""
        partial = ""
        began = false
        callback = cb
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            send(cb) { error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) }
            return
        }
        // The mic is opened as the calling app (API 31+): Android checks the caller's mic grant
        // and lets it through while the caller is foreground and we are in the background.
        val attribution: Context? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createContext(ContextParams.Builder().setNextAttributionSource(cb.callingAttributionSource).build())
        } else {
            null
        }
        var self: Listener? = null
        val l = Listener(
            ctx = applicationContext,
            lang = langOf(intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)),
            attribution = attribution,
            onUpdate = { main.post { drain() } },
            onError = { e ->
                main.post {
                    if (listener === self) {
                        listener = null
                        send(cb) { error(if (e.startsWith("модель")) SpeechRecognizer.ERROR_CLIENT else SpeechRecognizer.ERROR_AUDIO) }
                    }
                }
            },
        )
        self = l
        listener = l
        send(cb) { readyForSpeech(Bundle()) }
    }

    override fun onStopListening(cb: Callback) {
        callback = cb
        val l = listener ?: return
        listener = null
        l.stop()
        l.drain { delta, p -> take(delta, p) }
        val text = full()
        if (text.isEmpty()) {
            send(cb) { error(SpeechRecognizer.ERROR_NO_MATCH) }
        } else {
            val b = Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
                putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, floatArrayOf(0f))
            }
            send(cb) { results(b) }
            send(cb) { endOfSpeech() }
        }
    }

    override fun onCancel(cb: Callback) {
        listener?.cancel()
        listener = null
        callback = null
    }

    private fun drain() {
        val l = listener ?: return
        l.drain { delta, p -> take(delta, p) }
    }

    private fun take(delta: String, p: String) {
        committed += delta
        partial = p
        val text = full()
        val cb = callback ?: return
        if (text.isEmpty()) return
        if (!began) {
            began = true
            send(cb) { beginningOfSpeech() }
        }
        val b = Bundle().apply {
            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
        }
        send(cb) { partialResults(b) }
    }

    private fun full(): String = if (partial.isEmpty()) committed.trim() else "$committed $partial".trim()

    private fun langOf(tag: String?): String {
        val primary = tag?.substringBefore('-')?.lowercase()
        return if (primary in setOf("ru", "en", "uk")) primary!! else "ru"
    }

    private fun send(cb: Callback, block: Callback.() -> Unit) {
        try {
            cb.block()
        } catch (_: Exception) {
            // The caller went away.
        }
    }
}
