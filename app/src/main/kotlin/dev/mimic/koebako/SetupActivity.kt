package dev.mimic.koebako

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Setup screen: mic permission, enable the keyboard, pick the system voice input, test the model. */
class SetupActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        root.addView(TextView(this).apply {
            text = "koebako — офлайн-ввод голосом (tinyasr)"
            textSize = 20f
        })
        status = TextView(this).apply { textSize = 15f; setPadding(0, dp(12), 0, dp(12)) }
        root.addView(status)

        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        root.addView(button("Разрешить микрофон") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) })
        root.addView(button("Включить клавиатуру") { open(Settings.ACTION_INPUT_METHOD_SETTINGS) })
        root.addView(button("Сделать голосовым вводом системы") { open("android.settings.VOICE_INPUT_SETTINGS") })
        root.addView(button("Проверить модель") { checkModel() })

        setContentView(ScrollView(this).apply { addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
    }

    override fun onResume() {
        super.onResume()
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        status.text = "Микрофон: ${if (mic) "есть" else "нет"}"
    }

    private fun open(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun checkModel() {
        status.text = "Загружаю модель…"
        Thread {
            val t = System.currentTimeMillis()
            val ok = Engine.load(applicationContext)
            val ms = System.currentTimeMillis() - t
            runOnUiThread {
                status.text = if (ok) "Модель загружена за $ms мс" else "Модель не загрузилась: ${Engine.error}"
            }
        }.start()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
