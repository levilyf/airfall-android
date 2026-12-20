package com.airfall.agent

import android.content.Intent
import android.os.SystemClock
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.TimeUnit

object BrainClient {
    interface Listener {
        fun onStatus(status: String)
        fun onMessage(text: String)
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var connected = false
    @Volatile private var listener: Listener? = null
    @Volatile private var frameSequence = 0
    @Volatile private var activeMode = "dry-run"
    @Volatile private var captureHoldActive = false

    fun isConnected(): Boolean = connected && sessionId != null

    fun connect(url: String, mode: String, token: String, listener: Listener) {
        disconnect()
        this.listener = listener
        activeMode = mode
        val requestBuilder = Request.Builder().url(url)
        if (token.isNotBlank()) requestBuilder.addHeader("Authorization", "Bearer $token")
        val request = requestBuilder.build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket) return
                listener.onStatus("CONNECTED · STARTING SESSION")
                val data = JSONObject()
                    .put("client", "Airfall/0.2")
                    .put("modes", JSONArray().put("dry-run").put("guide").put("drive"))
                    .put("mode", mode)
                    .put("platform", "linux")
                    .put("input_backend", "android-accessibility")
                    .put("capture", "screen")
                    .put("confirmations", true)
                    .put("drive_consent", mode == "drive")
                    .put("capabilities", JSONArray())
                sendEnvelope("session.create", data)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (socket !== webSocket) return
                try {
                    val event = JSONObject(text)
                    val type = event.optString("type")
                    val data = event.optJSONObject("data") ?: JSONObject()
                    when (type) {
                        "session.created" -> {
                            sessionId = data.optString("session").takeIf { it.isNotBlank() }
                            connected = sessionId != null
                            if (connected) {
                                sendEnvelope("client.state", JSONObject()
                                    .put("held", JSONArray())
                                    .put("pointer", JSONObject().put("x", 0).put("y", 0))
                                    .put("drive_consent", activeMode == "drive"))
                            }
                            listener.onStatus("BRAIN READY · " + activeMode.uppercase())
                        }
                        "computer.label.updated" -> listener.onStatus(data.optString("label", "CONNECTED"))
                        "computer.commands" -> executeCommands(data.optJSONArray("cmds") ?: JSONArray())
                        "confirm.request" -> {
                            ConfirmNotifications.show(
                                AirfallApp.context,
                                data.optString("confirm_id"),
                                data.optString("summary", "The agent wants to perform an action."),
                                data.optDouble("countdown_s", 0.0).toInt()
                            )
                        }
                        "say" -> listener.onMessage(data.optString("text"))
                        "error" -> listener.onMessage("Brain error: " + data.optString("message", data.optString("code")))
                        "task.updated" -> {
                            val title = data.optString("title")
                            val state = data.optString("state")
                            if (title.isNotBlank()) listener.onMessage("[$state] $title")
                        }
                        "computer.safety.started" -> listener.onStatus("SAFETY CHECK · REVIEWING")
                        "computer.safety.finished" -> listener.onStatus("SAFETY CHECK · " + data.optString("outcome").uppercase())
                    }
                } catch (e: Exception) {
                    listener.onMessage("Could not read brain message: ${e.message}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket !== webSocket) return
                connected = false
                sessionId = null
                AirfallApp.context.stopService(Intent(AirfallApp.context, ScreenCaptureService::class.java))
                listener.onStatus("BRAIN CONNECTION FAILED")
                listener.onMessage(t.message ?: "WebSocket connection failed")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket !== webSocket) return
                connected = false
                sessionId = null
                AirfallApp.context.stopService(Intent(AirfallApp.context, ScreenCaptureService::class.java))
                listener.onStatus("DISCONNECTED")
            }
        })
    }

    fun sendUserText(text: String) {
        sendEnvelope("input.text.append", JSONObject().put("text", text))
    }

    fun replyToConfirmation(id: String, approved: Boolean) {
        sendEnvelope("confirm.reply", JSONObject().put("confirm_id", id).put("approved", approved))
    }

    fun updateCaptureHold(reason: String?) {
        val held = !reason.isNullOrBlank()
        if (held == captureHoldActive) return
        captureHoldActive = held
        val data = JSONObject()
            .put("held", JSONArray())
            .put("pointer", JSONObject().put("x", 0).put("y", 0))
        if (held) {
            data.put("frames_held", reason!!.take(200))
                .put("frames_held_since", SystemClock.elapsedRealtime() / 1000.0)
        }
        sendEnvelope("client.state", data)
    }

    fun sendFrame(jpeg: ByteArray, width: Int, height: Int) {
        val ws = socket ?: return
        if (!connected || sessionId == null) return
        val seq = ++frameSequence
        val now = SystemClock.elapsedRealtime() / 1000.0
        sendEnvelope("media.frame.meta", JSONObject()
            .put("seq", seq).put("width", width).put("height", height)
            .put("display", 0).put("scale", 1.0).put("captured", now))
        val packet = ByteBuffer.allocate(13 + jpeg.size).order(ByteOrder.BIG_ENDIAN)
            .put(1.toByte()).putDouble(now).putInt(seq).put(jpeg).array()
        ws.send(ByteString.of(*packet))
    }

    private fun executeCommands(commands: JSONArray) {
        val results = JSONArray()
        for (i in 0 until commands.length()) {
            val command = commands.optJSONObject(i) ?: continue
            val id = command.optString("cmd_id")
            val line = command.optString("line")
            val commandMode = command.optString("mode", activeMode)
            val result = when {
                !connected || socket == null || sessionId == null -> false to "session_stopped"
                captureHoldActive -> false to "screen_capture_paused_for_sensitive_field"
                else -> when (commandMode) {
                "dry-run" -> true to "dry_run_only"
                "guide" -> false to "guide_never_acts"
                "drive" -> AndroidCommandExecutor.execute(line)
                else -> false to "unsupported_mode"
                }
            }
            results.put(JSONObject()
                .put("cmd_id", id)
                .put("ok", result.first)
                .put("at", SystemClock.elapsedRealtime() / 1000.0)
                .apply {
                    if (result.second == "dry_run_only") put("observed", JSONObject()
                        .put("via", "dry-run")
                        .put("planned", JSONArray().put(line)))
                    else if (!result.first) put("error", result.second)
                })
        }
        sendEnvelope("computer.command.results", JSONObject().put("results", results))
    }

    private fun sendEnvelope(type: String, data: JSONObject) {
        val ws = socket ?: return
        val envelope = JSONObject()
            .put("type", type)
            .put("id", UUID.randomUUID().toString())
            .put("session", sessionId ?: JSONObject.NULL)
            .put("ts", SystemClock.elapsedRealtime() / 1000.0)
            .put("data", data)
        ws.send(envelope.toString())
    }

    fun disconnect() {
        connected = false
        sessionId = null
        captureHoldActive = false
        val oldSocket = socket
        socket = null
        oldSocket?.close(1000, "User stopped Airfall")
    }
}
