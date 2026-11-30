package com.ogomez92.vibessh.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.system.DeepLink
import com.ogomez92.vibessh.ui.common.PromptHost
import com.ogomez92.vibessh.ui.files.FilesScreen
import com.ogomez92.vibessh.ui.keys.KeysScreen
import com.ogomez92.vibessh.ui.macros.MacroEditScreen
import com.ogomez92.vibessh.ui.macros.MacroRunScreen
import com.ogomez92.vibessh.ui.macros.MacrosScreen
import com.ogomez92.vibessh.ui.servers.ServerEditScreen
import com.ogomez92.vibessh.ui.servers.ServersScreen
import com.ogomez92.vibessh.ui.settings.BackupScreen
import com.ogomez92.vibessh.ui.settings.KnownHostsScreen
import com.ogomez92.vibessh.ui.settings.SettingsScreen
import com.ogomez92.vibessh.ui.sshimport.SshImportScreen
import com.ogomez92.vibessh.ui.terminal.TerminalScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot(
    container: AppContainer,
    deepLinks: Flow<DeepLink>,
    shortcuts: Flow<GlobalShortcut>,
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentTab = TopLevel.of(backStack?.destination)
    // While typing, give the screen the room the bottom bar would take.
    val layoutType = if (WindowInsets.isImeVisible) {
        NavigationSuiteType.None
    } else {
        NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    }

    RequestNotificationPermissionWhenNeeded(container)
    LaunchedEffect(nav) {
        deepLinks.collect { link ->
            when (link) {
                DeepLink.Terminal -> nav.openTab(TopLevel.Terminal)
                is DeepLink.MacroRunResult -> nav.navigate(MacroRunRoute(link.runId)) { launchSingleTop = true }
                DeepLink.Prompt -> Unit // The prompt dialog shows on any screen.
            }
        }
    }
    LaunchedEffect(nav) {
        shortcuts.collect { handleShortcut(nav, it) }
    }

    val scope = rememberCoroutineScope()
    NavigationSuiteScaffold(
        // App-wide shortcuts are seen here before any focused screen (including the terminal) gets them.
        modifier = Modifier.onPreviewKeyEvent { event ->
            val shortcut = GlobalShortcut.from(event.nativeKeyEvent) ?: return@onPreviewKeyEvent false
            scope.launch { handleShortcut(nav, shortcut) }
            true
        },
        layoutType = layoutType,
        navigationSuiteItems = {
            TopLevel.entries.forEach { tab ->
                item(
                    selected = tab == currentTab,
                    onClick = { nav.openTab(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label) },
                )
            }
        },
    ) {
        NavHost(navController = nav, startDestination = ServersRoute) {
            composable<ServersRoute> {
                ServersScreen(
                    onAddServer = { nav.navigate(ServerEditRoute()) },
                    onEditServer = { nav.navigate(ServerEditRoute(it)) },
                    onOpenTerminal = { nav.openTab(TopLevel.Terminal) },
                    onOpenFiles = { nav.openTab(TopLevel.Files) },
                    onImport = { nav.navigate(SshImportRoute) },
                )
            }
            composable<SshImportRoute> {
                SshImportScreen(
                    onBack = { nav.popBackStack() },
                    onOpenServers = {
                        nav.popBackStack()
                        nav.openTab(TopLevel.Servers)
                    },
                )
            }
            composable<ServerEditRoute> { entry ->
                ServerEditScreen(
                    serverId = entry.toRoute<ServerEditRoute>().serverId,
                    onDone = { nav.popBackStack() },
                    onConnected = {
                        nav.popBackStack()
                        nav.openTab(TopLevel.Terminal)
                    },
                    onManageKeys = { nav.navigate(KeysRoute) },
                )
            }
            composable<TerminalRoute> {
                TerminalScreen(
                    onOpenServers = { nav.openTab(TopLevel.Servers) },
                    onOpenFiles = { nav.openTab(TopLevel.Files) },
                )
            }
            composable<FilesRoute> {
                FilesScreen(onOpenServers = { nav.openTab(TopLevel.Servers) })
            }
            composable<MacrosRoute> {
                MacrosScreen(
                    onAddMacro = { nav.navigate(MacroEditRoute()) },
                    onEditMacro = { nav.navigate(MacroEditRoute(it)) },
                    onOpenRun = { nav.navigate(MacroRunRoute(it)) },
                )
            }
            composable<MacroEditRoute> { entry ->
                MacroEditScreen(
                    macroId = entry.toRoute<MacroEditRoute>().macroId,
                    onDone = { nav.popBackStack() },
                    onAddServer = { nav.navigate(ServerEditRoute()) },
                )
            }
            composable<MacroRunRoute> { entry ->
                MacroRunScreen(
                    runId = entry.toRoute<MacroRunRoute>().runId,
                    onBack = { if (!nav.popBackStack()) nav.openTab(TopLevel.Macros) },
                    onRunAgain = { newRunId ->
                        nav.navigate(MacroRunRoute(newRunId)) {
                            popUpTo<MacroRunRoute> { inclusive = true }
                        }
                    },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    onOpenKeys = { nav.navigate(KeysRoute) },
                    onOpenKnownHosts = { nav.navigate(KnownHostsRoute) },
                    onOpenBackup = { nav.navigate(BackupRoute) },
                    onOpenSshImport = { nav.navigate(SshImportRoute) },
                )
            }
            composable<KeysRoute> { KeysScreen(onBack = { nav.popBackStack() }) }
            composable<KnownHostsRoute> { KnownHostsScreen(onBack = { nav.popBackStack() }) }
            composable<BackupRoute> { BackupScreen(onBack = { nav.popBackStack() }) }
        }
    }

    PromptHost(container.prompter)
}

private fun handleShortcut(nav: NavHostController, shortcut: GlobalShortcut) {
    when (shortcut) {
        is GlobalShortcut.OpenTab -> nav.openTab(shortcut.tab)
        GlobalShortcut.NewServer -> nav.navigate(ServerEditRoute())
    }
}

private fun NavHostController.openTab(tab: TopLevel) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Asks for the notification permission the first time something needs to run in the background. */
@Composable
private fun RequestNotificationPermissionWhenNeeded(container: AppContainer) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        container.backgroundWork.first { it.isActive }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
