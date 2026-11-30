package com.ogomez92.vibessh.data.settings

enum class ThemeMode(val label: String) {
    System("Follow system"),
    Light("Light"),
    Dark("Dark"),
    HighContrastDark("High contrast dark"),
    HighContrastLight("High contrast light"),
}

enum class TerminalTheme(val label: String) {
    Classic("Classic (light text on dark)"),
    HighContrast("High contrast (white on black)"),
    Light("Light (dark text on white)"),
}

enum class InputMode(val label: String) {
    /** Every keystroke is sent immediately, like a desktop terminal. */
    Direct("Direct: keys go straight to the server"),

    /** Text is edited locally and sent when Enter is pressed. Friendlier for screen readers. */
    Line("Line: edit a command, then send it"),
}

enum class ExtraKeysMode(val label: String) {
    Auto("Only without a hardware keyboard"),
    Always("Always"),
    Never("Never"),
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val terminalTheme: TerminalTheme = TerminalTheme.Classic,
    val terminalFontSize: Float = DEFAULT_FONT_SIZE,
    val ignoreAnsiColors: Boolean = false,
    val announceOutput: Boolean = true,
    val announceInBackground: Boolean = false,
    val announceEcho: Boolean = false,
    val cursorFeedback: Boolean = true,
    val announceFullScreenApps: Boolean = true,
    val inputMode: InputMode = InputMode.Direct,
    val extraKeys: ExtraKeysMode = ExtraKeysMode.Auto,
    val autoReconnect: Boolean = true,
    val keepAliveSeconds: Int = DEFAULT_KEEPALIVE_SECONDS,
    val keepCpuAwake: Boolean = true,
    val keepScreenOn: Boolean = false,
    val scrollbackLines: Int = DEFAULT_SCROLLBACK,
    val showHiddenFiles: Boolean = false,
    val downloadTreeUri: String? = null,
) {
    companion object {
        const val DEFAULT_FONT_SIZE = 14f
        const val MIN_FONT_SIZE = 8f
        const val MAX_FONT_SIZE = 40f
        const val DEFAULT_KEEPALIVE_SECONDS = 30
        const val DEFAULT_SCROLLBACK = 3000
    }
}
