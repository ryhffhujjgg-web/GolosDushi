package ru.golosdushi.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AgentAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events will feed the agent's observation loop in a later stage.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun readWindowText(): String {
        val root = rootInActiveWindow ?: return ""
        val lines = mutableListOf<String>()
        collectText(root, lines, 0)
        return lines.distinct().take(120).joinToString("\n")
    }

    private fun collectText(node: AccessibilityNodeInfo, output: MutableList<String>, depth: Int) {
        if (depth > 35 || output.size >= 160) return
        val text = node.text?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) output.add(text)
        if (description.isNotBlank() && description != text) output.add(description)
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collectText(child, output, depth + 1)
        }
    }

    companion object {
        @Volatile private var instance: AgentAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        fun readVisibleScreen(): String = instance?.readWindowText().orEmpty()
    }
}
