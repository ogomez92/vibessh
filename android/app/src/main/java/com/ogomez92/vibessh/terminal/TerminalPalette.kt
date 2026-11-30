package com.ogomez92.vibessh.terminal

import androidx.compose.ui.graphics.Color
import com.ogomez92.vibessh.data.settings.TerminalTheme

/** Colors for the 256 xterm indexes plus the default foreground, background and cursor. */
data class TerminalPalette(
    val foreground: Color,
    val background: Color,
    val cursor: Color,
    private val ansi: List<Color>,
) {
    init {
        require(ansi.size == 16) { "Need exactly 16 ANSI colors" }
    }

    fun indexed(index: Int): Color = when (index) {
        in 0..15 -> ansi[index]
        in 16..231 -> {
            val i = index - 16
            Color(cubeLevel(i / 36), cubeLevel((i / 6) % 6), cubeLevel(i % 6))
        }
        in 232..255 -> {
            val level = 8 + (index - 232) * 10
            Color(level, level, level)
        }
        INDEX_BACKGROUND -> background
        INDEX_CURSOR -> cursor
        else -> foreground
    }

    private fun cubeLevel(step: Int) = if (step == 0) 0 else 55 + step * 40

    companion object {
        const val INDEX_FOREGROUND = 256
        const val INDEX_BACKGROUND = 257
        const val INDEX_CURSOR = 258

        fun forTheme(theme: TerminalTheme): TerminalPalette = when (theme) {
            TerminalTheme.Classic -> TerminalPalette(
                foreground = Color(0xFFE6E6E6),
                background = Color(0xFF121212),
                cursor = Color(0xFFFFD54F),
                ansi = listOf(
                    0xFF2E2E2E, 0xFFFF6E6E, 0xFF6EDB6E, 0xFFE8D25C, 0xFF7AA7FF, 0xFFE58AE5, 0xFF5FD7D7, 0xFFD0D0D0,
                    0xFF8A8A8A, 0xFFFF9090, 0xFF95F095, 0xFFFFF08A, 0xFFA5C4FF, 0xFFFFB0FF, 0xFF8AF5F5, 0xFFFFFFFF,
                ).map(::Color),
            )
            // Every color here keeps at least 7:1 contrast against black (WCAG AAA) except index 0.
            TerminalTheme.HighContrast -> TerminalPalette(
                foreground = Color.White,
                background = Color.Black,
                cursor = Color(0xFFFFFF00),
                ansi = listOf(
                    0xFF000000, 0xFFFF8080, 0xFF66FF66, 0xFFFFFF55, 0xFF99BBFF, 0xFFFF99FF, 0xFF66FFFF, 0xFFFFFFFF,
                    0xFFBBBBBB, 0xFFFFA0A0, 0xFFA0FFA0, 0xFFFFFFA0, 0xFFC0D4FF, 0xFFFFC0FF, 0xFFA0FFFF, 0xFFFFFFFF,
                ).map(::Color),
            )
            TerminalTheme.Light -> TerminalPalette(
                foreground = Color(0xFF111111),
                background = Color(0xFFFFFFFF),
                cursor = Color(0xFF0040C0),
                ansi = listOf(
                    0xFF000000, 0xFFB00000, 0xFF006400, 0xFF7A5C00, 0xFF0033B3, 0xFF8B008B, 0xFF006B6B, 0xFF5A5A5A,
                    0xFF404040, 0xFFD00000, 0xFF007F00, 0xFF8F6B00, 0xFF0040E0, 0xFFA000A0, 0xFF008080, 0xFF202020,
                ).map(::Color),
            )
        }
    }
}
