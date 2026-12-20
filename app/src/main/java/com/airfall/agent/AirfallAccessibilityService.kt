package com.airfall.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Path
import android.net.Uri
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

    fun tap(x: Float, y: Float): Boolean = gesture(x, y, x, y, 80)
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean = gesture(x1, y1, x2, y2, 350)

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long): Boolean {
        var success = false
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            val stroke = GestureDescription.StrokeDescription(path, 0, duration)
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
                val node = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
                if (node != null) {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    // Paste inserts at the current cursor; ACTION_SET_TEXT replaces the whole field.
                    clipboard.setPrimaryClip(ClipData.newPlainText("Airfall", text))
                    success = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                    if (!success) {
                        val args = Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                        }
                        success = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    }
                    node.recycle()
                }
                root?.recycle()
            } finally { latch.countDown() }
        }
        latch.await(2, TimeUnit.SECONDS)
        return success
    }

    fun selectAll(): Boolean = withFocusedNode { node ->
        val length = node.text?.length ?: 0
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, length)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
    }

    fun deleteBackward(): Boolean = withFocusedNode { node ->
        val value = node.text?.toString() ?: return@withFocusedNode false
        val start = node.textSelectionStart.coerceAtLeast(0).coerceAtMost(value.length)
        val end = node.textSelectionEnd.coerceAtLeast(start).coerceAtMost(value.length)
        if (start == 0 && end == 0) return@withFocusedNode false
        val from = if (start == end) (start - 1).coerceAtLeast(0) else start
        val updated = value.removeRange(from, end)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun withFocusedNode(action: (AccessibilityNodeInfo) -> Boolean): Boolean {
        var result = false
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                val root = rootInActiveWindow
                val node = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditable(root)
                if (node != null) { result = action(node); node.recycle() }
                root?.recycle()
            } finally { latch.countDown() }
        }
        latch.await(2, TimeUnit.SECONDS)
        return result
    }

    private fun findEditable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isEditable && root.isEnabled) return AccessibilityNodeInfo.obtain(root)
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val found = findEditable(child)
            child.recycle()
            if (found != null) return found
        }
        return null
    }

    fun press(keyValue: String): Boolean {
        val key = keyValue.lowercase().replace(" ", "")
        return when (key) {
            "back", "esc", "escape" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents", "overview" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "enter", "return" -> withFocusedNode {
                // Accessibility exposes click, not a portable synthetic Enter key event.
                it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            "space" -> typeText(" ")
            "backspace", "delete" -> deleteBackward()
            "ctrl+a", "control+a", "cmd+a" -> selectAll()
            "ctrl+v", "control+v", "cmd+v" -> withFocusedNode { it.performAction(AccessibilityNodeInfo.ACTION_PASTE) }
            else -> false
        }
    }

    companion object {
        @Volatile var instance: AirfallAccessibilityService? = null
    }
}

object AirfallCoordinates {
    @Volatile var scaleX: Float = 1f
    @Volatile var scaleY: Float = 1f
    @Volatile var maxX: Float = Float.MAX_VALUE
    @Volatile var maxY: Float = Float.MAX_VALUE
}

object AndroidCommandExecutor {
    private fun unquote(value: String): String {
        val raw = value.trim()
        return try { org.json.JSONArray("[$raw]").getString(0) } catch (_: Exception) { raw.trim('"', '\'') }
    }

