package com.ogomez92.vibessh.data.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Non-secret user preferences. */
class SettingsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { it.toSettings() }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    private fun Preferences.toSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            themeMode = enumOrDefault(this[Keys.themeMode], defaults.themeMode),
            dynamicColor = this[Keys.dynamicColor] ?: defaults.dynamicColor,
            terminalTheme = enumOrDefault(this[Keys.terminalTheme], defaults.terminalTheme),
            terminalFontSize = this[Keys.terminalFontSize] ?: defaults.terminalFontSize,
            ignoreAnsiColors = this[Keys.ignoreAnsiColors] ?: defaults.ignoreAnsiColors,
            announceOutput = this[Keys.announceOutput] ?: defaults.announceOutput,
            announceInBackground = this[Keys.announceInBackground] ?: defaults.announceInBackground,
            announceEcho = this[Keys.announceEcho] ?: defaults.announceEcho,
            cursorFeedback = this[Keys.cursorFeedback] ?: defaults.cursorFeedback,
            announceFullScreenApps = this[Keys.announceFullScreenApps] ?: defaults.announceFullScreenApps,
            inputMode = enumOrDefault(this[Keys.inputMode], defaults.inputMode),
            extraKeys = enumOrDefault(this[Keys.extraKeys], defaults.extraKeys),
            autoReconnect = this[Keys.autoReconnect] ?: defaults.autoReconnect,
            keepAliveSeconds = this[Keys.keepAliveSeconds] ?: defaults.keepAliveSeconds,
            keepCpuAwake = this[Keys.keepCpuAwake] ?: defaults.keepCpuAwake,
            keepScreenOn = this[Keys.keepScreenOn] ?: defaults.keepScreenOn,
            scrollbackLines = this[Keys.scrollbackLines] ?: defaults.scrollbackLines,
            showHiddenFiles = this[Keys.showHiddenFiles] ?: defaults.showHiddenFiles,
            downloadTreeUri = this[Keys.downloadTreeUri],
        )
    }

    private fun MutablePreferences.write(s: AppSettings) {
        this[Keys.themeMode] = s.themeMode.name
        this[Keys.dynamicColor] = s.dynamicColor
        this[Keys.terminalTheme] = s.terminalTheme.name
        this[Keys.terminalFontSize] = s.terminalFontSize
        this[Keys.ignoreAnsiColors] = s.ignoreAnsiColors
        this[Keys.announceOutput] = s.announceOutput
        this[Keys.announceInBackground] = s.announceInBackground
        this[Keys.announceEcho] = s.announceEcho
        this[Keys.cursorFeedback] = s.cursorFeedback
        this[Keys.announceFullScreenApps] = s.announceFullScreenApps
        this[Keys.inputMode] = s.inputMode.name
        this[Keys.extraKeys] = s.extraKeys.name
        this[Keys.autoReconnect] = s.autoReconnect
        this[Keys.keepAliveSeconds] = s.keepAliveSeconds
        this[Keys.keepCpuAwake] = s.keepCpuAwake
        this[Keys.keepScreenOn] = s.keepScreenOn
        this[Keys.scrollbackLines] = s.scrollbackLines
        this[Keys.showHiddenFiles] = s.showHiddenFiles
        if (s.downloadTreeUri != null) this[Keys.downloadTreeUri] = s.downloadTreeUri else remove(Keys.downloadTreeUri)
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val terminalTheme = stringPreferencesKey("terminal_theme")
        val terminalFontSize = floatPreferencesKey("terminal_font_size")
        val ignoreAnsiColors = booleanPreferencesKey("ignore_ansi_colors")
        val announceOutput = booleanPreferencesKey("announce_output")
        val announceInBackground = booleanPreferencesKey("announce_in_background")
        val announceEcho = booleanPreferencesKey("announce_echo")
        val cursorFeedback = booleanPreferencesKey("cursor_feedback")
        val announceFullScreenApps = booleanPreferencesKey("announce_full_screen_apps")
        val inputMode = stringPreferencesKey("input_mode")
        val extraKeys = stringPreferencesKey("extra_keys")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val keepAliveSeconds = intPreferencesKey("keepalive_seconds")
        val keepCpuAwake = booleanPreferencesKey("keep_cpu_awake")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val scrollbackLines = intPreferencesKey("scrollback_lines")
        val showHiddenFiles = booleanPreferencesKey("show_hidden_files")
        val downloadTreeUri = stringPreferencesKey("download_tree_uri")
    }
}
