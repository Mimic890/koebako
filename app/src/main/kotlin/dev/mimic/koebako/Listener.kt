package dev.mimic.koebako

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build

/**
 * One listening run: AudioRecord (16 kHz mono PCM16) -> tinyasr session.
 * Every engine call runs on the one worker thread (that is the thread tinyasr pins to the big cores).
 * Results are queued in order; the caller drains them from its own thread via [drain].
 * After [stop] returns, the queue holds everything, including the final words.
 */
class Listener(
    private val ctx: Context,
    lang: String,
    private val attribution: Context? = null,
    private val onUpdate: () -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val pending = ArrayDeque<String>()
    @Volatile
    private var running = true
    @Volatile
    private var discard = false
    private val worker = Thread({ loop(lang) }, "koebako-listener").apply { start() }

    fun stop() {
        running = false
        worker.join(3000)
    }

    fun cancel() {
        discard = true
        running = false
        worker.join(3000)
        synchronized(pending) { pending.clear() }
    }

    /** Hands queued results to [emit] in order: (committed delta, partial text). */
    fun drain(emit: (String, String) -> Unit) {
        while (true) {
            val s = synchronized(pending) { pending.removeFirstOrNull() } ?: return
            val i = s.indexOf('\u0001')
            emit(s.substring(0, i), s.substring(i + 1))
        }
    }

    private fun add(s: String) {
        synchronized(pending) { pending.addLast(s) }
        onUpdate()
    }

    private fun loop(lang: String) {
        if (!Engine.load(ctx)) {
            if (!discard) onError("модель: ${Engine.error}")
            return
        }
        val session = try {
            Engine.newSession(lang)
        } catch (t: Throwable) {
            if (!discard) onError(t.message ?: "движок не создал сессию")
            return
        }
        val rec = openRecorder()
        if (rec == null) {
            Engine.freeSession(session)
            if (!discard) onError("не открылся микрофон")
            return
        }
        try {
            rec.startRecording()
            check(rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "микрофон не пишет" }
            val s = ShortArray(1600)
            val f = FloatArray(1600)
            while (running) {
                val n = rec.read(s, 0, s.size)
                check(n >= 0) { "ошибка чтения микрофона: $n" }
                if (n == 0) continue
                for (i in 0 until n) f[i] = s[i] / 32768f
                val chunk = if (n == f.size) f else f.copyOf(n)
                val out = Engine.push(session, chunk)
                if (!discard && out != null) add(out)
            }
            if (!discard) Engine.finish(session)?.let { add(it) }
        } catch (t: Throwable) {
            if (!discard) onError(t.message ?: "ошибка записи")
        } finally {
            runCatching { rec.stop() }
            rec.release()
            Engine.freeSession(session)
        }
    }

    private fun openRecorder(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val b = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(16000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(min * 2, 1600 * 2 * 20)) // 2 s: a slow re-decode must not overrun the mic buffer
        // For the RecognitionService: open the mic as the calling app (API 31+).
        if (attribution != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setContext(attribution)
        return try {
            b.build()
        } catch (t: Throwable) {
            null
        }
    }
}
