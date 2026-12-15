package com.herdofhelpers.helperboard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional Accessibility helper (raven575 05:44 UTC 12-14, TEST BUILDS ONLY): when you hold ⏎ in an app that ignores
 * every key a keyboard can send, the keyboard asks this helper to tap that app's own Send button.
 *
 * It is off until you turn it on in Android's Accessibility settings. It listens to no events and keeps nothing: it
 * only looks at the screen when the keyboard asks, only in the app whose box you are typing in, and it only taps a
 * button whose label says send. Worst case if misused: an Accessibility service CAN read and tap anything on screen,
 * which is why it does nothing on its own.
 */
class SendHelper : AccessibilityService() {
    override fun onServiceConnected() { live = this }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }
    override fun onUnbind(intent: android.content.Intent?): Boolean { if (live === this) live = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Taps the Send button in [pkg]'s window. False if the helper found none. */
    private fun tapSend(pkg: String): Boolean {
        val win = windows.firstOrNull { it.root?.packageName?.toString() == pkg && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = win?.root ?: rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg } ?: return false
        val found = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40) return
            val label = ((n.contentDescription ?: "").toString() + " " + (n.text ?: "").toString()).trim().lowercase()
            if (n.isVisibleToUser && n.isEnabled && WORDS.any { label == it || label.startsWith("$it ") }) found += n
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        // The lowest one on screen is next to the box you are typing in.
        val pick = found.maxByOrNull { val r = android.graphics.Rect(); it.getBoundsInScreen(r); r.bottom } ?: return false
        var n: AccessibilityNodeInfo? = pick
        while (n != null && !n.isClickable) n = n.parent
        return (n ?: return false).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    companion object {
        private val WORDS = listOf("send", "send message", "submit", "post", "reply")
        @Volatile private var live: SendHelper? = null
        val isOn get() = live != null
        fun tapSend(pkg: String): Boolean = live?.tapSend(pkg) ?: false
    }
}
