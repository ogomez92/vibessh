package com.ogomez92.vibessh.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable data object ServersRoute
@Serializable data object TerminalRoute
@Serializable data object FilesRoute
@Serializable data object MacrosRoute
@Serializable data object SettingsRoute

@Serializable data class ServerEditRoute(val serverId: String? = null)
@Serializable data class MacroEditRoute(val macroId: String? = null)
@Serializable data class MacroRunRoute(val runId: String)
@Serializable data object KeysRoute
@Serializable data object KnownHostsRoute
@Serializable data object BackupRoute
@Serializable data object SshImportRoute

/** The five tabs. Sub-screens are listed so the right tab stays highlighted while they are open. */
enum class TopLevel(
    val route: Any,
    val label: String,
    val icon: ImageVector,
    private val children: List<KClass<*>> = emptyList(),
) {
    Servers(ServersRoute, "Servers", Icons.Filled.Dns, listOf(ServerEditRoute::class, SshImportRoute::class)),
    Terminal(TerminalRoute, "Terminal", Icons.Filled.Terminal),
    Files(FilesRoute, "Files", Icons.Filled.Folder),
    Macros(MacrosRoute, "Macros", Icons.Filled.PlayCircle, listOf(MacroEditRoute::class, MacroRunRoute::class)),
    Settings(SettingsRoute, "Settings", Icons.Filled.Settings, listOf(KeysRoute::class, KnownHostsRoute::class, BackupRoute::class));

    fun matches(destination: NavDestination): Boolean =
        destination.hasRoute(route::class) || children.any { destination.hasRoute(it) }

    companion object {
        fun of(destination: NavDestination?): TopLevel? = destination?.let { d -> entries.firstOrNull { it.matches(d) } }
    }
}

/** App-wide keyboard shortcuts handled by the activity. */
sealed interface GlobalShortcut {
    data class OpenTab(val tab: TopLevel) : GlobalShortcut
    data object NewServer : GlobalShortcut

    companion object {
        /**
         * App-wide shortcuts use Ctrl+Shift so plain Ctrl combinations keep reaching the terminal.
         * The terminal must let these through, since it sees keys before the activity does.
         */
        fun from(event: android.view.KeyEvent): GlobalShortcut? {
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return null
            if (!event.isCtrlPressed || !event.isShiftPressed || event.isAltPressed) return null
            return when (event.keyCode) {
                in android.view.KeyEvent.KEYCODE_1 until android.view.KeyEvent.KEYCODE_1 + TopLevel.entries.size ->
                    OpenTab(TopLevel.entries[event.keyCode - android.view.KeyEvent.KEYCODE_1])
                android.view.KeyEvent.KEYCODE_N -> NewServer
                else -> null
            }
        }
    }
}
