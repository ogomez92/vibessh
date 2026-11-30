package com.ogomez92.vibessh.ui.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

/**
 * Captures raw keystrokes for the terminal, from both hardware keyboards and on-screen keyboards.
 * A plain EditText cannot do this: it would swallow arrows, Tab, Ctrl combinations and Backspace.
 */
@SuppressLint("ViewConstructor")
class TerminalInputView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onKey(event: KeyEvent): Boolean
        fun onText(text: String)
        fun onDeleteBackward(count: Int)
    }

    var hint: String = ""
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }

    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
    }

    var textColor: Int
        get() = paint.color
        set(value) {
            paint.color = value
            invalidate()
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnClickListener { showKeyboard() }
    }

    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // Visible-password stops keyboards from auto-correcting or holding text in a composing region.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return TerminalInputConnection()
    }

    /**
     * Keyboard events are handled before the input method sees them. Otherwise an active soft keyboard
     * can turn some keystrokes into asynchronous text commits while others arrive as key events, which
     * reorders what the user typed. Keys sent by the soft keyboard itself skip this stage and arrive
     * through [onKeyDown] or the input connection instead.
     */
    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK && handleKey(event)) return true
        return super.dispatchKeyEventPreIme(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = handleKey(event) || super.onKeyUp(keyCode, event)

    private val handledDowns = mutableSetOf<Int>()

    /** Consumes a key-up only when its key-down was used, so unhandled keys keep their default behaviour. */
    private fun handleKey(event: KeyEvent): Boolean = when (event.action) {
        KeyEvent.ACTION_DOWN -> listener.onKey(event).also { if (it) handledDowns += event.keyCode }
        KeyEvent.ACTION_UP -> handledDowns.remove(event.keyCode)
        else -> false
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = EditText::class.java.name
        info.isEditable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val padding = paddingStart.toFloat().coerceAtLeast(paint.textSize)
        val text = TextUtils.ellipsize(hint, paint, width - 2 * padding, TextUtils.TruncateAt.END)
        val baseline = height / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(text, 0, text.length, padding, baseline, paint)
    }

    private inner class TerminalInputConnection : BaseInputConnection(this@TerminalInputView, true) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            super.commitText(text, newCursorPosition)
            flush()
            return true
        }

        override fun finishComposingText(): Boolean {
            super.finishComposingText()
            flush()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            val pending = editable
            if (pending.isNullOrEmpty()) {
                listener.onDeleteBackward(beforeLength.coerceAtLeast(1))
                return true
            }
            return super.deleteSurroundingText(beforeLength, afterLength)
        }

        private fun flush() {
            val pending = editable ?: return
            val text = pending.toString()
            pending.clear()
            if (text.isNotEmpty()) listener.onText(text)
        }
    }
}
