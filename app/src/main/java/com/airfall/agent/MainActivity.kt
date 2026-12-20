package com.airfall.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener, BrainClient.Listener {
    private lateinit var messagesBox: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var speakReplies = false
    private val executor = Executors.newSingleThreadExecutor()
    private val history = JSONArray()
    private val prefs by lazy { getSharedPreferences("airfall", MODE_PRIVATE) }
    private val keyStore by lazy { SecretStore(this) }
    private val brainTokenStore by lazy { BrainTokenStore(this) }

    private val bg = Color.rgb(13, 15, 20)
    private val panel = Color.rgb(25, 28, 36)
    private val accent = Color.rgb(255, 220, 110)
    private val primary = Color.rgb(240, 242, 247)
    private val muted = Color.rgb(155, 162, 175)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        addMessage("assistant", "Airfall MVP. Configure a brain URL to control your phone. Start in Dry Run, enable Accessibility, then share your screen.")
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
            setTextColor(primary); setBackgroundColor(panel)
            setOnClickListener {
                speakReplies = !speakReplies
                text = if (speakReplies) "Voice: On" else "Voice: Off"
                if (!speakReplies && ttsReady) tts.stop()
            }
        }
        val provider = Button(this).apply {
            text = "Provider"
            setTextColor(primary); setBackgroundColor(panel)
            setOnClickListener { showProviderDialog() }
        }
        val brain = Button(this).apply {
            text = "Brain"
            setTextColor(bg); setBackgroundColor(accent)
            setOnClickListener { showBrainDialog() }
        }
        header.addView(brand, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(voice)
        header.addView(provider)
        header.addView(brain)
        outer.addView(header)

        status = TextView(this).apply {
            text = "NOT CONNECTED"
            textSize = 11f; letterSpacing = 0.08f; setTextColor(muted)
            setPadding(0, dp(2), 0, dp(8))
        }
        outer.addView(status)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun actionButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
            text = label; setTextColor(primary); setBackgroundColor(panel); setOnClickListener { onClick() }
        }
        actions.addView(actionButton("Enable control") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(actionButton("Share screen") { requestScreenCapture() },
            LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(actionButton("Stop") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            BrainClient.disconnect()
            status.text = "STOPPED"
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        outer.addView(actions)

        chatScroll = ScrollView(this).apply {
            isFillViewport = true; clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
        }
        messagesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatScroll.addView(messagesBox)
        outer.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6)); setBackgroundColor(panel)
        }
        input = EditText(this).apply {
            hint = "Ask Airfall to do something..."
            setHintTextColor(muted); setTextColor(primary); textSize = 15f
            setSingleLine(false); maxLines = 4; setBackgroundColor(Color.TRANSPARENT)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        }
        val mic = Button(this).apply {
            text = "Mic"; setTextColor(primary); setBackgroundColor(panel)
            setOnClickListener { startVoiceInput() }
        }
        val send = Button(this).apply {
            text = "Send"; setTextColor(bg); setBackgroundColor(accent)
            setOnClickListener { sendMessage() }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(mic); composer.addView(send)
        outer.addView(composer)
        setContentView(outer)
    }

    private fun showBrainDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val url = EditText(this).apply {
            hint = "ws://localhost:8765/v1/session (Termux) or wss://..."
            setText(prefs.getString("brain_url", "") ?: "")
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val token = EditText(this).apply {
            hint = "Private access token"
            setText(brainTokenStore.get())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Dry Run (safe preview)", "Guide (no actions)", "Drive (act with confirmation)"))
            setSelection(prefs.getInt("brain_mode", 0).coerceIn(0, 2))
        }
        box.addView(url)
        box.addView(token)
        box.addView(mode)
        AlertDialog.Builder(this)
            .setTitle("Freefall brain connection")
            .setMessage("Use a private WSS endpoint. Start with Dry Run. Background and Drive can control apps after you enable Accessibility.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Connect") { _, _ ->
                var endpoint = url.text.toString().trim()
                if (endpoint.endsWith("/")) endpoint = endpoint.dropLast(1)
                if (!endpoint.endsWith("/v1/session")) endpoint += "/v1/session"
                val localBrain = endpoint.startsWith("ws://localhost:")
                if (!endpoint.startsWith("wss://") && !localBrain) {
                    Toast.makeText(this, "Use wss:// remotely, or ws://localhost for the local Termux brain.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val selectedMode = listOf("dry-run", "guide", "drive")[mode.selectedItemPosition]
                prefs.edit().putString("brain_url", endpoint).putInt("brain_mode", mode.selectedItemPosition).apply()
                brainTokenStore.save(token.text.toString().trim())
                BrainClient.connect(endpoint, selectedMode, brainTokenStore.get(), this)
            }
            .show()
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
                inputType = if (secret) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
        }
        val base = field("API base URL", prefs.getString("base_url", "https://api.openai.com/v1") ?: "")
        val model = field("Model name", prefs.getString("model", "") ?: "")
        val key = field("API key", keyStore.get(), true)
        box.addView(base); box.addView(model); box.addView(key)
        AlertDialog.Builder(this)
            .setTitle("Chat provider")
            .setMessage("Used for chat-only mode when no brain is connected.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("base_url", base.text.toString().trim())
                    .putString("model", model.text.toString().trim()).apply()
                keyStore.save(key.text.toString().trim())
                Toast.makeText(this, "Provider saved", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun requestScreenCapture() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
            Toast.makeText(this, "Grant notification permission, then tap Share screen again. It keeps the emergency Stop action visible.", Toast.LENGTH_LONG).show()
            return
        }
        if (AirfallAccessibilityService.instance == null) {
            Toast.makeText(this, "Enable Airfall in Accessibility settings before sharing the screen.", Toast.LENGTH_LONG).show()
            return
        }
        if (!BrainClient.isConnected()) {
            Toast.makeText(this, "Connect to the brain first.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Share your screen with Airfall?")
            .setMessage("Your screen will be streamed to the brain host you configured. Airfall pauses frames when Accessibility detects a password field. Screen sharing stays on until you stop it.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(manager.createScreenCaptureIntent(), SCREEN_REQUEST)
            }
            .show()
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText(""); hideKeyboard()
        addMessage("user", text)
        if (BrainClient.isConnected()) {
            BrainClient.sendUserText(text)
            status.text = "SENT TO BRAIN"
            return
        }
        history.put(JSONObject().put("role", "user").put("content", text))
        val base = prefs.getString("base_url", "https://api.openai.com/v1") ?: ""
        val model = prefs.getString("model", "") ?: ""
        val apiKey = keyStore.get()
        if (base.isBlank() || model.isBlank() || apiKey.isBlank()) {
            addMessage("assistant", "Connect a Freefall brain, or configure an OpenAI-compatible provider in Provider settings.")
            return
        }
        status.text = "THINKING..."
        executor.execute {
            try {
                val response = callModel(base, model, apiKey)
                runOnUiThread {
                    history.put(JSONObject().put("role", "assistant").put("content", response))
                    addMessage("assistant", response)
                    if (speakReplies && ttsReady) tts.speak(response, TextToSpeech.QUEUE_FLUSH, null, "airfall_reply")
                    status.text = "READY · CHAT MODE"
                }
            } catch (e: Exception) {
                runOnUiThread { addMessage("assistant", "Request failed: ${e.message ?: "Unknown error"}"); status.text = "REQUEST FAILED" }
            }
        }
    }

    private fun callModel(base: String, model: String, apiKey: String): String {
        val endpoint = base.trim().trimEnd('/') + "/chat/completions"
        val payload = JSONObject().put("model", model).put("messages", history).put("temperature", 0.4)
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("HTTP $code: $body")
            return JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        } finally { connection.disconnect() }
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
            Toast.makeText(this, "Speech recognition isn't available.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated by Android; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VOICE_REQUEST && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { input.setText(spoken); input.setSelection(input.text.length) }
        } else if (requestCode == SCREEN_REQUEST && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
            addMessage("assistant", "Screen sharing started. Android shows a persistent notification while capture is active.")
        }
    }

    private fun addMessage(role: String, text: String) {
        val card = TextView(this).apply {
            this.text = (if (role == "user") "YOU" else "AIRFALL") + "\n\n" + text
            textSize = 14f; setTextColor(if (role == "user") primary else Color.rgb(225, 228, 235))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(if (role == "user") Color.rgb(42, 47, 58) else panel)
        }
        val params = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(10); if (role == "user") leftMargin = dp(32) else rightMargin = dp(32)
        }
        messagesBox.addView(card, params)
        chatScroll.post { chatScroll.fullScroll(android.view.View.FOCUS_DOWN) }
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onStatus(status: String) { runOnUiThread { this.status.text = status } }
    override fun onMessage(text: String) {
        runOnUiThread {
            addMessage("assistant", text)
            if (speakReplies && ttsReady) tts.speak(text, TextToSpeech.QUEUE_ADD, null, "airfall_message")
        }
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale.getDefault())
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onDestroy() {
        tts.stop(); tts.shutdown(); executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val VOICE_REQUEST = 1001
        private const val SCREEN_REQUEST = 1002
        private const val NOTIFICATION_REQUEST = 1003
    }
}
