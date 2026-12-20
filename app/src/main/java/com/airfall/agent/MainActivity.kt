package com.airfall.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var messagesBox: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var speakReplies = false
    private val executor = Executors.newSingleThreadExecutor()
    private val history = JSONArray()
    private val prefs by lazy { getSharedPreferences("airfall", MODE_PRIVATE) }
    private val keyStore by lazy { SecretStore(this) }

    private val bg = Color.rgb(13, 15, 20)
    private val panel = Color.rgb(25, 28, 36)
    private val accent = Color.rgb(255, 220, 110)
    private val primary = Color.rgb(240, 242, 247)
    private val muted = Color.rgb(155, 162, 175)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        addMessage("assistant", "Airfall is online. Configure an AI provider, then send a message. I can chat and speak replies; phone-control features come in later phases.")
    }

    private fun buildUi() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(12))
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "AIRFALL"
            textSize = 22f
            setTextColor(primary)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = 0.12f
        }
        val voice = Button(this).apply {
            text = "Voice: Off"
            setTextColor(primary)
            setBackgroundColor(panel)
            setOnClickListener {
                speakReplies = !speakReplies
                text = if (speakReplies) "Voice: On" else "Voice: Off"
                if (!speakReplies && ttsReady) tts.stop()
            }
        }
        val settings = Button(this).apply {
            text = "Provider"
            setTextColor(bg)
            setBackgroundColor(accent)
            setOnClickListener { showProviderDialog() }
        }
        header.addView(brand, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(voice)
        header.addView(settings)
        outer.addView(header)

        status = TextView(this).apply {
            text = "PHASE 1  •  CHAT + VOICE"
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(12))
        }
        outer.addView(status)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
        }
        messagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(messagesBox)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(panel)
        }
        input = EditText(this).apply {
            hint = "Tell Airfall what to do..."
            setHintTextColor(muted)
            setTextColor(primary)
            textSize = 15f
            setSingleLine(false)
            maxLines = 4
            setBackgroundColor(Color.TRANSPARENT)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        }
        val mic = Button(this).apply {
            text = "Mic"
            setTextColor(primary)
            setBackgroundColor(panel)
            setOnClickListener { startVoiceInput() }
        }
        val send = Button(this).apply {
            text = "Send"
            setTextColor(bg)
            setBackgroundColor(accent)
            setOnClickListener { sendMessage() }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(mic)
        composer.addView(send)
        outer.addView(composer)
        setContentView(outer)
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        hideKeyboard()
        addMessage("user", text)
        history.put(JSONObject().put("role", "user").put("content", text))

        val base = prefs.getString("base_url", "https://api.openai.com/v1") ?: ""
        val model = prefs.getString("model", "") ?: ""
        val apiKey = keyStore.get()
        if (base.isBlank() || model.isBlank() || apiKey.isBlank()) {
            addMessage("assistant", "Provider not configured. Tap Provider and enter your API base URL, model name and API key.")
            return
        }

        status.text = "THINKING..."
        executor.execute {
            try {
                val response = callModel(base, model, apiKey)
                runOnUiThread {
                    history.put(JSONObject().put("role", "assistant").put("content", response))
                    addMessage("assistant", response)
                    if (speakReplies && ttsReady) {
                        tts.speak(response, TextToSpeech.QUEUE_FLUSH, null, "airfall_reply")
                    }
                    status.text = "READY  •  PHASE 1"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addMessage("assistant", "Request failed: ${e.message ?: "Unknown error"}")
                    status.text = "REQUEST FAILED"
                }
            }
        }
    }

    private fun callModel(base: String, model: String, apiKey: String): String {
        val endpoint = base.trim().trimEnd('/') + "/chat/completions"
        val payload = JSONObject()
            .put("model", model)
            .put("messages", history)
            .put("temperature", 0.4)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val detail = try { JSONObject(body).optJSONObject("error")?.optString("message") ?: body } catch (_: Exception) { body }
                throw IllegalStateException("HTTP $code: $detail")
            }
            val json = JSONObject(body)
            return json.getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        } finally {
            connection.disconnect()
        }
    }

    private fun showProviderDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        fun field(hintText: String, value: String, secret: Boolean = false): EditText {
            return EditText(this).apply {
                hint = hintText
                setText(value)
                if (secret) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                else inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
        }
        val baseField = field("API base URL (e.g. https://api.openai.com/v1)", prefs.getString("base_url", "https://api.openai.com/v1") ?: "")
        val modelField = field("Model name (provider-specific)", prefs.getString("model", "") ?: "")
        val keyField = field("API key", keyStore.get(), true)
        box.addView(baseField)
        box.addView(modelField)
        box.addView(keyField)
        AlertDialog.Builder(this)
            .setTitle("AI provider")
            .setMessage("Supports providers exposing an OpenAI-compatible /chat/completions endpoint.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("base_url", baseField.text.toString().trim())
                    .putString("model", modelField.text.toString().trim())
                    .apply()
                keyStore.save(keyField.text.toString().trim())
                status.text = "PROVIDER SAVED"
            }
            .show()
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Airfall")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, VOICE_REQUEST)
        } catch (_: Exception) {
            Toast.makeText(this, "Speech recognition isn't available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated by Android; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VOICE_REQUEST && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input.setText(spoken)
                input.setSelection(input.text.length)
            }
        }
    }

    private fun addMessage(role: String, text: String) {
        val card = TextView(this).apply {
            this.text = (if (role == "user") "YOU" else "AIRFALL") + "\n\n" + text
            textSize = 14f
            setTextColor(if (role == "user") primary else Color.rgb(225, 228, 235))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(if (role == "user") Color.rgb(42, 47, 58) else panel)
        }
        val params = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10)
            if (role == "user") leftMargin = dp(32) else rightMargin = dp(32)
        }
        messagesBox.addView(card, params)
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale.getDefault())
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onDestroy() {
        tts.stop()
        tts.shutdown()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val VOICE_REQUEST = 1001
    }
}
