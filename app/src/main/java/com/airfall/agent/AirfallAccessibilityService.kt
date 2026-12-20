package com.airfall.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AirfallAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun hasSecureField(): Boolean {
        val root = rootInActiveWindow ?: return true
        return try { containsPassword(root) } finally { root.recycle() }
    }

    private fun containsPassword(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = containsPassword(child)
            child.recycle()
            if (found) return true
        }
        return false
    }

    fun tap(x: Float, y: Float): Boolean = gesture(x, y, x, y)
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean = gesture(x1, y1, x2, y2)

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        var success = false
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            val stroke = GestureDescription.StrokeDescription(path, 0, if (x1 == x2 && y1 == y2) 80 else 350)
            val sent = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) { success = true; latch.countDown() }
                    override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
                }, null)
            if (!sent) latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        return success
    }

    fun typeText(text: String): Boolean {
        var success = false
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val root = rootInActiveWindow
                val node = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: findEditable(root)
                if (node != null) {
                    val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
                    success = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    node.recycle()
                }
                root?.recycle()
            } finally { latch.countDown() }
        }
        latch.await(2, TimeUnit.SECONDS)
        return success
    }

    private fun findEditable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isEditable && root.isEnabled) return AccessibilityNodeInfo.obtain(root)
        for (i in 0 until root.childCount) {
            val found = findEditable(root.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun press(key: String): Boolean {
        return when (key.lowercase()) {
            "back", "esc", "escape" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents", "overview" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "enter", "return", "space" -> {
                var result = false
                val latch = CountDownLatch(1)
                Handler(Looper.getMainLooper()).post {
                    val root = rootInActiveWindow
                    val node = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    result = node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    node?.recycle(); root?.recycle(); latch.countDown()
                }
                latch.await(2, TimeUnit.SECONDS)
                result
            }
            else -> false
        }
    }

    companion object {
        @Volatile var instance: AirfallAccessibilityService? = null
    }
}

object AndroidCommandExecutor {
    fun execute(line: String): Pair<Boolean, String> {
        val service = AirfallAccessibilityService.instance ?: return false to "accessibility_not_enabled"
        val parts = line.trim().split(Regex("\\s+"), limit = 3)
        if (parts.isEmpty()) return false to "bad_command"
        return try {
            when (parts[0].lowercase()) {
                "click", "tap" -> {
                    if (parts.size < 3) false to "bad_command"
                    else service.tap(parts[1].toFloat(), parts[2].toFloat()).let { it to if (it) "" else "gesture_failed" }
                }
                "type" -> {
                    val raw = line.trim().removePrefix("type").trim()
                    val text = try { org.json.JSONArray("[" + raw + "]").optString(0) } catch (_: Exception) { raw.trim('"') }
                    service.typeText(text).let { it to if (it) "" else "no_editable_field" }
                }
                "press" -> {
                    val key = parts.getOrNull(1) ?: return false to "bad_command"
                    service.press(key).let { it to if (it) "" else "unsupported_key" }
                }
                "scroll" -> {
                    if (parts.size < 3) false to "bad_command"
                    else {
                        val dx = parts[1].toFloat(); val dy = parts[2].toFloat()
                        val metrics = AirfallApp.context.resources.displayMetrics
                        val cx = metrics.widthPixels / 2f; val cy = metrics.heightPixels / 2f
                        service.swipe(cx, cy, (cx - dx).coerceIn(0f, metrics.widthPixels.toFloat()), (cy - dy).coerceIn(0f, metrics.heightPixels.toFloat())).let { it to if (it) "" else "gesture_failed" }
                    }
                }
                "wait" -> {
                    Thread.sleep((parts.getOrNull(1)?.toLongOrNull() ?: 500L).coerceIn(0L, 5000L))
                    true to ""
                }
                "say", "answer", "inspect", "task" -> true to ""
                else -> false to "unsupported_command"
            }
        } catch (e: Exception) {
            false to (e.message ?: "command_failed")
        }
    }
}
