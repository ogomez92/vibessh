package com.ogomez92.vibessh.ui.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.data.settings.ExtraKeysMode
import com.ogomez92.vibessh.data.settings.InputMode
import com.ogomez92.vibessh.data.settings.TerminalTheme
import com.ogomez92.vibessh.data.settings.ThemeMode
import com.ogomez92.vibessh.terminal.TerminalPalette
import com.ogomez92.vibessh.ui.common.RadioGroup
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.SwitchRow
import com.ogomez92.vibessh.ui.common.appViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenKeys: () -> Unit,
    onOpenKnownHosts: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenSshImport: () -> Unit,
) {
    val vm = appViewModel { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pickDownloadFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.update { it.copy(downloadTreeUri = uri.toString()) }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { ScreenTitle("Settings") }) }) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            SectionHeader("Security and data")
            NavigationRow("SSH keys", "Generate, import and share keys", onOpenKeys)
            NavigationRow("Known hosts", "Server fingerprints you trusted", onOpenKnownHosts)
            NavigationRow("Backup and restore", "Move servers, keys and macros to another device", onOpenBackup)
            NavigationRow("Import from .ssh", "Servers from an OpenSSH config, keys and known hosts, from a zip or folder", onOpenSshImport)

            SectionHeader("Appearance")
            Text("App theme", modifier = Modifier.padding(horizontal = 16.dp))
            RadioGroup(ThemeMode.entries, s.themeMode, ThemeMode::label) { v -> vm.update { it.copy(themeMode = v) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchRow(
                    title = "Use wallpaper colors",
                    description = "Ignored by the high contrast themes.",
                    checked = s.dynamicColor,
                    onCheckedChange = { v -> vm.update { it.copy(dynamicColor = v) } },
                )
            }
            Text("Terminal colors", modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            RadioGroup(TerminalTheme.entries, s.terminalTheme, TerminalTheme::label) { v -> vm.update { it.copy(terminalTheme = v) } }
            SwitchRow(
                title = "Ignore colors sent by programs",
                description = "Show all terminal text in the main text color, for the most readable contrast.",
                checked = s.ignoreAnsiColors,
                onCheckedChange = { v -> vm.update { it.copy(ignoreAnsiColors = v) } },
            )
            FontSizeSetting(s, onChange = { size -> vm.update { it.copy(terminalFontSize = size) } })

            SectionHeader("Speech and braille")
            SwitchRow(
                "Announce new output", s.announceOutput, { v -> vm.update { it.copy(announceOutput = v) } },
                description = "Screen readers speak, and braille displays show, text as it arrives. Ctrl+Shift+M toggles this.",
            )
            SwitchRow(
                "Announce while the app is in the background", s.announceInBackground,
                { v -> vm.update { it.copy(announceInBackground = v) } },
            )
            SwitchRow(
                "Speak echo of typed text", s.announceEcho, { v -> vm.update { it.copy(announceEcho = v) } },
                description = "Off: characters you type are not read back when the server echoes them.",
            )
            SwitchRow(
                "Cursor feedback", s.cursorFeedback, { v -> vm.update { it.copy(cursorFeedback = v) } },
                description = "Speak the character under the cursor after Left or Right, and the deleted character after Backspace.",
            )
            SwitchRow(
                "Announce full-screen programs", s.announceFullScreenApps,
                { v -> vm.update { it.copy(announceFullScreenApps = v) } },
                description = "Programs like less, vim or htop. Turn off if their redraws are too chatty.",
            )

            SectionHeader("Keyboard")
            Text("Default input mode", modifier = Modifier.padding(horizontal = 16.dp))
            RadioGroup(InputMode.entries, s.inputMode, InputMode::label) { v -> vm.update { it.copy(inputMode = v) } }
            Text("Extra keys row (Esc, Tab, Ctrl, arrows)", modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            RadioGroup(ExtraKeysMode.entries, s.extraKeys, ExtraKeysMode::label) { v -> vm.update { it.copy(extraKeys = v) } }
            ShortcutsHelp()

            SectionHeader("Connection")
            SwitchRow(
                "Reconnect automatically", s.autoReconnect, { v -> vm.update { it.copy(autoReconnect = v) } },
                description = "When the network drops, reconnect and start a new shell. Use tmux to keep programs running.",
            )
            SwitchRow(
                "Keep the phone awake while connected", s.keepCpuAwake, { v -> vm.update { it.copy(keepCpuAwake = v) } },
                description = "Holds a wake lock and Wi-Fi lock so connections survive a locked screen. Uses more battery.",
            )
            SwitchRow("Keep the screen on in the terminal", s.keepScreenOn, { v -> vm.update { it.copy(keepScreenOn = v) } })
            KeepAliveSetting(s.keepAliveSeconds) { v -> vm.update { it.copy(keepAliveSeconds = v) } }
            BatteryOptimizationRow()

            SectionHeader("Files")
            NavigationRow(
                "Download folder",
                if (s.downloadTreeUri == null) "Not chosen yet" else Uri.parse(s.downloadTreeUri).lastPathSegment.orEmpty(),
            ) { pickDownloadFolder.launch(null) }
            SwitchRow("Show hidden files", s.showHiddenFiles, { v -> vm.update { it.copy(showHiddenFiles = v) } })
        }
    }
}

