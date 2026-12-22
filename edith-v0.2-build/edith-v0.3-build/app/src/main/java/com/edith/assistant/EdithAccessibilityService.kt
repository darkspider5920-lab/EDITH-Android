package com.edith.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class EdithAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val root = rootInActiveWindow ?: return

                try {
                    val output = LinkedHashSet<String>()
                    collect(root, output)
                    screenText = output.joinToString(". ").take(10000)
                    lastUpdated = System.currentTimeMillis()
                } finally {
                    root.recycle()
                }
            }
        }
    }

    private fun collect(
        node: AccessibilityNodeInfo,
        output: MutableSet<String>
    ) {
        node.text?.toString()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(output::add)

        node.contentDescription?.toString()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let(output::add)

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                collect(child, output)
            } finally {
                child.recycle()
            }
        }
    }

    override fun onInterrupt() {
        screenText = ""
        lastUpdated = 0L
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    override fun onDestroy() {
        if (active === this) active = null
        screenText = ""
        lastUpdated = 0L
        super.onDestroy()
    }

    companion object {
        @Volatile
        var screenText: String = ""

        @Volatile
        var lastUpdated: Long = 0L

        @Volatile
        private var active: EdithAccessibilityService? = null

        fun isConnected(): Boolean = active != null

        fun swipe(next: Boolean): Boolean {
            val service = active ?: return false

            val metrics = service.resources.displayMetrics
            val x = metrics.widthPixels * 0.5f

            val startY = if (next) metrics.heightPixels * 0.78f
                         else metrics.heightPixels * 0.28f

            val endY = if (next) metrics.heightPixels * 0.28f
                       else metrics.heightPixels * 0.78f

            val path = Path().apply {
                moveTo(x, startY)
                lineTo(x, endY)
            }

            val gesture = GestureDescription.Builder()
                .addStroke(
                    GestureDescription.StrokeDescription(path, 0, 350)
                )
                .build()

            return try {
                service.dispatchGesture(gesture, null, null)
            } catch (_: Exception) {
                false
            }
        }
    }
}
