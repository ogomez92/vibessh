package com.ogomez92.vibessh.ui.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.ogomez92.vibessh.terminal.TerminalController
import com.ogomez92.vibessh.terminal.TerminalPalette
import com.termux.terminal.TextStyle
import com.termux.terminal.WcWidth

/** Converts one emulator row into styled text. Trailing blank cells are dropped. */
object TerminalLineRenderer {

    private data class Segment(val text: String, val style: Long, val cursor: Boolean, val significant: Boolean)

    fun render(
        terminal: TerminalController,
        row: Int,
        palette: TerminalPalette,
        ignoreColors: Boolean,
    ): AnnotatedString {
        if (!terminal.hasRow(row)) return AnnotatedString("")
        val line = terminal.rowAt(row)
        val columns = terminal.columns
        val chars = line.mText
        val used = line.spaceUsed
        val cursorCol = if (row == terminal.cursorRow && terminal.isCursorVisible) terminal.cursorCol else -1

        val segments = ArrayList<Segment>(columns)
        var column = 0
        var index = 0
        while (column < columns && index < used) {
            val codePoint = Character.codePointAt(chars, index, used)
            var end = index + Character.charCount(codePoint)
            // Keep combining marks with the character they modify.
            while (end < used) {
                val next = Character.codePointAt(chars, end, used)
                if (WcWidth.width(next) != 0) break
                end += Character.charCount(next)
            }
            val style = line.getStyle(column)
            val isCursor = column == cursorCol
            val text = String(chars, index, end - index)
            val significant = isCursor || text.isNotBlank() || TextStyle.decodeBackColor(style) != TerminalPalette.INDEX_BACKGROUND
            segments += Segment(text, style, isCursor, significant)
            column += WcWidth.width(codePoint).coerceAtLeast(1)
            index = end
        }
        if (cursorCol >= column && cursorCol < columns) {
            repeat(cursorCol - column) { segments += Segment(" ", 0, cursor = false, significant = false) }
            segments += Segment(" ", line.getStyle(cursorCol), cursor = true, significant = true)
        }

        val lastSignificant = segments.indexOfLast { it.significant }
        return buildAnnotatedString {
            var runStart = 0
            var runKey: Pair<Long, Boolean>? = null
            for (i in 0..lastSignificant) {
                val segment = segments[i]
                val key = segment.style to segment.cursor
                if (key != runKey) {
                    runKey?.let { addStyle(spanFor(it.first, it.second, palette, ignoreColors), runStart, length) }
                    runStart = length
                    runKey = key
                }
                append(segment.text)
            }
            runKey?.let { addStyle(spanFor(it.first, it.second, palette, ignoreColors), runStart, length) }
        }
    }

    private fun spanFor(style: Long, cursor: Boolean, palette: TerminalPalette, ignoreColors: Boolean): SpanStyle {
        val effect = TextStyle.decodeEffect(style)
        val bold = effect and TextStyle.CHARACTER_ATTRIBUTE_BOLD != 0
        var foreIndex = TextStyle.decodeForeColor(style)
        if (bold && foreIndex in 0..7) foreIndex += 8

        var fg = if (ignoreColors) palette.foreground else resolve(foreIndex, palette)
        var bg = if (ignoreColors) palette.background else resolve(TextStyle.decodeBackColor(style), palette)
        if (effect and TextStyle.CHARACTER_ATTRIBUTE_INVERSE != 0) {
            val swap = fg
            fg = bg
            bg = swap
        }
        if (cursor) {
            fg = palette.background
            bg = palette.cursor
        }
        if (effect and TextStyle.CHARACTER_ATTRIBUTE_INVISIBLE != 0) fg = bg
        if (effect and TextStyle.CHARACTER_ATTRIBUTE_DIM != 0 && !ignoreColors) fg = fg.copy(alpha = DIM_ALPHA)

        val decorations = buildList {
            if (effect and TextStyle.CHARACTER_ATTRIBUTE_UNDERLINE != 0) add(TextDecoration.Underline)
            if (effect and TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH != 0) add(TextDecoration.LineThrough)
        }
        return SpanStyle(
            color = fg,
            background = if (bg == palette.background) Color.Unspecified else bg,
            fontWeight = if (bold) FontWeight.Bold else null,
            fontStyle = if (effect and TextStyle.CHARACTER_ATTRIBUTE_ITALIC != 0) FontStyle.Italic else null,
            textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
        )
    }

    private fun resolve(color: Int, palette: TerminalPalette): Color =
        if (color and TRUE_COLOR_MASK == TRUE_COLOR_MASK) Color(color) else palette.indexed(color)

    private const val TRUE_COLOR_MASK = 0xff000000.toInt()
    private const val DIM_ALPHA = 0.7f
}
