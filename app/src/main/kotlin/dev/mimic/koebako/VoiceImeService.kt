package dev.mimic.koebako

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The voice keyboard: a subtype with imeSubtypeMode="voice", which is what keyboards such as
 * FlorisBoard look for when switching to voice input. It listens while shown and types into the
 * focused field through the ordinary InputConnection.
 */
class VoiceImeService : InputMethodService() {
    private val main = Handler(Looper.getMainLooper())
    private val langs = listOf("ru", "en", "uk")

    private lateinit var status: TextView
    private lateinit var micButton: Button
    private lateinit var langButton: Button

    private var lang = "ru"
    private var listener: Listener? = null
    private var committed = ""

    override fun onCreate() {
        super.onCreate()
        lang = getSharedPreferences("koebako", Context.MODE_PRIVATE).getString("lang", "ru") ?: "ru"
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            minHeight = dp(72)
            gravity = Gravity.START or Gravity.TOP
            text = "Говори…"
        }
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        micButton = Button(this).apply {
            textSize = 18f
            setOnClickListener { if (listener != null) stopListening() else startListening() }
        }
        langButton = Button(this).apply {
            textSize = 18f
            setOnClickListener { cycleLang() }
        }
        val kbButton = Button(this).apply {
            text = "⌨"
            textSize = 18f
            setOnClickListener {
                if (!switchToNextInputMethod(false)) {
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                }
            }
        }
        row.addView(micButton, LinearLayout.LayoutParams(0, dp(56), 3f))
        row.addView(langButton, LinearLayout.LayoutParams(0, dp(56), 1f))
        row.addView(kbButton, LinearLayout.LayoutParams(0, dp(56), 1f))
        root.addView(row)
        updateButtons()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        startListening()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopListening()
        super.onFinishInputView(finishingInput)
    }

    private fun startListening() {
        if (listener != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "Нет доступа к микрофону — открой приложение koebako и дай разрешение"
            return
        }
        committed = ""
        status.text = "Загрузка модели…"
        var self: Listener? = null
        val l = Listener(
            ctx = applicationContext,
            lang = lang,
            onUpdate = { main.post { drain() } },
            onError = { e ->
                main.post {
                    if (listener === self) {
                        listener = null
                        status.text = e
                        updateButtons()
                    }
                }
            },
        )
        self = l
        listener = l
        updateButtons()
    }

    private fun stopListening() {
        val l = listener ?: return
        listener = null
        l.stop()
        l.drain { delta, partial -> applyText(delta, partial) }
        status.text = if (committed.isEmpty()) "Говори…" else ""
        updateButtons()
    }

    private fun drain() {
        val l = listener ?: return
        l.drain { delta, partial -> applyText(delta, partial) }
    }

    private fun applyText(delta: String, partial: String) {
        if (delta.isNotEmpty()) {
            val ic = currentInputConnection
            var t = delta
            if (ic != null) {
                val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                if (before.isNotEmpty() && before.last().isLetterOrDigit() && t.first().isLetterOrDigit()) t = " $t"
                ic.commitText(t, 1)
            }
            committed += t
            status.text = partial
        } else {
            status.text = partial.ifEmpty { "Говори…" }
        }
    }

    private fun cycleLang() {
        lang = langs[(langs.indexOf(lang) + 1) % langs.size]
        getSharedPreferences("koebako", Context.MODE_PRIVATE).edit().putString("lang", lang).apply()
        updateButtons()
        if (listener != null) {
            stopListening()
            startListening()
        }
    }

    private fun updateButtons() {
        if (::micButton.isInitialized) micButton.text = if (listener != null) "■ Стоп" else "▶ Слушать"
        if (::langButton.isInitialized) langButton.text = lang.uppercase()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
