package ru.golosdushi.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Read-only screen observer. It never clicks, types, or sends captured content
 * outside the app. Password and editable text fields are intentionally omitted.
 */
class AgentAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val root = rootInActiveWindow ?: return
        // Keep the last external-app snapshot when the user returns to MobileAgent.
        if (root.packageName?.toString() == packageName) {
            root.recycle()
            return
        }
        try {
            val lines = mutableListOf<String>()
            collectVisibleText(root, lines, 0)
            val snapshot = lines.distinct().take(MAX_LINES).joinToString("\n").take(MAX_CHARS)
            if (snapshot.isNotBlank()) {
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("snapshot", snapshot)
                    .putString("captured_at", time)
                    .putString("package_name", root.packageName?.toString().orEmpty())
                    .apply()
            }
        } catch (_: Exception) {
            // Accessibility trees can change while being traversed.
        } finally {
            root.recycle()
        }
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo, output: MutableList<String>, depth: Int) {
        if (depth > MAX_DEPTH || output.size >= MAX_LINES) return
        if (!node.isVisibleToUser) return

        val isPassword = node.isPassword
        val isEditable = node.isEditable
        if (!isPassword && !isEditable) {
            val text = node.text?.toString()?.trim().orEmpty()
            val description = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotBlank()) output.add(text)
            if (description.isNotBlank() && description != text) output.add(description)
        }

        for (index in 0 until node.childCount) {
            if (output.size >= MAX_LINES) break
            val child = node.getChild(index) ?: continue
            try {
                collectVisibleText(child, output, depth + 1)
            } finally {
                child.recycle()
            }
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val PREFS = "agent_screen"
        private const val MAX_DEPTH = 30
        private const val MAX_LINES = 150
        private const val MAX_CHARS = 12000
    }
}
