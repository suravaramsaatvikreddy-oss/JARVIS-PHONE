package com.jarvis.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class JarvisAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun nodes(node: AccessibilityNodeInfo? = rootInActiveWindow): List<AccessibilityNodeInfo> =
        if (node == null) emptyList()
        else listOf(node) + (0 until node.childCount).flatMap { i -> node.getChild(i)?.let { nodes(it) }.orEmpty() }

    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString().orEmpty()

    fun summary(): String = nodes().filter { it.isVisibleToUser && !it.isPassword }
        .map { label(it) }.filter { it.isNotBlank() }.distinct().take(8).joinToString(". ")

    fun click(text: String): Boolean {
        var node = nodes().firstOrNull { it.isVisibleToUser && label(it).equals(text, true) }
        while (node != null && !node.isClickable) node = node.parent
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    fun scroll(down: Boolean): Boolean = nodes().firstOrNull { it.isScrollable }?.performAction(
        if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true

    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
    }
}
