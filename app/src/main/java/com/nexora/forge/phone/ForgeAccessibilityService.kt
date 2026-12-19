package com.nexora.forge.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ForgeAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ForgeAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }

    private var overlayView: android.view.View? = null
    private val stopRequested = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun isStopRequested(): Boolean = stopRequested.get()
    fun clearStop() { stopRequested.set(false) }
    fun requestStop() { stopRequested.set(true) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        removeOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeOverlay()
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No-op. We query on demand.
    }

    override fun onInterrupt() {
        // No-op
    }

    fun showOverlay() {
        mainHandler.post {
            if (overlayView != null) return@post
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val padH = dp(14)
                val padV = dp(10)
                setPadding(padH, padV, padH, padV)
                background = GradientDrawable().apply {
                    cornerRadius = dp(28).toFloat()
                    setColor(0xE61A2B2F.toInt())
                }
            }

            val label = TextView(this).apply {
                text = "AI is controlling your phone"
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
            }
            val stop = TextView(this).apply {
                text = "  Stop  "
                setTextColor(0xFFB8F0F7.toInt())
                textSize = 14f
                setPadding(dp(12), dp(6), dp(4), dp(6))
                setOnClickListener {
                    requestStop()
                    removeOverlay()
                }
            }
            container.addView(label)
            container.addView(stop)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(24)
            }

            runCatching {
                wm.addView(container, params)
                overlayView = container
            }
        }
    }

    fun removeOverlay() {
        mainHandler.post {
            val view = overlayView ?: return@post
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            runCatching { wm.removeView(view) }
            overlayView = null
        }
    }

    fun performTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 100)
        return dispatchGestureSync(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun performScroll(direction: String): Boolean {
        val dm = resources.displayMetrics
        val width = dm.widthPixels.toFloat()
        val height = dm.heightPixels.toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val distance = height * 0.35f
        val path = Path()
        when (direction.lowercase()) {
            "down" -> { path.moveTo(cx, cy + distance / 2); path.lineTo(cx, cy - distance / 2) }
            "up" -> { path.moveTo(cx, cy - distance / 2); path.lineTo(cx, cy + distance / 2) }
            "left" -> { path.moveTo(cx + distance / 2, cy); path.lineTo(cx - distance / 2, cy) }
            "right" -> { path.moveTo(cx - distance / 2, cy); path.lineTo(cx + distance / 2, cy) }
            else -> { path.moveTo(cx, cy + distance / 2); path.lineTo(cx, cy - distance / 2) }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 300)
        return dispatchGestureSync(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun tapText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNodeByText(root, text) ?: return false
        val rect = android.graphics.Rect()
        target.getBoundsInScreen(rect)
        if (rect.isEmpty) {
            return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        return performTap(rect.exactCenterX(), rect.exactCenterY())
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = findFocusedInput(root) ?: return false
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "(no active window)"
        val sb = StringBuilder()
        collectNodeText(root, sb, 0)
        val out = sb.toString().trim()
        return out.ifBlank { "(screen has no readable text)" }.take(8000)
    }

    private fun collectNodeText(node: AccessibilityNodeInfo, sb: StringBuilder, depth: Int) {
        if (depth > 30) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
        val id = node.viewIdResourceName ?: ""
        val clickable = node.isClickable
        val label = when {
            text.isNotBlank() -> text
            desc.isNotBlank() -> desc
            else -> ""
        }
        if (label.isNotBlank()) {
            sb.append("  ".repeat(depth.coerceAtMost(10)))
            sb.append("[$cls]")
            if (id.isNotBlank()) sb.append("($id)")
            if (clickable) sb.append(" {clickable}")
            sb.append(": ")
            sb.append(label.replace("\n", " "))
            sb.append('\n')
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectNodeText(child, sb, depth + 1)
        }
    }

    private fun findNodeByText(node: AccessibilityNodeInfo, needle: String): AccessibilityNodeInfo? {
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.contains(needle, ignoreCase = true) || desc.contains(needle, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeByText(child, needle)
            if (found != null) return found
        }
        return null
    }

    private fun findFocusedInput(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isFocused && (node.className?.contains("EditText") == true || node.isEditable)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFocusedInput(child)
            if (found != null) return found
        }
        // fallback: any editable
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (child.isEditable) return child
        }
        return null
    }

    private fun dispatchGestureSync(gesture: GestureDescription): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                ok = true
                latch.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                ok = false
                latch.countDown()
            }
        }, null)
        if (!dispatched) return false
        latch.await(3, TimeUnit.SECONDS)
        return ok
    }

    private fun dp(value: Int): Int {
        val density = resources.displayMetrics.density
        return (value * density).toInt()
    }
}
