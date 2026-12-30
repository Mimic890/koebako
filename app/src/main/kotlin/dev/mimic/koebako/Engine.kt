package dev.mimic.koebako

import android.content.Context
import java.io.File
import java.util.zip.GZIPInputStream

/** JNI bridge + one-time model load. Lives in the app process, so the IME and the RecognitionService share it. */
object Engine {
    init {
        System.loadLibrary("koebako")
    }

    private external fun nativeLoad(asrPath: String, vadPath: String): Long
    private external fun nativeSetThreads(models: Long, n: Int)
    private external fun nativePinBigCores(): Int
    private external fun nativeNewSession(models: Long, lang: String, lowCpu: Boolean, beam: Int): Long
    private external fun nativePush(session: Long, pcm: FloatArray): String?
    private external fun nativeFinish(session: Long): String?
    private external fun nativeFreeSession(session: Long)

    @Volatile
    var error: String? = null
        private set
    private var models = 0L

    /** Loads the bundled model from assets on first call (gz -> filesDir) and into tinyasr. Blocking. */
    @Synchronized
    fun load(ctx: Context): Boolean {
        if (models != 0L) return true
        return try {
            val dir = File(ctx.filesDir, "models").apply { mkdirs() }
            val asr = File(dir, "en-ru-uk.tzf").also { extract(ctx, "en-ru-uk.tzf", it) }
            val vad = File(dir, "silero_vad.onnx").also { extract(ctx, "silero_vad.onnx", it) }
            val m = nativeLoad(asr.path, vad.path)
            check(m != 0L) { "модель не загрузилась" }
            nativeSetThreads(m, nativePinBigCores())
            models = m
            error = null
            true
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
            false
        }
    }

    internal fun newSession(lang: String, lowCpu: Boolean = true): Long {
        nativePinBigCores() // the session runs on the calling thread, so pin it (tinyasr.h recipe)
        return nativeNewSession(models, lang, lowCpu, 4)
    }

    internal fun push(session: Long, pcm: FloatArray): String? = nativePush(session, pcm)
    internal fun finish(session: Long): String? = nativeFinish(session)
    internal fun freeSession(session: Long) = nativeFreeSession(session)

    /** Copies an asset to filesDir once. AGP gunzips .gz assets at build time, so accept either form. */
    private fun extract(ctx: Context, base: String, dest: File) {
        if (dest.length() > 0) return
        val names = ctx.assets.list("").orEmpty().toSet()
        val name = if ("$base.gz" in names) "$base.gz" else base
        check(name in names) { "нет ассета $base в APK" }
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        ctx.assets.open(name).use { raw ->
            val buf = raw.buffered()
            buf.mark(2)
            val magic = (buf.read() shl 8) or buf.read()
            buf.reset()
            val src = if (magic == 0x1f8b) GZIPInputStream(buf) else buf
            src.use { s -> tmp.outputStream().use { s.copyTo(it) } }
        }
        check(tmp.renameTo(dest)) { "не записался ${dest.name}" }
    }
}
