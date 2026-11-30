package com.ogomez92.vibessh.terminal

import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.termux.terminal.KeyHandler

/** Modifier keys latched from the on-screen extra keys row. */
data class StickyModifiers(val ctrl: Boolean = false, val alt: Boolean = false) {
    val any: Boolean get() = ctrl || alt
}

/**
 * Translates Android key events into the byte sequences an xterm sends. Stateful only for dead
 * keys (accents typed as two key presses).
 */
class KeyMapper {
    private var pendingAccent = 0

    fun map(event: KeyEvent, cursorKeysApp: Boolean, keypadApp: Boolean, sticky: StickyModifiers = StickyModifiers()): String? {
        // Back must keep working as navigation; Escape has its own key.
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return null

        val meta = event.metaState
        val ctrl = event.isCtrlPressed || sticky.ctrl
        val leftAlt = meta and KeyEvent.META_ALT_LEFT_ON != 0
        val alt = leftAlt || sticky.alt
        var keyMod = 0
        if (ctrl) keyMod = keyMod or KeyHandler.KEYMOD_CTRL
        if (alt || event.isAltPressed) keyMod = keyMod or KeyHandler.KEYMOD_ALT
        if (event.isShiftPressed) keyMod = keyMod or KeyHandler.KEYMOD_SHIFT
        if (event.isNumLockOn) keyMod = keyMod or KeyHandler.KEYMOD_NUM_LOCK

        KeyHandler.getCode(event.keyCode, keyMod, cursorKeysApp, keypadApp)?.let { return it }

        // Right Alt acts as AltGr for international layouts; left Alt becomes an Escape prefix.
        var charMeta = meta and (KeyEvent.META_CTRL_MASK or KeyEvent.META_META_MASK).inv()
        if (leftAlt) charMeta = charMeta and (KeyEvent.META_ALT_MASK).inv()
        val unicode = event.getUnicodeChar(charMeta)
        if (unicode == 0) return null

        if (unicode and KeyCharacterMap.COMBINING_ACCENT != 0) {
            pendingAccent = unicode and KeyCharacterMap.COMBINING_ACCENT_MASK
            return null
        }
        var codePoint = unicode
        if (pendingAccent != 0) {
            val combined = KeyCharacterMap.getDeadChar(pendingAccent, codePoint)
            if (combined != 0) codePoint = combined
            pendingAccent = 0
        }
        return applyModifiers(String(Character.toChars(codePoint)), ctrl, alt)
    }

    /** Builds the sequence for a key pressed on the on-screen extra keys row. */
    fun special(keyCode: Int, cursorKeysApp: Boolean, keypadApp: Boolean, sticky: StickyModifiers): String? {
        var keyMod = 0
        if (sticky.ctrl) keyMod = keyMod or KeyHandler.KEYMOD_CTRL
        if (sticky.alt) keyMod = keyMod or KeyHandler.KEYMOD_ALT
        return KeyHandler.getCode(keyCode, keyMod, cursorKeysApp, keypadApp)
    }

    companion object {
        /** Applies Ctrl/Alt to text typed on the soft keyboard (only the first character is modified). */
        fun applyModifiers(text: String, ctrl: Boolean, alt: Boolean): String {
            if (text.isEmpty() || (!ctrl && !alt)) return text
            var first = text.codePointAt(0)
            if (ctrl) controlCode(first)?.let { first = it }
            val rest = text.substring(Character.charCount(text.codePointAt(0)))
            val head = String(Character.toChars(first))
            return (if (alt) "\u001b" else "") + head + rest
        }

        /** The control character a terminal sends for Ctrl + [codePoint], or null if there is none. */
        fun controlCode(codePoint: Int): Int? = when (val c = codePoint.toChar()) {
            in 'a'..'z' -> c - 'a' + 1
            in 'A'..'Z' -> c - 'A' + 1
            ' ', '@', '2' -> 0
            '[', '3' -> 27
            '\\', '4' -> 28
            ']', '5' -> 29
            '^', '6', '~' -> 30
            '_', '7', '/', '-' -> 31
            '?', '8' -> 127
            else -> null
        }
    }
}