    fun execute(line: String): Pair<Boolean, String> {
        val service = AirfallAccessibilityService.instance ?: return false to "accessibility_not_enabled"
        val raw = line.trim()
        val firstSpace = raw.indexOfFirst { it.isWhitespace() }
        val verb = (if (firstSpace < 0) raw else raw.substring(0, firstSpace)).lowercase()
        val args = if (firstSpace < 0) "" else raw.substring(firstSpace).trim()
        val values = args.split(Regex("\\s+")).filter { it.isNotBlank() }
        fun number(index: Int): Float? = values.getOrNull(index)?.toFloatOrNull()
        fun scaledX(value: Float) = (value * AirfallCoordinates.scaleX).coerceIn(0f, AirfallCoordinates.maxX)
        fun scaledY(value: Float) = (value * AirfallCoordinates.scaleY).coerceIn(0f, AirfallCoordinates.maxY)
        fun result(ok: Boolean, error: String) = ok to if (ok) "" else error

        return try {
            when (verb) {
                "click" -> {
                    val x = number(0) ?: return false to "click_needs_x_y"
                    val y = number(1) ?: return false to "click_needs_x_y"
                    val button = values.getOrNull(2)?.lowercase()
                    if (button == "right" || button == "middle") return false to "unsupported_touch_button"
                    val countToken = values.firstOrNull { it.matches(Regex("x[1-3]", RegexOption.IGNORE_CASE)) }
                    val count = (countToken?.drop(1)?.toIntOrNull() ?: 1).coerceIn(1, 3)
                    var ok = true
                    repeat(count) {
                        if (ok) {
                            ok = service.tap(scaledX(x), scaledY(y))
                            if (count > 1) Thread.sleep(100)
                        }
                    }
                    result(ok, "gesture_failed")
                }
                "double" -> {
                    val x = number(0) ?: return false to "double_needs_x_y"
                    val y = number(1) ?: return false to "double_needs_x_y"
                    val first = service.tap(scaledX(x), scaledY(y))
                    Thread.sleep(100)
                    result(first && service.tap(scaledX(x), scaledY(y)), "gesture_failed")
                }
                "drag" -> {
                    val x1 = number(0) ?: return false to "drag_needs_four_coordinates"
                    val y1 = number(1) ?: return false to "drag_needs_four_coordinates"
                    val x2 = number(2) ?: return false to "drag_needs_four_coordinates"
                    val y2 = number(3) ?: return false to "drag_needs_four_coordinates"
                    result(service.swipe(scaledX(x1), scaledY(y1), scaledX(x2), scaledY(y2)), "gesture_failed")
                }
                "scroll" -> {
                    val x = number(0) ?: return false to "scroll_needs_x_y_dx_dy"
                    val y = number(1) ?: return false to "scroll_needs_x_y_dx_dy"
                    val dx = number(2) ?: return false to "scroll_needs_x_y_dx_dy"
                    val dy = number(3) ?: return false to "scroll_needs_x_y_dx_dy"
                    result(service.swipe(scaledX(x), scaledY(y), scaledX(x - dx), scaledY(y - dy)), "gesture_failed")
                }
                "type" -> {
                    val text = unquote(args)
                    if (text.length > 10000) false to "text_too_long"
                    else result(service.typeText(text), "no_editable_field")
                }
                "press" -> result(service.press(args.replace(" ", "")), "unsupported_key")
                "open" -> openTarget(unquote(args))
                "wait" -> {
                    Thread.sleep((values.firstOrNull()?.toLongOrNull() ?: 500L).coerceIn(0L, 5000L))
                    true to ""
                }
                "release" -> if (args.equals("mouse", true)) true to "" else false to "unsupported_release_target"
                "say", "done", "task", "note", "inspect" -> true to ""
                "answer", "point", "circle", "arrow", "highlight", "clear", "box", "ellipse", "line", "stroke", "step", "label", "card", "text", "pen", "marker", "erase" ->
                    false to "android_overlay_not_implemented"
                "move" -> false to "touchscreen_has_no_hover"
                else -> false to "unsupported_command"
            }
        } catch (e: Exception) {
            false to (e.message ?: "command_failed")
        }
    }

    private fun openTarget(target: String): Pair<Boolean, String> {
        if (target.isBlank()) return false to "open_needs_target"
        val context = AirfallApp.context
        val url = if (target.startsWith("http://") || target.startsWith("https://") || target.startsWith("mailto:")) target
            else if (target.matches(Regex("[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(/.*)?"))) "https://$target" else null
        if (url != null) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true to ""
        }
        val pm = context.packageManager
        val direct = pm.getLaunchIntentForPackage(target)
        if (direct != null) {
            context.startActivity(direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true to ""
        }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = pm.queryIntentActivities(launcher, 0).firstOrNull {
            it.loadLabel(pm).toString().equals(target, ignoreCase = true) ||
                it.activityInfo.packageName.equals(target, ignoreCase = true)
        } ?: return false to "app_not_found"
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false to "app_not_launchable"
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true to ""
    }
}
