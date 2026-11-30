package com.ogomez92.vibessh.system

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Speaks text through the active screen reader (TalkBack, Jieshuo, BRLTTY...), which also shows it
 * on a connected braille display. Works without a focused view, so terminal output can be
 * announced while focus is elsewhere.
 */
class AccessibilityAnnouncer(private val context: Context) {
    private val manager = context.getSystemService(AccessibilityManager::class.java)

    val isScreenReaderActive: Boolean get() = manager?.isEnabled == true

    fun announce(text: CharSequence) {
        if (text.isBlank() || !isScreenReaderActive) return
        val event = newAnnouncement().apply {
            packageName = context.packageName
            className = AccessibilityAnnouncer::class.java.name
            this.text.add(text)
        }
        // Throws if the service turns off between the check and the call; nothing to do then.
        runCatching { manager.sendAccessibilityEvent(event) }
    }

    @Suppress("DEPRECATION")
    private fun newAnnouncement(): AccessibilityEvent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        } else {
            AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        }
}