@Composable
private fun NavigationRow(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun FontSizeSetting(settings: AppSettings, onChange: (Float) -> Unit) {
    val size = settings.terminalFontSize
    val palette = TerminalPalette.forTheme(settings.terminalTheme)
    Column(Modifier.padding(16.dp)) {
        Text("Terminal text size: ${size.roundToInt()}")
        Slider(
            value = size,
            onValueChange = { onChange(it.roundToInt().toFloat()) },
            valueRange = AppSettings.MIN_FONT_SIZE..AppSettings.MAX_FONT_SIZE,
            steps = (AppSettings.MAX_FONT_SIZE - AppSettings.MIN_FONT_SIZE).toInt() - 1,
            modifier = Modifier.semantics {
                contentDescription = "Terminal text size"
                stateDescription = "${size.roundToInt()}"
            },
        )
        Text(
            "user@server:~$ ls",
            fontFamily = FontFamily.Monospace,
            fontSize = size.sp,
            color = palette.foreground,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .then(Modifier.semantics { contentDescription = "Preview of terminal text" }),
        )
        Text(
            "Text also follows the system font size. Ctrl+Shift+Plus and Ctrl+Shift+Minus change it from the terminal.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun KeepAliveSetting(seconds: Int, onChange: (Int) -> Unit) {
    val options = listOf(15, 30, 60, 120)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("Keep-alive interval")
        Text(
            "How often the app pings the server so idle connections are not dropped by routers.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    RadioGroup(options, seconds.takeIf { it in options } ?: 30, { "$it seconds" }, onChange)
}

@SuppressLint("BatteryLife")
@Composable
private fun BatteryOptimizationRow() {
    val context = LocalContext.current
    val power = context.getSystemService(PowerManager::class.java)
    val exempt = power.isIgnoringBatteryOptimizations(context.packageName)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Battery optimization")
            Text(
                if (exempt) "Not restricted. Connections can stay up in deep sleep." else "Restricted. Android may cut connections while the phone sleeps.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!exempt) {
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()),
                )
            }) { Text("Allow") }
        }
    }
}

@Composable
private fun ShortcutsHelp() {
    val shortcuts = listOf(
        "Ctrl+Shift+1 to 5" to "Switch tabs",
        "Ctrl+Shift+N" to "Add a server",
        "Ctrl+Tab, Ctrl+Shift+Tab" to "Next or previous session",
        "Ctrl+Shift+C / V" to "Copy screen / paste",
        "Ctrl+Shift+L / S" to "Read current line / whole screen",
        "Ctrl+Shift+R" to "Repeat last announcement",
        "Ctrl+Shift+M" to "Mute or unmute announcements",
        "Ctrl+Shift+O" to "Review output as text",
        "Ctrl+Shift+I" to "Switch direct or line input",
        "Ctrl+Shift+Plus / Minus / 0" to "Text size",
        "Shift+Page Up / Down" to "Scroll back",
        "Ctrl+Shift+F" to "Browse files",
        "Ctrl+Shift+W" to "Disconnect",
        "Meta+/" to "List shortcuts (Android)",
    )
    Column(Modifier.padding(16.dp)) {
        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleSmall)
        shortcuts.forEach { (keys, action) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Text(keys, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                Text(action, modifier = Modifier.weight(1f))
            }
        }
    }
}
